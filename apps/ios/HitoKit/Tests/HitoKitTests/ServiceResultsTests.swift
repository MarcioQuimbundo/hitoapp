import Testing
@testable import HitoKit

@Suite struct ServiceResultsTests {
    let first = ServiceResults.Key(plugin: "p1", result: "a")
    let second = ServiceResults.Key(plugin: "p1", result: "b")

    func track(_ id: String, available: Bool = true) -> Track {
        Track(id: id, title: id, artist: "Fixture artist", album: nil, releaseId: nil, durationMs: 1000, available: available, playsFromServices: false, liked: false)
    }

    @Test func aResultIsAddedOnceThenPlaysFromTheLibrary() {
        var results = ServiceResults()
        #expect(results.play(first, playing: nil) == .add)
        results.save(track("r1"), for: first)
        #expect(results.track(first)?.id == "r1")
        #expect(results.play(first, playing: "r2") == .start(track("r1")))
        #expect(results.play(second, playing: "r2") == .add)
    }

    @Test func thePlayingResultPausesInsteadOfStartingOver() {
        var results = ServiceResults()
        #expect(!results.isCurrent(first, playing: nil))
        results.save(track("r1"), for: first)
        #expect(results.isCurrent(first, playing: "r1"))
        #expect(results.play(first, playing: "r1") == .toggle)
        #expect(!results.isCurrent(second, playing: "r1"))
    }

    @Test func aSavedResultWithoutASourceAsksTheServiceAgain() {
        var results = ServiceResults()
        results.save(track("r1", available: false), for: first)
        #expect(results.play(first, playing: nil) == .add)
    }

    @Test func onlyTheLatestChoiceMayStart() {
        var results = ServiceResults()
        results.choose(first)
        results.choose(second)
        #expect(!results.isChosen(first))
        #expect(results.isChosen(second))
    }

    @Test func aReasonStaysOnItsOwnResultUntilTheNextTry() {
        var results = ServiceResults()
        results.explain("Try again.", for: first)
        #expect(results.note(first) == "Try again.")
        #expect(results.note(second) == nil)
        results.choose(first)
        #expect(results.note(first) == nil)
    }

    @Test func theSameResultFromAnotherServiceIsAnotherResult() {
        var results = ServiceResults()
        results.save(track("r1"), for: first)
        #expect(results.track(ServiceResults.Key(plugin: "p2", result: "a")) == nil)
    }

    @Test func aTrackTheLibraryAlreadyHasPlaysWithoutBeingAddedAgain() {
        var results = ServiceResults()
        results.know([
            PluginResult(id: "a", title: "a", artist: "Fixture artist", durationMs: nil, recording: track("r1")),
            PluginResult(id: "b", title: "b", artist: "Fixture artist", durationMs: nil),
        ], from: "p1")
        #expect(results.play(first, playing: nil) == .start(track("r1")))
        #expect(results.play(second, playing: nil) == .add)
        #expect(!results.wasUsed(first))
        results.choose(first)
        #expect(results.wasUsed(first))
        results.startSearch()
        #expect(!results.wasUsed(first))
        #expect(results.track(first)?.id == "r1")
    }
}
