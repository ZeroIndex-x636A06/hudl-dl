package dev.caleb.hudlgrab.web

import dev.caleb.hudlgrab.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasteRulesTest {
    @Test fun parseDirectStreamTrimsAndClassifies() {
        assertEquals(
            PasteAction.Download("https://x.cloudfront.net/a/master.m3u8?sig=1", StreamKind.HLS),
            PasteRules.parse("  https://x.cloudfront.net/a/master.m3u8?sig=1 "),
        )
    }

    @Test fun parsePageLinkOpens() {
        assertEquals(PasteAction.Open("https://www.hudl.com/video/1/2/3"), PasteRules.parse("https://www.hudl.com/video/1/2/3"))
    }

    @Test fun parseRejectsIncompleteLink() {
        assertEquals(PasteAction.Invalid, PasteRules.parse("hudl.com/video"))
    }

    @Test fun clipboardUrlFindsFirstWebToken() {
        assertEquals(
            "https://www.hudl.com/video/1/2/3",
            PasteRules.clipboardUrl("watch this https://www.hudl.com/video/1/2/3 lol"),
        )
        assertNull(PasteRules.clipboardUrl("no link here"))
        assertNull(PasteRules.clipboardUrl(null))
    }
}
