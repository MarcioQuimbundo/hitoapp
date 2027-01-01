public struct SearchedServices: Equatable, Sendable {
    public var automatic = false
    private var chosen: [String: Bool] = [:]

    public init() {}

    public static func ordered(_ connections: [PluginConnection]) -> [PluginConnection] {
        let searchable = connections.filter { $0.capabilities.contains("search") }
        return searchable.filter { $0.capabilities.contains("sources") } + searchable.filter { !$0.capabilities.contains("sources") }
    }

    public func isOn(_ id: String) -> Bool { chosen[id] ?? automatic }

    public mutating func turn(_ id: String, on: Bool) { chosen[id] = on }
}

public struct ShownSongs: Equatable, Sendable {
    private var recordings: Set<String>
    private var songs: Set<String> = []

    public init(library: [Track]) {
        recordings = Set(library.map(\.id))
    }

    public mutating func unrepeated(_ results: [PluginResult], keeping: (PluginResult) -> Bool = { _ in false }) -> [PluginResult] {
        results.filter { result in
            let repeated = result.recording.map { recordings.contains($0.id) } == true || result.song.map(songs.contains) == true
            if repeated, !keeping(result) { return false }
            if let recording = result.recording { recordings.insert(recording.id) }
            if let song = result.song { songs.insert(song) }
            return true
        }
    }
}
