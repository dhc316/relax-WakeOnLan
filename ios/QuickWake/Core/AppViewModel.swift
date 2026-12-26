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
    @Published private(set) var savedDevices: [SavedDevice] = []
    @Published private(set) var serverDevices: [SavedDevice] = []
    @Published private(set) var onlineLanDevices: [OnlineLanDevice] = []
    @Published private(set) var history: [WakeHistoryItem] = []
    @Published private(set) var servers: [ServerProfile] = []
    @Published private(set) var activeServerId: String?
    @Published private(set) var directSettings = DirectWolSettings()
    @Published private(set) var wakeState: WakeVisualState = .idle
    @Published private(set) var wakeStatusText = "点击一键唤醒"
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
    private var toastTask: Task<Void, Never>?
    private var resetTask: Task<Void, Never>?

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

    private func persist() {
        do {
            try storage.save(.init(devices: savedDevices, servers: servers, activeServerId: activeServerId,
                                   mode: mode, history: history, directSettings: directSettings))
        } catch { toast(error.localizedDescription) }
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
            selectedDeviceId = nil
            if draftMac.isEmpty && draftName.isEmpty { createNewBlankDraft() }
            persist()
        }
        if value == .server { refreshServerData() }
    }

    func createNewBlankDraft() {
        let settings = mode == .direct ? directSettings : DirectWolSettings()
        selectedDeviceId = nil
        draftName = ""
        draftMac = ""
        draftIp = settings.defaultBroadcast
        draftPort = String(settings.defaultPort)
    }

    func selectSavedDevice(_ device: SavedDevice) {
        if device.source == "server", mode != .server { setMode(.server) }
        selectedDeviceId = device.id
        draftName = device.name
        draftMac = device.mac
        draftIp = device.ip
        draftPort = String(device.port)
    }

    func selectOnlineDevice(_ device: OnlineLanDevice) {
        if mode != .server { setMode(.server) }
        let saved = serverDevices.first { $0.id == device.savedDeviceId }
        selectedDeviceId = device.savedDeviceId
        draftName = saved?.name ?? (device.hostname.isEmpty ? device.ip : device.hostname)
        draftMac = device.mac
        draftIp = device.ip
        draftPort = String(saved?.port ?? 9)
    }

    private func target(name: String, mac: String, ip: String, port: Int) throws -> SavedDevice {
        guard let mac = MacUtils.normalize(mac) else { throw WakeError("请输入有效的 MAC 地址") }
        let ip = ip.trimmingCharacters(in: .whitespacesAndNewlines)
        guard ip.isEmpty || MacUtils.isValidIpv4(ip) else { throw WakeError("请输入有效的 IPv4 地址") }
        guard (1...65535).contains(port) else { throw WakeError("端口范围为 1–65535") }
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return SavedDevice(id: mode == .direct ? UUID().uuidString : "", name: name.isEmpty ? mac : name,
                           mac: mac, ip: mode == .direct && ip.isEmpty ? directSettings.defaultBroadcast : ip,
                           port: port, source: mode == .direct ? "local" : "server")
    }

    private var draft: (String?, String, String, String, String) {
        (selectedDeviceId, draftName, draftMac, draftIp, draftPort)
    }

    func saveCurrentDraft() {
        do {
            var device = try target(name: draftName, mac: draftMac, ip: draftIp, port: Int(draftPort) ?? 0)
            let list = mode == .direct ? savedDevices : serverDevices
            if let existing = list.first(where: { $0.id == selectedDeviceId }) ?? list.first(where: { $0.mac == device.mac }) {
                device.id = existing.id
                device.note = existing.note
                device.favorite = existing.favorite
                device.lastWokenAt = existing.lastWokenAt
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
        Task {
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
        guard wakeState != .sending else { return }
        resetTask?.cancel()
        let device: SavedDevice
        do { device = try target(name: name, mac: mac, ip: ip, port: port) }
        catch { return finishWake(false, error.localizedDescription) }
        let route = mode
        let server = route == .server ? activeServer : nil
        guard route == .direct || server != nil else { return finishWake(false, "请先配置服务端") }
        let remoteId = serverDevices.first { $0.id == deviceId && $0.mac == device.mac }?.id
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
                    let sent = try await wol.sendDirect(mac: device.mac, targetIp: device.ip, port: port, repeatCount: count)
                    message = "已发送 \(sent.count * count) 个魔术包"
                }
                success = true
            } catch {
                message = error.localizedDescription
                success = false
            }
            let entry = WakeHistoryItem(deviceName: device.name, mac: device.mac, ip: device.ip,
                                        port: port, mode: route, serverName: server?.name,
                                        success: success, message: message)
            history = [entry] + Array(history.prefix(LocalStorage.historyLimit - 1))
            if success, let index = savedDevices.firstIndex(where: { $0.mac == device.mac }) {
                savedDevices[index].lastWokenAt = entry.timestampMs
            }
            persist()
            finishWake(success, message)
            if let server, isCurrent(server) {
                connection(server, error: success ? nil : message)
                if success { refreshServerData() }
            }
        }
    }

    private func finishWake(_ success: Bool, _ message: String) {
        wakeState = success ? .success : .error
        wakeStatusText = message
        resetTask = Task {
            do { try await Task.sleep(for: .milliseconds(2800)) } catch { return }
            wakeState = .idle
            wakeStatusText = "点击一键唤醒"
        }
    }

    func clearHistory() {
        history.removeAll()
        persist()
    }

    func upsertServer(id: String?, name: String, baseUrl: String, apiKey: String) {
        let key = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty, !key.contains(where: { $0.isWhitespace }) else { return toast("请检查 API Key") }
        do {
            let url = try ServerApiClient.baseURL(baseUrl)
            let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
            let profile = ServerProfile(id: id ?? UUID().uuidString, name: name.isEmpty ? "我的服务端" : name,
                                        baseUrl: url.absoluteString, apiKey: key)
            servers.removeAll { $0.id == profile.id }
            servers.append(profile)
            activate(profile.id)
        } catch { toast(error.localizedDescription) }
    }

    func deleteServer(_ id: String) {
        servers.removeAll { $0.id == id }
        if activeServerId == id { activate(servers.first?.id) }
        else { persist() }
    }

    func selectServer(_ id: String) {
        if servers.contains(where: { $0.id == id }) { activate(id) }
    }

    private func activate(_ id: String?) {
        refreshTask?.cancel()
        if serverDevices.contains(where: { $0.id == selectedDeviceId }) { createNewBlankDraft() }
        activeServerId = id
        serverDevices = []
        onlineLanDevices = []
        isRefreshingServer = false
        isScanningLan = false
        serverConnected = false
        serverStatusText = "未连接服务端"
        persist()
        if id != nil { refreshServerData() }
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

    func refreshServerData(scanLan: Bool = false) {
        guard let server = activeServer else { return toast("请先配置服务端") }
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
                let lan = try await api.fetchOnlineLanDevices(server: server, refresh: scanLan)
                guard !Task.isCancelled, isCurrent(server) else { return }
                onlineLanDevices = lan
                connection(server, error: nil)
            } catch {
                guard !Task.isCancelled, isCurrent(server) else { return }
                connection(server, error: error.localizedDescription)
                toast(error.localizedDescription)
            }
        }
    }

    func updateDirectSettings(broadcast: String, port: Int, repeatCount: Int) {
        let ip = broadcast.trimmingCharacters(in: .whitespacesAndNewlines)
        guard MacUtils.isValidIpv4(ip) else { return toast("请输入有效的 IPv4 地址") }
        guard (1...65535).contains(port), (1...10).contains(repeatCount) else {
            return toast("端口范围为 1–65535，连发次数为 1–10")
        }
        if mode == .direct, selectedDeviceId == nil {
            if draftIp == directSettings.defaultBroadcast { draftIp = ip }
            if draftPort == String(directSettings.defaultPort) { draftPort = String(port) }
        }
        directSettings = DirectWolSettings(defaultBroadcast: ip, defaultPort: port, repeatCount: repeatCount)
        persist()
        toast("参数已保存")
    }
}
