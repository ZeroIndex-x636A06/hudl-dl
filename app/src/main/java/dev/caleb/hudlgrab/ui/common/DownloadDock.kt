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
import androidx.compose.material3.Snackbar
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.DlState
import dev.caleb.hudlgrab.DownloadBus
import dev.caleb.hudlgrab.DownloadService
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
        val pct = r.percent
        if (pct == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Brand.accent, trackColor = Brand.stroke)
        } else {
            LinearProgressIndicator(
                progress = { pct / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = Brand.accent,
                trackColor = Brand.stroke,
                drawStopIndicator = {},
            )
        }
        val line = listOfNotNull(pct?.let { "$it%" }, r.detail.takeIf { it.isNotBlank() }).joinToString("  ")
        if (line.isNotEmpty()) Text(line, color = Brand.text, fontSize = 13.sp)
        r.etaMs?.let { Text(formatEta(it), color = Brand.muted, fontSize = 13.sp) }
        Text("Keep browsing — the download continues in the background.", color = Brand.muted, fontSize = 12.sp)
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

@Composable
private fun FailureBar(vm: AppViewModel, failed: DlState.Failed) {
    val context = LocalContext.current
    Snackbar(
        shape = RoundedCornerShape(12.dp),
        containerColor = Brand.surfaceHi,
        contentColor = Brand.text,
        action = {
            Row {
                TextButton(onClick = {
                    DownloadBus.clearResult()
                    vm.download(failed.stream)
                }) { Text("Retry", color = Brand.accent) }
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("stream", failed.stream.url))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                    DownloadBus.clearResult()
                }) { Text("Copy link", color = Brand.accent) }
            }
        },
        dismissAction = {
            IconButton(onClick = { DownloadBus.clearResult() }) { Icon(Icons.Filled.Close, "Dismiss", tint = Brand.muted) }
        },
    ) { Text("Download failed: ${failed.message}", maxLines = 3, overflow = TextOverflow.Ellipsis) }
}
