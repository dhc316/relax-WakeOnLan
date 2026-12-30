import Foundation

struct ServerApiClient {
    var session: URLSession = .shared

    static func baseURL(_ raw: String) throws -> URL {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.contains("://") { text = "http://" + text }
        guard let url = URL(string: text), let scheme = url.scheme?.lowercased(),
              ["http", "https"].contains(scheme), let host = url.host, !host.isEmpty,
              url.user == nil, url.password == nil, url.query == nil, url.fragment == nil,
              (1...65535).contains(url.port ?? 80) else { throw WakeError("服务端地址无效") }
        return url
    }

    private struct Failure: Decodable {
        struct Detail: Decodable { let code, message: String }
        let error: Detail
    }

    private func request<T: Decodable>(_ server: ServerProfile, _ path: String,
                                       method: String = "GET", body: [String: Any]? = nil,
                                       query: [URLQueryItem] = [], publicRoute: Bool = false) async throws -> T {
        let url = try Self.baseURL(server.baseUrl).appendingPathComponent("api/" + path)
        var request = URLRequest(url: query.isEmpty ? url : url.appending(queryItems: query),
                                 cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12)
        request.httpMethod = method
        if !publicRoute {
            let key = server.apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !key.isEmpty, !key.contains(where: { $0.isWhitespace }) else { throw WakeError("请检查 API Key") }
            request.setValue(key, forHTTPHeaderField: "X-API-Key")
            request.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        }
        if let body {
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        guard (200..<300).contains(http.statusCode) else {
            let detail = try? decoder.decode(Failure.self, from: data).error
            throw WakeError(detail.map { "\($0.message) (\($0.code))" } ?? "HTTP \(http.statusCode)")
        }
        return try decoder.decode(T.self, from: data)
    }

    func testConnection(baseUrl: String, apiKey: String) async throws -> String {
        struct Health: Decodable { let status, hostname: String }
        struct Identity: Decodable { let authenticated: Bool }
        let server = ServerProfile(name: "", baseUrl: baseUrl, apiKey: apiKey)
        let health: Health = try await request(server, "health", publicRoute: true)
        guard health.status == "ok" else { throw WakeError("服务端状态异常") }
        let identity: Identity = try await request(server, "auth/me")
        guard identity.authenticated else { throw WakeError("认证失败") }
        return health.hostname
    }

    private static func milliseconds(_ timestamp: String) throws -> Int64 {
        let formatter = ISO8601DateFormatter()
        let whole = formatter.date(from: timestamp)
        formatter.formatOptions.insert(.withFractionalSeconds)
        guard let date = whole ?? formatter.date(from: timestamp) else { throw WakeError("服务端时间格式错误") }
        return Int64((date.timeIntervalSince1970 * 1000).rounded())
    }

    private struct Device: Decodable {
        let id, name, mac, ip, note: String
        let port: Int
        let favorite: Bool
        let lastWokenAt: String?
        let probePort: Int?

        func model() throws -> SavedDevice {
            SavedDevice(id: id, name: name, mac: mac, ip: ip, port: port, note: note,
                        favorite: favorite, lastWokenAt: try lastWokenAt.map(ServerApiClient.milliseconds),
                        source: "server", probePort: probePort)
        }
    }

    func fetchDevices(server: ServerProfile) async throws -> [SavedDevice] {
        struct Response: Decodable { let devices: [Device] }
        let result: Response = try await request(server, "devices")
        return try result.devices.map { try $0.model() }
    }

    func saveDevice(server: ServerProfile, device: SavedDevice) async throws -> SavedDevice {
        struct Response: Decodable { let device: Device }
        let create = device.id.isEmpty
        let result: Response = try await request(server, create ? "devices" : "devices/\(device.id)",
            method: create ? "POST" : "PUT",
            body: ["name": device.name, "mac": device.mac, "ip": device.ip, "port": device.port,
                   "note": device.note, "favorite": device.favorite,
                   "probe_port": (device.probePort as Any?) ?? NSNull()])
        return try result.device.model()
    }

    func deleteDevice(server: ServerProfile, deviceId: String) async throws {
        struct Response: Decodable { let deleted: Bool }
        let result: Response = try await request(server, "devices/\(deviceId)", method: "DELETE")
        guard result.deleted else { throw WakeError("删除失败") }
    }

    func fetchOnlineLanDevices(server: ServerProfile, refresh: Bool = false) async throws -> [OnlineLanDevice] {
        try await fetchLan(server: server, refresh: refresh).devices
    }

    func fetchLan(server: ServerProfile, refresh: Bool = false, scan: Bool = false) async throws -> LanResult {
        if scan { return try await request(server, "lan/scan", method: "POST") }
        return try await request(server, "lan/devices",
            query: [URLQueryItem(name: "refresh", value: String(refresh))])
    }

    func fetchHistory(server: ServerProfile) async throws -> [WakeHistoryItem] {
        struct Entry: Decodable {
            let id, deviceName, mac, ip, message, timestamp: String
            let port: Int
            let success: Bool
            let mode: WakeMode
        }
        struct Response: Decodable { let history: [Entry] }
        let result: Response = try await request(server, "history", query: [URLQueryItem(name: "limit", value: "50")])
        return try result.history.map {
            WakeHistoryItem(id: $0.id, deviceName: $0.deviceName, mac: $0.mac, ip: $0.ip, port: $0.port,
                            mode: $0.mode, serverName: server.name, success: $0.success, message: $0.message,
                            timestampMs: try Self.milliseconds($0.timestamp), serverId: server.id)
        }
    }

    func wakeRemote(server: ServerProfile, mac: String, ip: String, port: Int,
                    deviceId: String?, deviceName: String) async throws -> String {
        struct Entry: Decodable { let message: String }
        struct Response: Decodable { let ok: Bool; let historyEntry: Entry }
        let result: Response = try await request(server, "wake", method: "POST",
            body: ["mac": mac, "ip": ip, "port": port, "device_name": deviceName,
                   "device_id": (deviceId as Any?) ?? NSNull(), "repeat": 3])
        guard result.ok else { throw WakeError(result.historyEntry.message) }
        return result.historyEntry.message
    }

    func probeHost(server: ServerProfile, ip: String, probePort: Int? = nil) async throws -> Bool {
        struct Response: Decodable { let online: Bool }
        var body: [String: Any] = ["ip": ip, "timeout": 1.2]
        if let probePort { body["ports"] = [probePort, 445, 3389, 135, 22, 80, 443] }
        let result: Response = try await request(server, "probe", method: "POST", body: body)
        return result.online
    }

    func fetchSchedules(server: ServerProfile) async throws -> [WakeSchedule] {
        struct Response: Decodable { let schedules: [WakeSchedule] }
        let result: Response = try await request(server, "schedules")
        return result.schedules
    }

    private func writeSchedule(server: ServerProfile, schedule: WakeSchedule, create: Bool) async throws -> WakeSchedule {
        struct Response: Decodable { let schedule: WakeSchedule }
        let result: Response = try await request(server, create ? "schedules" : "schedules/\(schedule.id)",
            method: create ? "POST" : "PUT",
            body: ["name": schedule.name, "device_id": (schedule.deviceId as Any?) ?? NSNull(),
                   "mac": schedule.mac, "ip": schedule.ip, "port": schedule.port,
                   "cron": schedule.cron, "enabled": schedule.enabled])
        return result.schedule
    }

    func createSchedule(server: ServerProfile, schedule: WakeSchedule) async throws -> WakeSchedule {
        try await writeSchedule(server: server, schedule: schedule, create: true)
    }

    func updateSchedule(server: ServerProfile, schedule: WakeSchedule) async throws -> WakeSchedule {
        try await writeSchedule(server: server, schedule: schedule, create: false)
    }

    func updateSchedule(server: ServerProfile, scheduleId: String, enabled: Bool) async throws -> WakeSchedule {
        struct Response: Decodable { let schedule: WakeSchedule }
        let result: Response = try await request(server, "schedules/\(scheduleId)", method: "PUT",
                                                 body: ["enabled": enabled])
        return result.schedule
    }

    func deleteSchedule(server: ServerProfile, scheduleId: String) async throws {
        struct Response: Decodable { let deleted: Bool }
        let result: Response = try await request(server, "schedules/\(scheduleId)", method: "DELETE")
        guard result.deleted else { throw WakeError("定时任务删除失败") }
    }

    func runSchedule(server: ServerProfile, scheduleId: String) async throws -> WakeSchedule {
        struct Response: Decodable { let ok: Bool; let schedule: WakeSchedule }
        let result: Response = try await request(server, "schedules/\(scheduleId)/run", method: "POST")
        guard result.ok else { throw WakeError(result.schedule.lastMessage ?? "定时唤醒失败") }
        return result.schedule
    }

    func fetchDeviceStatuses(server: ServerProfile) async throws -> [String: Bool] {
        struct StatusItem: Decodable { let online: Bool; let checked: Bool }
        struct Response: Decodable { let statuses: [String: StatusItem] }
        let result: Response = try await request(server, "devices/status")
        var map: [String: Bool] = [:]
        for (id, item) in result.statuses where item.checked {
            map[id] = item.online
        }
        return map
    }
}
