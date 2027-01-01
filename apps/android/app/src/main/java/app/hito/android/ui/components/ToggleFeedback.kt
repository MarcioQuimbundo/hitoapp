package app.hito.android.ui.components

import androidx.compose.ui.hapticfeedback.HapticFeedbackType

internal fun toggleFeedback(on: Boolean): HapticFeedbackType =
    if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
