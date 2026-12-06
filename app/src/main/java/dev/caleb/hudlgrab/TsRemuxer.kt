package dev.caleb.hudlgrab

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

/**
 * Losslessly remuxes MPEG-TS / fragmented-MP4 input(s) into a plain MP4 using only
 * platform APIs (no ffmpeg). Returns false, and leaves no partial file, if the
 * platform extractor/muxer can't handle the stream.
 */
object TsRemuxer {
    private const val TAG = "HudlGrab"
    private const val MIN_BUFFER = 2 * 1024 * 1024

    /** Remux a single file (video-only, audio-only, or muxed) to MP4. */
    fun remux(input: File, output: File, onProgress: ((Int) -> Unit)? = null): Boolean =
        remux(listOf(input), output, onProgress)

    /**
     * Remux several inputs into one MP4. The first input contributes all of its
     * audio/video tracks; later inputs (e.g. a separate HLS audio rendition)
     * contribute audio tracks only, so a stray video track can't be duplicated.
     *
     * Each input's timestamps are rebased to start at zero. That's what the
     * platform TS extractor already does per file, and it keeps a TS video track
     * in sync with an fMP4 audio track whose `tfdt` is an absolute stream time.
     *
     * [onProgress] gets 0-100 about twice a second: from the track duration when the
     * extractor knows it, else from the bytes read against the input size.
     */
    fun remux(inputs: List<File>, output: File, onProgress: ((Int) -> Unit)? = null): Boolean {
        require(inputs.isNotEmpty()) { "No input files" }
        val extractors = ArrayList<MediaExtractor>(inputs.size)
        // (extractor index, extractor-local track) -> muxer track. Keys can't collide
        // across files because the extractor index is part of the key.
        val trackMap = HashMap<Pair<Int, Int>, Int>()
        // Muxer track -> AAC sample rate, for tracks whose samples may arrive ADTS-framed.
        val aacRate = HashMap<Int, Int>()
        var muxer: MediaMuxer? = null
        var started = false
        var success = false
        try {
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var bufferSize = MIN_BUFFER
            var durationUs = 0L
            for ((index, input) in inputs.withIndex()) {
                val extractor = MediaExtractor().apply { setDataSource(input.absolutePath) }
                extractors += extractor
                for (track in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(track)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    val wanted = mime.startsWith("audio/") || (index == 0 && mime.startsWith("video/"))
                    if (!wanted) continue
                    extractor.selectTrack(track)
                    val muxerTrack = muxer.addTrack(format)
                    trackMap[index to track] = muxerTrack
                    if (mime == MediaFormat.MIMETYPE_AUDIO_AAC && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        aacRate[muxerTrack] = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationUs = maxOf(durationUs, format.getLong(MediaFormat.KEY_DURATION))
                    }
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        bufferSize = maxOf(bufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }
            if (trackMap.isEmpty()) {
                Log.w(TAG, "Remux: no audio/video tracks in ${inputs.map { it.name }}")
                return false
            }

            muxer.start()
            started = true

            val base = LongArray(extractors.size) { i ->
                extractors[i].sampleTime.coerceAtLeast(0L)
            }
            val buffer = ByteBuffer.allocateDirect(bufferSize)
            val info = MediaCodec.BufferInfo()
            val totalBytes = inputs.sumOf { it.length() }.coerceAtLeast(1L)
            var bytesRead = 0L
            var lastReport = 0L
            var lastPercent = -1
            while (true) {
                // Interleave: always write the earliest pending sample across all inputs.
                var next = -1
                var nextTime = Long.MAX_VALUE
                for ((i, ex) in extractors.withIndex()) {
                    val t = ex.sampleTime
                    if (t >= 0 && t - base[i] < nextTime) {
                        next = i
                        nextTime = t - base[i]
                    }
                }
                if (next < 0) break
                if (onProgress != null) {
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 500) {
                        lastReport = now
                        val fraction = if (durationUs > 0) nextTime.toDouble() / durationUs
                        // Samples are ~97% of a TS file; the rest is packet headers.
                        else bytesRead / (totalBytes * 0.97)
                        val percent = (fraction * 100).toInt().coerceIn(0, 99)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }

                val ex = extractors[next]
                val muxerTrack = trackMap[next to ex.sampleTrackIndex]
                if (muxerTrack != null) {
                    val size = ex.readSampleData(buffer, 0)
                    if (size > 0) bytesRead += size
                    val pts = nextTime.coerceAtLeast(0L)
                    val rate = aacRate[muxerTrack]
                    if (size >= 0 && rate != null && isAdts(buffer, 0, size)) {
                        writeAdtsFrames(muxer, muxerTrack, buffer, size, pts, rate, info)
                    } else if (size >= 0) {
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = pts
                        info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(muxerTrack, buffer, info)
                    }
                }
                ex.advance()
            }

            // stop() is where MPEG4Writer finalizes moov; if it throws, the file is unusable.
            started = false
            muxer.stop()
            success = true
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "Remux of ${inputs.map { it.name }} failed", t)
            return false
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            extractors.forEach { runCatching { it.release() } }
            if (!success) runCatching { output.delete() }
        }
    }

    private fun isAdts(buf: ByteBuffer, offset: Int, size: Int): Boolean =
        size >= 7 && (buf.get(offset).toInt() and 0xFF) == 0xFF &&
            (buf.get(offset + 1).toInt() and 0xF6) == 0xF0

    /**
     * The platform TS extractor returns a whole PES worth of AAC as one sample, still
     * ADTS-framed (often 5-10 frames). MP4 needs one raw AAC frame per sample: other
     * decoders (Apple, Windows, browsers) otherwise play only part of the audio.
     * Splits on the ADTS headers and gives each frame its own timestamp.
     */
    private fun writeAdtsFrames(
        muxer: MediaMuxer,
        track: Int,
        buf: ByteBuffer,
        size: Int,
        ptsUs: Long,
        sampleRate: Int,
        info: MediaCodec.BufferInfo,
    ) {
        var p = 0
        var frame = 0
        while (p + 7 <= size && isAdts(buf, p, size - p)) {
            val b1 = buf.get(p + 1).toInt() and 0xFF
            val b3 = buf.get(p + 3).toInt() and 0xFF
            val b4 = buf.get(p + 4).toInt() and 0xFF
            val b5 = buf.get(p + 5).toInt() and 0xFF
            val b6 = buf.get(p + 6).toInt() and 0xFF
            val frameLength = ((b3 and 0x03) shl 11) or (b4 shl 3) or (b5 ushr 5)
            val header = if (b1 and 0x01 == 1) 7 else 9 // protection_absent ? no CRC : CRC
            val blocks = (b6 and 0x03) + 1
            if (frameLength <= header || p + frameLength > size) break
            info.offset = p + header
            info.size = frameLength - header
            info.presentationTimeUs = ptsUs + frame * 1024L * 1_000_000L / sampleRate
            info.flags = MediaCodec.BUFFER_FLAG_KEY_FRAME
            muxer.writeSampleData(track, buf, info)
            frame += blocks
            p += frameLength
        }
        if (p < size && frame == 0) {
            // Not actually ADTS after all: write the sample unchanged.
            info.offset = 0
            info.size = size
            info.presentationTimeUs = ptsUs
            info.flags = MediaCodec.BUFFER_FLAG_KEY_FRAME
            muxer.writeSampleData(track, buf, info)
        }
    }
}
