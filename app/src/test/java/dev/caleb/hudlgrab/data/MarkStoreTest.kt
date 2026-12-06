package dev.caleb.hudlgrab.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MarkStoreTest {
    private var t = 0L
    private val db = FilmDb(ApplicationProvider.getApplicationContext(), null)
    private val store = MarkStore(db) { t }

    @Test
    fun videoKeyFormat() {
        assertEquals("Game 1.mp4|1234", videoKey("Game 1.mp4", 1234))
    }

    @Test
    fun marksOrderRenameDeleteRestoreAndCounts() {
        val k = videoKey("a.mp4", 10)
        val p = store.addMark(k, "a.mp4", 10, 5_000, null, "")
        val r = store.addMark(k, "a.mp4", 10, 1_000, 3_000, "Sweep")
        assertEquals(listOf(r.id, p.id), store.marks(k).map { it.id })
        assertTrue(store.marks(k)[0].isPlay)
        store.rename(p.id, "Blitz")
        assertEquals("Blitz", store.marks(k).last().label)
        val gone = store.delete(p.id)!!
        store.restore(gone)
        assertEquals(2, store.marks(k).size)
        assertEquals(mapOf(k to 2), store.markCounts())
    }

    @Test
    fun resumePositionAndCascade() {
        val k = videoKey("a.mp4", 10)
        store.savePosition(k, "a.mp4", 10, 61_000)
        assertEquals(61_000L, store.position(k))
        store.addMark(k, "a.mp4", 10, 0, null, "")
        store.deleteVideo(k)
        assertTrue(store.marks(k).isEmpty())
        assertNull(store.position(k))
    }

    @Test
    fun versionBumpsOnWrite() {
        val before = store.version.value
        store.addMark(videoKey("a.mp4", 10), "a.mp4", 10, 0, null, "")
        assertTrue(store.version.value > before)
    }

    @Test
    fun recordSeenAndEmptyPruneDoNotBumpVersion() {
        val k = videoKey("a.mp4", 10)
        store.addMark(k, "a.mp4", 10, 0, null, "")
        val before = store.version.value
        store.recordSeen(setOf(k))
        assertEquals(before, store.version.value)
        assertEquals(0, store.prune(setOf(k), fullVisibility = true))
        assertEquals(before, store.version.value)
        t += MarkStore.GRACE_MS + 1
        assertEquals(1, store.prune(emptySet(), fullVisibility = true))
        assertTrue(store.version.value > before)
    }

    @Test
    fun pruneRespectsGraceAndVisibility() {
        val k = videoKey("a.mp4", 10)
        store.addMark(k, "a.mp4", 10, 0, null, "")
        store.recordSeen(setOf(k))
        t += MarkStore.GRACE_MS - 1
        assertEquals(0, store.prune(emptySet(), fullVisibility = true))
        t += 2
        assertEquals(0, store.prune(emptySet(), fullVisibility = false))
        assertEquals(1, store.prune(emptySet(), fullVisibility = true))
        assertTrue(store.marks(k).isEmpty())
    }

    @Test
    fun recordSeenRenewsGraceSoPruneSparesRecentlySeenVideo() {
        val k = videoKey("a.mp4", 10)
        store.addMark(k, "a.mp4", 10, 0, null, "")
        t += MarkStore.GRACE_MS - 1
        store.recordSeen(setOf(k))
        t += 2
        assertEquals(0, store.prune(emptySet(), fullVisibility = true))
        assertEquals(1, store.marks(k).size)
    }

    @Test
    fun pruneSparesStaleVideoThatIsStillVisible() {
        val k = videoKey("a.mp4", 10)
        store.addMark(k, "a.mp4", 10, 0, null, "")
        t += MarkStore.GRACE_MS + 1
        assertEquals(0, store.prune(setOf(k), fullVisibility = true))
        assertEquals(1, store.marks(k).size)
    }

    @Test
    fun orphanCountCountsInvisibleVideosWithMarks() {
        val a = videoKey("a.mp4", 10)
        val b = videoKey("b.mp4", 20)
        store.addMark(a, "a.mp4", 10, 0, null, "")
        store.addMark(b, "b.mp4", 20, 0, null, "")
        assertEquals(1, store.orphanCount(setOf(a)))
        assertEquals(0, store.orphanCount(setOf(a, b)))
    }
}
