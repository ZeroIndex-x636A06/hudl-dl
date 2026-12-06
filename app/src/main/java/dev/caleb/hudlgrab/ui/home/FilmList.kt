package dev.caleb.hudlgrab.ui.home

import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.library.LibraryVideo
import dev.caleb.hudlgrab.library.Thumbnails
import dev.caleb.hudlgrab.ui.theme.Brand
import java.text.SimpleDateFormat
import java.util.Date

internal fun formatClock(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

private fun marksText(n: Int) = when (n) {
    0 -> "No marks"
    1 -> "1 mark"
    else -> "$n marks"
}

@Composable
private fun Thumb(video: LibraryVideo, modifier: Modifier) {
    val context = LocalContext.current
    val bmp: ImageBitmap? by produceState<ImageBitmap?>(null, video.key) { value = Thumbnails.load(context, video) }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Brand.surfaceHi)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (video.durationMs > 0) {
            Text(
                formatClock(video.durationMs),
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Brand.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun Meta(video: LibraryVideo, marks: Int) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val date = SimpleDateFormat("MMM d", locale).format(Date(video.dateAddedMs))
    val parts = listOfNotNull(
        date,
        video.durationMs.takeIf { it > 0 }?.let(::formatClock),
        Formatter.formatShortFileSize(context, video.size),
    )
    Text(parts.joinToString(" · "), color = Brand.muted, fontSize = 13.sp)
    Text(marksText(marks), color = if (marks > 0) Brand.accent else Brand.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ItemMenu(open: Boolean, onDismiss: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Share") },
            leadingIcon = { Icon(Icons.Filled.Share, null) },
            onClick = { onDismiss(); onShare() },
        )
        DropdownMenuItem(
            text = { Text("Delete", color = Color(0xFFFF8A80)) },
            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Color(0xFFFF8A80)) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilmRow(
    video: LibraryVideo,
    marks: Int,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Box {
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .then(if (menuOpen) Modifier.border(2.dp, Brand.accent, RoundedCornerShape(14.dp)).background(Brand.surface) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Thumb(video, Modifier.width(120.dp).aspectRatio(16f / 9f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(video.title, color = Brand.text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Meta(video, marks)
            }
        }
        Box(Modifier.align(Alignment.BottomEnd)) { ItemMenu(menuOpen, onDismissMenu, onShare, onDelete) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilmCard(
    video: LibraryVideo,
    marks: Int,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Box {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Brand.surface)
                .border(if (menuOpen) 2.dp else 1.dp, if (menuOpen) Brand.accent else Brand.stroke, RoundedCornerShape(14.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Thumb(video, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Text(
                video.title,
                Modifier.padding(top = 6.dp),
                color = Brand.text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Meta(video, marks)
        }
        Box(Modifier.align(Alignment.BottomEnd)) { ItemMenu(menuOpen, onDismissMenu, onShare, onDelete) }
    }
}
