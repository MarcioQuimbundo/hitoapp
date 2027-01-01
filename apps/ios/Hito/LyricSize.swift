import SwiftUI

extension View {
    func lyricSize(current: Bool) -> some View {
        modifier(ScaledLyric(current: current))
    }
}

private struct ScaledLyric: ViewModifier {
    let current: Bool
    @ScaledMetric(relativeTo: .title2) private var resting = 22.0
    @ScaledMetric(relativeTo: .largeTitle) private var raised = 32.0

    func body(content: Content) -> some View {
        content.modifier(LyricSize(size: current ? raised : resting))
    }
}

private struct LyricSize: ViewModifier, Animatable {
    var size: Double

    nonisolated var animatableData: Double {
        get { size }
        set { size = newValue }
    }

    func body(content: Content) -> some View {
        content.font(.custom("Figtree-Bold", fixedSize: size))
    }
}
