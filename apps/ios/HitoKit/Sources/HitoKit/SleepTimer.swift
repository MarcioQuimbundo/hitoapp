public struct SleepTimer: Equatable, Sendable {
    public enum Choice: Hashable, Sendable {
        case minutes(Int)
        case endOfTrack
    }

    public enum Step: Equatable, Sendable {
        case wait(Duration)
        case fade(Double)
        case stop
    }

    public static let choices: [Choice] = [.minutes(15), .minutes(30), .minutes(45), .minutes(60), .endOfTrack]
    public static let fade: Duration = .seconds(30)

    public let choice: Choice
    private let endsAt: ContinuousClock.Instant?

    public init(_ choice: Choice, at now: ContinuousClock.Instant) {
        self.choice = choice
        if case .minutes(let minutes) = choice {
            endsAt = now + .seconds(minutes * 60)
        } else {
            endsAt = nil
        }
    }

    public func step(at now: ContinuousClock.Instant) -> Step? {
        guard let endsAt else { return nil }
        let left = endsAt - now
        guard left > .zero else { return .stop }
        guard left <= Self.fade else { return .wait(left - Self.fade) }
        return .fade(left / Self.fade)
    }

    public func status(at now: ContinuousClock.Instant) -> String {
        guard let endsAt else { return "Stops after this track" }
        let minutes = max(1, Int(((endsAt - now) / .seconds(60)).rounded(.up)))
        return "\(minutes) min left"
    }

    public static func label(_ choice: Choice) -> String {
        switch choice {
        case .minutes(let minutes): "\(minutes) minutes"
        case .endOfTrack: "End of this track"
        }
    }
}
