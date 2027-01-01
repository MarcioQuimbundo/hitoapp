import AVFoundation
import HitoKit
import OSLog
import UIKit

@MainActor
@Observable
final class PhoneLibrary {
    enum Status: Equatable {
        case absent
        case downloading(done: Int, total: Int)
        case paused(done: Int, total: Int)
        case ready(bytes: Int)
    }

    let account: String
    private(set) var copies: PhoneCopies
    private(set) var reason: String?
    private var failed: Set<String> = []
    private var running: Task<Void, Never>?
    private var current: String?
    private var generation = 0
    private var stopped = false
    @ObservationIgnored private var grace = UIBackgroundTaskIdentifier.invalid
    @ObservationIgnored var report: ((Error) -> Void)?
    private let api: HitoAPI
    private let store: PhoneCopyStore
    private let download: PhoneDownload
    private let log = Logger(subsystem: "app.hito", category: "phone-copies")

    init(api: HitoAPI, account: String, store: PhoneCopyStore) {
        self.api = api
        self.account = account
        self.store = store
        copies = store.load()
        download = PhoneDownload(api: api, playable: { url in
            let asset = AVURLAsset(url: url)
            return (try? await asset.load(.isPlayable)) ?? false
        })
    }

    func file(for recording: String) -> URL? {
        guard let file = copies.files[recording] else { return nil }
        let url = store.url(file)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    func gain(for recording: String) -> Double? { copies.files[recording]?.gainDb }

    func status(_ id: String) -> Status {
        guard copies.collection(id) != nil else { return .absent }
        let total = copies.wanted(id).count
        let pending = copies.pending(id)
        if pending.isEmpty { return .ready(bytes: copies.bytes(id)) }
        let done = total - pending.count
        let working = running != nil && pending.contains { !failed.contains($0.id) }
        return working ? .downloading(done: done, total: total) : .paused(done: done, total: total)
    }

    func start(_ collection: PhoneCopies.Collection) {
        failed = []
        refresh(collection)
    }

    func startLiked() async throws {
        failed = []
        try await refreshLiked()
    }

    func refresh(_ collection: PhoneCopies.Collection) {
        guard !stopped else { return }
        store.delete(copies.keep(collection))
        settle()
    }

    func refreshLiked() async throws {
        let library = Library(api: api)
        var tracks: [Track] = []
        while true {
            let page = try await library.tracks(offset: tracks.count, liked: true)
            tracks += page.items
            if page.items.isEmpty || tracks.count >= page.total { break }
        }
        refresh(PhoneCopies.Collection(liked: tracks))
    }

    func remove(_ id: String) {
        guard !stopped else { return }
        store.delete(copies.remove(id))
        settle()
    }

    func keepOnly(_ playlists: [Playlist]) {
        guard !stopped, !copies.playlists.isEmpty else { return }
        store.delete(copies.keepOnly(playlists: Set(playlists.map(\.id))))
        settle()
    }

    func retry() {
        failed = []
        run()
    }

    func resume() {
        run()
    }

    func allowOffline(_ allowed: Bool) {
        guard !stopped, copies.opensOffline != allowed else { return }
        copies.opensOffline = allowed
        save()
    }

    func stop() {
        stopped = true
        halt()
    }

    private func settle() {
        save()
        if let current, !copies.wants(current) { halt() }
        run()
    }

    private func save() {
        do {
            try store.save(copies)
        } catch {
            log.error("phone_copies.list_not_saved")
        }
    }

    private func halt() {
        generation += 1
        running?.cancel()
        running = nil
        current = nil
        endGrace()
    }

    private func run() {
        guard !stopped, running == nil, copies.next(skipping: failed) != nil else { return }
        reason = nil
        do {
            try store.prepare()
        } catch {
            reason = "This iPhone has no room for more music."
            return
        }
        generation += 1
        let mine = generation
        grace = UIApplication.shared.beginBackgroundTask { [weak self] in
            MainActor.assumeIsolated { self?.endGrace() }
        }
        running = Task { [weak self] in
            while await self?.fetchNext(mine) == true {}
            guard let self, self.generation == mine else { return }
            self.running = nil
            self.current = nil
            self.endGrace()
        }
    }

    private func fetchNext(_ mine: Int) async -> Bool {
        guard generation == mine, let track = copies.next(skipping: failed) else { return false }
        current = track.id
        let started = ContinuousClock.now
        do {
            let file = try await download.fetch(track.id, into: store.folder)
            guard generation == mine else {
                if copies.files[track.id] == nil { store.delete([track.id: file]) }
                return false
            }
            copies.add(file, for: track.id)
            save()
            let elapsed = Int((ContinuousClock.now - started) / .milliseconds(1))
            log.info("phone_copies.saved bytes=\(file.bytes, privacy: .public) ms=\(elapsed, privacy: .public)")
            if let cover = await download.cover(track.id), generation == mine { store.saveCover(cover, for: track.id) }
            return generation == mine
        } catch is CancellationError {
            return false
        } catch {
            guard generation == mine else { return false }
            return passes(track, error)
        }
    }

    private func passes(_ track: Track, _ error: Error) -> Bool {
        switch error {
        case let PhoneDownload.Problem.refused(words):
            reason = words
        case PhoneDownload.Problem.noSpace:
            log.info("phone_copies.no_space")
            reason = "This iPhone has no room for more music."
            return false
        case HitoAPI.Problem.noAnswer, HitoAPI.Problem.certificate:
            log.info("phone_copies.server_unreachable")
            reason = "Waiting for your server."
            report?(error)
            return false
        case HitoAPI.Problem.signedOut, HitoAPI.Problem.locked:
            report?(error)
            return false
        case HitoAPI.Problem.providerBusy:
            reason = "The music service is busy. Try again in a while."
        default:
            reason = "Some tracks have no source that can be saved."
        }
        log.info("phone_copies.track_missed")
        failed.insert(track.id)
        return true
    }

    private func endGrace() {
        guard grace != .invalid else { return }
        UIApplication.shared.endBackgroundTask(grace)
        grace = .invalid
    }
}
