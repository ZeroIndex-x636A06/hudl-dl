package dev.caleb.hudlgrab.ui

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoutesTest {
    @Test fun playerKeyIsOneEncodedSegment() {
        for (key in listOf("Game 1 2026-12-06 19.30.00.mp4|123", "a|b#c?d%e&f.mp4|9", "Ünïcödé.mp4|1")) {
            val route = Routes.player(key)
            assertFalse(route.drop("player/".length).contains('/'))
            assertEquals(key, Uri.decode(route.removePrefix("player/")))
        }
    }

    @Test fun browseRoute() {
        assertEquals("browse", Routes.browse())
        val url = "https://www.hudl.com/video/1?a=b&c=d"
        assertEquals(url, Uri.decode(Routes.browse(url).removePrefix("browse?url=")))
    }
}
