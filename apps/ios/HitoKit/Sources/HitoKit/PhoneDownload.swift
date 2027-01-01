import Foundation

public struct PhoneDownload: Sendable {
    public enum Problem: Error, Equatable {
        case refused(String)
        case noSource
        case unplayable
        case notReadyInTime
        case noSpace
    }

    static let keepable: Set<String> = ["local", "download"]
    static let checks = 150

    private let api: HitoAPI
    private let playback: Playback
    private let copies: SavedCopies
    private let playable: @Sendable (URL) async -> Bool
    private let sleep: @Sendable (Double) async throws -> Void

    public init(
        api: HitoAPI,
        playable: @escaping @Sendable (URL) async -> Bool,
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.api = api
        self.playable = playable
        self.sleep = sleep
        playback = Playback(api: api)
        copies = SavedCopies(api: api)
    }

    public func fetch(_ recording: String, into folder: URL) async throws -> PhoneCopies.File {
        guard UUID(uuidString: recording) != nil else { throw Problem.noSource }
        if let file = try await kept(recording, into: folder) { return file }
        do {
            try await playback.locate(recording)
        } catch is Playback.Problem {
            throw Problem.noSource
        }
        let intent: String?
        do {
            intent = try await copies.status(recording) == nil ? try await copies.save(recording, request: UUID()) : nil
        } catch let refusal as SavedCopies.Refused {
            throw Problem.refused(refusal.reason)
        }
        do {
            try await waitUntilReady(recording)
            guard let file = try await kept(recording, into: folder) else { throw Problem.noSource }
            await giveBack(intent)
            return file
        } catch {
            await giveBack(intent)
            throw error
        }
    }

    public func cover(_ recording: String) async -> Data? {
        let path = ["api", "v1", "recordings", recording, "artwork"]
        let request = api.request(path, query: CoverSize.large.query(for: path))
        guard let (data, response) = try? await ServerConnection.load(request, with: api.session, staying: api.address), response.statusCode == 200 else { return nil }
        return data
    }

    private func giveBack(_ intent: String?) async {
        guard let intent else { return }
        await Task { [copies] in _ = try? await copies.remove(intent) }.value
    }

    private func waitUntilReady(_ recording: String) async throws {
        for _ in 0..<Self.checks {
            switch try await copies.status(recording)?.state {
            case .ready: return
            case .failed, nil: throw Problem.noSource
            case .queued, .running, .verifying: try await sleep(2)
            }
        }
        throw Problem.notReadyInTime
    }

    private func kept(_ recording: String, into folder: URL) async throws -> PhoneCopies.File? {
        var unplayable = false
        for source in try await playback.sources(recording) where source.ready && Self.keepable.contains(source.provider) {
            let audio: AudioRequest
            do {
                audio = try await playback.prepare(recording, source: source.id)
            } catch Playback.Problem.noReadySource {
                continue
            }
            do {
                let file = try await transfer(audio, into: folder)
                await release(audio)
                if let file { return file }
                unplayable = true
            } catch {
                await release(audio)
                throw error
            }
        }
        if unplayable { throw Problem.unplayable }
        return nil
    }

    private func release(_ audio: AudioRequest) async {
        await Task { [playback] in await playback.release(audio.leaseId) }.value
    }

    private func transfer(_ audio: AudioRequest, into folder: URL) async throws -> PhoneCopies.File? {
        let path = ["api", "v1", "playback", "leases", audio.leaseId, "audio"]
        if let file = try await save(api.request(path), as: audio, into: folder) { return file }
        let choice = try await playback.stream(audio, quality: .high, from: 0)
        guard choice.quality == .high else { return nil }
        var request = api.request(path)
        request.url = choice.url
        return try await save(request, as: audio, into: folder)
    }

    private func save(_ request: URLRequest, as audio: AudioRequest, into folder: URL) async throws -> PhoneCopies.File? {
        var request = request
        request.timeoutInterval = 60
        request.httpShouldHandleCookies = false
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue(ServerConnection.agent, forHTTPHeaderField: "User-Agent")
        let (temporary, response): (URL, URLResponse)
        do {
            (temporary, response) = try await api.session.download(for: request, delegate: SameServer(address: api.address))
        } catch let error as URLError {
            throw Self.problem(for: error)
        }
        defer { try? FileManager.default.removeItem(at: temporary) }
        switch (response as? HTTPURLResponse)?.statusCode {
        case 200: break
        case 401: throw HitoAPI.Problem.signedOut
        case 423: throw HitoAPI.Problem.locked
        case let status?: throw 400..<500 ~= status ? HitoAPI.Problem.refused(status) : HitoAPI.Problem.unexpected(status)
        case nil: throw HitoAPI.Problem.noAnswer
        }
        let start = try FileHandle(forReadingFrom: temporary)
        let head = try start.read(upToCount: 12) ?? Data()
        try start.close()
        guard let kind = Self.kind(head) else { return nil }
        let name = "\(audio.recordingId.lowercased()).\(kind)"
        let target = folder.appending(path: name)
        do {
            try? FileManager.default.removeItem(at: target)
            try FileManager.default.moveItem(at: temporary, to: target)
        } catch CocoaError.fileWriteOutOfSpace {
            throw Problem.noSpace
        }
        guard await playable(target) else {
            try? FileManager.default.removeItem(at: target)
            return nil
        }
        let bytes = try target.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
        return PhoneCopies.File(name: name, bytes: bytes, gainDb: audio.gainDb)
    }

    static func problem(for error: URLError) -> any Error {
        switch error.code {
        case .cancelled: CancellationError()
        case .cannotWriteToFile, .cannotCreateFile, .cannotMoveFile, .cannotCloseFile: Problem.noSpace
        default: ServerConnection.problem(for: error) == .certificate ? HitoAPI.Problem.certificate : HitoAPI.Problem.noAnswer
        }
    }

    static func kind(_ head: Data) -> String? {
        let bytes = [UInt8](head)
        func text(_ range: Range<Int>) -> String? {
            bytes.count >= range.upperBound ? String(bytes: bytes[range], encoding: .ascii) : nil
        }
        if text(0..<3) == "ID3" { return "mp3" }
        if text(0..<4) == "fLaC" { return "flac" }
        if text(4..<8) == "ftyp" { return "m4a" }
        if text(0..<4) == "RIFF" { return "wav" }
        if text(0..<4) == "FORM" { return "aiff" }
        guard bytes.count >= 2, bytes[0] == 0xFF else { return nil }
        if bytes[1] & 0xF6 == 0xF0 { return "aac" }
        return bytes[1] & 0xE0 == 0xE0 ? "mp3" : nil
    }
}
