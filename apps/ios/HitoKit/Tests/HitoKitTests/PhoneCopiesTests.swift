import Foundation
import Testing
@testable import HitoKit

@Suite struct PhoneCopiesTests {
    let first = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a11"
    let second = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a12"
    let third = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a13"

    func track(_ id: String, ready: Bool = true) -> Track {
        Track(id: id, title: "Song", artist: "Band", album: nil, releaseId: nil, durationMs: 1000, available: ready, playsFromServices: false, liked: false)
    }

    func collection(_ id: String, _ tracks: [Track]) -> PhoneCopies.Collection {
        PhoneCopies.Collection(PlaylistDetail(playlist: Playlist(id: id, name: id, kind: .local), origin: "Your playlist", tracks: tracks))
    }

    func store(_ account: String = "a1") -> PhoneCopyStore {
        PhoneCopyStore(account: account, root: FileManager.default.temporaryDirectory.appending(path: "phone-copies-\(UUID().uuidString)"))
    }

    @Test func onlyReadyTracksAreFetchedAndEachOnce() {
        var copies = PhoneCopies()
        _ = copies.keep(collection("p1", [track(first), track(second, ready: false), track(first), track(third)]))
        #expect(copies.wanted("p1").map(\.id) == [first, third])
        #expect(copies.next(skipping: [])?.id == first)
        #expect(copies.next(skipping: [first])?.id == third)
        copies.add(.init(name: "\(first).mp3", bytes: 10), for: first)
        copies.add(.init(name: "\(third).mp3", bytes: 5), for: third)
        #expect(copies.pending("p1").isEmpty)
        #expect(copies.bytes("p1") == 15)
        #expect(copies.offline("p1").map(\.isPlayable) == [true, false, true, true])
    }

    @Test func aFileStaysWhileAnyPlaylistNeedsIt() {
        var copies = PhoneCopies()
        _ = copies.keep(collection("p1", [track(first), track(second)]))
        _ = copies.keep(collection("p2", [track(second)]))
        copies.add(.init(name: "\(first).mp3", bytes: 1), for: first)
        copies.add(.init(name: "\(second).mp3", bytes: 1), for: second)
        #expect(copies.remove("p1").keys.map { $0 } == [first])
        #expect(copies.files.keys.map { $0 } == [second])
        #expect(copies.keep(collection("p2", [])).keys.map { $0 } == [second])
        #expect(copies.files.isEmpty)
    }

    @Test func playlistsDeletedElsewhereGoAndLikedTracksStay() {
        var copies = PhoneCopies()
        _ = copies.keep(collection("p1", [track(first)]))
        _ = copies.keep(.init(liked: [track(second)]))
        copies.add(.init(name: "\(first).mp3", bytes: 1), for: first)
        #expect(copies.keepOnly(playlists: ["p9"]).keys.map { $0 } == [first])
        #expect(copies.collections.map(\.id) == [PhoneCopies.Collection.liked])
    }

    @Test func theListSurvivesARestartAndForgetsFilesThatAreGone() throws {
        let store = store()
        defer { store.clear() }
        try store.prepare()
        try Data("audio".utf8).write(to: store.folder.appending(path: "\(first).mp3"))
        var copies = PhoneCopies()
        copies.opensOffline = true
        _ = copies.keep(collection("p1", [track(first), track(second)]))
        copies.add(.init(name: "\(first).mp3", bytes: 5), for: first)
        copies.add(.init(name: "\(second).mp3", bytes: 5), for: second)
        try store.save(copies)
        let loaded = store.load()
        #expect(loaded.collections == copies.collections)
        #expect(loaded.opensOffline)
        #expect(loaded.files.keys.map { $0 } == [first])
    }

    @Test func eachAccountHasItsOwnFolder() throws {
        let root = FileManager.default.temporaryDirectory.appending(path: "phone-copies-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        let one = PhoneCopyStore(account: "https://one|u1", root: root)
        let two = PhoneCopyStore(account: "https://one|u2", root: root)
        var copies = PhoneCopies()
        _ = copies.keep(collection("p1", [track(first)]))
        try one.save(copies)
        #expect(two.load() == PhoneCopies())
        #expect(!one.folder.path.contains("u1"))
        two.clear()
        #expect(one.load().collections.count == 1)
        one.clear()
        #expect(one.load() == PhoneCopies())
    }

    @Test func coversAreFoundByTheirArtworkPathOnly() throws {
        let store = store()
        defer { store.clear() }
        try store.prepare()
        store.saveCover(Data("cover".utf8), for: first)
        #expect(store.cover(at: track(first).artworkPath) == Data("cover".utf8))
        #expect(store.cover(at: track("../copies").artworkPath) == nil)
        #expect(store.cover(at: ["api", "v1", "playlists", first, "artwork"]) == nil)
        store.delete([first: .init(name: "\(first).mp3", bytes: 1)])
        #expect(store.cover(at: track(first).artworkPath) == nil)
    }
}

@Suite struct PhoneDownloadTests {
    let address = try! ServerAddressInput(parsing: "http://192.168.1.20:8080").candidates[0]
    let recording = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a11"
    let lease = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a99"

    var folder: URL {
        let folder = FileManager.default.temporaryDirectory.appending(path: "phone-download-\(UUID().uuidString)")
        try! FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }

    func download(_ fake: FakeServer, playable: Bool = true) -> PhoneDownload {
        PhoneDownload(api: HitoAPI(address: address, token: "session-token-1", session: fake.session), playable: { _ in playable }, sleep: { _ in })
    }

    func source(_ id: String, _ provider: String) -> String {
        #"{"id":"\#(id)","label":"\#(id)","provider":"\#(provider)","ready":true}"#
    }

    func status(_ state: String) -> String {
        #"{"status":"\#(state)","intent_id":"i1","bytes_received":0,"total_bytes":null,"matches_source_choice":true,"error":null}"#
    }

    var sources: String { "GET /api/v1/recordings/\(recording)/playback-sources" }
    var copy: String { "/api/v1/recordings/\(recording)/download" }
    var leases: String { "POST /api/v1/playback/leases" }
    var audio: String { "GET /api/v1/playback/leases/\(lease)/audio" }
    var release: String { "DELETE /api/v1/playback/leases/\(lease)" }

    @Test func aDownloadRemembersHowLoudItsTrackIs() async throws {
        let tagged = #"{"id":"s1","label":"s1","provider":"local","ready":true,"gain_db":-7.5}"#
        let fake = FakeServer(routes: [
            sources: .json(200, "[\(tagged)]"),
            leases: .json(201, #"{"id":"\#(lease)"}"#),
            audio: .text(200, "ID3-the-audio"),
            release: .text(204, ""),
        ])
        let file = try await download(fake).fetch(recording, into: folder)
        #expect(file.gainDb == -7.5)
        let older = try JSONDecoder().decode(PhoneCopies.File.self, from: Data(#"{"name":"a.mp3","bytes":13}"#.utf8))
        #expect(older.gainDb == nil)
    }

    @Test func aTrackInTheLibraryIsTakenStraightFromTheServer() async throws {
        let fake = FakeServer(routes: [
            sources: .json(200, "[\(source("s1", "local"))]"),
            leases: .json(201, #"{"id":"\#(lease)"}"#),
            audio: .text(200, "ID3-the-audio"),
            release: .text(204, ""),
        ])
        let folder = folder
        let file = try await download(fake).fetch(recording, into: folder)
        #expect(file == PhoneCopies.File(name: "\(recording).mp3", bytes: 13))
        #expect(try Data(contentsOf: folder.appending(path: file.name)) == Data("ID3-the-audio".utf8))
        #expect(fake.requests.last?.line == release)
        #expect(!fake.requests.contains { $0.line.hasSuffix("/download") })
        #expect(fake.requests.allSatisfy { $0.authorization == "Bearer session-token-1" })
    }

    @Test func aServiceTrackGoesThroughTheServersOwnCopyAndThatCopyIsGivenBack() async throws {
        let fake = FakeServer(routes: [
            sources: .sequence([
                .json(200, "[\(source("s1", "plugin"))]"),
                .json(200, "[\(source("s1", "plugin"))]"),
                .json(200, "[\(source("s1", "plugin")),\(source("s2", "download"))]"),
            ]),
            "GET \(copy)": .sequence([.json(200, "null"), .json(200, status("queued")), .json(200, status("ready"))]),
            "POST \(copy)": .json(202, #"{"intent_id":"i1"}"#),
            leases: .json(201, #"{"id":"\#(lease)"}"#),
            audio: .text(200, "fLaC-the-audio"),
            release: .text(204, ""),
            "DELETE /api/v1/downloads/i1": .text(204, ""),
        ])
        let file = try await download(fake).fetch(recording, into: folder)
        #expect(file.name == "\(recording).flac")
        #expect(fake.requests.first { $0.line == leases }?.json?["source_id"] == "s2")
        #expect(fake.requests.last?.line == "DELETE /api/v1/downloads/i1")
    }

    @Test func aServiceThatOnlyAllowsPlayingIsNeverFetched() async throws {
        let words = "This source supports playback only. Downloads are unavailable."
        let fake = FakeServer(routes: [
            sources: .json(200, "[\(source("s1", "plugin"))]"),
            "GET \(copy)": .json(200, "null"),
            "POST \(copy)": .json(409, #"{"error":"\#(words)"}"#),
        ])
        await #expect(throws: PhoneDownload.Problem.refused(words)) {
            try await download(fake).fetch(recording, into: folder)
        }
        #expect(!fake.requests.contains { $0.line == leases })
    }

    @Test func aCopySomeoneAlreadyAskedForIsKeptOnTheServer() async throws {
        let fake = FakeServer(routes: [
            sources: .sequence([
                .json(200, "[\(source("s1", "plugin"))]"),
                .json(200, "[\(source("s1", "plugin"))]"),
                .json(200, "[\(source("s2", "download"))]"),
            ]),
            "GET \(copy)": .sequence([.json(200, status("running")), .json(200, status("ready"))]),
            leases: .json(201, #"{"id":"\#(lease)"}"#),
            audio: .text(200, "ID3-the-audio"),
            release: .text(204, ""),
        ])
        _ = try await download(fake).fetch(recording, into: folder)
        #expect(!fake.requests.contains { $0.line.hasPrefix("POST \(copy)") || $0.line.hasPrefix("DELETE /api/v1/downloads") })
    }

    @Test func audioThePhoneCannotPlayIsNotKept() async throws {
        let fake = FakeServer(routes: [
            sources: .json(200, "[\(source("s1", "local"))]"),
            leases: .json(201, #"{"id":"\#(lease)"}"#),
            audio: .text(200, "OggS-the-audio"),
            "HEAD /api/v1/playback/leases/\(lease)/audio": .text(409, ""),
            release: .text(204, ""),
        ])
        let folder = folder
        await #expect(throws: PhoneDownload.Problem.unplayable) {
            try await download(fake).fetch(recording, into: folder)
        }
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path).isEmpty)
        #expect(fake.requests.last?.line == release)
    }

    @Test func aSessionThatEndedIsReportedAsSuch() async throws {
        let fake = FakeServer(routes: [
            sources: .json(200, "[\(source("s1", "local"))]"),
            leases: .json(201, #"{"id":"\#(lease)"}"#),
            audio: .json(401, #"{"error":"signed out"}"#),
            release: .text(204, ""),
        ])
        await #expect(throws: HitoAPI.Problem.signedOut) {
            try await download(fake).fetch(recording, into: folder)
        }
    }

    @Test func theFileTypeComesFromTheAudioItself() {
        #expect(PhoneDownload.kind(Data([0xFF, 0xFB, 0x90, 0x00])) == "mp3")
        #expect(PhoneDownload.kind(Data([0xFF, 0xF1, 0x50, 0x80])) == "aac")
        #expect(PhoneDownload.kind(Data([0, 0, 0, 0x20]) + Data("ftypM4A ".utf8)) == "m4a")
        #expect(PhoneDownload.kind(Data([0x1A, 0x45, 0xDF, 0xA3])) == nil)
        #expect(PhoneDownload.kind(Data()) == nil)
    }
}
