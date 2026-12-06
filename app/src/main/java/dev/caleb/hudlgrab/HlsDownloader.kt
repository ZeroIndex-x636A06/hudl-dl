package dev.caleb.hudlgrab

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The three steps a download goes through; each one fills its own part of the progress bar. */
enum class Stage { DOWNLOAD, CONVERT, SAVE }

/** [percent] is progress through [stage] alone, 0-100. */
data class Progress(val phase: String, val percent: Int?, val detail: String, val stage: Stage = Stage.DOWNLOAD)

data class DownloadRequest(
    val url: String,
    val kind: StreamKind,
    val pageUrl: String,
    val headers: Map<String, String>,
    val title: String,
)

class DownloadOutcome(
    val file: File,
    val mime: String,
    val baseName: String,
    val engine: String,
    /** Something the user should know about the result, e.g. that audio couldn't be merged. */
    val note: String? = null,
)

interface DownloadEngine {
    val name: String
    suspend fun download(req: DownloadRequest, onProgress: (Progress) -> Unit): DownloadOutcome
}

object Fmt {
    fun bytes(n: Long): String = when {
        n >= 1_000_000_000 -> String.format(Locale.US, "%.2f GB", n / 1_000_000_000.0)
        n >= 1_000_000 -> String.format(Locale.US, "%.1f MB", n / 1_000_000.0)
        n >= 1_000 -> String.format(Locale.US, "%.0f KB", n / 1_000.0)
        else -> "$n B"
    }
}

class HlsDownloader(
    private val cacheDir: File,
    private val net: Net,
) : DownloadEngine {
    override val name = "hls"

    private val keyCache = ConcurrentHashMap<String, ByteArray>()
    private val keyLock = Mutex()

    override suspend fun download(req: DownloadRequest, onProgress: (Progress) -> Unit): DownloadOutcome =
        withContext(Dispatchers.IO) {
            var mediaUrl = req.url
            var audioUrl: String? = null
            var bandwidth = 0L
            val first = net.text(req.url)
            if (M3u8.isMaster(first)) {
                val chosen = pickVariant(M3u8.parseMaster(first, req.url))
                    ?: throw IOException("This stream has no playable variants.")
                mediaUrl = chosen.url
                audioUrl = chosen.audioUrl
                bandwidth = chosen.bandwidth
                onProgress(Progress("Selected ${chosen.label}", 0, ""))
            }

            val video = if (mediaUrl == req.url) {
                M3u8.parseMedia(first, mediaUrl)
            } else {
                M3u8.parseMedia(net.text(mediaUrl), mediaUrl)
            }
            if (video.segments.isEmpty()) {
                throw IOException("Playlist contains no segments. If this is a live game, start the playback and try again.")
            }
            val audio = audioUrl?.let { M3u8.parseMedia(net.text(it), it) }
                ?.takeIf { it.segments.isNotEmpty() }

            // BANDWIDTH is the peak rate, so this overestimates a little; better to warn early
            // than to fail two hours in.
            val seconds = video.segments.sumOf { it.duration }
            StorageCheck.ensureRoomFor(cacheDir, (bandwidth / 8.0 * seconds).toLong())

            val stamp = System.currentTimeMillis()
            val videoFile = File(cacheDir, "hls_v_$stamp.${if (video.isFmp4) "mp4" else "ts"}")
            val audioFile = audio?.let { File(cacheDir, "hls_a_$stamp.${if (it.isFmp4) "mp4" else "ts"}") }
            val mp4Out = File(cacheDir, "hls_$stamp.mp4")

            val totalSegments = video.segments.size + (audio?.segments?.size ?: 0)
            val doneSegments = AtomicInteger(0)
            val doneBytes = AtomicLong(0)
            val what = if (audio != null) "video + audio" else if (video.isFmp4) "MP4 segments" else "TS segments"
            val tick: (Int) -> Unit = { bytes ->
                val n = doneSegments.incrementAndGet()
                val b = doneBytes.addAndGet(bytes.toLong())
                onProgress(Progress("Downloading $what", n * 100 / totalSegments, "$n/$totalSegments • ${Fmt.bytes(b)}"))
            }

            var result: DownloadOutcome? = null
            try {
                coroutineScope {
                    val v = async { fetchPlaylist(video, videoFile, tick) }
                    val a = if (audio != null && audioFile != null) {
                        async { fetchPlaylist(audio, audioFile, tick) }
                    } else null
                    v.await()
                    a?.await()
                }

                val outcome = if (audioFile != null) {
                    onProgress(Progress("Converting", 0, "Merging video + audio", Stage.CONVERT))
                    val merged = TsRemuxer.remux(listOf(videoFile, audioFile), mp4Out) { pct ->
                        onProgress(Progress("Converting", pct, "Merging video + audio", Stage.CONVERT))
                    }
                    if (merged) {
                        DownloadOutcome(mp4Out, "video/mp4", req.title, name)
                    } else {
                        Log.w(TAG, "Could not merge separate audio from $audioUrl; keeping video only")
                        videoOutcome(videoFile, video.isFmp4, mp4Out, req.title, onProgress,
                            note = "Audio couldn't be merged; saved video only.")
                    }
                } else {
                    videoOutcome(videoFile, video.isFmp4, mp4Out, req.title, onProgress)
                }
                result = outcome
                outcome
            } finally {
                // Keep only the file we hand back; on failure/cancel that's nothing.
                listOfNotNull(videoFile, audioFile, mp4Out)
                    .filter { it != result?.file }
                    .forEach { it.delete() }
            }
        }

    /**
     * fMP4 is remuxed here into a plain MP4 (better seeking, smaller moov); TS is left
     * for [DownloadService], which remuxes every TS result regardless of engine.
     */
    private fun videoOutcome(
        videoFile: File,
        fmp4: Boolean,
        mp4Out: File,
        title: String,
        onProgress: (Progress) -> Unit,
        note: String? = null,
    ): DownloadOutcome {
        if (fmp4) {
            onProgress(Progress("Converting", 0, "Converting to MP4", Stage.CONVERT))
            val remuxed = TsRemuxer.remux(videoFile, mp4Out) { pct ->
                onProgress(Progress("Converting", pct, "Converting to MP4", Stage.CONVERT))
            }
            if (remuxed) {
                return DownloadOutcome(mp4Out, "video/mp4", title, name, note)
            }
        }
        return DownloadOutcome(videoFile, if (fmp4) "video/mp4" else "video/mp2t", title, name, note)
    }

    /** Downloads every segment of [playlist] into [out], in order, [CONCURRENCY] at a time. */
    private suspend fun fetchPlaylist(playlist: MediaPlaylist, out: File, tick: (Int) -> Unit) {
        val segments = playlist.segments
        FileOutputStream(out).buffered(1 shl 20).use { stream ->
            playlist.map?.let { stream.write(fetchMap(it)) }
            var idx = 0
            while (idx < segments.size) {
                currentCoroutineContext().ensureActive()
                val end = minOf(idx + CONCURRENCY, segments.size)
                val parts = coroutineScope {
                    segments.subList(idx, end).map { seg -> async { fetchSegment(seg) } }.awaitAll()
                }
                for (part in parts) {
                    stream.write(part)
                    tick(part.size)
                }
                idx = end
            }
        }
    }

    private suspend fun fetchMap(map: InitMap): ByteArray {
        val range = map.range?.let { "bytes=${it.start}-${it.start + it.length - 1}" }
        val resp = net.read(map.uri, range)
        return if (map.range != null && resp.code == 200 && resp.bytes.size >= (map.range.start + map.range.length)) {
            resp.bytes.copyOfRange(map.range.start.toInt(), (map.range.start + map.range.length).toInt())
        } else resp.bytes
    }

    private suspend fun fetchSegment(seg: Segment): ByteArray {
        var last: Exception? = null
        repeat(3) { attempt ->
            try {
                val rangeHeader = seg.range?.let { "bytes=${it.start}-${it.start + it.length - 1}" }
                val resp = net.read(seg.uri, rangeHeader)
                val body = when {
                    seg.range == null -> resp.bytes
                    resp.code == 206 -> resp.bytes
                    resp.bytes.size >= (seg.range.start + seg.range.length) ->
                        resp.bytes.copyOfRange(seg.range.start.toInt(), (seg.range.start + seg.range.length).toInt())
                    else -> resp.bytes
                }
                return decrypt(seg, body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                delay(400L * (attempt + 1))
            }
        }
        throw IOException("Segment ${seg.sequence} failed: ${last?.message ?: "unknown error"}", last)
    }

    private suspend fun decrypt(seg: Segment, data: ByteArray): ByteArray {
        val key = seg.key ?: return data
        if (key.method != "AES-128") throw IOException("Unsupported encryption: ${key.method}")
        val uri = key.uri ?: throw IOException("Encrypted segment has no key URI")
        val keyBytes = keyLock.withLock {
            keyCache[uri] ?: net.read(uri).bytes.also { keyCache[uri] = it }
        }
        if (keyBytes.size != 16) throw IOException("Bad AES-128 key length (${keyBytes.size})")
        val iv = key.iv ?: ivFromSequence(seg.sequence)
        return try {
            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
            c.doFinal(data)
        } catch (first: Exception) {
            val c = Cipher.getInstance("AES/CBC/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
            c.doFinal(data)
        }
    }

    private fun ivFromSequence(seq: Long): ByteArray {
        val iv = ByteArray(16)
        for (i in 0 until 8) iv[15 - i] = ((seq ushr (8 * i)) and 0xFF).toByte()
        return iv
    }

    /**
     * Highest resolution (then bitrate) that will end up with sound: either the
     * variant's CODECS lists audio, or it has a separate audio rendition we merge.
     * A video-only variant is used only when nothing better exists.
     */
    private fun pickVariant(variants: List<Variant>): Variant? {
        if (variants.isEmpty()) return null
        val withHeight = variants.filter { it.height > 0 }
        if (withHeight.isEmpty()) return variants.maxByOrNull { it.bandwidth }
        val withAudio = withHeight.filter { it.audioUrl != null || hasAudio(it) }
        return withAudio.ifEmpty { withHeight }.maxWithOrNull(
            compareBy<Variant>({ it.height }, { it.bandwidth })
        )
    }

    private fun hasAudio(v: Variant): Boolean {
        val codecs = v.codecs ?: return false
        return Regex("mp4a|ac-3|ec-3|opus|vorbis|mp3", RegexOption.IGNORE_CASE).containsMatchIn(codecs)
    }

    private companion object {
        const val TAG = "HudlGrab"
        const val CONCURRENCY = 6
    }
}

class DirectDownloader(
    private val cacheDir: File,
    private val net: Net,
) : DownloadEngine {
    override val name = "direct"

    override suspend fun download(req: DownloadRequest, onProgress: (Progress) -> Unit): DownloadOutcome =
        withContext(Dispatchers.IO) {
            val outFile = File(cacheDir, "direct_${System.currentTimeMillis()}.mp4")
            val conn = net.open(req.url)
            var ok = false
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw HttpStatusException(code, req.url)
                val total = conn.contentLengthLong
                StorageCheck.ensureRoomFor(cacheDir, total)
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).buffered(1 shl 20).use { out ->
                        val buf = ByteArray(256 * 1024)
                        var done = 0L
                        var lastTick = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastTick > 300) {
                                lastTick = now
                                onProgress(
                                    Progress(
                                        "Downloading",
                                        if (total > 0) ((done * 100) / total).toInt() else null,
                                        "${Fmt.bytes(done)}${if (total > 0) " / " + Fmt.bytes(total) else ""}",
                                    )
                                )
                            }
                        }
                    }
                }
                ok = true
            } finally {
                conn.disconnect()
                if (!ok) outFile.delete()
            }
            DownloadOutcome(outFile, "video/mp4", req.title, name)
        }
}
