import HitoKit
import SwiftUI
import UIKit

struct CoverRoom: View {
    let tone: CoverTone
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Theme.stage
            .overlay {
                LinearGradient(colors: [colour, colour.opacity(0)], startPoint: .top, endPoint: UnitPoint(x: 0.5, y: 0.8))
            }
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.6), value: tone)
            .ignoresSafeArea()
    }

    private var colour: Color {
        guard tone != .neutral else { return Theme.stage }
        let room = tone.room
        return Color(red: room.red, green: room.green, blue: room.blue)
    }
}

extension CoverTone {
    @concurrent static func read(_ image: UIImage) async -> CoverTone {
        guard let picture = image.cgImage else { return .neutral }
        var pixels = [UInt8](repeating: 0, count: edge * edge * 4)
        let drawn = pixels.withUnsafeMutableBytes { bytes in
            guard let space = CGColorSpace(name: CGColorSpace.sRGB),
                  let context = CGContext(
                      data: bytes.baseAddress,
                      width: edge,
                      height: edge,
                      bitsPerComponent: 8,
                      bytesPerRow: edge * 4,
                      space: space,
                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
                  ) else { return false }
            context.interpolationQuality = .medium
            context.draw(picture, in: CGRect(x: 0, y: 0, width: edge, height: edge))
            return true
        }
        return drawn ? CoverTone(pixels: pixels) : .neutral
    }
}
