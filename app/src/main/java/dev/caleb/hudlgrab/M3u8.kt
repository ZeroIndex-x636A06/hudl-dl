package dev.caleb.hudlgrab

import java.net.URI
import java.util.Locale

/** An audio rendition advertised by `#EXT-X-MEDIA:TYPE=AUDIO`. */
data class AudioRendition(
    val group: String,
    /** null when the rendition has no URI, i.e. its audio is muxed into the variant. */
    val url: String?,
    val name: String?,
    val language: String?,
    val isDefault: Boolean,
    val channels: Int,
)

data class Variant(
    val url: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val codecs: String?,
    /** `AUDIO` group-id from the STREAM-INF line, if any. */
    val audioGroup: String? = null,
    /** Separate audio playlist to merge in, or null when the audio is muxed into [url]. */
    val audioUrl: String? = null,
) {
    val label: String
        get() {
            val res = if (height > 0) "${height}p" else "audio"
            val mbps = if (bandwidth > 0) String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000.0) else ""
            return listOf(res, mbps).filter { it.isNotBlank() }.joinToString("  •  ")
        }
}

data class ByteRange(val length: Long, val start: Long)

data class HlsKey(
    val method: String,
    val uri: String?,
    val iv: ByteArray?,
)

data class InitMap(val uri: String, val range: ByteRange?)

data class Segment(
    val uri: String,
    val duration: Double,
    val sequence: Long,
    val range: ByteRange?,
    val key: HlsKey?,
)

data class MediaPlaylist(
    val targetDuration: Int,
    val mediaSequence: Long,
    val segments: List<Segment>,
    val map: InitMap?,
    val endList: Boolean,
) {
    val totalDurationSec: Double get() = segments.sumOf { it.duration }
    val isFmp4: Boolean get() = map != null ||
        segments.firstOrNull()?.uri?.substringBefore('?')?.endsWith(".m4s") == true
}

object M3u8 {
    private val ATTR = Regex("([A-Za-z0-9-]+)=(\"([^\"]*)\"|([^,]*))")

    fun isMaster(text: String): Boolean = text.contains("#EXT-X-STREAM-INF", ignoreCase = true)

    fun resolve(base: String, ref: String): String {
        val r = ref.trim()
        if (r.startsWith("http://") || r.startsWith("https://")) return r
        return try {
            URI(base).resolve(r).toString()
        } catch (_: Exception) {
            r
        }
    }

    private fun attrs(line: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (m in ATTR.findAll(line)) {
            val value = m.groupValues[3].ifEmpty { m.groupValues[4] }
            out[m.groupValues[1].uppercase()] = value.trim()
        }
        return out
    }

    fun parseMaster(text: String, baseUrl: String): List<Variant> {
        val lines = text.lineSequence().map { it.trim() }.toList()

        // Pass 1: audio renditions. The spec doesn't order EXT-X-MEDIA before
        // EXT-X-STREAM-INF, so collect them all before resolving any variant.
        val audio = LinkedHashMap<String, MutableList<AudioRendition>>()
        for (line in lines) {
            if (!line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) continue
            val a = attrs(line)
            if (!a["TYPE"].equals("AUDIO", true)) continue
            val group = a["GROUP-ID"].orEmpty()
            if (group.isBlank()) continue
            // A rendition without URI means "this audio is muxed into the variant itself".
            audio.getOrPut(group) { mutableListOf() } += AudioRendition(
                group = group,
                url = a["URI"]?.takeIf { it.isNotBlank() }?.let { resolve(baseUrl, it) },
                name = a["NAME"],
                language = a["LANGUAGE"],
                isDefault = a["DEFAULT"].equals("YES", true),
                channels = a["CHANNELS"]?.substringBefore('/')?.trim()?.toIntOrNull() ?: 2,
            )
        }

        // Pass 2: variants.
        val out = mutableListOf<Variant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val a = attrs(line)
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                if (j < lines.size) {
                    val res = a["RESOLUTION"].orEmpty()
                    val w = res.substringBefore('x').toIntOrNull() ?: 0
                    val h = res.substringAfter('x', "").toIntOrNull() ?: 0
                    val group = a["AUDIO"]?.takeIf { it.isNotBlank() && it != "NONE" }
                    out += Variant(
                        url = resolve(baseUrl, lines[j]),
                        bandwidth = a["BANDWIDTH"]?.toLongOrNull()
                            ?: a["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0L,
                        width = w,
                        height = h,
                        codecs = a["CODECS"],
                        audioGroup = group,
                        // null when the chosen rendition is muxed into the variant.
                        audioUrl = group?.let { pickAudio(audio[it]) }?.url,
                    )
                    i = j
                }
            }
            i++
        }
        return out
    }

    /**
     * The rendition a player would start with: DEFAULT=YES first, then the most
     * channels, then one that is muxed into the variant (no URI, nothing extra to fetch).
     */
    fun pickAudio(options: List<AudioRendition>?): AudioRendition? {
        if (options.isNullOrEmpty()) return null
        return options.sortedWith(
            compareByDescending<AudioRendition> { it.isDefault }
                .thenByDescending { it.channels }
                .thenBy { it.url != null }
        ).first()
    }

    fun parseMedia(text: String, baseUrl: String): MediaPlaylist {
        val lines = text.lineSequence().map { it.trim() }.toList()
        var target = 0
        var mediaSeq = 0L
        var endList = false
        var map: InitMap? = null
        var currentKey: HlsKey? = null
        var pendingDuration = 0.0
        var pendingRange: ByteRange? = null
        var rangeCursor = 0L
        val segments = mutableListOf<Segment>()

        for (line in lines) {
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-TARGETDURATION:", true) ->
                    target = line.substringAfter(':').toIntOrNull() ?: target
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", true) ->
                    mediaSeq = line.substringAfter(':').toLongOrNull() ?: mediaSeq
                line.startsWith("#EXT-X-ENDLIST", true) -> endList = true
                line.startsWith("#EXT-X-KEY:", true) -> {
                    val a = attrs(line)
                    val method = a["METHOD"].orEmpty().uppercase()
                    currentKey = if (method.isEmpty() || method == "NONE") {
                        null
                    } else {
                        HlsKey(
                            method = method,
                            uri = a["URI"]?.let { resolve(baseUrl, it) },
                            iv = a["IV"]?.let { parseHex(it) },
                        )
                    }
                }
                line.startsWith("#EXT-X-MAP:", true) -> {
                    val a = attrs(line)
                    val uri = a["URI"]?.let { resolve(baseUrl, it) }
                    if (uri != null) map = InitMap(uri, a["BYTERANGE"]?.let { parseRange(it, 0)?.first })
                }
                line.startsWith("#EXT-X-BYTERANGE:", true) -> {
                    val parsed = parseRange(line.substringAfter(':'), rangeCursor)
                    if (parsed != null) {
                        pendingRange = parsed.first
                        rangeCursor = parsed.second
                    }
                }
                line.startsWith("#EXTINF:", true) ->
                    pendingDuration = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
                line.startsWith("#") -> Unit
                else -> {
                    val seq = mediaSeq + segments.size
                    segments += Segment(
                        uri = resolve(baseUrl, line),
                        duration = pendingDuration,
                        sequence = seq,
                        range = pendingRange,
                        key = currentKey,
                    )
                    pendingDuration = 0.0
                    pendingRange = null
                }
            }
        }
        return MediaPlaylist(target, mediaSeq, segments, map, endList)
    }

    /** Returns (range, nextCursor). */
    private fun parseRange(spec: String, cursor: Long): Pair<ByteRange, Long>? {
        val len = spec.substringBefore('@').trim().toLongOrNull() ?: return null
        val start = if (spec.contains('@')) {
            spec.substringAfter('@').trim().toLongOrNull() ?: cursor
        } else cursor
        return ByteRange(len, start) to (start + len)
    }

    private fun parseHex(s: String): ByteArray? {
        val hex = s.removePrefix("0x").removePrefix("0X")
        if (hex.length % 2 != 0) return null
        return try {
            ByteArray(hex.length / 2) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }
}
