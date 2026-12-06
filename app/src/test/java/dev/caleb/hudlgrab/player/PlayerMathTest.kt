package dev.caleb.hudlgrab.player

import dev.caleb.hudlgrab.data.Mark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerMathTest {
    private fun mark(start: Long, end: Long? = null) = Mark(start, "k", start, end, "", 0)

    @Test fun frames() {
        assertEquals(33L, PlayerMath.frameMs(null)); assertEquals(33L, PlayerMath.frameMs(0f))
        assertEquals(33L, PlayerMath.frameMs(Float.NaN)); assertEquals(17L, PlayerMath.frameMs(59.94f))
    }

    @Test fun stepClamps() {
        assertEquals(0L, PlayerMath.step(10, -3, 30f, 60_000)); assertEquals(60_000L, PlayerMath.step(59_990, 3, 30f, 60_000))
        assertEquals(1_099L, PlayerMath.step(1_000, 3, 30f, 60_000))
        assertEquals(500_089L, PlayerMath.step(499_990, 3, 30f, 0))
    }

    @Test fun loopAndAb() {
        assertEquals(2_000L, PlayerMath.loop(2_000, 5_000, 5_000)); assertNull(PlayerMath.loop(2_000, 5_000, 4_999))
        val a = PlayerMath.setAb(AbLoop(), 5_000); assertEquals(AbLoop(5_000), a)
        assertEquals(AbLoop(2_000, 5_000), PlayerMath.setAb(a, 2_000))
        assertEquals(a, PlayerMath.setAb(a, 5_050))
        assertEquals(AbLoop(), PlayerMath.setAb(AbLoop(2_000, 5_000), 9_000))
    }

    @Test fun marks() {
        val ms = listOf(mark(1_000), mark(5_000), mark(9_000, 12_000))
        assertEquals(5_000L, PlayerMath.nextMark(ms, 1_000)!!.startMs); assertNull(PlayerMath.nextMark(ms, 9_000))
        assertEquals(5_000L, PlayerMath.prevMark(ms, 9_000)!!.startMs); assertNull(PlayerMath.prevMark(ms, 1_000))
    }

    @Test fun scrubWindowFormat() {
        assertEquals(1_800L, PlayerMath.scrubMs(100f))
        assertEquals(0L..180_000L, PlayerMath.finePage(10_000, 3_600_000))
        assertEquals(0L..180_000L, PlayerMath.finePage(179_999, 3_600_000))
        assertEquals(180_000L..360_000L, PlayerMath.finePage(180_000, 3_600_000))
        assertEquals(3_420_000L..3_600_000L, PlayerMath.finePage(3_600_000, 3_600_000))
        assertEquals(360_000L..540_000L, PlayerMath.finePage(400_000, 400_000))
        assertEquals(0L..60_000L, PlayerMath.finePage(30_000, 60_000))
        assertEquals("2:30", PlayerMath.formatTime(150_000)); assertEquals("1:12:45", PlayerMath.formatTime(4_365_000))
    }
}
