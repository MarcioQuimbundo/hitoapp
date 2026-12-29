import HitoKit
import SwiftUI

struct PhoneDownloadButton: View {
    @Environment(AppModel.self) private var model
    let id: String
    let start: () async -> Void
    @State private var starting = false
    @State private var choosing = false

    private var status: PhoneLibrary.Status { model.phone?.status(id) ?? .absent }

    var body: some View {
        Button {
            guard status == .absent else {
                choosing = true
                return
            }
            Task {
                starting = true
                await start()
                starting = false
            }
        } label: {
            glyph.frame(width: 48, height: 48).contentShape(Circle())
        }
        .buttonStyle(.wholeLabel)
        .disabled(starting)
        .accessibilityLabel(label)
        .confirmationDialog(title, isPresented: $choosing, titleVisibility: .visible) {
            if case .paused = status {
                Button("Try again") { model.phone?.retry() }
            }
            Button(removal, role: .destructive) { model.phone?.remove(id) }
        } message: {
            Text("The music stays on your server.")
        }
    }

    @ViewBuilder private var glyph: some View {
        if starting {
            ProgressView().tint(Theme.soft)
        } else {
            switch status {
            case .absent:
                Icon("download", size: 15).foregroundStyle(Theme.text)
                    .frame(width: 28, height: 28)
                    .overlay(Circle().strokeBorder(Theme.text.opacity(0.6), lineWidth: 1.5))
            case let .downloading(done, total):
                ring(done, total, Theme.accent)
                    .overlay(RoundedRectangle(cornerRadius: 2).fill(Theme.accent).frame(width: 9, height: 9))
            case let .paused(done, total):
                ring(done, total, Theme.warning)
                    .overlay(Icon("download", size: 14).foregroundStyle(Theme.warning))
            case .ready:
                Icon("download", size: 15).foregroundStyle(Theme.onAccent)
                    .frame(width: 28, height: 28)
                    .background(Circle().fill(Theme.accent))
            }
        }
    }

    private func ring(_ done: Int, _ total: Int, _ color: Color) -> some View {
        ZStack {
            Circle().stroke(Theme.text.opacity(0.2), lineWidth: 2)
            Circle().trim(from: 0, to: total > 0 ? CGFloat(done) / CGFloat(total) : 0)
                .stroke(color, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
        .frame(width: 27, height: 27)
    }

    private var label: String {
        switch status {
        case .absent: "Download to this iPhone"
        case let .downloading(done, total): "Downloading, \(done) of \(total)"
        case let .paused(done, total): "Download incomplete, \(done) of \(total)"
        case .ready: "Downloaded to this iPhone"
        }
    }

    private var title: String {
        switch status {
        case .absent, .ready: "Downloaded to this iPhone"
        case .downloading: "Downloading to this iPhone"
        case .paused: model.phone?.reason ?? "Some tracks aren't on this iPhone yet."
        }
    }

    private var removal: String {
        if case .ready = status { return "Remove download" }
        return "Stop and remove download"
    }
}

struct PhoneDownloadNote: View {
    @Environment(AppModel.self) private var model
    let id: String

    var body: some View {
        if let text {
            Text(text).font(Theme.small).foregroundStyle(Theme.soft)
        }
    }

    private var text: String? {
        switch model.phone?.status(id) {
        case nil, .absent?: nil
        case let .downloading(done, total)?: "Downloading \(done) of \(total)…"
        case let .paused(done, total)?: ["\(done) of \(total) on this iPhone.", model.phone?.reason].compactMap { $0 }.joined(separator: " ")
        case let .ready(bytes)?: "On this iPhone · \(bytes.formatted(.byteCount(style: .file)))"
        }
    }
}
