import HitoKit
import SwiftUI

struct SleepTimerMenu: View {
    let player: Player

    var body: some View {
        TimelineView(.periodic(from: .now, by: 20)) { _ in menu }
    }

    private var menu: some View {
        Menu {
            if let sleep = player.sleep {
                Section(sleep.status(at: .now)) {
                    Button("Turn off sleep timer") { player.setSleep(nil) }
                }
            }
            ForEach(SleepTimer.choices, id: \.self) { choice in
                Button(SleepTimer.label(choice)) { player.setSleep(choice) }
            }
        } label: {
            Icon("moon", size: 20)
                .foregroundStyle(player.sleep == nil ? Theme.soft : Theme.focus)
                .frame(width: 44, height: 44)
                .contentShape(Circle())
        }
        .accessibilityLabel("Sleep timer")
        .accessibilityValue(player.sleep == nil ? "Off" : "On")
    }
}
