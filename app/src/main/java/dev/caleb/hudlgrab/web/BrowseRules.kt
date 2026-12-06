package dev.caleb.hudlgrab.web

import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.StreamRepo
import java.net.URI

/** Pure rules for the Browse screen: which streams belong to a page, and what the download bar shows. */
object BrowseRules {
    val VIDEO_PATH_PATTERNS = listOf("/video/", "/watch", "/events/", "/highlights/")

    /** Sources whose pageUrl is only a download Referer, not a page that was browsed. */
    val NOT_BROWSED = setOf("paste", "intent")

    /** Streams captured on exactly this page (path, query and fragment), newest first. Pasted and shared links never belong to a page. */
    fun streamsForPage(items: List<FoundStream>, currentUrl: String): List<FoundStream> =
        items.filter { it.pageUrl == currentUrl && it.source !in NOT_BROWSED }.sortedByDescending { it.foundAt }

    fun looksLikeVideoPage(url: String): Boolean {
        val path = uriOf(url)?.path?.lowercase() ?: return false
        return VIDEO_PATH_PATTERNS.any { path.startsWith(it) }
    }

    fun isSignInPage(url: String): Boolean {
        val uri = uriOf(url) ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "accounts.google.com" || host == "appleid.apple.com") return true
        if (host.startsWith("identity.") && host.endsWith(".hudl.com")) return true
        if (!isHudlHost(host)) return false
        val path = uri.path?.lowercase().orEmpty()
        return SIGN_IN_PATHS.any { path.startsWith(it) }
    }

    fun isSignedInLanding(url: String): Boolean {
        val uri = uriOf(url) ?: return false
        if (uri.scheme?.lowercase() != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return isHudlHost(host) && !isSignInPage(url)
    }

    /** Short address for the bar: "hudl.com / video", or just "hudl.com" at the root. */
    fun addressLabel(url: String): String {
        val uri = uriOf(url) ?: return url
        val host = uri.host.orEmpty().removePrefix("www.")
        if (host.isBlank()) return url
        val first = uri.path.orEmpty().trim('/').substringBefore('/')
        return if (first.isBlank()) host else "$host / $first"
    }

    /** File names that say nothing about the video (Hudl's playlists are all "video.ondemand.m3u8"). */
    private val GENERIC_NAMES = setOf("master", "index", "playlist", "manifest", "video", "video.ondemand", "video.ondemand.aligned")

    /**
     * The page title without Hudl's suffix, or null when it says nothing about the video: blank, just
     * "Hudl", or the URL WebView reports before the page sets a title.
     */
    fun cleanTitle(raw: String): String? {
        val t = raw.replace(Regex("\\s*[|\\-•–—]\\s*Hudl\\s*$", RegexOption.IGNORE_CASE), "").trim()
        if (t.length <= 2 || t.equals("Hudl", true)) return null
        if (t.contains("://") || (' ' !in t && ('/' in t || '.' in t))) return null
        return t
    }

    fun displayTitle(stream: FoundStream): String {
        cleanTitle(stream.pageTitle)?.let { return it }
        val f = stream.fileName.substringBeforeLast('.').trim()
        return if (f.isBlank() || f.lowercase() in GENERIC_NAMES) "Hudl video" else f
    }

    fun barState(
        items: List<FoundStream>,
        currentUrl: String,
        busyKeys: Set<String>,
        downloading: Boolean,
    ): BrowseBar {
        val streams = streamsForPage(items, currentUrl)
        if (streams.isEmpty()) {
            val hint = if (looksLikeVideoPage(currentUrl)) "Press play to enable download" else "Open a video to download."
            return BrowseBar.Idle(hint)
        }
        val newest = streams.first()
        val action = when {
            StreamRepo.keyOf(newest.url) in busyKeys -> DownloadAction.QUEUED
            downloading -> DownloadAction.ADD_TO_QUEUE
            else -> DownloadAction.DOWNLOAD
        }
        return BrowseBar.Ready(streams, displayTitle(newest), action)
    }

    private val SIGN_IN_PATHS = listOf("/login", "/signin", "/sso", "/oauth")

    private fun isHudlHost(host: String) = host == "hudl.com" || host.endsWith(".hudl.com")

    private fun uriOf(url: String): URI? = runCatching { URI(url) }.getOrNull()
}

sealed interface BrowseBar {
    data class Idle(val hint: String) : BrowseBar
    data class Ready(val streams: List<FoundStream>, val title: String, val action: DownloadAction) : BrowseBar
}

enum class DownloadAction { DOWNLOAD, ADD_TO_QUEUE, QUEUED }
