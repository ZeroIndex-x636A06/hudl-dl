package dev.caleb.hudlgrab.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caleb.hudlgrab.AppViewModel
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SdCardAlert
import androidx.compose.ui.text.font.FontFamily
import dev.caleb.hudlgrab.BuildConfig
import dev.caleb.hudlgrab.ErrorKind
import dev.caleb.hudlgrab.DlState
import dev.caleb.hudlgrab.DownloadBus
import dev.caleb.hudlgrab.DownloadService
import dev.caleb.hudlgrab.Stage
import dev.caleb.hudlgrab.formatEta
import dev.caleb.hudlgrab.ui.theme.Brand

/** Shared by Home and Browse: running progress, the queue, the Saved card and the failure snackbar. */
@Composable
fun DownloadDock(vm: AppViewModel, onPlay: (videoKey: String) -> Unit) {
    val running by DownloadBus.state.collectAsStateWithLifecycle()
    val queue by DownloadBus.queue.collectAsStateWithLifecycle()
    val result by DownloadBus.result.collectAsStateWithLifecycle()
    if (running == null && queue.isEmpty() && result == null) return

    Column(
        Modifier.fillMaxWidth().background(Brand.surface).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        running?.let { RunningCard(it) }
        if (queue.isNotEmpty()) QueueRow(queue)
        when (val r = result) {
            is DlState.Done -> SavedCard(vm, r, onPlay)
            is DlState.Failed -> FailureBar(vm, r)
            else -> Unit
        }
    }
}

@Composable
private fun RunningCard(r: DlState.Running) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Download, null, tint = Brand.accent, modifier = Modifier.size(22.dp))
            Text(
                r.title,
                Modifier.weight(1f).padding(horizontal = 10.dp),
                color = Brand.text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = { DownloadService.cancelCurrent(context) }) { Text("Cancel", color = Brand.accent) }
        }
        StageBar(r.stage, r.percent)
        val pct = r.percent
        val step = "Step ${r.stage.ordinal + 1} of 3"
        val line = listOfNotNull(step, r.detail.takeIf { it.isNotBlank() }, pct?.let { "$it%" }).joinToString(" · ")
        Text(line, color = Brand.text, fontSize = 13.sp)
        r.etaMs?.let { Text(formatEta(it), color = Brand.muted, fontSize = 13.sp) }
        Text("Keep browsing — the download continues in the background.", color = Brand.muted, fontSize = 12.sp)
    }
}

private val StageColors = mapOf(
    Stage.DOWNLOAD to Brand.accent,
    Stage.CONVERT to Color(0xFF5AB8FF),
    Stage.SAVE to Color(0xFF4CD08A),
)
private val StageLabels = mapOf(Stage.DOWNLOAD to "Download", Stage.CONVERT to "Convert", Stage.SAVE to "Save")
// Share of the bar each step gets, roughly how long it takes on a big film.
private val StageWeights = mapOf(Stage.DOWNLOAD to 0.6f, Stage.CONVERT to 0.25f, Stage.SAVE to 0.15f)

/**
 * One bar in three colored parts: download, convert to MP4, save. Earlier steps show full (a step
 * that wasn't needed, like converting a file that is already MP4, counts as done), later ones empty.
 */
@Composable
private fun StageBar(stage: Stage, percent: Int?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (s in Stage.entries) {
                val color = StageColors.getValue(s)
                val mod = Modifier.weight(StageWeights.getValue(s)).height(6.dp)
                when {
                    s.ordinal < stage.ordinal -> Box(mod.background(color, RoundedCornerShape(3.dp)))
                    s.ordinal > stage.ordinal -> Box(mod.background(Brand.stroke, RoundedCornerShape(3.dp)))
                    percent == null -> LinearProgressIndicator(mod, color = color, trackColor = Brand.stroke)
                    else -> Box(mod.background(Brand.stroke, RoundedCornerShape(3.dp))) {
                        Box(
                            Modifier.fillMaxWidth(percent.coerceIn(0, 100) / 100f).height(6.dp)
                                .background(color, RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (s in Stage.entries) {
                val active = s == stage
                Row(Modifier.weight(StageWeights.getValue(s)), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(StageColors.getValue(s), CircleShape))
                    Text(
                        " " + StageLabels.getValue(s),
                        color = if (active) Brand.text else Brand.muted,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueRow(queue: List<dev.caleb.hudlgrab.Waiting>) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Column {
        Text(
            "${queue.size} more queued ${if (open) "⌄" else "›"}",
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp),
            color = Brand.muted,
            fontSize = 14.sp,
        )
        if (open) queue.forEach { w ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    w.title,
                    Modifier.weight(1f),
                    color = Brand.text,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { DownloadService.remove(context, w.key) }) {
                    Icon(Icons.Filled.Close, "Remove", tint = Brand.muted)
                }
            }
        }
    }
}

@Composable
private fun SavedCard(vm: AppViewModel, done: DlState.Done, onPlay: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uri = done.uri
    val folder = done.path.substringBeforeLast('/', done.path)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Brand.accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, null, tint = Color0B)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Saved to $folder", color = Brand.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(done.title, color = Brand.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { DownloadBus.clearResult() }) { Icon(Icons.Filled.Close, "Dismiss", tint = Brand.muted) }
        }
        if (uri != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        val key = vm.library.keyForRefreshing(uri)
                        if (key != null) {
                            onPlay(key)
                            return@launch
                        }
                        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, done.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        try {
                            context.startActivity(view)
                        } catch (_: Exception) {
                            Toast.makeText(context, "No app can play this file", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.weight(1f).height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Brand.accent, contentColor = Color0B),
            ) {
                Icon(Icons.Filled.PlayArrow, null)
                Text("Play", Modifier.padding(start = 6.dp), fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = { shareVideo(context, uri, done.mime) },
                modifier = Modifier.weight(1f).height(48.dp),
                border = BorderStroke(1.dp, Brand.stroke),
            ) {
                Icon(Icons.Filled.Share, null, tint = Brand.text)
                Text("Share", Modifier.padding(start = 6.dp), color = Brand.text, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private val Color0B = androidx.compose.ui.graphics.Color(0xFF131313)

/**
 * The failure card: a plain-language reason in full, the fix that fits it, and the technical
 * details one tap away (to copy when asking for help).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FailureBar(vm: AppViewModel, failed: DlState.Failed) {
    val context = LocalContext.current
    var showDetails by remember(failed) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(Brand.surfaceHi, RoundedCornerShape(14.dp))
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (failed.kind == ErrorKind.STORAGE) Icons.Filled.SdCardAlert else Icons.Filled.ErrorOutline,
                null, tint = ErrorRed, modifier = Modifier.size(24.dp),
            )
            Text(
                if (failed.kind == ErrorKind.STORAGE) "Not enough storage" else "Download failed",
                Modifier.weight(1f).padding(horizontal = 10.dp),
                color = Brand.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = { DownloadBus.clearResult() }) { Icon(Icons.Filled.Close, "Dismiss", tint = Brand.muted) }
        }
        Text(failed.title, color = Brand.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 12.dp))
        Text(failed.message, color = Brand.text, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(end = 12.dp))
        if (showDetails && failed.details.isNotBlank()) {
            SelectionContainer {
                Text(
                    failed.details,
                    Modifier.fillMaxWidth().padding(end = 12.dp).background(Brand.ink, RoundedCornerShape(8.dp)).padding(10.dp),
                    color = Brand.muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (failed.kind == ErrorKind.STORAGE) {
                TextButton(onClick = { openStorageSettings(context) }) { Text("Free up space", color = Brand.accent, fontSize = 15.sp) }
            }
            TextButton(onClick = {
                DownloadBus.clearResult()
                vm.download(failed.stream)
            }) { Text("Retry", color = Brand.accent, fontSize = 15.sp) }
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("stream", failed.stream.url))
                Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
            }) { Text("Copy link", color = Brand.accent, fontSize = 15.sp) }
            if (failed.details.isNotBlank()) {
                TextButton(onClick = { showDetails = !showDetails }) {
                    Text(if (showDetails) "Hide details" else "Details", color = Brand.accent, fontSize = 15.sp)
                }
            }
            if (showDetails) {
                TextButton(onClick = {
                    val text = "Hudl-dl ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                        "${failed.message}\n\n${failed.details}"
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("error", text))
                    Toast.makeText(context, "Details copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy details", color = Brand.accent, fontSize = 15.sp) }
            }
        }
    }
}

private val ErrorRed = Color(0xFFFF6B6B)

private fun openStorageSettings(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (i in intents) {
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        }
    }
}
