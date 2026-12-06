package dev.caleb.hudlgrab.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.data.Mark
import dev.caleb.hudlgrab.ui.theme.Brand

private val AbFill = Color(0x66FFC53D)

/** Full-length bar: ticks for points, shaded ranges for plays, the A·B range, the playhead. Drag to seek. */
@Composable
fun Timeline(state: PlayerState, marks: List<Mark>, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val duration = state.durationMs
    val onSeekNow by rememberUpdatedState(onSeek)
    fun seekAt(x: Float, width: Float) {
        if (duration > 0 && width > 0f) onSeekNow((x / width * duration).toLong().coerceIn(0, duration))
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(duration) { detectTapGestures { seekAt(it.x, size.width.toFloat()) } }
            .pointerInput(duration) {
                detectDragGestures { change, _ ->
                    change.consume()
                    seekAt(change.position.x, size.width.toFloat())
                }
            },
    ) {
        if (duration <= 0) return@Canvas
        val w = size.width
        val cy = size.height / 2
        fun x(ms: Long) = ms.coerceIn(0, duration).toFloat() / duration * w
        drawRoundRect(Brand.stroke, Offset(0f, cy - 2.dp.toPx()), Size(w, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        drawRoundRect(
            Color(0xFF6B7585), Offset(0f, cy - 2.dp.toPx()), Size(x(state.positionMs), 4.dp.toPx()),
            CornerRadius(2.dp.toPx()),
        )
        for (m in marks) {
            val end = m.endMs
            if (end != null) {
                drawRect(Color(0x55ECEFF3), Offset(x(m.startMs), cy - 6.dp.toPx()), Size(maxOf(x(end) - x(m.startMs), 2.dp.toPx()), 12.dp.toPx()))
            } else {
                drawLine(Brand.text, Offset(x(m.startMs), cy - 7.dp.toPx()), Offset(x(m.startMs), cy + 7.dp.toPx()), 2.dp.toPx())
            }
        }
        val a = state.ab.a
        val b = state.ab.b
        if (a != null && b != null) {
            drawRect(AbFill, Offset(x(a), cy - 8.dp.toPx()), Size(x(b) - x(a), 16.dp.toPx()))
            drawRoundRect(Brand.accent, Offset(x(a) - 1.dp.toPx(), cy - 9.dp.toPx()), Size(2.dp.toPx(), 18.dp.toPx()), CornerRadius(1.dp.toPx()))
            drawRoundRect(Brand.accent, Offset(x(b) - 1.dp.toPx(), cy - 9.dp.toPx()), Size(2.dp.toPx(), 18.dp.toPx()), CornerRadius(1.dp.toPx()))
        } else if (a != null) {
            drawRoundRect(Brand.accent, Offset(x(a) - 1.dp.toPx(), cy - 9.dp.toPx()), Size(2.dp.toPx(), 18.dp.toPx()), CornerRadius(1.dp.toPx()))
        }
        drawCircle(Brand.accent, 7.dp.toPx(), Offset(x(state.positionMs), cy))
    }
}

/**
 * A close-up of the current three-minute page of the film (0:00-3:00, 3:00-6:00, ...), with marks,
 * plays and the A·B range drawn large. The playhead walks across the page and the next page starts
 * when it runs out. Tap or drag on it to move within the page.
 */
@Composable
fun FineScrubStrip(state: PlayerState, marks: List<Mark>, onScrub: (Long) -> Unit, modifier: Modifier = Modifier) {
    val live = PlayerMath.finePage(state.positionMs, state.durationMs)
    // Frozen while a finger is down so the strip does not slide under it.
    var frozen by remember { mutableStateOf<LongRange?>(null) }
    val window = frozen ?: live
    val span = (window.last - window.first).coerceAtLeast(1)
    val stateNow by rememberUpdatedState(state)
    val windowNow by rememberUpdatedState(window)
    val onScrubNow by rememberUpdatedState(onScrub)

    fun at(x: Float, width: Float): Long {
        val w = windowNow
        val sp = (w.last - w.first).coerceAtLeast(1)
        val end = minOf(w.last, stateNow.durationMs.coerceAtLeast(w.first))
        return (w.first + (x / width * sp).toLong()).coerceIn(w.first, end)
    }

    androidx.compose.foundation.layout.Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(Brand.surfaceHi, RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectTapGestures { onScrubNow(at(it.x, size.width.toFloat())) }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { frozen = PlayerMath.finePage(stateNow.positionMs, stateNow.durationMs) },
                        onDragEnd = { frozen = null },
                        onDragCancel = { frozen = null },
                    ) { change, _ ->
                        change.consume()
                        onScrubNow(at(change.position.x, size.width.toFloat()))
                    }
                },
        ) {
            val w = size.width
            fun x(ms: Long) = (ms - window.first).toFloat() / span * w
            // The last page runs past the end of the film: dim the part with no video.
            if (state.durationMs in window.first until window.last) {
                val xe = x(state.durationMs)
                drawRect(Color(0x99000000), Offset(xe, 0f), Size(w - xe, size.height))
            }
            for (m in marks) {
                val end = m.endMs
                if (end != null && end >= window.first && m.startMs <= window.last) {
                    val x0 = x(m.startMs).coerceAtLeast(0f)
                    val x1 = x(end).coerceAtMost(w)
                    drawRect(Color(0x33ECEFF3), Offset(x0, 0f), Size(x1 - x0, size.height))
                } else if (end == null && m.startMs in window) {
                    drawLine(Brand.muted, Offset(x(m.startMs), 12.dp.toPx()), Offset(x(m.startMs), size.height - 12.dp.toPx()), 2.dp.toPx())
                }
            }
            val a = state.ab.a
            val b = state.ab.b
            if (a != null && b != null) {
                val x0 = x(a).coerceIn(0f, w)
                val x1 = x(b).coerceIn(0f, w)
                drawRect(AbFill, Offset(x0, 0f), Size(x1 - x0, size.height))
                if (a in window) drawRect(Brand.accent, Offset(x(a) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                if (b in window) drawRect(Brand.accent, Offset(x(b) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            } else if (a != null && a in window) {
                drawRect(Brand.accent, Offset(x(a) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            }
            val px = x(state.positionMs).coerceIn(0f, w)
            drawLine(Brand.text, Offset(px, 0f), Offset(px, size.height), 2.dp.toPx())
            drawCircle(Brand.text, 6.dp.toPx(), Offset(px, size.height / 2))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
            val pageMs = 180_000L
            Text(PlayerMath.formatTime(window.first), color = Brand.muted, fontSize = 11.sp)
            Box(Modifier.weight(1f), contentAlignment = androidx.compose.ui.Alignment.Center) {
                if (state.durationMs > pageMs) {
                    val pages = (state.durationMs + pageMs - 1) / pageMs
                    Text("Close-up ${window.first / pageMs + 1} of $pages", color = Brand.muted, fontSize = 11.sp)
                }
            }
            Text(PlayerMath.formatTime(minOf(window.last, maxOf(state.durationMs, window.first))), color = Brand.muted, fontSize = 11.sp)
        }
    }
}

