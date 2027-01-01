import HitoKit
import ImageIO
import SwiftUI
import UIKit

actor ArtworkCache {
    private let memory = NSCache<NSURL, UIImage>()
    private var missing: Set<URL> = []
    private var pending: [URL: Task<UIImage?, Never>] = [:]
    private let session: URLSession
    private var retired = false
    private let store: PhoneCopyStore?
    private let disk: CoverDisk?

    init(store: PhoneCopyStore? = nil, disk: CoverDisk? = nil) {
        self.store = store
        self.disk = disk
        memory.totalCostLimit = 64 * 1024 * 1024
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCache = disk?.cache
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        session = URLSession(configuration: configuration, delegate: ArtworkRedirectPolicy(), delegateQueue: nil)
    }

    func image(_ request: URLRequest, pixels: Int, offline: Bool = false) async -> UIImage? {
        guard !retired, let url = request.url else { return nil }
        var request = request
        request.httpShouldHandleCookies = false
        if let image = memory.object(forKey: url as NSURL) { return image }
        if offline, let image = kept(request, url, pixels) {
            remember(image, url)
            return image
        }
        if missing.contains(Self.cover(url)) { return nil }
        if let running = pending[url] {
            let image = await running.value
            return retired ? nil : image
        }
        let task = Task<UIImage?, Never> {
            guard let (data, response) = try? await session.data(for: request),
                  (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
            return Self.decoded(data, pixels)
        }
        pending[url] = task
        let image = await task.value ?? kept(request, url, pixels)
        pending[url] = nil
        guard !retired else { return nil }
        if let image { remember(image, url) } else if !offline { missing.insert(Self.cover(url)) }
        return image
    }

    func preview(_ request: URLRequest) -> UIImage? {
        guard !retired, let url = request.url else { return nil }
        let sizes = [""] + CoverSize.allCases.reversed().map { "size=\($0.rawValue)" }
        return sizes.lazy.compactMap { size in
            var components = URLComponents(url: url, resolvingAgainstBaseURL: false)
            if !size.isEmpty { components?.query = size }
            return components?.url.flatMap { self.memory.object(forKey: $0 as NSURL) }
        }.first
    }

    private func remember(_ image: UIImage, _ url: URL) {
        let cost = image.cgImage.map { $0.bytesPerRow * $0.height } ?? 0
        memory.setObject(image, forKey: url as NSURL, cost: cost)
    }

    private func kept(_ request: URLRequest, _ url: URL, _ pixels: Int) -> UIImage? {
        let copy = store?.cover(at: url.pathComponents.filter { $0 != "/" })
        return (copy ?? disk?.cache.cachedResponse(for: request)?.data).flatMap { Self.decoded($0, pixels) }
    }

    private static func cover(_ url: URL) -> URL {
        var components = URLComponents(url: url, resolvingAgainstBaseURL: false)
        let items = components?.queryItems?.filter { $0.name != "size" } ?? []
        components?.queryItems = items.isEmpty ? nil : items
        return components?.url ?? url
    }

    private nonisolated static func decoded(_ data: Data, _ pixels: Int) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else { return nil }
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: pixels,
        ] as CFDictionary
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options).map { UIImage(cgImage: $0) }
    }

    func retire() {
        guard !retired else { return }
        retired = true
        pending.values.forEach { $0.cancel() }
        pending.removeAll()
        missing.removeAll()
        memory.removeAllObjects()
        session.invalidateAndCancel()
        disk?.clear()
    }

    func forget(_ request: URLRequest) {
        guard !retired, let url = request.url else { return }
        missing.remove(Self.cover(url))
    }
}

private final class ArtworkRedirectPolicy: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

@MainActor
@Observable
final class ArtworkRetries {
    static let limit = 4

    private(set) var unavailable: Set<ArtworkRetrieval.Subject> = []
    private(set) var revisions: [ArtworkRetrieval.Subject: Int] = [:]
    private var attempted: Set<ArtworkRetrieval.Subject> = []
    private var running = 0
    private var queue: [CheckedContinuation<Void, Never>] = []

    func fetched(_ subject: ArtworkRetrieval.Subject, api: HitoAPI) async -> Bool {
        guard attempted.insert(subject).inserted else { return false }
        await admit()
        defer { release() }
        guard !Task.isCancelled else {
            attempted.remove(subject)
            return false
        }
        do {
            switch try await ArtworkRetrieval(api: api).retrieve(subject) {
            case .ready: return true
            case .unavailable: unavailable.insert(subject)
            case .failed: break
            case .cancelled: attempted.remove(subject)
            }
        } catch {
            if Task.isCancelled { attempted.remove(subject) }
        }
        return false
    }

    func retry(_ subject: ArtworkRetrieval.Subject) {
        unavailable.remove(subject)
        attempted.remove(subject)
        revisions[subject, default: 0] += 1
    }

    private func admit() async {
        if running < Self.limit {
            running += 1
            return
        }
        await withCheckedContinuation { queue.append($0) }
    }

    private func release() {
        if queue.isEmpty {
            running -= 1
        } else {
            queue.removeFirst().resume()
        }
    }
}

struct Cover: View {
    @Environment(AppModel.self) private var model
    @Environment(\.displayScale) private var displayScale
    let path: [String]
    var query: [URLQueryItem] = []
    var size: CGFloat?
    var radius: CGFloat = 6
    var mark = "note"
    var round = false
    @State private var image: UIImage?

    var body: some View {
        Theme.tile
            .frame(width: size, height: size)
            .frame(maxWidth: size == nil ? .infinity : nil)
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    Icon(mark, size: min((size ?? 100) * 0.44, 44))
                        .foregroundStyle(Theme.coverMark)
                }
            }
            .clipShape(shape)
            .contentShape(shape)
            .accessibilityHidden(true)
            .task(id: Retrieval(path: path, query: query, revision: subject.map { model.artworkRetries.revisions[$0] ?? 0 } ?? 0, session: model.artworkSessionID)) {
                guard let api = model.api else {
                    image = nil
                    return
                }
                let wanted = CoverSize(points: size.map(Double.init), scale: displayScale)
                let request = api.request(path, query: query + wanted.query(for: path))
                let cache = model.artworkCache
                let retries = model.artworkRetries
                let preview = await cache.preview(request)
                guard !Task.isCancelled else { return }
                image = preview
                let cached = await cache.image(request, pixels: wanted.pixels, offline: model.serverUnreachable)
                guard !Task.isCancelled, cache === model.artworkCache else { return }
                image = cached
                guard !Task.isCancelled, image == nil, let subject,
                      await retries.fetched(subject, api: api),
                      !Task.isCancelled, cache === model.artworkCache else { return }
                await cache.forget(request)
                let fetched = await cache.image(request, pixels: wanted.pixels)
                guard !Task.isCancelled, cache === model.artworkCache else { return }
                image = fetched
            }
    }

    private var subject: ArtworkRetrieval.Subject? { ArtworkRetrieval.Subject(path: path) }

    private var shape: AnyShape { round ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: radius)) }

    private struct Retrieval: Equatable {
        let path: [String]
        let query: [URLQueryItem]
        let revision: Int
        let session: UUID
    }
}

struct AccountPicture: View {
    @Environment(AppModel.self) private var model
    let id: String
    let name: String
    let version: String?
    var size: CGFloat = 44
    var fill = Theme.avatar
    var font = Theme.bodyBold
    var ink = Theme.text
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Circle().fill(fill)
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                Text(String(name.prefix(1)).uppercased()).font(font).foregroundStyle(ink)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .accessibilityHidden(true)
        .task(id: Retrieval(account: id, version: version, session: model.artworkSessionID)) {
            image = nil
            guard let version, let api = model.api else {
                return
            }
            let cache = model.artworkCache
            let loaded = await cache.image(api.request(Profile.photoPath(account: id), query: [URLQueryItem(name: "v", value: version)]), pixels: CoverSize.medium.pixels)
            guard !Task.isCancelled, cache === model.artworkCache else { return }
            image = loaded
        }
    }

    private struct Retrieval: Equatable {
        let account: String
        let version: String?
        let session: UUID
    }
}

extension AccountPicture {
    init(user: User, size: CGFloat = 44, fill: Color = Theme.avatar, font: Font = Theme.bodyBold, ink: Color = Theme.text) {
        self.init(id: user.id, name: user.displayName ?? user.username, version: user.avatarVersion, size: size, fill: fill, font: font, ink: ink)
    }
}

struct StatusDot: View {
    let track: Track
    var size: CGFloat = 8

    var body: some View {
        Group {
            if track.available {
                Circle().fill(Theme.soft)
            } else if track.playsFromServices {
                Circle().strokeBorder(Theme.focus, lineWidth: 1.5)
            } else {
                Circle().strokeBorder(Theme.warning, lineWidth: 1.5)
            }
        }
        .frame(width: size, height: size)
    }
}

extension Track {
    var stateLabel: String {
        available ? "Ready" : playsFromServices ? "From a service" : "No source"
    }

    var stateColor: Color {
        available ? Theme.quiet : playsFromServices ? Theme.focus : Theme.warning
    }

    var clock: String { Duration.milliseconds(durationMs).clock }
}

struct LibraryRow: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    let track: Track
    var isCurrent = false
    var showsTime = true
    var gap: CGFloat = 8
    var dimsUnavailable = false

    var body: some View {
        HStack(spacing: gap) {
            Cover(path: track.artworkPath, size: 44)
            VStack(alignment: .leading, spacing: 0) {
                Text(track.title)
                    .foregroundStyle(isCurrent ? Theme.focus : dimsUnavailable && !track.available ? Theme.soft : Theme.text)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                Group {
                    if typeSize.isAccessibilitySize {
                        HStack(spacing: 6) {
                            StatusDot(track: track)
                            Text(track.stateLabel).foregroundStyle(track.stateColor)
                        }
                        Text(track.artist).lineLimit(2)
                    } else {
                        HStack(spacing: 6) {
                            StatusDot(track: track)
                            Text(track.stateLabel).foregroundStyle(track.stateColor).layoutPriority(1)
                            Text("· \(track.artist)").lineLimit(1)
                        }
                    }
                }
                .font(Theme.small)
                .foregroundStyle(Theme.quiet)
            }
            Spacer(minLength: 8)
            if showsTime {
                Text(track.clock)
                    .font(Theme.small)
                    .monospacedDigit()
                    .foregroundStyle(Theme.quiet)
                    .padding(.trailing, 12)
            }
        }
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

struct SearchRow: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    let track: Track
    var isCurrent = false

    var body: some View {
        HStack(spacing: 12) {
            Cover(path: track.artworkPath, size: 44)
            VStack(alignment: .leading, spacing: 0) {
                Text(track.title)
                    .foregroundStyle(isCurrent ? Theme.focus : track.available ? Theme.text : Theme.soft)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                HStack(spacing: 6) {
                    StatusDot(track: track)
                    Text(track.stateLabel).foregroundStyle(track.available ? Theme.quiet : track.stateColor).layoutPriority(1)
                    Text("· \(track.clock)").lineLimit(1)
                }
                .font(Theme.small)
                .foregroundStyle(Theme.quiet)
            }
            Spacer(minLength: 8)
        }
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

struct AlbumTrackRow: View {
    let track: Track
    var isCurrent = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(track.title)
                .foregroundStyle(isCurrent ? Theme.focus : track.available ? Theme.text : Theme.soft)
                .lineLimit(1)
            HStack(spacing: 6) {
                StatusDot(track: track, size: 9)
                (Text("\(track.stateLabel) · ").foregroundStyle(track.available ? Theme.quiet : track.stateColor)
                    + Text(track.artist).foregroundStyle(Theme.quiet))
                    .lineLimit(1)
            }
            .font(Theme.small)
        }
        .frame(maxWidth: .infinity, minHeight: 60, alignment: .leading)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

extension Duration {
    var long: String {
        let minutes = Int(components.seconds) / 60
        return minutes >= 60 ? "\(minutes / 60) hr \(minutes % 60) min" : "\(minutes) min"
    }

    var clock: String {
        let seconds = Int(components.seconds)
        let hours = seconds / 3600
        let minutes = (seconds % 3600) / 60
        let rest = seconds % 60
        return hours > 0 ? String(format: "%d:%02d:%02d", hours, minutes, rest) : String(format: "%d:%02d", minutes, rest)
    }
}
