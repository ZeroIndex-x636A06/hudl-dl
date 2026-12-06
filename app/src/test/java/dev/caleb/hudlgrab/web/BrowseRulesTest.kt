package dev.caleb.hudlgrab.web

import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.StreamKind
import dev.caleb.hudlgrab.StreamRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseRulesTest {
    private fun s(
        url: String = "https://cdn.example.com/a/master.m3u8",
        page: String,
        at: Long,
    ) = FoundStream(url = url, kind = StreamKind.HLS, pageUrl = page, pageTitle = "Clip", foundAt = at)

    @Test fun streamsForPageMatchesFullUrlNewestFirst() {
        val page = "https://www.hudl.com/video/3/1/a?clip=2#t"
        val older = s(page = page, at = 1)
        val newer = s(page = page, at = 2)
        val other = s(page = "https://www.hudl.com/home", at = 3)
        assertEquals(listOf(newer, older), BrowseRules.streamsForPage(listOf(older, other, newer), page))
        // query differs
        assertTrue(BrowseRules.streamsForPage(listOf(older), "https://www.hudl.com/video/3/1/a?clip=3#t").isEmpty())
        // fragment differs
        assertTrue(BrowseRules.streamsForPage(listOf(older), "https://www.hudl.com/video/3/1/a?clip=2").isEmpty())
    }

    @Test fun pastedAndSharedLinksNeverShowOnABrowsedPage() {
        val home = "https://www.hudl.com/home"
        val pasted = FoundStream(url = "https://cdn.example.com/p.m3u8", kind = StreamKind.HLS, pageUrl = home, pageTitle = "Pasted link", source = "paste")
        val shared = pasted.copy(pageTitle = "Shared link", source = "intent")
        assertTrue(BrowseRules.streamsForPage(listOf(pasted, shared), home).isEmpty())
        assertTrue(BrowseRules.barState(listOf(pasted, shared), home, emptySet(), false) is BrowseBar.Idle)
    }

    @Test fun cleanTitleDropsGenericTitles() {
        assertEquals("Atkinson County vs Jeff Davis", BrowseRules.cleanTitle("Atkinson County vs Jeff Davis | Hudl"))
        assertEquals("Atkinson County vs Jeff Davis", BrowseRules.cleanTitle("Atkinson County vs Jeff Davis - Hudl"))
        assertEquals(null, BrowseRules.cleanTitle(""))
        assertEquals(null, BrowseRules.cleanTitle("Hudl"))
        assertEquals(null, BrowseRules.cleanTitle("app.hudl.com/watch/abc"))
        assertEquals(null, BrowseRules.cleanTitle("https://app.hudl.com/watch"))
    }

    @Test fun displayTitleNeverShowsGenericFileNames() {
        val page = "https://app.hudl.com/watch/1"
        val untitled = FoundStream(url = "https://vc.hudl.com/x/video.ondemand.m3u8?t=1", kind = StreamKind.HLS, pageUrl = page, pageTitle = "Hudl")
        assertEquals("Hudl video", BrowseRules.displayTitle(untitled))
        assertEquals("game1", BrowseRules.displayTitle(untitled.copy(url = "https://cdn.example.com/game1.mp4")))
        assertEquals("Game", BrowseRules.displayTitle(untitled.copy(pageTitle = "Game | Hudl")))
    }

    @Test fun titleArrivingAfterCaptureRetitlesThatPagesStreams() {
        StreamRepo.clear()
        val page = "https://app.hudl.com/watch/1"
        val other = "https://app.hudl.com/watch/2"
        StreamRepo.add(FoundStream(url = "https://vc.hudl.com/a/video.ondemand.m3u8", kind = StreamKind.HLS, pageUrl = page, pageTitle = ""))
        StreamRepo.add(FoundStream(url = "https://vc.hudl.com/b/video.ondemand.m3u8", kind = StreamKind.HLS, pageUrl = other, pageTitle = "Other game"))
        StreamRepo.add(FoundStream(url = "https://cdn.example.com/p.m3u8", kind = StreamKind.HLS, pageUrl = page, pageTitle = "Pasted link", source = "paste"))

        StreamRepo.retitle(page, "Hudl") // generic: ignored
        assertEquals("Hudl video", (BrowseRules.barState(StreamRepo.items.value, page, emptySet(), false) as BrowseBar.Ready).title)

        StreamRepo.retitle(page, "Atkinson County vs Jeff Davis | Hudl")
        assertEquals("Atkinson County vs Jeff Davis", (BrowseRules.barState(StreamRepo.items.value, page, emptySet(), false) as BrowseBar.Ready).title)
        assertEquals("Other game", StreamRepo.items.value.first { it.pageUrl == other }.pageTitle)
        assertEquals("Pasted link", StreamRepo.items.value.first { it.source == "paste" }.pageTitle)

        // A re-capture on the same page with no title keeps the good one.
        StreamRepo.add(FoundStream(url = "https://vc.hudl.com/a/video.ondemand.m3u8?t=2", kind = StreamKind.HLS, pageUrl = page, pageTitle = ""))
        assertEquals("Atkinson County vs Jeff Davis | Hudl", StreamRepo.items.value.first { it.pageUrl == page && it.source != "paste" }.pageTitle)
        StreamRepo.clear()
    }

    @Test fun looksLikeVideoPageUsesPathOnly() {
        assertTrue(BrowseRules.looksLikeVideoPage("https://www.hudl.com/video/3/1/a"))
        assertTrue(BrowseRules.looksLikeVideoPage("https://www.hudl.com/watch?v=1"))
        assertFalse(BrowseRules.looksLikeVideoPage("https://www.hudl.com/home"))
    }

    @Test fun signInPages() {
        assertTrue(BrowseRules.isSignInPage("https://identity.hudl.com/u/login?state=x"))
        assertTrue(BrowseRules.isSignInPage("https://www.hudl.com/login"))
        assertTrue(BrowseRules.isSignInPage("https://accounts.google.com/o/oauth2/auth"))
        assertTrue(BrowseRules.isSignInPage("https://appleid.apple.com/auth/authorize"))
        assertFalse(BrowseRules.isSignInPage("https://www.hudl.com/home"))
    }

    @Test fun signedInLanding() {
        assertTrue(BrowseRules.isSignedInLanding("https://www.hudl.com/home"))
        for (u in listOf(
            "about:blank",
            "data:text/html,x",
            "",
            "https://accounts.google.com/o/oauth2",
            "https://identity.hudl.com/u/login",
            "https://evilhudl.com/home",
        )) {
            assertFalse(u, BrowseRules.isSignedInLanding(u))
        }
    }

    @Test fun addressLabel() {
        assertEquals("hudl.com / video", BrowseRules.addressLabel("https://www.hudl.com/video/3/1/a"))
        assertEquals("hudl.com", BrowseRules.addressLabel("https://www.hudl.com/"))
    }

    @Test fun barStateIdleAndReady() {
        assertEquals(
            BrowseBar.Idle("Press play to enable download"),
            BrowseRules.barState(emptyList(), "https://www.hudl.com/video/1", emptySet(), false),
        )
        assertEquals(
            BrowseBar.Idle("Open a video to download."),
            BrowseRules.barState(emptyList(), "https://www.hudl.com/home", emptySet(), false),
        )
        val st = s(page = "https://www.hudl.com/video/1", at = 5)
        assertEquals(
            DownloadAction.ADD_TO_QUEUE,
            (BrowseRules.barState(listOf(st), st.pageUrl, emptySet(), downloading = true) as BrowseBar.Ready).action,
        )
        assertEquals(
            DownloadAction.DOWNLOAD,
            (BrowseRules.barState(listOf(st), st.pageUrl, emptySet(), downloading = false) as BrowseBar.Ready).action,
        )
        assertEquals(
            DownloadAction.QUEUED,
            (BrowseRules.barState(listOf(st), st.pageUrl, setOf(StreamRepo.keyOf(st.url)), true) as BrowseBar.Ready).action,
        )
    }
}
