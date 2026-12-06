package dev.caleb.hudlgrab.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.BrowseBar
import dev.caleb.hudlgrab.web.DownloadAction

/** The three-state bar under the page: nothing to download, ready, or already queued. */
@Composable
fun BrowseBottomBar(bar: BrowseBar, onDownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Brand.surface).navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (bar) {
            is BrowseBar.Idle -> {
                Icon(Icons.Filled.OndemandVideo, null, tint = Brand.muted, modifier = Modifier.size(24.dp))
                Text(
                    bar.hint,
                    Modifier.weight(1f).padding(horizontal = 14.dp),
                    color = Brand.muted,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                DownloadPill("Download", enabled = false, onClick = {})
            }
            is BrowseBar.Ready -> {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        bar.title,
                        color = Brand.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DownloadPill(
                    label = when (bar.action) {
                        DownloadAction.DOWNLOAD -> "Download"
                        DownloadAction.ADD_TO_QUEUE -> "Add to queue"
                        DownloadAction.QUEUED -> "Queued"
                    },
                    enabled = bar.action != DownloadAction.QUEUED,
                    onClick = onDownload,
                )
            }
        }
    }
}

@Composable
private fun DownloadPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(48.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Brand.accent,
            contentColor = androidx.compose.ui.graphics.Color(0xFF131313),
            disabledContainerColor = Brand.surfaceHi,
            disabledContentColor = Brand.muted,
        ),
    ) {
        Icon(Icons.Filled.Download, null, modifier = Modifier.size(20.dp))
        Text(label, Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
    }
}
