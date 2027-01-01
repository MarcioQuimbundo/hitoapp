import Foundation

public struct CoverTone: Equatable, Sendable {
    public struct RGB: Equatable, Sendable {
        public let red: Double
        public let green: Double
        public let blue: Double
    }

    private struct Sum {
        var a = 0.0
        var b = 0.0
        var count = 0.0

        var strength: Double { hypot(a, b) }

        mutating func add(_ other: Sum) {
            a += other.a
            b += other.b
            count += other.count
        }
    }

    public static let edge = 24
    public static let neutral = CoverTone(hue: 0, chroma: 0)

    public let hue: Double
    public let chroma: Double

    private static let bins = 36
    private static let colourful = 0.03
    private static let enough = 0.05
    private static let roomLightness = 0.32
    private static let roomChroma = 0.07

    public init(hue: Double, chroma: Double) {
        self.hue = hue
        self.chroma = chroma
    }

    public init(pixels: [UInt8]) {
        var sums = Array(repeating: Sum(), count: Self.bins)
        var coloured = 0.0
        for at in stride(from: 0, to: pixels.count - 3, by: 4) where pixels[at + 3] >= 128 {
            let (a, b) = Self.opponents(pixels[at], pixels[at + 1], pixels[at + 2])
            guard hypot(a, b) >= Self.colourful else { continue }
            let turn = (atan2(b, a) / (2 * .pi) + 1).truncatingRemainder(dividingBy: 1)
            let bin = min(Self.bins - 1, Int(turn * Double(Self.bins)))
            sums[bin].add(Sum(a: a, b: b, count: 1))
            coloured += 1
        }
        guard coloured > 0, coloured >= Double(pixels.count / 4) * Self.enough else {
            self = .neutral
            return
        }
        var best = Sum()
        for at in sums.indices {
            var window = sums[at]
            window.add(sums[(at + Self.bins - 1) % Self.bins])
            window.add(sums[(at + 1) % Self.bins])
            if window.strength > best.strength { best = window }
        }
        let degrees = atan2(best.b, best.a) * 180 / .pi
        hue = degrees < 0 ? degrees + 360 : degrees
        chroma = best.strength / best.count
    }

    public var room: RGB {
        let angle = hue * .pi / 180
        let strength = min(Self.roomChroma, chroma)
        let a = strength * cos(angle)
        let b = strength * sin(angle)
        let l = pow(Self.roomLightness + 0.3963377774 * a + 0.2158037573 * b, 3)
        let m = pow(Self.roomLightness - 0.1055613458 * a - 0.0638541728 * b, 3)
        let s = pow(Self.roomLightness - 0.0894841775 * a - 1.291485548 * b, 3)
        return RGB(
            red: Self.encode(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
            green: Self.encode(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
            blue: Self.encode(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)
        )
    }

    private static func opponents(_ red: UInt8, _ green: UInt8, _ blue: UInt8) -> (Double, Double) {
        let r = decode(red)
        let g = decode(green)
        let b = decode(blue)
        let l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        let m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        let s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return (
            1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
        )
    }

    private static func decode(_ channel: UInt8) -> Double {
        let value = Double(channel) / 255
        return value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
    }

    private static func encode(_ linear: Double) -> Double {
        let value = min(1, max(0, linear))
        return value <= 0.0031308 ? value * 12.92 : 1.055 * pow(value, 1 / 2.4) - 0.055
    }
}
