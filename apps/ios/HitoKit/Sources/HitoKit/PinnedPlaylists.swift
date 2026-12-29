import Foundation

public struct PinnedPlaylists: Equatable, Sendable {
    public private(set) var ids: [String]

    public init(ids: [String] = []) {
        self.ids = ids
    }

    static func key(_ account: String) -> String { "app.hito.pinned-playlists.\(account)" }

    public static func load(defaults: UserDefaults = .standard, account: String) -> PinnedPlaylists {
        PinnedPlaylists(ids: defaults.stringArray(forKey: key(account)) ?? [])
    }

    public func save(defaults: UserDefaults = .standard, account: String) {
        defaults.set(ids, forKey: Self.key(account))
    }

    public static func clear(defaults: UserDefaults = .standard, account: String) {
        defaults.removeObject(forKey: key(account))
    }

    public func contains(_ playlist: String) -> Bool { ids.contains(playlist) }

    public mutating func set(_ playlist: String, pinned: Bool) {
        ids.removeAll { $0 == playlist }
        if pinned { ids.append(playlist) }
    }

    public func ordered(_ playlists: [Playlist]) -> [Playlist] {
        let pinned = ids.compactMap { id in playlists.first { $0.id == id } }
        return pinned + playlists.filter { !contains($0.id) }
    }
}
