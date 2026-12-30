import Foundation

enum WakeMode: String, Codable, Identifiable, Equatable {
    case direct, server
    var id: String { rawValue }
}

enum WakeVisualState: String, Codable, Identifiable, Equatable {
    case idle, sending, success, error
    var id: String { rawValue }
}

enum DrawerTab: String, Codable, Identifiable, Hashable {
    case saved, serverOnline, history
    var id: String { rawValue }
}

struct SavedDevice: Codable, Identifiable, Equatable {
    var id = UUID().uuidString
    var name: String
    var mac: String
    var ip = "255.255.255.255"
    var port = 9
    var note = ""
    var favorite = false
    var lastWokenAt: Int64?
    var source = "local"
    var probePort: Int? = nil
}

struct ServerProfile: Codable, Identifiable, Equatable {
    var id = UUID().uuidString
    var name: String
    var baseUrl: String
    var apiKey: String
    var lastHostname = ""
    var lastConnectedOk: Bool?
}

struct OnlineLanDevice: Codable, Identifiable, Equatable {
    var id: String { "\(mac)@\(ip)" }
    var ip: String
    var mac: String
    var hostname: String
    var online = true
    var lastSeen = ""
    var savedDeviceId: String?
    var reachability = "arp_cache"
}

// Keep the memberwise initializer while accepting LAN responses from older servers.
extension OnlineLanDevice {
    init(from decoder: Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        ip = try values.decode(String.self, forKey: .ip)
        mac = try values.decode(String.self, forKey: .mac)
        hostname = try values.decodeIfPresent(String.self, forKey: .hostname) ?? ""
        online = try values.decodeIfPresent(Bool.self, forKey: .online) ?? true
        lastSeen = try values.decodeIfPresent(String.self, forKey: .lastSeen) ?? ""
        savedDeviceId = try values.decodeIfPresent(String.self, forKey: .savedDeviceId)
        reachability = try values.decodeIfPresent(String.self, forKey: .reachability) ?? "arp_cache"
    }
}

struct WakeSchedule: Codable, Identifiable, Equatable {
    var id = ""
    var name: String
    var deviceId: String?
    var mac: String
    var ip = ""
    var port = 9
    var cron: String
    var enabled = true
    var nextRunAt, lastRunAt, lastStatus, lastMessage: String?
    var createdAt, updatedAt: String?
}

struct PairingPayload: Equatable {
    let baseUrl, apiKey, name: String

    static func parse(_ raw: String) throws -> PairingPayload {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let invalid = WakeError("配对信息无效")
        let url, key, name: String
        if text.hasPrefix("{") {
            struct Payload: Decodable {
                let url: String
                let api_key, key, name: String?
            }
            guard let payload = try? JSONDecoder().decode(Payload.self, from: Data(text.utf8)),
                  let token = payload.api_key ?? payload.key else { throw invalid }
            (url, key, name) = (payload.url, token, payload.name ?? "")
        } else {
            guard let uri = URLComponents(string: text.replacingOccurrences(of: "+", with: "%20")),
                  uri.scheme?.lowercased() == "relaxwol", uri.host?.lowercased() == "pair",
                  uri.user == nil, uri.password == nil, uri.port == nil, uri.path.isEmpty,
                  uri.fragment == nil, let items = uri.queryItems else { throw invalid }
            var fields = [String: String]()
            for item in items {
                guard let value = item.value, fields[item.name] == nil else { throw invalid }
                fields[item.name] = value
            }
            guard let address = fields["url"], let token = fields["key"] else { throw invalid }
            (url, key, name) = (address, token, fields["name"] ?? "")
        }
        let address = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let scheme = URLComponents(string: address)?.scheme?.lowercased(),
              ["http", "https"].contains(scheme), !address.contains(where: { $0.isWhitespace }),
              !key.isEmpty, key.utf8.allSatisfy({ (33...126).contains($0) }) else { throw invalid }
        let base = try ServerApiClient.baseURL(address)
        let title = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return PairingPayload(baseUrl: base.absoluteString, apiKey: key,
                              name: title.isEmpty ? (base.host ?? address) : title)
    }
}

struct WakeHistoryItem: Codable, Identifiable, Equatable {
    var id = UUID().uuidString
    var deviceName: String
    var mac: String
    var ip: String
    var port: Int
    var mode: WakeMode
    var serverName: String?
    var success: Bool
    var message: String
    var timestampMs = Int64(Date().timeIntervalSince1970 * 1000)
    var serverId: String? = nil
}

struct LanResult: Decodable {
    let devices: [OnlineLanDevice]
    let warning: String?
}

struct DirectWolSettings: Codable, Identifiable, Equatable {
    var id: String { "direct" }
    var defaultBroadcast = "255.255.255.255"
    var defaultPort = 9
    var repeatCount = 3
}

struct WakeError: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}
