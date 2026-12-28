package dev.caleb.hudlgrab

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class HttpStatusException(val code: Int, val target: String) :
    IOException("HTTP $code for $target")

class Response(val code: Int, val bytes: ByteArray, val contentType: String?)

/**
 * HTTP helper that replays the exact auth context the WebView used:
 * captured request headers (Cookie / Referer / Origin / Authorization), then
 * a live CookieManager lookup per host as a fallback.
 */
class Net(
    private val userAgent: String,
    private val referer: String?,
    private val origin: String?,
    private val captured: Map<String, String> = emptyMap(),
    private val cookieProvider: (String) -> String? = { null },
) {
    private fun picked(key: String): String? = captured[key] ?: captured[key.lowercase()]

    fun open(url: String, range: String? = null): HttpURLConnection {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IOException("Unsupported URL scheme: $url")
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 20_000
        conn.readTimeout = 45_000
        conn.setRequestProperty("User-Agent", picked("user-agent") ?: userAgent)
        (picked("referer") ?: referer)?.takeIf { it.isNotBlank() }?.let {
            conn.setRequestProperty("Referer", it)
        }
        (picked("origin") ?: origin)?.takeIf { it.isNotBlank() }?.let {
            conn.setRequestProperty("Origin", it)
        }
        picked("authorization")?.let { conn.setRequestProperty("Authorization", it) }
        captured.forEach { (k, v) -> if (k.lowercase().startsWith("x-")) conn.setRequestProperty(k, v) }
        val cookie = cookieProvider(url)?.takeIf { it.isNotBlank() } ?: picked("cookie")
        if (!cookie.isNullOrBlank()) conn.setRequestProperty("Cookie", cookie)
        range?.let { conn.setRequestProperty("Range", it) }
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Encoding", "identity")
        return conn
    }

    fun read(url: String, range: String? = null, maxBytes: Int = 64 * 1024 * 1024): Response {
        val conn = open(url, range)
        try {
            val code = conn.responseCode
            val stream: InputStream = if (code in 200..299) conn.inputStream else conn.errorStream ?: ByteArrayInputStream(ByteArray(0))
            val bytes = stream.use { readAll(it, conn.contentLength, maxBytes) }
            if (code !in 200..299) throw HttpStatusException(code, url)
            return Response(code, bytes, conn.contentType)
        } finally {
            conn.disconnect()
        }
    }

    fun text(url: String): String = read(url, maxBytes = 16 * 1024 * 1024).bytes.toString(Charsets.UTF_8)

    private fun readAll(input: InputStream, length: Int, maxBytes: Int): ByteArray {
        if (length > maxBytes) throw IOException("Response larger than expected (${maxBytes} bytes)")
        if (length > 0) {
            // Segments are megabytes each: fill one buffer rather than growing and copying it.
            val bytes = ByteArray(length)
            var n = 0
            while (n < length) {
                val r = input.read(bytes, n, length - n)
                if (r < 0) break
                n += r
            }
            return if (n == length) bytes else bytes.copyOf(n)
        }
        val out = ByteArrayOutputStream(64 * 1024)
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IOException("Response larger than expected (${maxBytes} bytes)")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

fun userAgentForWebView(): String =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"
