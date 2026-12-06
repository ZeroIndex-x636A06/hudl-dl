package dev.caleb.hudlgrab

import android.webkit.CookieManager
import java.net.URI

/**
 * Builds a [Net] that replays the browser's auth context for a captured stream:
 * captured request headers first, then a per-host CookieManager lookup. This is the
 * whole reason no cookie export/import step is ever needed.
 */
object NetFactory {
    fun forStream(stream: FoundStream, url: String): Net {
        val manifestHost = runCatching { URI(url).host }.getOrNull()
        val capturedCookie = stream.headers["cookie"]
        val cookieProvider: (String) -> String? = { target ->
            val jar = runCatching { CookieManager.getInstance().getCookie(target) }.getOrNull()
            when {
                !jar.isNullOrBlank() -> jar
                hostOf(target) == manifestHost -> capturedCookie
                else -> null
            }
        }
        return Net(
            userAgent = userAgentForWebView(),
            referer = stream.pageUrl.takeIf { it.startsWith("http") },
            origin = originOf(stream.pageUrl),
            captured = stream.headers,
            cookieProvider = cookieProvider,
        )
    }

    fun originOf(pageUrl: String): String? = runCatching {
        val u = URI(pageUrl)
        if (u.host == null) null else "${u.scheme}://${u.host}"
    }.getOrNull()

    fun cookiesFor(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()
}
