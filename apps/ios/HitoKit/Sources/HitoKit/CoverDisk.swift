import CryptoKit
import Foundation

public struct CoverDisk: @unchecked Sendable {
    public static let budget = 150 * 1024 * 1024

    public let cache: URLCache

    public init(account: String, root: URL = .cachesDirectory.appending(path: "covers", directoryHint: .isDirectory)) {
        let name = SHA256.hash(data: Data(account.utf8)).map { String(format: "%02x", $0) }.joined()
        let others = (try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []
        for folder in others where folder.lastPathComponent != name {
            try? FileManager.default.removeItem(at: folder)
        }
        let folder = root.appending(path: name, directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        cache = URLCache(memoryCapacity: 0, diskCapacity: Self.budget, directory: folder)
    }

    public func clear() {
        cache.removeAllCachedResponses()
    }
}
