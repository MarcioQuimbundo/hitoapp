package app.hito.android.ui.browse

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.core.PhoneLibrary
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import kotlinx.coroutines.launch

@Composable
fun phoneLibraryState(): PhoneLibrary.State {
    val phone by LocalAppModel.current.phone.collectAsState()
    return phone?.state?.collectAsState()?.value ?: PhoneLibrary.State()
}

@Composable
fun PhoneDownloadButton(
    id: String,
    modifier: Modifier = Modifier,
    onStart: suspend () -> Unit
) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val state = phoneLibraryState()
    val status = state.status(id)
    var starting by remember(id) { mutableStateOf(false) }
    var choosing by remember(id) { mutableStateOf(false) }

    val label = when (status) {
        PhoneLibrary.Status.Absent -> "Download to this phone"
        is PhoneLibrary.Status.Downloading -> "Downloading, ${status.done} of ${status.total}"
        is PhoneLibrary.Status.Paused -> "Download incomplete, ${status.done} of ${status.total}"
        is PhoneLibrary.Status.Ready -> "Downloaded to this phone"
    }

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = !starting, role = Role.Button) {
                if (status != PhoneLibrary.Status.Absent) {
                    choosing = true
                } else {
                    scope.launch {
                        starting = true
                        try {
                            onStart()
                        } finally {
                            starting = false
                        }
                    }
                }
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        if (starting) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = HitoColors.Soft,
                strokeWidth = 2.dp
            )
        } else {
            DownloadGlyph(status)
        }
    }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = when (status) {
                        PhoneLibrary.Status.Absent,
                        is PhoneLibrary.Status.Ready -> "Downloaded to this phone"
                        is PhoneLibrary.Status.Downloading -> "Downloading to this phone"
                        is PhoneLibrary.Status.Paused ->
                            state.reason ?: "Some tracks aren't on this phone yet."
                    },
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(text = "The music stays on your server.", style = HitoTypography.small)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        choosing = false
                        model.phone.value?.remove(id)
                    }
                ) {
                    Text(
                        text = if (status is PhoneLibrary.Status.Ready) {
                            "Remove download"
                        } else {
                            "Stop and remove download"
                        },
                        color = HitoColors.Danger,
                        style = HitoTypography.smallStrong
                    )
                }
            },
            dismissButton = {
                Row {
                    if (status is PhoneLibrary.Status.Paused) {
                        TextButton(
                            onClick = {
                                choosing = false
                                model.phone.value?.retry()
                            }
                        ) {
                            Text("Try again", color = HitoColors.Text, style = HitoTypography.smallStrong)
                        }
                    }
                    TextButton(onClick = { choosing = false }) {
                        Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                    }
                }
            }
        )
    }
}

@Composable
private fun DownloadGlyph(status: PhoneLibrary.Status) {
    when (status) {
        PhoneLibrary.Status.Absent -> Box(
            modifier = Modifier
                .size(28.dp)
                .border(1.5.dp, HitoColors.Text.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(name = "download", size = 15.dp, tint = HitoColors.Text)
        }
        is PhoneLibrary.Status.Downloading -> DownloadRing(status.done, status.total, HitoColors.Accent) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(HitoColors.Accent)
            )
        }
        is PhoneLibrary.Status.Paused -> DownloadRing(status.done, status.total, HitoColors.Warning) {
            HitoIcon(name = "download", size = 14.dp, tint = HitoColors.Warning)
        }
        is PhoneLibrary.Status.Ready -> Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(HitoColors.Accent),
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(name = "download", size = 15.dp, tint = HitoColors.OnAccent)
        }
    }
}

@Composable
private fun DownloadRing(done: Int, total: Int, color: Color, inside: @Composable () -> Unit) {
    val fraction = if (total > 0) done.toFloat() / total.toFloat() else 0f
    val track = HitoColors.Text.copy(alpha = 0.2f)
    Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val width = 2.dp.toPx()
            drawCircle(color = track, style = Stroke(width = width))
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                style = Stroke(width = width, cap = StrokeCap.Round)
            )
        }
        inside()
    }
}

@Composable
fun PhoneDownloadNote(id: String, modifier: Modifier = Modifier) {
    val state = phoneLibraryState()
    val context = LocalContext.current
    val text = when (val status = state.status(id)) {
        PhoneLibrary.Status.Absent -> return
        is PhoneLibrary.Status.Downloading -> "Downloading ${status.done} of ${status.total}…"
        is PhoneLibrary.Status.Paused ->
            listOfNotNull("${status.done} of ${status.total} on this phone.", state.reason).joinToString(" ")
        is PhoneLibrary.Status.Ready ->
            "On this phone · ${Formatter.formatShortFileSize(context, status.bytes)}"
    }
    Text(
        text = text,
        style = HitoTypography.small,
        color = HitoColors.Soft,
        modifier = modifier
    )
}

@Composable
fun PhoneMark(id: String) {
    if (phoneLibraryState().copies.group(id) == null) return
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(HitoColors.Accent)
            .semantics { contentDescription = "Downloaded to this phone" },
        contentAlignment = Alignment.Center
    ) {
        HitoIcon(name = "download", size = 10.dp, tint = HitoColors.OnAccent)
    }
}
