import Foundation
import Testing
@testable import HitoKit

struct VolumeLevellingTests {
    @Test func aLoudTrackIsTurnedDownByItsTag() {
        #expect(abs(VolumeLevelling.volume(gainDb: -6.0206) - 0.5) < 0.0001)
        #expect(abs(VolumeLevelling.volume(gainDb: -20) - 0.1) < 0.0001)
    }

    @Test func aQuietOrUntaggedTrackKeepsItsVolume() {
        #expect(VolumeLevelling.volume(gainDb: nil) == 1)
        #expect(VolumeLevelling.volume(gainDb: 4) == 1)
        #expect(VolumeLevelling.volume(gainDb: .nan) == 1)
    }

    @Test func theChoiceIsOffUntilAnAccountTurnsItOn() throws {
        let defaults = try #require(UserDefaults(suiteName: "VolumeLevellingTests"))
        defaults.removePersistentDomain(forName: "VolumeLevellingTests")
        #expect(!VolumeLevelling.enabled(defaults: defaults, account: "ana"))
        VolumeLevelling.setEnabled(true, defaults: defaults, account: "ana")
        #expect(VolumeLevelling.enabled(defaults: defaults, account: "ana"))
        #expect(!VolumeLevelling.enabled(defaults: defaults, account: "rui"))
        VolumeLevelling.clearPreference(defaults: defaults, account: "ana")
        #expect(!VolumeLevelling.enabled(defaults: defaults, account: "ana"))
    }
}
