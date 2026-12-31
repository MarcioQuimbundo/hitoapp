import Foundation

public struct ServiceResults: Equatable, Sendable {
    public struct Key: Hashable, Sendable {
        let plugin: String
        let result: String

        public init(plugin: String, result: String) {
            self.plugin = plugin
            self.result = result
        }
    }

    public enum Play: Equatable, Sendable {
        case add
        case start(Track)
        case toggle
    }

    private var saved: [Key: Track] = [:]
    private var notes: [Key: String] = [:]
    private var chosen: Key?

    public init() {}

    public func track(_ key: Key) -> Track? { saved[key] }

    public func note(_ key: Key) -> String? { notes[key] }

    public func isCurrent(_ key: Key, playing: String?) -> Bool {
        playing != nil && saved[key]?.id == playing
    }

    public func play(_ key: Key, playing: String?) -> Play {
        if isCurrent(key, playing: playing) { return .toggle }
        guard let track = saved[key], track.available else { return .add }
        return .start(track)
    }

    public mutating func choose(_ key: Key) {
        chosen = key
        notes[key] = nil
    }

    public func isChosen(_ key: Key) -> Bool { chosen == key }

    public mutating func save(_ track: Track, for key: Key) {
        saved[key] = track
        notes[key] = nil
    }

    public mutating func explain(_ note: String?, for key: Key) {
        notes[key] = note
    }
}
