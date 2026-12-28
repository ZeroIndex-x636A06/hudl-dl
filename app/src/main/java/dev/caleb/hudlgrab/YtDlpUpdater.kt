package dev.caleb.hudlgrab

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Keeps the embedded yt-dlp current without shipping a new APK: checks PyPI once a
 * day, downloads the pure-Python wheel into app storage, and lets the Python module
 * put it ahead of the bundled copy on ``sys.path``.
 */
object YtDlpUpdater {

    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val PYPI_JSON = "https://pypi.org/pypi/yt-dlp/json"

    data class Info(
        val version: String,
        val filename: String,
        val url: String,
        val size: Long,
        val sha256: String?,
    )

    /**
     * Returns the version now in use, or null if it can't be read or no check was due.
     * Never throws: an offline check just keeps the bundled version.
     */
    suspend fun ensureLatest(context: Context, prefs: Prefs, force: Boolean = false): String? =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!force && now - prefs.ytdlpCheckedAt in 0 until CHECK_INTERVAL_MS) return@withContext null
            prefs.ytdlpCheckedAt = now
            // This runs at launch, so it must not start Python: that is slow, and wasted on the
            // many sessions that never need the fallback engine.
            val current = installedVersion(context, prefs)

            val info = runCatching { fetchInfo() }.getOrNull() ?: return@withContext current
            if (current != null && !UpdateChecker.isNewer(info.version, current)) {
                return@withContext current
            }

            val dir = YtDlpBridge.wheelDir(context)
            val target = File(dir, info.filename)
            var ok = target.exists() && (info.size <= 0 || target.length() == info.size)
            if (ok && info.sha256 != null) {
                ok = runCatching { sha256(target).equals(info.sha256, ignoreCase = true) }.getOrDefault(false)
            }

            if (!ok) {
                val part = File(dir, info.filename + ".part")
                try {
                    part.delete()
                    download(info, part)
                    if (info.sha256 != null &&
                        !sha256(part).equals(info.sha256, ignoreCase = true)
                    ) {
                        throw IOException("yt-dlp update checksum mismatch")
                    }
                    target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                } catch (_: Throwable) {
                    part.delete()
                    target.delete()
                    return@withContext current
                }
            }

            // Keep only the active wheel so Python doesn't accidentally pick an old one.
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".whl") && it.name != target.name }
                ?.forEach { runCatching { it.delete() } }

            prefs.ytdlpWheelVersion = info.version
            info.version
        }

    /** The downloaded wheel's version, else the bundled one, read from its package folder's name. */
    private fun installedVersion(context: Context, prefs: Prefs): String? {
        prefs.ytdlpWheelVersion?.let { v ->
            val wheels = YtDlpBridge.wheelDir(context).list().orEmpty()
            if (wheels.any { it.startsWith("yt_dlp-") && it.endsWith(".whl") }) return v
        }
        return runCatching {
            ZipInputStream(context.assets.open("chaquopy/requirements-common.imy").buffered(1 shl 16)).use { zip ->
                generateSequence { zip.nextEntry }.firstNotNullOfOrNull { BUNDLED.find(it.name)?.groupValues?.get(1) }
            }
        }.getOrNull()
    }

    private val BUNDLED = Regex("^yt_dlp-([^/]+)\\.dist-info/")

    private fun fetchInfo(): Info {
        val conn = (URL(PYPI_JSON).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Hudl-dl/${BuildConfig.VERSION_NAME}")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IOException("PyPI returned HTTP ${conn.responseCode}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val version = json.getJSONObject("info").optString("version").trim()
            if (version.isBlank()) throw IOException("PyPI response had no version")

            val urls = json.optJSONArray("urls") ?: throw IOException("PyPI response had no files")
            for (i in 0 until urls.length()) {
                val f = urls.getJSONObject(i)
                if (!f.optString("packagetype").equals("bdist_wheel", true)) continue
                val name = f.optString("filename")
                if (!name.startsWith("yt_dlp-") || !name.endsWith("-py3-none-any.whl")) continue
                val url = f.optString("url").takeIf { it.isNotBlank() } ?: continue
                val size = f.optLong("size")
                val sha = f.optJSONObject("digests")?.optString("sha256")
                    ?.takeIf { it.isNotBlank() }
                return Info(version, name, url, size, sha)
            }
            throw IOException("PyPI has no universal yt-dlp wheel")
        } finally {
            conn.disconnect()
        }
    }

    private fun download(info: Info, target: File) {
        val conn = (URL(info.url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "Hudl-dl/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IOException("Wheel download failed with HTTP ${conn.responseCode}")
            }
            conn.inputStream.use { input ->
                FileOutputStream(target).buffered(1 shl 20).use { out ->
                    input.copyTo(out, 256 * 1024)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
