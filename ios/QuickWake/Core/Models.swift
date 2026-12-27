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
