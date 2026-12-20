package dev.caleb.hudlgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

class DownloadErrorsTest {
    @Test
    fun expiredLinkOnlyForQueuedWithoutData() {
        assertEquals("Link expired — reopen the video and tap Download again.", DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = true, sawData = false))
        assertTrue(DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = false, sawData = false).startsWith("Hudl refused the stream (HTTP 403)"))
        assertTrue(DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = true, sawData = true).startsWith("Hudl refused"))
    }

    /** What the engines actually throw: the HTTP error wrapped twice. */
    @Test
    fun wrappedHttpErrorIsStillRecognised() {
        val segment = IOException("Segment 1 failed: HTTP 403 for https://vc.hudl.com/a/b.ts?Policy=abc&Signature=xyz", HttpStatusException(403, "https://vc.hudl.com/a/b.ts?Policy=abc"))
        val native = IOException("Native download failed: ${segment.message}. The yt-dlp fallback could not finish either.", segment)
        val e = DownloadErrors.describe(native, wasQueued = false, sawData = false)
        assertEquals(ErrorKind.EXPIRED, e.kind)
        assertTrue(e.message.startsWith("Hudl refused the stream (HTTP 403)"))
        assertFalse("details must not leak signed query strings", e.details.contains("Signature") || e.details.contains("Policy"))
        assertTrue(e.details.contains("https://vc.hudl.com/a/b.ts?…"))
    }

    @Test
    fun diskFullIsAStorageError() {
        val full = IOException("Segment write failed", IOException("write failed: ENOSPC (No space left on device)"))
        assertTrue(DownloadErrors.isStorage(full))
        val e = DownloadErrors.describe(full, wasQueued = false, sawData = true)
        assertEquals(ErrorKind.STORAGE, e.kind)
        assertTrue(e.message.contains("ran out of storage"))
    }

    @Test
    fun preflightStorageMessageNamesBothSizes() {
        val e = DownloadErrors.describe(InsufficientStorageException(12_000_000_000, 3_100_000_000), wasQueued = false, sawData = false)
        assertEquals(ErrorKind.STORAGE, e.kind)
        assertTrue(e.message, e.message.contains("12.00 GB") && e.message.contains("3.10 GB"))
    }

    @Test
    fun networkErrorsThroughWrappers() {
        val e = DownloadErrors.describe(IOException("Segment 4 failed: x", UnknownHostException("vc.hudl.com")), wasQueued = false, sawData = true)
        assertEquals(ErrorKind.NETWORK, e.kind)
        assertFalse(DownloadErrors.isStorage(UnknownHostException("x")))
    }

    /** The film was deleted from under the app (low storage) between download and save. */
    @Test
    fun missingWorkFileIsAStorageError() {
        val e = DownloadErrors.describe(WorkFileMissingException(java.io.File("/x/ytdlp_1.mp4")), wasQueued = false, sawData = true)
        assertEquals(ErrorKind.STORAGE, e.kind)
        assertEquals("Your phone deleted the downloaded film to free up space before it could be saved. Free up space, then tap Retry.", e.message)
        assertTrue(DownloadErrors.isStorage(WorkFileMissingException(java.io.File("/x/a.mp4"))))
    }
}
