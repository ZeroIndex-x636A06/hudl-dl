package dev.caleb.hudlgrab

import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Thrown before or during a download when the phone can't hold the film. */
class InsufficientStorageException(val neededBytes: Long, val freeBytes: Long) :
    IOException("Not enough storage: need ${Fmt.bytes(neededBytes)}, have ${Fmt.bytes(freeBytes)}")

/**
 * The downloaded film vanished before it could be saved. Android deletes files in an app's
 * cache when storage runs low, which is why work files no longer live there.
 */
class WorkFileMissingException(file: File) :
    IOException("The downloaded film was removed before it could be saved (${file.name}).")

/** What kind of failure it was, so the error card can offer the right fix. */
enum class ErrorKind { STORAGE, EXPIRED, NETWORK, OTHER }

data class DownloadError(val kind: ErrorKind, val message: String, val details: String)

object StorageCheck {
    private const val MARGIN = 300L * 1_000_000

    /**
     * A film briefly needs room for two copies: the downloaded stream plus the converted MP4,
     * then the MP4 plus the copy saved to Movies. Throws when [dir] can't hold that.
     */
    fun ensureRoomFor(dir: File, filmBytes: Long) {
        if (filmBytes <= 0) return
        val needed = filmBytes * 2 + MARGIN
        val free = dir.usableSpace
        if (free in 1 until needed) throw InsufficientStorageException(needed, free)
    }
}

object DownloadErrors {
    fun describe(t: Throwable, wasQueued: Boolean, sawData: Boolean): DownloadError {
        val (kind, msg) = classify(t, wasQueued, sawData)
        return DownloadError(kind, msg, details(t))
    }

    fun message(t: Throwable, wasQueued: Boolean, sawData: Boolean): String = classify(t, wasQueued, sawData).second

    /** True when retrying with another engine can't help (yt-dlp needs the same disk space). */
    fun isStorage(t: Throwable): Boolean = chain(t).any { isStorageCause(it) }

    // Engines wrap the real cause ("Segment 1 failed: HTTP 403 ...", "Native download failed: ..."),
    // so look through the whole cause chain, most specific first.
    private fun classify(t: Throwable, wasQueued: Boolean, sawData: Boolean): Pair<ErrorKind, String> {
        val causes = chain(t)
        causes.filterIsInstance<InsufficientStorageException>().firstOrNull()?.let {
            return ErrorKind.STORAGE to storageMessage(it.neededBytes, it.freeBytes)
        }
        if (causes.any { it is WorkFileMissingException }) {
            return ErrorKind.STORAGE to "Your phone deleted the downloaded film to free up space before it could be saved. Free up space, then tap Retry."
        }
        if (causes.any { isStorageCause(it) }) {
            return ErrorKind.STORAGE to "Your phone ran out of storage while saving this film. Free up space, then tap Retry."
        }
        causes.filterIsInstance<HttpStatusException>().firstOrNull()?.let { http ->
            return when (http.code) {
                401, 403 -> ErrorKind.EXPIRED to if (wasQueued && !sawData) {
                    "Link expired — reopen the video and tap Download again."
                } else {
                    "Hudl refused the stream (HTTP ${http.code}). The link has likely expired. Go back to the video, press play, then tap Download again."
                }
                404 -> ErrorKind.EXPIRED to "Hudl couldn't find this video anymore (HTTP 404). Reopen the video and tap Download again."
                429 -> ErrorKind.NETWORK to "Hudl is limiting downloads right now (HTTP 429). Wait a minute, then tap Retry."
                in 500..599 -> ErrorKind.NETWORK to "Hudl's video server had a problem (HTTP ${http.code}). Try again in a few minutes."
                else -> ErrorKind.OTHER to "The video server returned an error (HTTP ${http.code})."
            }
        }
        return when {
            causes.any { it is UnknownHostException } ->
                ErrorKind.NETWORK to "Couldn't reach Hudl. Check your Wi-Fi or data, then tap Retry."
            causes.any { it is SocketTimeoutException } ->
                ErrorKind.NETWORK to "The connection to Hudl timed out. Check your connection, then tap Retry."
            causes.any { it is ConnectException || it is SocketException || it is SSLException } ->
                ErrorKind.NETWORK to "The connection to Hudl dropped. Check your connection, then tap Retry."
            causes.any { it is OutOfMemoryError } ->
                ErrorKind.OTHER to "The phone ran out of memory during the download. Close other apps, then tap Retry."
            else -> ErrorKind.OTHER to "Something went wrong: ${redact(t.message ?: t.javaClass.simpleName)}"
        }
    }

    fun storageMessage(needed: Long, free: Long): String =
        "Not enough storage. This film needs about ${Fmt.bytes(needed)} free while it downloads and " +
            "converts, and your phone has ${Fmt.bytes(free)}. Free up space, then tap Retry."

    private fun isStorageCause(t: Throwable): Boolean {
        if (t is InsufficientStorageException || t is WorkFileMissingException) return true
        val m = t.message ?: return false
        return "ENOSPC" in m || "No space left" in m || "EDQUOT" in m
    }

    private fun chain(t: Throwable): List<Throwable> {
        val out = ArrayList<Throwable>()
        var c: Throwable? = t
        while (c != null && c !in out && out.size < 10) {
            out += c
            c = c.cause
        }
        return out
    }

    /** One line per cause, for the details box. Query strings are dropped: Hudl links carry sign-in tokens. */
    fun details(t: Throwable): String = chain(t).joinToString("\n") { c ->
        "${c.javaClass.simpleName}: ${redact(c.message ?: "")}".trimEnd(':', ' ')
    }

    private val URL = Regex("""(https?://[^\s?#]+)[?#]\S*""")

    fun redact(text: String): String = URL.replace(text) { it.groupValues[1] + "?…" }
}
