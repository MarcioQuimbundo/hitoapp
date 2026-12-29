import Foundation
import Testing
@testable import HitoKit

@Suite struct PinnedPlaylistsTests {
    let playlists = ["a", "b", "c"].map { Playlist(id: $0, name: $0, kind: .local) }

    @Test func pinnedPlaylistsLeadInTheOrderTheyWerePinned() {
        var pins = PinnedPlaylists()
        #expect(pins.ordered(playlists) == playlists)
        pins.set("c", pinned: true)
        pins.set("b", pinned: true)
        #expect(pins.ordered(playlists).map(\.id) == ["c", "b", "a"])
        pins.set("c", pinned: false)
        #expect(pins.ordered(playlists).map(\.id) == ["b", "a", "c"])
    }

    @Test func pinningTwiceKeepsOneAndADeletedPlaylistIsIgnored() {
        var pins = PinnedPlaylists(ids: ["gone"])
        pins.set("a", pinned: true)
        pins.set("a", pinned: true)
        #expect(pins.ids == ["gone", "a"])
        #expect(pins.ordered(playlists).map(\.id) == ["a", "b", "c"])
    }

    @Test func pinsBelongToOneAccount() {
        let defaults = UserDefaults(suiteName: "pinned-playlists-tests-\(UUID().uuidString)")!
        PinnedPlaylists(ids: ["a"]).save(defaults: defaults, account: "a1")
        #expect(PinnedPlaylists.load(defaults: defaults, account: "a1").contains("a"))
        #expect(PinnedPlaylists.load(defaults: defaults, account: "a2").ids.isEmpty)
        PinnedPlaylists.clear(defaults: defaults, account: "a1")
        #expect(PinnedPlaylists.load(defaults: defaults, account: "a1").ids.isEmpty)
    }
}
