package dev.caleb.hudlgrab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class UpdateChecker(private val prefs: Prefs) {

    data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val size: Long,
        val digest: String?,
    )

    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val repo = prefs.updateRepo.trim()
        if (repo.isBlank()) return@withContext null
        val base = prefs.updateApiBase?.trim()?.trimEnd('/') ?: "https://api.github.com"
        val url = "$base/repos/$repo/releases/latest"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "HudlGrab/${BuildConfig.VERSION_NAME}")
            prefs.updateToken?.takeIf { it.isNotBlank() }?.let {
                setRequestProperty("Authorization", "Bearer $it")
            }
        }
        try {
            val code = conn.responseCode
            if (code == 404) return@withContext null
            if (code !in 200..299) throw IOException("Update server returned HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parseRelease(JSONObject(body))
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRelease(json: JSONObject): Release? {
        val version = json.optString("tag_name").removePrefix("v").trim()
        if (version.isBlank()) return null
        val notes = json.optString("body").orEmpty()
        val assets = json.optJSONArray("assets") ?: return null
        var apkUrl: String? = null
        var size = 0L
        var digest: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() } ?: continue
                size = asset.optLong("size")
                digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                break
            }
        }
        return apkUrl?.let { Release(version, notes, it, size, digest) }
    }

    companion object {
        fun isNewer(remote: String, current: String): Boolean {
            val a = parse(remote)
            val b = parse(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        private fun parse(v: String): List<Int> =
            v.trim().removePrefix("v").substringBefore('-').split('.')
                .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    }
}
