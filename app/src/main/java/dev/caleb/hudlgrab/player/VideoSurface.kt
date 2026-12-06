package dev.caleb.hudlgrab.player

import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import dev.caleb.hudlgrab.R
import dev.caleb.hudlgrab.ui.theme.Brand
import kotlin.math.abs

@Composable
fun VideoSurface(
    player: ExoPlayer,
    onScrub: (deltaMs: Long) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current.density
    val slop = LocalViewConfiguration.current.touchSlop
    val onScrubNow by rememberUpdatedState(onScrub)
    val onTapNow by rememberUpdatedState(onTap)

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    Box(
        modifier
            .background(Color.Black)
            .clipToBounds()
            .pointerInput(Unit) {
                var lastTapAt = 0L
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var zooming = false
                    var scrubbing = false
                    var totalDx = 0f
                    var totalDy = 0f
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2) {
                            zooming = true
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            val maxX = size.width * (newScale - 1f) / 2f
                            val maxY = size.height * (newScale - 1f) / 2f
                            offset = Offset(
                                (offset.x + pan.x).coerceIn(-maxX, maxX),
                                (offset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                            scale = newScale
                            event.changes.forEach { it.consume() }
                        } else if (!zooming) {
                            val change = event.changes.firstOrNull() ?: break
                            val d = change.positionChange()
                            totalDx += d.x
                            totalDy += d.y
                            if (!scrubbing && abs(totalDx) > slop && abs(totalDx) > abs(totalDy)) scrubbing = true
                            if (scrubbing) {
                                onScrubNow(PlayerMath.scrubMs(d.x / density))
                                change.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    val moved = abs(totalDx) > slop || abs(totalDy) > slop
                    if (!zooming && !scrubbing && !moved) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapAt < 300) {
                            reset()
                            lastTapAt = 0
                        } else {
                            lastTapAt = now
                            onTapNow()
                        }
                    }
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.player_texture_view, null) as PlayerView).also {
                    it.player = player
                    // A fresh surface stays black while paused; re-render the current frame.
                    // Skip when ended: seeking there re-enters STATE_ENDED and would trigger the A-B loop-and-play.
                    if (!player.isPlaying && player.playbackState != Player.STATE_ENDED) {
                        player.seekTo(player.currentPosition)
                    }
                }
            },
            update = { it.player = player },
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        if (scale > 1.01f) {
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .background(Color(0xCC0B0D10), RoundedCornerShape(50))
                    .clickable { reset() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("%.1f× · ".format(scale), color = Brand.text, fontSize = 13.sp)
                Text("reset", color = Brand.accent, fontSize = 13.sp)
            }
        }
    }
}
