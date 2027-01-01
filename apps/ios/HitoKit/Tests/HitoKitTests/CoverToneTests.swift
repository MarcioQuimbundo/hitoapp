import Foundation
import Testing
@testable import HitoKit

@Suite struct CoverToneTests {
    private func cover(_ parts: (Int, [UInt8])...) -> [UInt8] {
        parts.flatMap { count, colour in (0..<count).flatMap { _ in colour + [255] } }
    }

    @Test func theColourCoveringMostOfThePictureWins() {
        let tone = CoverTone(pixels: cover((200, [255, 255, 255]), (300, [180, 40, 30]), (76, [20, 90, 200])))
        #expect((20...40).contains(tone.hue))
        #expect(tone.chroma > 0.1)
    }

    @Test func aGreyCoverOrASpeckOfColourStaysNeutral() {
        #expect(CoverTone(pixels: cover((576, [90, 90, 90]))) == .neutral)
        #expect(CoverTone(pixels: cover((560, [10, 10, 10]), (16, [250, 20, 20]))) == .neutral)
        #expect(CoverTone(pixels: []) == .neutral)
    }

    @Test func textKeepsItsContrastOnEveryRoom() {
        for text in [0xa3a29c, 0xe5b567, 0x8fa2ff] {
            let bright = luminance([16, 8, 0].map { Double((text >> $0) & 0xff) / 255 })
            for hue in stride(from: 0.0, to: 360, by: 5) {
                let room = CoverTone(hue: hue, chroma: 0.3).room
                #expect((bright + 0.05) / (luminance([room.red, room.green, room.blue]) + 0.05) >= 4.5)
            }
        }
    }

    private func luminance(_ channels: [Double]) -> Double {
        let linear = channels.map { $0 <= 0.03928 ? $0 / 12.92 : pow(($0 + 0.055) / 1.055, 2.4) }
        return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
    }
}
