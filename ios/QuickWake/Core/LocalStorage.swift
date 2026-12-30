import Foundation

struct LocalStorage {
    struct Snapshot: Codable {
        var devices: [SavedDevice] = []
        var servers: [ServerProfile] = []
        var activeServerId: String?
        var mode: WakeMode = .direct
        var history: [WakeHistoryItem] = []
        var directSettings = DirectWolSettings()
    }

    static let historyLimit = 100
    private let key = "QuickWake.state.v1"
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    func load() -> Snapshot {
        guard let data = defaults.data(forKey: key),
              var state = try? JSONDecoder().decode(Snapshot.self, from: data) else { return Snapshot() }
        state.history = Array(state.history.prefix(Self.historyLimit))
        // v1 snapshots omit probePort; invalid persisted ports also mean automatic probing.
        for index in state.devices.indices {
            if let port = state.devices[index].probePort, !(1...65535).contains(port) {
                state.devices[index].probePort = nil
            }
        }
        if !state.servers.contains(where: { $0.id == state.activeServerId }) {
            state.activeServerId = state.servers.first?.id
        }
        return state
    }

    func save(_ state: Snapshot) throws {
        var snapshot = state
        snapshot.history = Array(state.history.prefix(Self.historyLimit))
        defaults.set(try JSONEncoder().encode(snapshot), forKey: key)
    }
}
