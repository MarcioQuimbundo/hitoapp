package app.hito.android.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.hito.android.player.HitoPlayer
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.playback.ElapsedTime
import app.hito.kit.playback.SleepTimer

@Composable
internal fun SleepTimerMenu(player: HitoPlayer) {
    val sleep by player.sleep.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        HitoIconButton(
            icon = "moon",
            label = "Sleep timer",
            modifier = Modifier.semantics { stateDescription = if (sleep == null) "Off" else "On" },
            size = 44.dp,
            glyph = 20.dp,
            color = if (sleep == null) HitoColors.Soft else HitoColors.Focus,
            onClick = { open = true }
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = HitoColors.Menu
        ) {
            sleep?.let { timer ->
                val status = remember(open, timer) { timer.status(ElapsedTime.now()) }
                SleepMenuItem("Turn off · $status") {
                    open = false
                    player.setSleep(null)
                }
            }
            SleepTimer.choices.forEach { choice ->
                SleepMenuItem(SleepTimer.label(choice)) {
                    open = false
                    player.setSleep(choice)
                }
            }
        }
    }
}

@Composable
private fun SleepMenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text = label, style = HitoTypography.body, color = HitoColors.Text) },
        onClick = onClick
    )
}
