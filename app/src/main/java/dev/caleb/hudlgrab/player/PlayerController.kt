package dev.caleb.hudlgrab.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import dev.caleb.hudlgrab.data.MarkStore
import dev.caleb.hudlgrab.library.LibraryVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlayerState(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val speed: Float = 1f,
    val ab: AbLoop = AbLoop(),
    val fps: Float? = null,
    val pendingStepMs: Long? = null,
)

/**
 * Owns the ExoPlayer for one video. [scope] must outlive the composition (the ViewModel's scope),
 * so the final position save is not lost when the screen is disposed.
 */
@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val video: LibraryVideo,
    private val store: MarkStore,
    private val scope: CoroutineScope,
) {
    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build().apply {
        setSeekParameters(SeekParameters.EXACT)
        setMediaItem(MediaItem.fromUri(video.uri))
        prepare()
        playWhenReady = true
    }

    private val _state = MutableStateFlow(PlayerState(durationMs = video.durationMs))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var released = false
    private var stepJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()

        override fun onPlaybackStateChanged(playbackState: Int) {
            // B at (or within a poll tick of) the end: ExoPlayer ends before the 50 ms poll can loop.
            val a = _state.value.ab.takeIf { it.active }?.a
            if (playbackState == Player.STATE_ENDED && a != null) {
                player.seekTo(a)
                player.play()
            }
        }
    }

    private val pollJob: Job

    init {
        player.addListener(listener)
        scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { store.position(video.key) }.getOrNull() }
            val duration = player.duration.takeIf { it > 0 } ?: video.durationMs
            if (!released && saved != null && saved > 0 && (duration <= 0 || saved < duration - 5_000)) {
                player.seekTo(saved)
                refresh()
            }
        }
        pollJob = scope.launch {
            while (true) {
                if (player.isPlaying) {
                    val ab = _state.value.ab
                    val a = ab.a
                    val b = ab.b
                    if (a != null && b != null) PlayerMath.loop(a, b, player.currentPosition)?.let { player.seekTo(it) }
                    refresh()
                }
                delay(50)
            }
        }
    }

    private fun refresh() {
        if (released) return
        val duration = player.duration.takeIf { it > 0 } ?: video.durationMs
        _state.value = _state.value.copy(
            positionMs = _state.value.pendingStepMs ?: player.currentPosition,
            durationMs = duration,
            playing = player.isPlaying,
            speed = player.playbackParameters.speed,
            fps = player.videoFormat?.frameRate?.takeIf { it > 0f },
        )
    }

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
            saveNow()
        } else {
            // Flush a pending frame step so play starts from where the user stepped to.
            _state.value.pendingStepMs?.let { doSeek(it) }
            cancelStep()
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    private fun cancelStep() {
        stepJob?.cancel()
        stepJob = null
        if (_state.value.pendingStepMs != null) _state.value = _state.value.copy(pendingStepMs = null)
    }

    fun seekTo(ms: Long) {
        cancelStep()
        doSeek(ms)
    }

    private fun doSeek(ms: Long) {
        val duration = _state.value.durationMs
        player.seekTo(if (duration > 0) ms.coerceIn(0, duration) else maxOf(ms, 0))
        refresh()
    }

    fun skip(deltaMs: Long) = seekTo((_state.value.pendingStepMs ?: player.currentPosition) + deltaMs)

    fun back5() {
        skip(-5_000)
        player.play()
    }

    fun stepFrames(n: Int) {
        player.pause()
        val s = _state.value
        val base = s.pendingStepMs ?: player.currentPosition
        val target = PlayerMath.step(base, n, s.fps, s.durationMs)
        _state.value = s.copy(pendingStepMs = target, positionMs = target)
        stepJob?.cancel()
        stepJob = scope.launch {
            delay(120)
            _state.value = _state.value.copy(pendingStepMs = null)
            doSeek(target)
        }
    }

    fun setSpeed(s: Float) {
        player.playbackParameters = PlaybackParameters(s)
        refresh()
    }

    fun tapAb() {
        _state.value = _state.value.copy(ab = PlayerMath.setAb(_state.value.ab, player.currentPosition))
    }

    fun clearAb() {
        _state.value = _state.value.copy(ab = AbLoop())
    }

    fun loopRange(start: Long, end: Long) {
        _state.value = _state.value.copy(ab = AbLoop(start, end))
        seekTo(start)
        player.play()
    }

    fun pauseAndSave() {
        player.pause()
        saveNow()
    }

    private fun saveNow() {
        val pos = _state.value.pendingStepMs ?: player.currentPosition
        scope.launch(Dispatchers.IO) {
            runCatching { store.savePosition(video.key, video.displayName, video.size, pos) }
        }
    }

    fun release() {
        if (released) return
        saveNow()
        released = true
        pollJob.cancel()
        stepJob?.cancel()
        player.removeListener(listener)
        player.release()
    }
}
