import HitoKit
import SwiftUI

struct UnreachableView: View {
    @Environment(AppModel.self) private var model
    let address: ServerAddress
    @State private var music: AppModel.PhoneMusic?

    var body: some View {
        Screen {
            Heading(title: "Can't reach your server", address: "\(address.origin.absoluteString) · no answer")
            Text("Check that this device is on the same network or VPN as the server.")
                .foregroundStyle(Theme.soft)
            HStack(spacing: 10) {
                ProgressView().tint(Theme.quiet)
                Text("Trying again every ten seconds.").font(Theme.small).foregroundStyle(Theme.quiet)
            }
            if let music, music.allowed {
                PrimaryButton(title: "Play what's on this iPhone", busyTitle: "Opening…", busy: false) { model.openOffline(address) }
            } else if music != nil {
                Text("Your downloads stay closed while your PIN can't be checked with your server.")
                    .font(Theme.small)
                    .foregroundStyle(Theme.quiet)
            }
            TextAction(title: "Change server") { model.changeServer() }
        }
        .task { music = model.phoneMusic(on: address) }
    }
}
