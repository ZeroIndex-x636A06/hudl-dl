package dev.caleb.hudlgrab.ui.browse

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.StreamKind
import dev.caleb.hudlgrab.ui.theme.Brand

/** Lists every stream captured on the page, newest first, when there is more than one to pick from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamChooserSheet(
    streams: List<FoundStream>,
    onDownload: (FoundStream) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Brand.surface) {
        Text(
            "Choose a stream",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            color = Brand.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        LazyColumn(
            Modifier.navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(streams, key = { it.url }) { s ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.surfaceHi)
                        .padding(12.dp),
                ) {
                    Text(
                        s.fileName.ifBlank { s.url },
                        color = Brand.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val kind = if (s.kind == StreamKind.HLS) "HLS" else "MP4"
                    val ago = DateUtils.getRelativeTimeSpanString(
                        s.foundAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                    )
                    Text(
                        "${s.host} · $kind · $ago",
                        color = Brand.muted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row {
                        TextButton(onClick = { onDownload(s) }) { Text("Download", color = Brand.accent) }
                        TextButton(onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                ?.setPrimaryClip(ClipData.newPlainText("stream", s.url))
                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        }) { Text("Copy", color = Brand.text) }
                        TextButton(onClick = { shareLink(context, s.url) }) { Text("Share", color = Brand.text) }
                    }
                }
            }
        }
    }
}

private fun shareLink(context: Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching {
        context.startActivity(Intent.createChooser(send, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Toast.makeText(context, "Nothing to share with", Toast.LENGTH_SHORT).show() }
}
