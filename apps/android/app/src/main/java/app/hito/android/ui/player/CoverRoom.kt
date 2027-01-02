package app.hito.android.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.hito.android.core.LocalReduceMotion
import app.hito.android.ui.theme.HitoColors
import app.hito.kit.playback.CoverTone

@Composable
internal fun Modifier.coverRoom(tone: CoverTone): Modifier {
    val reduceMotion = LocalReduceMotion.current
    val colour by animateColorAsState(
        targetValue = if (tone == CoverTone.NEUTRAL) HitoColors.Stage else Color(tone.room),
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 600),
        label = "coverRoom"
    )
    return drawBehind {
        drawRect(Brush.verticalGradient(0f to colour, 0.8f to HitoColors.Stage))
    }
}
