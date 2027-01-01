import Foundation

public enum VolumeLevelling {
    static func key(_ account: String) -> String { "app.hito.level-volume.\(account)" }

    public static func enabled(defaults: UserDefaults = .standard, account: String) -> Bool {
        defaults.bool(forKey: key(account))
    }

    public static func setEnabled(_ on: Bool, defaults: UserDefaults = .standard, account: String) {
        defaults.set(on, forKey: key(account))
    }

    public static func clearPreference(defaults: UserDefaults = .standard, account: String) {
        defaults.removeObject(forKey: key(account))
    }

    public static func volume(gainDb: Double?) -> Float {
        guard let gainDb, gainDb.isFinite, gainDb < 0 else { return 1 }
        return Float(pow(10, gainDb / 20))
    }
}
