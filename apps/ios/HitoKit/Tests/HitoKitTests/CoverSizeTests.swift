import Foundation
import Testing
@testable import HitoKit

@Suite struct CoverSizeTests {
    @Test func aCoverIsAskedForInTheSmallestSizeThatFillsItsPlace() {
        #expect(CoverSize(points: 44, scale: 3) == .small)
        #expect(CoverSize(points: 64, scale: 3) == .small)
        #expect(CoverSize(points: 65, scale: 3) == .medium)
        #expect(CoverSize(points: 96, scale: 3) == .medium)
        #expect(CoverSize(points: 248, scale: 3) == .large)
        #expect(CoverSize(points: nil, scale: 3) == .large)
        #expect(CoverSize(points: 2000, scale: 3) == .large)
    }

    @Test func onlyLibraryCoversNameASize() {
        #expect(CoverSize.small.query(for: ["api", "v1", "releases", "a1", "artwork"]) == [URLQueryItem(name: "size", value: "small")])
        #expect(CoverSize.small.query(for: ["api", "v1", "plugins", "p1", "recording-artwork"]).isEmpty)
    }

    @Test func coversOnDiskBelongToOneAccount() throws {
        let root = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: root) }
        _ = CoverDisk(account: "home|alice", root: root)
        let alice = try FileManager.default.contentsOfDirectory(atPath: root.path)
        #expect(alice.count == 1)
        _ = CoverDisk(account: "home|alice", root: root)
        #expect(try FileManager.default.contentsOfDirectory(atPath: root.path) == alice)
        _ = CoverDisk(account: "home|bob", root: root)
        let bob = try FileManager.default.contentsOfDirectory(atPath: root.path)
        #expect(bob.count == 1)
        #expect(bob != alice)
    }
}
