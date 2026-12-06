package dev.caleb.hudlgrab.web

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureRulesTest {
    @Test
    fun keepsOnlyReplayableHeadersLowercased() {
        assertEquals(
            mapOf("cookie" to "a", "referer" to "r", "x-hudl" to "1"),
            CaptureRules.normalizeHeaders(mapOf("Cookie" to "a", "Referer" to "r", "X-Hudl" to "1", "Accept" to "*/*")),
        )
    }
}
