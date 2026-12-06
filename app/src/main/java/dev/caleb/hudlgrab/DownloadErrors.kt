package dev.caleb.hudlgrab

import java.net.SocketTimeoutException
import java.net.UnknownHostException

object DownloadErrors {
    fun message(t: Throwable, wasQueued: Boolean, sawData: Boolean): String {
        if (t is HttpStatusException && (t.code == 401 || t.code == 403) && wasQueued && !sawData) {
            return "Link expired — reopen the video and tap Download again."
        }
        return friendly(t)
    }

    private fun friendly(t: Throwable): String = when (t) {
        is HttpStatusException -> when (t.code) {
            401, 403 -> "Hudl refused the stream (HTTP ${t.code}). The signed link has likely expired — go back, press play again, then download the fresh capture."
            404 -> "Stream not found (HTTP 404). It may have expired or been removed."
            429 -> "Hudl rate-limited the download (HTTP 429). Wait a minute and retry."
            else -> "The video server returned HTTP ${t.code}."
        }
        is UnknownHostException -> "Couldn't reach the video server. Check your connection."
        is SocketTimeoutException -> "The video server timed out. Try a fresh capture."
        else -> t.message ?: t.javaClass.simpleName
    }
}
