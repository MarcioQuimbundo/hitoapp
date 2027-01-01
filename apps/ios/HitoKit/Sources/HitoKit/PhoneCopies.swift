import CryptoKit
import Foundation

public struct PhoneCopies: Codable, Equatable, Sendable {
    public struct File: Codable, Equatable, Sendable {
        public let name: String
        public let bytes: Int
        public let gainDb: Double?

        public init(name: String, bytes: Int, gainDb: Double? = nil) {
            self.name = name
            self.bytes = bytes
            self.gainDb = gainDb
        }
    }

    public struct Collection: Codable, Equatable, Identifiable, Sendable {
        public static let liked = "liked-tracks"

        public let id: String
        public let playlist: Playlist?
        public let origin: String
        public let copied: Bool
        public let tracks: [Track]

        public init(_ detail: PlaylistDetail) {
            id = detail.playlist.id
            playlist = detail.playlist
            origin = detail.origin
            copied = detail.copied
            tracks = detail.tracks
        }

        public init(liked tracks: [Track]) {
            id = Self.liked
            playlist = nil
            origin = ""
            copied = false
            self.tracks = tracks
        }
    }

    public private(set) var collections: [Collection] = []
    public private(set) var files: [String: File] = [:]
    public var opensOffline = false

    public init() {}

    public var playlists: [Playlist] { collections.compactMap(\.playlist) }

    public func collection(_ id: String) -> Collection? { collections.first { $0.id == id } }

    public func wanted(_ id: String) -> [Track] {
        var seen: Set<String> = []
        return (collection(id)?.tracks ?? []).filter { ($0.isPlayable || files[$0.id] != nil) && seen.insert($0.id).inserted }
    }

    public func pending(_ id: String) -> [Track] { wanted(id).filter { files[$0.id] == nil } }

    public func bytes(_ id: String) -> Int { wanted(id).reduce(0) { $0 + (files[$1.id]?.bytes ?? 0) } }

    public func next(skipping failed: Set<String>) -> Track? {
        collections.lazy.flatMap { pending($0.id) }.first { !failed.contains($0.id) }
    }

    public func wants(_ recording: String) -> Bool {
        collections.contains { $0.tracks.contains { $0.id == recording } }
    }

    public func offline(_ id: String) -> [Track] {
        (collection(id)?.tracks ?? []).map { $0.onPhone(files[$0.id] != nil) }
    }

    public mutating func keep(_ collection: Collection) -> [String: File] {
        if let index = collections.firstIndex(where: { $0.id == collection.id }) {
            collections[index] = collection
        } else {
            collections.append(collection)
        }
        return dropUnwanted()
    }

    public mutating func remove(_ id: String) -> [String: File] {
        collections.removeAll { $0.id == id }
        return dropUnwanted()
    }

    public mutating func keepOnly(playlists: Set<String>) -> [String: File] {
        collections.removeAll { $0.playlist.map { !playlists.contains($0.id) } ?? false }
        return dropUnwanted()
    }

    public mutating func add(_ file: File, for recording: String) {
        files[recording] = file
    }

    mutating func forgetMissing(_ exists: (File) -> Bool) {
        files = files.filter { exists($0.value) }
    }

    private mutating func dropUnwanted() -> [String: File] {
        let wanted = Set(collections.flatMap { $0.tracks.map(\.id) })
        let dropped = files.filter { !wanted.contains($0.key) }
        files = files.filter { wanted.contains($0.key) }
        return dropped
    }
}

extension Track {
    func onPhone(_ saved: Bool) -> Track {
        Track(id: id, title: title, artist: artist, album: album, releaseId: releaseId, durationMs: durationMs, available: saved, playsFromServices: false, liked: liked, trackNumber: trackNumber, artistId: artistId, credits: credits)
    }
}

public struct PhoneCopyStore: Sendable {
    public let folder: URL
    private let root: URL

    public init(account: String, root: URL = URL.applicationSupportDirectory.appending(path: "PhoneCopies", directoryHint: .isDirectory)) {
        self.root = root
        let name = SHA256.hash(data: Data(account.utf8)).map { String(format: "%02x", $0) }.joined()
        folder = root.appending(path: name, directoryHint: .isDirectory)
    }

    private var list: URL { folder.appending(path: "copies.json") }

    public func load() -> PhoneCopies {
        guard let data = try? Data(contentsOf: list), var copies = try? JSONDecoder().decode(PhoneCopies.self, from: data) else { return PhoneCopies() }
        copies.forgetMissing { FileManager.default.fileExists(atPath: url($0).path) }
        return copies
    }

    public func save(_ copies: PhoneCopies) throws {
        try prepare()
        try JSONEncoder().encode(copies).write(to: list, options: .atomic)
    }

    public func prepare() throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var root = root
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try root.setResourceValues(values)
    }

    public func url(_ file: PhoneCopies.File) -> URL { folder.appending(path: file.name) }

    public func saveCover(_ data: Data, for recording: String) {
        guard let url = coverURL(recording) else { return }
        try? data.write(to: url, options: .atomic)
    }

    public func cover(at path: [String]) -> Data? {
        guard path.count == 5, path[2] == "recordings", path[4] == "artwork", let url = coverURL(path[3]) else { return nil }
        return try? Data(contentsOf: url)
    }

    public func delete(_ files: [String: PhoneCopies.File]) {
        for (recording, file) in files {
            try? FileManager.default.removeItem(at: url(file))
            if let cover = coverURL(recording) { try? FileManager.default.removeItem(at: cover) }
        }
    }

    public func clear() {
        try? FileManager.default.removeItem(at: folder)
    }

    private func coverURL(_ recording: String) -> URL? {
        UUID(uuidString: recording).map { folder.appending(path: "\($0.uuidString.lowercased()).cover") }
    }
}
