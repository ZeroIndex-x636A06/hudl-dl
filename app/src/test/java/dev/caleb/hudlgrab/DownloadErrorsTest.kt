package dev.caleb.hudlgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadErrorsTest {
    @Test
    fun expiredLinkOnlyForQueuedWithoutData() {
        assertEquals("Link expired — reopen the video and tap Download again.", DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = true, sawData = false))
        assertTrue(DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = false, sawData = false).startsWith("Hudl refused the stream (HTTP 403)"))
        assertTrue(DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = true, sawData = true).startsWith("Hudl refused"))
    }
}
