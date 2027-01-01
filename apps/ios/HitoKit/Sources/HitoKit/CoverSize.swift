import Foundation

public enum CoverSize: String, CaseIterable, Sendable {
    case small, medium, large

    public init(points: Double?, scale: Double) {
        let wanted = points.map { Int(($0 * scale).rounded(.up)) } ?? .max
        self = Self.allCases.first { $0.pixels >= wanted } ?? .large
    }

    public var pixels: Int {
        switch self {
        case .small: 192
        case .medium: 512
        case .large: 1200
        }
    }

    public func query(for path: [String]) -> [URLQueryItem] {
        guard ArtworkRetrieval.Subject(path: path) != nil else { return [] }
        return [URLQueryItem(name: "size", value: rawValue)]
    }
}
