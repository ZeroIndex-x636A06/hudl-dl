package dev.caleb.hudlgrab

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaSaver {
    data class Saved(val uri: Uri, val displayPath: String)

    /** [onProgress] gets 0-100 about twice a second while the bytes are copied. */
    fun save(
        context: Context,
        src: File,
        baseName: String,
        mime: String,
        toDownloads: Boolean,
        onProgress: ((Int) -> Unit)? = null,
    ): Saved {
        val ext = when {
            mime == "video/mp2t" -> "ts"
            mime == "video/webm" -> "webm"
            mime == "video/x-matroska" -> "mkv"
            mime == "video/quicktime" -> "mov"
            src.extension.equals("mp4", true) -> "mp4"
            else -> src.extension.ifBlank { "mp4" }.lowercase()
        }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())
        val name = "${sanitize(baseName)} $stamp.$ext"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveModern(context, src, name, mime, toDownloads, onProgress)
        } else {
            saveLegacy(context, src, name, mime, toDownloads, onProgress)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveModern(
        context: Context,
        src: File,
        name: String,
        mime: String,
        toDownloads: Boolean,
        onProgress: ((Int) -> Unit)?,
    ): Saved {
        val resolver = context.contentResolver
        val collection = if (toDownloads) {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relPath = (if (toDownloads) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_MOVIES) + "/" + SaveFolders.DIR_NAME
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("MediaStore refused to create the file")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Could not open output stream")
            out.use { dst -> copy(src, dst, onProgress) }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
        return Saved(uri, "$relPath/$name")
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(
        context: Context,
        src: File,
        name: String,
        mime: String,
        toDownloads: Boolean,
        onProgress: ((Int) -> Unit)?,
    ): Saved {
        val base = if (toDownloads) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_MOVIES
        val dir = File(Environment.getExternalStoragePublicDirectory(base), SaveFolders.DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Could not create ${dir.absolutePath}")
        var target = File(dir, name)
        if (target.exists()) {
            val stem = name.substringBeforeLast('.')
            val ext = name.substringAfterLast('.')
            var n = 1
            while (target.exists()) target = File(dir, "$stem ($n).$ext").also { n++ }
        }
        target.outputStream().use { copy(src, it, onProgress) }
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
        // file:// URIs can't be handed to other apps (FileUriExposedException), so the
        // Open/Play actions get a FileProvider URI instead.
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        return Saved(uri, target.absolutePath)
    }

    private fun copy(src: File, dst: java.io.OutputStream, onProgress: ((Int) -> Unit)?) {
        val total = src.length().coerceAtLeast(1L)
        val buf = ByteArray(1 shl 20)
        var copied = 0L
        var lastReport = 0L
        src.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                dst.write(buf, 0, n)
                copied += n
                val now = System.currentTimeMillis()
                if (onProgress != null && now - lastReport >= 500) {
                    lastReport = now
                    onProgress((copied * 100 / total).toInt().coerceIn(0, 99))
                }
            }
        }
    }

    private fun sanitize(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        val limited = if (cleaned.length > 80) cleaned.substring(0, 80).trim() else cleaned
        return limited.ifBlank { "Hudl video" }
    }
}
