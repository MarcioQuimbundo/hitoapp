import Testing
@testable import HitoKit

@Suite struct SleepTimerTests {
    private let start = ContinuousClock.now

    @Test func theLastHalfMinuteFadesAndThenTheMusicStops() {
        let timer = SleepTimer(.minutes(15), at: start)
        #expect(timer.step(at: start) == .wait(.seconds(870)))
        #expect(timer.step(at: start + .seconds(870)) == .fade(1))
        #expect(timer.step(at: start + .seconds(885)) == .fade(0.5))
        #expect(timer.step(at: start + .seconds(900)) == .stop)
        #expect(timer.step(at: start + .seconds(5000)) == .stop)
    }

    @Test func theEndOfATrackIsNotATime() {
        let timer = SleepTimer(.endOfTrack, at: start)
        #expect(timer.step(at: start + .seconds(5000)) == nil)
        #expect(timer.status(at: start) == "Stops after this track")
    }

    @Test func theTimeLeftReadsInWholeMinutes() {
        let timer = SleepTimer(.minutes(30), at: start)
        #expect(timer.status(at: start) == "30 min left")
        #expect(timer.status(at: start + .seconds(61)) == "29 min left")
        #expect(timer.status(at: start + .seconds(1799)) == "1 min left")
        #expect(timer.status(at: start + .seconds(1900)) == "1 min left")
    }

    @Test func theChoicesMatchTheWeb() {
        #expect(SleepTimer.choices.map(SleepTimer.label) == ["15 minutes", "30 minutes", "45 minutes", "60 minutes", "End of this track"])
    }
}
