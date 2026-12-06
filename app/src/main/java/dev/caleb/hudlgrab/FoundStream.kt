package dev.caleb.hudlgrab

import android.os.Parcelable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.caleb.hudlgrab.web.BrowseRules
import java.net.URI

enum class StreamKind { HLS, MP4 }

/**
 * A stream we saw the player request. [headers] are captured from the WebView's own
 * network request, which is what makes playback auth work without any cookie exporting.
 */
@Suppress("unused")
data class FoundStream(
    val url: String,
    val kind: StreamKind,
    val pageUrl: String,
    val pageTitle: String,
    val headers: Map<String, String> = emptyMap(),
    val source: String = "network",
    val foundAt: Long = System.currentTimeMillis(),
    val hits: Int = 1,
) : Parcelable {
    val host: String get() = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
    val fileName: String get() = runCatching {
        val p = URI(url).path.orEmpty()
        p.substringAfterLast('/').ifBlank { p }
    }.getOrDefault("")
    val hasToken: Boolean get() = url.indexOf('?') >= 0

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: android.os.Parcel, flags: Int) {
        dest.writeString(url)
        dest.writeString(kind.name)
        dest.writeString(pageUrl)
        dest.writeString(pageTitle)
        dest.writeInt(headers.size)
        headers.forEach { (k, v) ->
            dest.writeString(k)
            dest.writeString(v)
        }
        dest.writeString(source)
        dest.writeLong(foundAt)
        dest.writeInt(hits)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<FoundStream> = object : Parcelable.Creator<FoundStream> {
            override fun createFromParcel(parcel: android.os.Parcel): FoundStream {
                val url = parcel.readString().orEmpty()
                val kind = runCatching { StreamKind.valueOf(parcel.readString().orEmpty()) }
                    .getOrDefault(StreamKind.HLS)
                val pageUrl = parcel.readString().orEmpty()
                val pageTitle = parcel.readString().orEmpty()
                val count = parcel.readInt()
                val headers = LinkedHashMap<String, String>(count)
                repeat(count) {
                    val k = parcel.readString() ?: return@repeat
                    headers[k] = parcel.readString().orEmpty()
                }
                val source = parcel.readString().orEmpty()
                val foundAt = parcel.readLong()
                val hits = parcel.readInt()
                return FoundStream(url, kind, pageUrl, pageTitle, headers, source, foundAt, hits)
            }

            override fun newArray(size: Int): Array<FoundStream?> = arrayOfNulls(size)
        }
    }
}

object StreamRepo {
    private val lock = Any()
    private val _items = MutableStateFlow<List<FoundStream>>(emptyList())
    val items: StateFlow<List<FoundStream>> = _items.asStateFlow()

    /** Returns true if this is a new stream (not just a refreshed token for an existing one). */
    fun add(s: FoundStream): Boolean = synchronized(lock) {
        val key = keyOf(s.url)
        val current = _items.value.toMutableList()

        if (s.kind == StreamKind.HLS) {
            if (isMasterName(s.url)) {
                // A master playlist supersedes the individual rendition playlists next to it.
                val dir = dirOf(s.url)
                current.removeAll {
                    it.kind == StreamKind.HLS && dirOf(it.url) == dir &&
                        !isMasterName(it.url) && keyOf(it.url) != key
                }
            } else {
                // If we already have the master for this directory, don't list its children.
                val dir = dirOf(s.url)
                val masterIdx = current.indexOfFirst {
                    it.kind == StreamKind.HLS && isMasterName(it.url) && dirOf(it.url) == dir
                }
                if (masterIdx >= 0) {
                    current[masterIdx] = current[masterIdx].copy(
                        foundAt = s.foundAt,
                        hits = current[masterIdx].hits + 1,
                        pageTitle = betterTitle(current[masterIdx], s),
                    )
                    _items.value = current
                    return false
                }
            }
        }

        val idx = current.indexOfFirst { keyOf(it.url) == key }
        val merged = if (idx >= 0) s.copy(hits = current[idx].hits + 1, pageTitle = betterTitle(current[idx], s)) else s
        if (idx >= 0) current.removeAt(idx)
        current.add(0, merged)
        while (current.size > 60) current.removeAt(current.size - 1)
        _items.value = current
        idx < 0
    }

    fun isMasterName(url: String): Boolean {
        val name = url.substringBefore('?').substringBefore('#').substringAfterLast('/').lowercase()
        return name in MASTER_NAMES || name.contains("master")
    }

    private fun dirOf(url: String): String = url.substringBefore('?').substringBefore('#').substringBeforeLast('/', "")

    /** A re-capture keeps the old title when it was caught on the same page and the new one is empty or generic. */
    private fun betterTitle(old: FoundStream, new: FoundStream): String =
        if (old.pageUrl == new.pageUrl && BrowseRules.cleanTitle(new.pageTitle) == null) old.pageTitle else new.pageTitle

    /**
     * The page's title arrived or changed after its streams were caught (Hudl requests the playlist
     * before it sets the title): give that page's streams the new title. Generic titles are ignored.
     */
    fun retitle(pageUrl: String, title: String) = synchronized(lock) {
        if (pageUrl.isBlank() || BrowseRules.cleanTitle(title) == null) return@synchronized
        fun matches(it: FoundStream) = it.pageUrl == pageUrl && it.source !in BrowseRules.NOT_BROWSED && it.pageTitle != title
        val current = _items.value
        if (current.none(::matches)) return@synchronized
        _items.value = current.map { if (matches(it)) it.copy(pageTitle = title) else it }
    }

    fun clear() = synchronized(lock) { _items.value = emptyList() }

    fun remove(url: String) = synchronized(lock) {
        _items.value = _items.value.filterNot { it.url == url }
    }

    fun keyOf(url: String): String = runCatching {
        val x = URI(url)
        "${x.host}${x.path}"
    }.getOrDefault(url.substringBefore('?'))

    private val MASTER_NAMES = setOf(
        "master.m3u8",
        "index.m3u8",
        "playlist.m3u8",
        "video.ondemand.m3u8",
        "video.ondemand.aligned.m3u8",
    )
}

object StreamClassifier {
    fun classify(url: String, contentType: String? = null): StreamKind? {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val path = lower.substringBefore('?').substringBefore('#')
        val ct = contentType.orEmpty().lowercase()

        if (ct.contains("mpegurl")) return StreamKind.HLS
        if (path.endsWith(".m3u8") || lower.contains(".m3u8?")) return StreamKind.HLS
        if (isSegment(path)) return null
        if (ct.startsWith("video/mp4") || path.endsWith(".mp4") || path.endsWith(".m4v")) {
            return StreamKind.MP4
        }
        // Content-type fallback for extension-less progressive files, but never for segments.
        if (ct.startsWith("video/") && !ct.contains("mp2t") && !isSegment(path)) return StreamKind.MP4
        return null
    }

    fun isSegment(url: String): Boolean {
        val p = url.lowercase().substringBefore('?').substringBefore('#')
        return p.endsWith(".ts") || p.endsWith(".m4s") || p.endsWith(".aac") ||
            p.endsWith(".vtt") || p.endsWith(".key") || p.endsWith(".m4a")
    }

    fun isNoise(url: String): Boolean {
        val u = url.lowercase()
        if (u.startsWith("data:") || u.startsWith("blob:") || u.startsWith("about:")) return true
        return u.matches(Regex(".*\\.(js|css|png|jpe?g|gif|svg|ico|woff2?|ttf|map)(\\?.*)?$"))
    }
}
