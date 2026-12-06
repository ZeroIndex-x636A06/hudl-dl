package dev.caleb.hudlgrab.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAccessTest {
    @Test
    fun olderRowRules() {
        assertFalse(shouldShowOlderRow(28, MediaAccess.FULL, 3, false))
        assertFalse(shouldShowOlderRow(34, MediaAccess.FULL, 3, false))
        assertTrue(shouldShowOlderRow(34, MediaAccess.OWN_ONLY, 0, dismissed = false))
        assertFalse(shouldShowOlderRow(34, MediaAccess.OWN_ONLY, 0, dismissed = true))
        assertTrue(shouldShowOlderRow(34, MediaAccess.PARTIAL, 2, dismissed = true))
    }
}
