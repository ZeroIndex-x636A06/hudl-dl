package dev.caleb.hudlgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadQueueTest {
    private fun item(key: String) = QueueItem(
        key = key,
        stream = FoundStream(url = "https://x/$key.m3u8", kind = StreamKind.HLS, pageUrl = "https://p", pageTitle = key),
        url = "https://x/$key.m3u8",
        title = key,
        forceYtDlp = false,
        queued = false,
    )

    @Test
    fun fifoRunWithPositions() {
        val q = DownloadQueue()
        assertEquals(Enqueue.Started, q.enqueue(item("a")))
        assertEquals(Enqueue.Queued(1), q.enqueue(item("b")))
        assertEquals(Enqueue.Queued(2), q.enqueue(item("c")))
        assertEquals(Enqueue.Duplicate, q.enqueue(item("a")))
        assertEquals(Enqueue.Duplicate, q.enqueue(item("b")))
        assertEquals(1 to 3, q.position to q.total)
        assertTrue(q.remove("b")); assertFalse(q.remove("a"))
        assertEquals("c", q.advance()?.key); assertTrue(q.current!!.queued)
        assertEquals(2 to 2, q.position to q.total)
        assertNull(q.advance()); assertNull(q.current)
        assertEquals(Enqueue.Started, q.enqueue(item("d"))); assertEquals(1 to 1, q.position to q.total)
    }
}
