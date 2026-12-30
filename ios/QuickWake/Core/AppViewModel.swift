import Combine
import Foundation

@MainActor
final class AppViewModel: ObservableObject {
    @Published private(set) var mode: WakeMode = .direct
    @Published private(set) var selectedDeviceId: String?
    @Published var draftName = ""
    @Published var draftMac = "" {
        didSet {
            let formatted = MacUtils.formatInput(draftMac)
            if draftMac != formatted { draftMac = formatted }
        }
    }
    @Published var draftIp = ""
    @Published var draftPort = ""
    @Published var draftProbePort = ""
    @Published private(set) var schedules: [WakeSchedule] = []
    @Published private(set) var savedDevices: [SavedDevice] = []
    @Published private(set) var serverDevices: [SavedDevice] = []
    @Published private(set) var onlineLanDevices: [OnlineLanDevice] = []
    @Published private(set) var lanWarning: String?
    @Published private(set) var history: [WakeHistoryItem] = []
    @Published private(set) var servers: [ServerProfile] = []
    @Published private(set) var activeServerId: String?
    @Published private(set) var directSettings = DirectWolSettings()
    @Published private(set) var wakeState: WakeVisualState = .idle
    @Published private(set) var wakeStatusText = "点击一键唤醒"
    @Published private(set) var deviceStatuses: [String: Bool] = [:]
    @Published private(set) var isWaitingOnline = false
    @Published private(set) var hostConfirmedOnline = false
    @Published private(set) var isRefreshingServer = false
    @Published private(set) var isScanningLan = false
    @Published private(set) var serverConnected = false
    @Published private(set) var serverStatusText = "未连接服务端"
    @Published private(set) var toastMessage: String?

    var activeServer: ServerProfile? { servers.first { $0.id == activeServerId } ?? servers.first }
    private let storage: LocalStorage
    private let api: ServerApiClient
    private let wol = WolSender()
    private var refreshTask: Task<Void, Never>?
    private var scheduleRefresh: Task<Void, Never>?
    private var toastTask: Task<Void, Never>?
    private var resetTask: Task<Void, Never>?
    private var probeTask: Task<Void, Never>?
    private var draftServer: ServerProfile?
    private struct CreateKey: Hashable {
        let serverId, baseUrl, mac: String
    }
    private var creating = Set<CreateKey>()

    init(storage: LocalStorage = LocalStorage(), api: ServerApiClient = ServerApiClient()) {
        self.storage = storage
        self.api = api
        let state = storage.load()
        savedDevices = state.devices
        servers = state.servers
        activeServerId = state.activeServerId
        mode = state.mode
        history = state.history
        directSettings = state.directSettings
        createNewBlankDraft()
        if mode == .server, activeServer != nil { refreshServerData() }
    }

    @discardableResult
    private func persist() -> Bool {
        do {
            try storage.save(.init(devices: savedDevices, servers: servers, activeServerId: activeServerId,
                                   mode: mode, history: history, directSettings: directSettings))
            return true
        } catch {
            toast(error.localizedDescription)
            return false
        }
    }

    private func toast(_ message: String) {
        toastTask?.cancel()
        toastMessage = message
        toastTask = Task {
            do { try await Task.sleep(for: .seconds(2)) } catch { return }
            toastMessage = nil
        }
    }

    func clearToast() {
        toastTask?.cancel()
        toastMessage = nil
    }

    func setMode(_ value: WakeMode) {
        if mode != value {
            mode = value
            if value == .server { draftServer = activeServer }
            selectedDeviceId = nil
            if draftMac.isEmpty && draftName.isEmpty { createNewBlankDraft() }
            persist()
        }
        if value == .server { refreshServerData() }
    }

    func createNewBlankDraft() {
        draftServer = mode == .server ? activeServer : nil
        let settings = mode == .direct ? directSettings : DirectWolSettings()
        selectedDeviceId = nil
        draftName = ""
        draftMac = ""
        draftIp = settings.defaultBroadcast
        draftPort = String(settings.defaultPort)
        draftProbePort = ""
    }

    func selectSavedDevice(_ device: SavedDevice) {
        let route: WakeMode = device.source == "server" ? .server : .direct
        if mode != route { setMode(route) }
        draftServer = route == .server ? activeServer : nil
        selectedDeviceId = device.id
        draftName = device.name
        draftMac = device.mac
        draftIp = device.ip
        draftPort = String(device.port)
        draftProbePort = device.probePort.map { String($0) } ?? ""
    }

    func selectOnlineDevice(_ device: OnlineLanDevice) {
        if mode != .server { setMode(.server) }
        draftServer = activeServer
        let saved = serverDevices.first { $0.id == device.savedDeviceId }
        selectedDeviceId = device.savedDeviceId
        draftName = saved?.name ?? (device.hostname.isEmpty ? device.ip : device.hostname)
        draftMac = device.mac
        draftIp = device.ip
        draftPort = String(saved?.port ?? 9)
        draftProbePort = saved?.probePort.map { String($0) } ?? ""
    }

    private func target(name: String, mac: String, ip: String, port: Int, mode: WakeMode) throws -> SavedDevice {
        guard let mac = MacUtils.normalize(mac) else { throw WakeError("请输入有效的 MAC 地址") }
        let ip = ip.trimmingCharacters(in: .whitespacesAndNewlines)
        guard ip.isEmpty || MacUtils.isValidIpv4(ip) else { throw WakeError("请输入有效的 IPv4 地址") }
        guard (1...65535).contains(port) else { throw WakeError("端口范围为 1–65535") }
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return SavedDevice(id: mode == .direct ? UUID().uuidString : "", name: name.isEmpty ? mac : name,
                           mac: mac, ip: mode == .direct && ip.isEmpty ? directSettings.defaultBroadcast : ip,
                           port: port, source: mode == .direct ? "local" : "server")
    }

    private var draft: (String?, String, String, String, String, String) {
        (selectedDeviceId, draftName, draftMac, draftIp, draftPort, draftProbePort)
    }

    func saveCurrentDraft() {
        do {
            var device = try target(name: draftName, mac: draftMac, ip: draftIp, port: Int(draftPort) ?? 0, mode: mode)
            let probe = draftProbePort.trimmingCharacters(in: .whitespacesAndNewlines)
            if !probe.isEmpty {
                guard let port = Int(probe), (1...65535).contains(port) else {
                    throw WakeError("探测端口范围为 1–65535")
                }
                device.probePort = port
            }
            let list = mode == .direct ? savedDevices : serverDevices
            if let existing = list.first(where: { $0.id == selectedDeviceId }) ?? list.first(where: { $0.mac == device.mac }) {
                device.id = existing.id
                device.note = existing.note
                device.favorite = existing.favorite
                device.lastWokenAt = existing.lastWokenAt
                if selectedDeviceId == nil && probe.isEmpty { device.probePort = existing.probePort }
            }
            save(device, selecting: true)
        } catch { toast(error.localizedDescription) }
    }

    func renameSavedDevice(deviceId: String, newName: String) {
        let name = newName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty else { return toast("设备名称不能为空") }
        guard var device = (savedDevices + serverDevices).first(where: { $0.id == deviceId }) else { return }
        device.name = name
        save(device, selecting: false)
    }

    private func save(_ device: SavedDevice, selecting: Bool) {
        let original = draft
        let originalMode = mode
        func apply(_ saved: SavedDevice) {
            if saved.source == "server" {
                serverDevices = [saved] + serverDevices.filter { $0.id != saved.id }
            } else {
                savedDevices = [saved] + savedDevices.filter { $0.id != saved.id }
                persist()
            }
            if originalMode == mode && original == draft {
                if selecting { selectSavedDevice(saved) }
                else if selectedDeviceId == saved.id { draftName = saved.name }
            }
            toast("设备已保存")
        }
        if device.source == "local" { return apply(device) }
        guard let server = activeServer else { return toast("请先配置服务端") }
        let key = CreateKey(serverId: server.id, baseUrl: server.baseUrl, mac: device.mac)
        if device.id.isEmpty && !creating.insert(key).inserted { return }
        Task {
            defer { if device.id.isEmpty { creating.remove(key) } }
            do {
                let saved = try await api.saveDevice(server: server, device: device)
                guard isCurrent(server) else { return }
                apply(saved)
                refreshServerData()
            } catch { if isCurrent(server) { toast(error.localizedDescription) } }
        }
    }

    func deleteSavedDevice(_ id: String) {
        func finish() {
            if selectedDeviceId == id { createNewBlankDraft() }
            toast("设备已删除")
        }
        if savedDevices.contains(where: { $0.id == id }) {
            savedDevices.removeAll { $0.id == id }
            persist()
            return finish()
        }
        guard let server = activeServer, serverDevices.contains(where: { $0.id == id }) else { return }
        Task {
            do {
                try await api.deleteDevice(server: server, deviceId: id)
                guard isCurrent(server) else { return }
                serverDevices.removeAll { $0.id == id }
                finish()
                refreshServerData()
            } catch { if isCurrent(server) { toast(error.localizedDescription) } }
        }
    }

    func wakeCurrentTarget() {
        wakeSpecific(name: draftName, mac: draftMac, ip: draftIp, port: Int(draftPort) ?? 0, deviceId: selectedDeviceId)
    }

    func wakeSpecific(name: String, mac: String, ip: String, port: Int, deviceId: String? = nil) {
        wake(name: name, mac: mac, ip: ip, port: port, deviceId: deviceId,
             route: mode, server: mode == .server ? activeServer : nil)
    }

    func wakeOnlineDevice(_ device: OnlineLanDevice) {
        guard let server = activeServer else { return toast("请先配置服务端") }
        let saved = serverDevices.first {
            $0.id == device.savedDeviceId && MacUtils.normalize($0.mac) == MacUtils.normalize(device.mac)
        }
        wake(name: saved?.name ?? (device.hostname.isEmpty ? device.ip : device.hostname),
             mac: device.mac, ip: device.ip, port: saved?.port ?? 9, deviceId: saved?.id,
             route: .server, server: server)
    }

    func replayHistory(_ item: WakeHistoryItem) {
        var server: ServerProfile?
        if item.mode == .server {
            let matches = servers.filter { profile in
                if let id = item.serverId { return profile.id == id }
                return profile.name == item.serverName
            }
            guard matches.count == 1 else { return toast("原服务端已删除或无法唯一匹配，无法重放") }
            server = matches.first
        }
        wake(name: item.deviceName, mac: item.mac, ip: item.ip, port: item.port,
             deviceId: nil, route: item.mode, server: server)
    }

    private func wake(name: String, mac: String, ip: String, port: Int, deviceId: String?,
                      route: WakeMode, server: ServerProfile?) {
        guard wakeState != .sending || isWaitingOnline else { return }
        resetTask?.cancel()
        probeTask?.cancel()
        isWaitingOnline = false
        hostConfirmedOnline = false
        let device: SavedDevice
        do { device = try target(name: name, mac: mac, ip: ip, port: port, mode: route) }
        catch { return finishWake(false, error.localizedDescription) }
        guard route == .direct || server != nil else { return finishWake(false, "请先配置服务端") }
        let remote = serverDevices.first { $0.id == deviceId && MacUtils.normalize($0.mac) == device.mac }
        let remoteId = remote?.id
        let count = directSettings.repeatCount
        wakeState = .sending
        wakeStatusText = "正在发送唤醒信号"
        Task {
            let message: String
            let success: Bool
            do {
                if let server {
                    message = try await api.wakeRemote(server: server, mac: device.mac, ip: device.ip,
                                                       port: port, deviceId: remoteId, deviceName: device.name)
                } else {
                    let sent = try await wol.sendPackets(mac: device.mac, targetIp: device.ip, port: port, repeatCount: count)
                    message = "已发送 \(sent.count) 个魔术包"
                }
                success = true
            } catch {
                message = error.localizedDescription
                success = false
            }
            let entry = WakeHistoryItem(deviceName: device.name, mac: device.mac, ip: device.ip,
                                        port: port, mode: route, serverName: server?.name,
                                        success: success, message: message, serverId: server?.id)
            history = [entry] + Array(history.prefix(LocalStorage.historyLimit - 1))
            if route == .direct, success, let index = savedDevices.firstIndex(where: { $0.mac == device.mac }) {
                savedDevices[index].lastWokenAt = entry.timestampMs
            }
            persist()
            if success, let server, Self.isUnicastIp(device.ip) {
                startPostWakeProbe(server: server, ip: device.ip, deviceId: remoteId,
                                   probePort: remote?.probePort, initialMessage: message)
            } else {
                finishWake(success, message)
            }
            if let server, isCurrent(server) {
                connection(server, error: success ? nil : message)
                if success { refreshServerData() }
            }
        }
    }

    private static func isUnicastIp(_ raw: String) -> Bool {
        let ip = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard MacUtils.isValidIpv4(ip), ip != "255.255.255.255" else { return false }
        let last = Int(ip.split(separator: ".").last ?? "") ?? 0
        return last != 0 && last != 255
    }

    private func startPostWakeProbe(server: ServerProfile, ip: String, deviceId: String?,
                                    probePort: Int?, initialMessage: String) {
        probeTask?.cancel()
        wakeState = .success
        isWaitingOnline = true
        hostConfirmedOnline = false
        wakeStatusText = initialMessage
        probeTask = Task {
            for attempt in 0..<15 {
                do { try await Task.sleep(for: .seconds(3)) } catch { return }
                if attempt == 0 {
                    wakeStatusText = "魔术包已发送，正在等待主机上线..."
                }
                let online = (try? await api.probeHost(server: server, ip: ip, probePort: probePort)) ?? false
                guard !Task.isCancelled else { return }
                if online {
                    if let deviceId { deviceStatuses[deviceId] = true }
                    finishWake(true, "主机已上线", confirmedOnline: true)
                    return
                }
            }
            finishWake(true, "魔术包已发送（主机暂未响应探测）")
        }
    }

    private func finishWake(_ success: Bool, _ message: String, confirmedOnline: Bool = false) {
        probeTask?.cancel()
        wakeState = success ? .success : .error
        isWaitingOnline = false
        hostConfirmedOnline = confirmedOnline
        wakeStatusText = message
        resetTask = Task {
            do { try await Task.sleep(for: .milliseconds(3000)) } catch { return }
            wakeState = .idle
            isWaitingOnline = false
            hostConfirmedOnline = false
            wakeStatusText = "点击一键唤醒"
        }
    }

    func clearHistory() {
        history.removeAll()
        persist()
    }

    @discardableResult
    func upsertServer(id: String?, name: String, baseUrl: String, apiKey: String) -> Bool {
        let key = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty, key.utf8.allSatisfy({ (33...126).contains($0) }) else {
            toast("请检查 API Key")
            return false
        }
        do {
            let url = try ServerApiClient.baseURL(baseUrl)
            let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
            let profile = ServerProfile(id: id ?? UUID().uuidString, name: name.isEmpty ? "我的服务端" : name,
                                        baseUrl: url.absoluteString, apiKey: key)
            servers.removeAll { $0.id == profile.id }
            servers.append(profile)
            return activate(profile.id)
        } catch {
            toast(error.localizedDescription)
            return false
        }
    }

    @discardableResult
    func importPairingPayload(_ raw: String) -> Bool {
        do {
            let payload = try PairingPayload.parse(raw)
            let existing = servers.first { $0.baseUrl == payload.baseUrl && $0.apiKey == payload.apiKey }
            guard upsertServer(id: existing?.id, name: payload.name,
                               baseUrl: payload.baseUrl, apiKey: payload.apiKey) else { return false }
            if mode != .server { setMode(.server) }
            return true
        } catch {
            toast(error.localizedDescription)
            return false
        }
    }

    func deleteServer(_ id: String) {
        servers.removeAll { $0.id == id }
        if activeServerId == id { activate(servers.first?.id) }
        else { persist() }
    }

    func selectServer(_ id: String) {
        if servers.contains(where: { $0.id == id }) { activate(id) }
    }

    @discardableResult
    private func activate(_ id: String?) -> Bool {
        refreshTask?.cancel()
        scheduleRefresh?.cancel()
        schedules = []
        activeServerId = id
        if let owner = draftServer, owner.id != id || owner.baseUrl != activeServer?.baseUrl {
            createNewBlankDraft()
        }
        if mode == .server { draftServer = activeServer }
        serverDevices = []
        onlineLanDevices = []
        lanWarning = nil
        isRefreshingServer = false
        isScanningLan = false
        serverConnected = false
        serverStatusText = "未连接服务端"
        guard persist() else { return false }
        if id != nil { refreshServerData() }
        return true
    }

    func testServer(baseUrl: String, apiKey: String, onResult: @escaping (Bool, String) -> Void) {
        Task {
            do {
                let host = try await api.testConnection(baseUrl: baseUrl, apiKey: apiKey)
                onResult(true, "连接成功：\(host)")
            } catch { onResult(false, error.localizedDescription) }
        }
    }

    private func isCurrent(_ server: ServerProfile) -> Bool {
        guard let current = activeServer else { return false }
        return current.id == server.id && current.baseUrl == server.baseUrl && current.apiKey == server.apiKey
    }

    private func connection(_ server: ServerProfile, error: String?) {
        serverConnected = error == nil
        serverStatusText = error ?? "已连接 \(server.name)"
        if let index = servers.firstIndex(where: { $0.id == server.id }), servers[index].lastConnectedOk != serverConnected {
            servers[index].lastConnectedOk = serverConnected
            persist()
        }
    }

    // A pre-1.2 server may not implement schedules. Keep device refresh independent.
    private func refreshSchedules(_ server: ServerProfile) {
        scheduleRefresh?.cancel()
        scheduleRefresh = Task {
            guard let list = try? await api.fetchSchedules(server: server),
                  !Task.isCancelled, isCurrent(server) else { return }
            schedules = list
        }
    }

    private func changeSchedule(_ action: @escaping (ServerProfile) async throws -> Void) {
        guard let server = activeServer else { return toast("请先配置服务端") }
        Task {
            do { try await action(server) }
            catch { if isCurrent(server) { toast(error.localizedDescription) } }
            if isCurrent(server) { refreshSchedules(server) }
        }
    }

    func createSchedule(name: String, device: SavedDevice, cron: String, enabled: Bool = true) {
        let schedule = WakeSchedule(name: name, deviceId: device.source == "server" ? device.id : nil,
                                    mac: device.mac, ip: device.ip, port: device.port, cron: cron, enabled: enabled)
        changeSchedule { [api] server in
            _ = try await api.createSchedule(server: server, schedule: schedule)
        }
    }

    func toggleSchedule(_ id: String) {
        guard let schedule = schedules.first(where: { $0.id == id }) else { return }
        changeSchedule { [api] server in
            _ = try await api.updateSchedule(server: server, scheduleId: id, enabled: !schedule.enabled)
        }
    }

    func deleteSchedule(_ id: String) {
        changeSchedule { [api] server in
            try await api.deleteSchedule(server: server, scheduleId: id)
        }
    }

    func runSchedule(_ id: String) {
        changeSchedule { [api] server in
            _ = try await api.runSchedule(server: server, scheduleId: id)
        }
    }

    func refreshServerData(scanLan: Bool = false) {
        guard let server = activeServer else { return toast("请先配置服务端") }
        refreshSchedules(server)
        refreshTask?.cancel()
        isRefreshingServer = true
        isScanningLan = scanLan
        refreshTask = Task {
            defer {
                if !Task.isCancelled {
                    isRefreshingServer = false
                    isScanningLan = false
                }
            }
            do {
                let devices = try await api.fetchDevices(server: server)
                guard !Task.isCancelled, isCurrent(server) else { return }
                serverDevices = devices
                let lan = try await api.fetchLan(server: server, scan: scanLan)
                guard !Task.isCancelled, isCurrent(server) else { return }
                onlineLanDevices = lan.devices
                lanWarning = lan.warning
                if let statuses = try? await api.fetchDeviceStatuses(server: server), isCurrent(server) {
                    deviceStatuses.merge(statuses) { _, new in new }
                }
                connection(server, error: nil)
            } catch {
                guard !Task.isCancelled, isCurrent(server) else { return }
                lanWarning = nil
                connection(server, error: error.localizedDescription)
                toast(error.localizedDescription)
            }
        }
    }

    @discardableResult
    func updateDirectSettings(broadcast: String, port: Int, repeatCount: Int) -> Bool {
        let ip = broadcast.trimmingCharacters(in: .whitespacesAndNewlines)
        guard MacUtils.isValidIpv4(ip) else {
            toast("请输入有效的 IPv4 地址")
            return false
        }
        guard (1...65535).contains(port), (1...10).contains(repeatCount) else {
            toast("端口范围为 1–65535，连发次数为 1–10")
            return false
        }
        if mode == .direct, selectedDeviceId == nil {
            if draftIp == directSettings.defaultBroadcast { draftIp = ip }
            if draftPort == String(directSettings.defaultPort) { draftPort = String(port) }
        }
        directSettings = DirectWolSettings(defaultBroadcast: ip, defaultPort: port, repeatCount: repeatCount)
        guard persist() else { return false }
        toast("参数已保存")
        return true
    }
}
