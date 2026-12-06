package dev.caleb.hudlgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveFoldersTest {
    @Test fun allListsCurrentThenLegacy() {
        assertEquals(listOf("Movies/Hudl-dl/", "Download/Hudl-dl/", "Movies/HudlGrab/", "Download/HudlGrab/"), SaveFolders.ALL)
    }
    @Test fun everyFolderEndsWithSlash() { assertTrue(SaveFolders.ALL.all { it.endsWith("/") }) }
}
