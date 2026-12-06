package dev.caleb.hudlgrab.player

import dev.caleb.hudlgrab.data.Mark
import kotlin.math.roundToLong

data class AbLoop(val a: Long? = null, val b: Long? = null) {
    val active: Boolean get() = a != null && b != null
}

object PlayerMath {
    val SPEEDS = listOf(0.1f, 0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val SPEED_CHIPS = listOf(0.25f, 0.5f, 1f)

    fun frameMs(fps: Float?): Long {
        val f = if (fps == null || fps.isNaN() || fps <= 0f) 30f else fps
        return (1000f / f).roundToLong()
    }

    fun step(positionMs: Long, frames: Int, fps: Float?, durationMs: Long): Long {
        val target = positionMs + frames * frameMs(fps)
        val upper = if (durationMs > 0) durationMs else Long.MAX_VALUE
        return target.coerceIn(0L, upper)
    }

    fun loop(a: Long, b: Long, positionMs: Long): Long? = if (positionMs >= b) a else null

    fun setAb(current: AbLoop, positionMs: Long): AbLoop {
        val a = current.a
        return when {
            a == null -> AbLoop(a = positionMs)
            current.b == null -> when {
                kotlin.math.abs(positionMs - a) <= 100 -> current
                positionMs < a -> AbLoop(positionMs, a)
                else -> AbLoop(a, positionMs)
            }
            else -> AbLoop()
        }
    }

    fun nextMark(marks: List<Mark>, positionMs: Long): Mark? = marks.firstOrNull { it.startMs > positionMs + 250 }

    fun prevMark(marks: List<Mark>, positionMs: Long): Mark? = marks.lastOrNull { it.startMs < positionMs - 250 }

    /** The mark whose range holds the position, else the last point at or before it within 2 s. */
    fun activeMark(marks: List<Mark>, positionMs: Long): Mark? =
        marks.firstOrNull { it.endMs != null && positionMs >= it.startMs && positionMs <= it.endMs }
            ?: marks.lastOrNull { it.endMs == null && it.startMs <= positionMs && positionMs - it.startMs <= 2_000 }

    /** One-finger drag on the video: 18 ms of film per dp, so a full phone-width swipe is ~7 s. */
    fun scrubMs(dxDp: Float): Long = (dxDp * 18f).roundToLong()

    /**
     * The fixed page of the fine strip holding the playhead: 0:00-3:00, 3:00-6:00, ...
     * The playhead walks left to right across a page, then the next page starts.
     * The last page keeps the full width (past the end is drawn empty), so the scale never changes.
     */
    fun finePage(positionMs: Long, durationMs: Long, pageMs: Long = 180_000): LongRange {
        if (durationMs <= pageMs) return 0L..maxOf(durationMs, 0L)
        var start = positionMs.coerceIn(0L, durationMs) / pageMs * pageMs
        if (start >= durationMs) start -= pageMs
        return start..(start + pageMs)
    }

    fun formatTime(ms: Long): String {
        val s = maxOf(ms, 0L) / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}
