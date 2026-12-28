package dev.caleb.hudlgrab

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Thin Kotlin wrapper around the bundled ``hudlgrab_ytdlp`` module. Used only as an
 * automatic fallback when the native HLS/direct downloader can't finish the job.
 */
object YtDlpBridge {
    private const val TAG = "HudlGrab"
    private const val ENGINE = "yt-dlp"

    /** Java object handed to Python; Chaquopy lets Python call these methods directly. */
    class Sink(
        private val onTick: (Int?, String) -> Unit,
        private val cancelCheck: () -> Boolean,
    ) {
        @Suppress("unused")
        fun on_progress(percent: Int, detail: String) {
            onTick(if (percent < 0) null else percent, detail)
        }

        @Suppress("unused")
        fun is_cancelled(): Boolean = cancelCheck()
    }

    fun wheelDir(context: Context): File =
        File(context.applicationContext.filesDir, "ytdlp").apply { mkdirs() }

    private fun python(context: Context): Python {
        if (!Python.isStarted()) {
            removeDamagedFiles(context.applicationContext)
            Python.start(AndroidPlatform(context.applicationContext))
        }
        return Python.getInstance()
    }

    /**
     * A phone that loses power soon after Python first ran can keep its unpacked files as empty ones,
     * and Python then aborts the whole app. Without them (and Chaquopy's record of them) they are
     * unpacked again.
     */
    private fun removeDamagedFiles(app: Context) {
        val dir = File(app.filesDir, "chaquopy")
        val damaged = dir.walk().any { it.isFile && it.length() == 0L && it.extension in setOf("imy", "so", "pem") }
        if (!damaged) return
        Log.w(TAG, "Unpacking damaged Python files again")
        dir.deleteRecursively()
        app.getSharedPreferences("chaquopy", Context.MODE_PRIVATE).edit(commit = true) { clear() }
    }

    /** Version of the yt-dlp that would actually run right now (wheel override wins). */
    fun version(context: Context): String? = runCatching {
        python(context)
            .getModule("hudlgrab_ytdlp")
            .callAttr("version", wheelDir(context).absolutePath)
            .toString()
            .takeIf { it.isNotBlank() && it != "None" }
    }.getOrNull()

    suspend fun download(
        context: Context,
        workDir: File,
        request: DownloadRequest,
        onProgress: (Progress) -> Unit,
        cancelCheck: () -> Boolean,
    ): DownloadOutcome? = withContext(Dispatchers.IO) {
        val headers = LinkedHashMap<String, String>()
        request.headers.forEach { (k, v) -> headers[k] = v }
        NetFactory.cookiesFor(request.url)?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        headers.putIfAbsent("User-Agent", userAgentForWebView())

        // A fresh directory per run, so the "newest file" fallback in Python can
        // never pick up a leftover from an earlier download.
        val outDir = File(workDir, "ytdlp")
        outDir.deleteRecursively()
        outDir.mkdirs()
        val sink = Sink({ percent, detail ->
            onProgress(Progress("yt-dlp", percent, detail))
        }, cancelCheck)

        try {
            val result = python(context)
                .getModule("hudlgrab_ytdlp")
                .callAttr(
                    "download",
                    wheelDir(context).absolutePath,
                    request.url,
                    outDir.absolutePath,
                    request.pageUrl,
                    JSONObject(headers as Map<*, *>).toString(),
                    sink,
                )
                .toString()

            val files = result.lines().map { File(it.trim()) }
                .filter { it.path.isNotBlank() && it.isFile && it.length() > 0 }
            val outcome = when (files.size) {
                0 -> null
                1 -> files[0].moveTo(workDir).let { DownloadOutcome(it, mimeFor(it), request.title, ENGINE) }
                // Best video-only + best audio-only: merge on-device (yt-dlp has no ffmpeg here).
                else -> {
                    onProgress(Progress("Converting", 0, "Merging video + audio", Stage.CONVERT))
                    val merged = File(workDir, "ytdlp_${System.currentTimeMillis()}.mp4")
                    val ok = TsRemuxer.remux(files, merged) { pct ->
                        onProgress(Progress("Converting", pct, "Merging video + audio", Stage.CONVERT))
                    }
                    if (ok) {
                        DownloadOutcome(merged, "video/mp4", request.title, ENGINE)
                    } else {
                        Log.w(TAG, "Could not merge yt-dlp formats ${files.map { it.name }}; keeping video only")
                        files[0].moveTo(workDir).let {
                            DownloadOutcome(it, mimeFor(it), request.title, ENGINE,
                                note = "Audio couldn't be merged; saved video only.")
                        }
                    }
                }
            }
            outcome
        } finally {
            outDir.deleteRecursively()
        }
    }

    private fun File.moveTo(dir: File): File {
        val target = File(dir, "ytdlp_${System.currentTimeMillis()}.$extension")
        if (!renameTo(target)) {
            copyTo(target, overwrite = true)
            delete()
        }
        return target
    }

    private fun mimeFor(file: File): String = when (file.extension.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "ts" -> "video/mp2t"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        else -> "video/mp4"
    }
}
