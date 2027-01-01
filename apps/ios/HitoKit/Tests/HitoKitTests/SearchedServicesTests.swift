import Testing
@testable import HitoKit

@Suite struct SearchedServicesTests {
    func track(_ id: String) -> Track {
        Track(id: id, title: id, artist: "Fixture artist", album: nil, releaseId: nil, durationMs: 1000, available: true, playsFromServices: false, liked: false)
    }

    func result(_ id: String, song: String? = nil, recording: Track? = nil) -> PluginResult {
        PluginResult(id: id, title: id, artist: "Fixture artist", durationMs: nil, song: song, recording: recording)
    }

    func connection(_ id: String, _ capabilities: [String]) -> PluginConnection {
        PluginConnection(id: id, name: id, capabilities: capabilities, health: .ok, revision: 1, checkedAt: nil)
    }

    @Test func everyServiceFollowsTheSettingUntilTheListenerChooses() {
        var services = SearchedServices()
        #expect(!services.isOn("p1"))
        services.automatic = true
        #expect(services.isOn("p1") && services.isOn("p2"))
        services.turn("p1", on: false)
        #expect(!services.isOn("p1") && services.isOn("p2"))
        services.automatic = false
        services.turn("p1", on: true)
        #expect(services.isOn("p1") && !services.isOn("p2"))
    }

    @Test func servicesThatCanPlayComeFirst() {
        let ordered = SearchedServices.ordered([
            connection("titles", ["search"]),
            connection("covers", ["artwork"]),
            connection("audio", ["search", "sources"]),
        ])
        #expect(ordered.map(\.id) == ["audio", "titles"])
    }

    @Test func aSongInTheLibraryOrAnEarlierServiceIsNotRepeated() {
        var shown = ShownSongs(library: [track("r1")])
        let first = shown.unrepeated([
            result("a", song: "one", recording: track("r1")),
            result("b", song: "two"),
            result("c", song: "two"),
            result("d"),
        ])
        #expect(first.map(\.id) == ["b", "d"])
        let second = shown.unrepeated([
            result("e", song: "two"),
            result("f", song: "three", recording: track("r2")),
            result("g", recording: track("r2")),
            result("h"),
        ])
        #expect(second.map(\.id) == ["f", "h"])
    }

    @Test func aResultTheListenerUsedStaysInItsList() {
        var shown = ShownSongs(library: [track("r1")])
        let kept = shown.unrepeated([result("a", recording: track("r1"))]) { $0.id == "a" }
        #expect(kept.map(\.id) == ["a"])
    }
}
