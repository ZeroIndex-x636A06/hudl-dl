package dev.caleb.hudlgrab

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Writes iTunes-style metadata (title/artist/date/comment/description) into an MP4
 * by inserting a `udta/meta/ilst` atom into `moov`. Pure Kotlin, no ffmpeg.
 *
 * The media payload is never moved (see [write]). In the rare fallback where the file
 * is copied and `moov` sits before `mdat`, every `stco`/`co64` chunk offset is shifted
 * by the growth.
 */
object Mp4Metadata {

    data class Tags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val date: String? = null,
        val comment: String? = null,
        val description: String? = null,
        val encoder: String? = null,
    )

    private class Box(val offset: Int, val size: Int, val type: String)

    /** A top-level box. Offsets are Long: films run past 2 GB. */
    private class TopBox(val offset: Long, val size: Long, val type: String, val toEof: Boolean)

    /**
     * Rewrites only `moov`, never the media, so a 6 GB film takes milliseconds:
     * - `moov` last (what MediaMuxer writes): overwrite it in place;
     * - `moov` elsewhere: append the new one and turn the old one into a `free` box.
     * Neither moves `mdat`, so chunk offsets stay valid. Only a file whose other box
     * runs to the end of the file (size 0) still needs the full copy.
     */
    fun write(file: File, tags: Tags): Boolean {
        val raf = RandomAccessFile(file, "rw")
        try {
            val length = raf.length()
            if (length < 16) return false

            val top = ArrayList<TopBox>()
            var p = 0L
            while (p + 8 <= length) {
                raf.seek(p)
                var size = raf.readInt().toLong() and 0xFFFFFFFFL
                val typeBytes = ByteArray(4)
                raf.readFully(typeBytes)
                val type = String(typeBytes, Charsets.ISO_8859_1)
                var header = 8L
                val toEof = size == 0L
                if (size == 1L) {
                    size = raf.readLong()
                    header = 16L
                } else if (toEof) {
                    size = length - p
                }
                if (size < header || p + size > length) break
                top.add(TopBox(p, size, type, toEof))
                p += size
            }

            val moov = top.firstOrNull { it.type == "moov" } ?: return false
            if (moov.size <= 0 || moov.size > 64 * 1024 * 1024) return false
            val mdat = top.firstOrNull { it.type == "mdat" }

            val moovBytes = ByteArray(moov.size.toInt())
            raf.seek(moov.offset)
            raf.readFully(moovBytes)

            val newMoov = addMetadata(moovBytes, tags) ?: return false
            val moovEnd = moov.offset + moov.size

            if (moovEnd == length) {
                raf.seek(moov.offset)
                raf.write(newMoov)
                raf.setLength(moov.offset + newMoov.size)
                return true
            }
            if (top.none { it !== moov && it.toEof }) {
                // New moov first, then retire the old one, so a crash between the two
                // leaves a file that still plays.
                raf.seek(length)
                raf.write(newMoov)
                raf.seek(moov.offset + 4)
                raf.write("free".toByteArray(Charsets.ISO_8859_1))
                return true
            }

            val delta = (newMoov.size - moovBytes.size).toLong()
            if (mdat != null && moov.offset < mdat.offset && delta != 0L) {
                adjustChunkOffsets(newMoov, delta)
            }

            val tmp = File(file.parentFile, file.name + ".tags.tmp")
            FileOutputStream(tmp).buffered(1 shl 20).use { out ->
                copyRange(raf, out, 0, moov.offset)
                out.write(newMoov)
                copyRange(raf, out, moovEnd, length)
            }
            raf.close()

            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            return true
        } catch (_: Throwable) {
            return false
        } finally {
            runCatching { raf.close() }
        }
    }

    // ---- moov editing --------------------------------------------------

    private fun addMetadata(moov: ByteArray, tags: Tags): ByteArray? {
        val hdlrPayload = ByteArray(25)
        putU32(hdlrPayload, 0, 0)  // version + flags
        putU32(hdlrPayload, 4, 0)  // pre_defined
        System.arraycopy("mdir".toByteArray(Charsets.ISO_8859_1), 0, hdlrPayload, 8, 4)
        // bytes 12..23 are reserved, byte 24 is an empty name terminator
        val hdlr = atom("hdlr", hdlrPayload)

        val items = ArrayList<ByteArray>()
        fun put(name: String, value: String?) {
            if (value.isNullOrBlank()) return
            items.add(atom(name.toByteArray(Charsets.ISO_8859_1), dataAtom(value)))
        }
        put("\u00A9nam", tags.title)
        put("\u00A9ART", tags.artist)
        put("\u00A9alb", tags.album)
        put("\u00A9day", tags.date)
        put("\u00A9cmt", tags.comment)
        put("desc", tags.description)
        put("\u00A9too", tags.encoder)
        if (items.isEmpty()) return null

        val ilst = atom("ilst", concat(items))
        val meta = atom("meta", concat(listOf(byteArrayOf(0, 0, 0, 0), hdlr, ilst)))

        val moovChildren = children(moov, 8, moov.size)
        if (moovChildren.isEmpty()) return null

        val out = ArrayList<ByteArray>(moovChildren.size + 1)
        var replaced = false
        for (box in moovChildren) {
            val raw = moov.copyOfRange(box.offset, box.offset + box.size)
            if (box.type == "udta") {
                out.add(rebuildUdta(moov, box, meta))
                replaced = true
            } else {
                out.add(raw)
            }
        }
        if (!replaced) out.add(atom("udta", meta))

        return atom("moov", concat(out))
    }

    private fun rebuildUdta(moov: ByteArray, udta: Box, meta: ByteArray): ByteArray {
        val kids = children(moov, udta.offset + 8, udta.offset + udta.size)
            .filter { it.type != "meta" }
            .map { moov.copyOfRange(it.offset, it.offset + it.size) }
        val payload = concat(kids + meta)
        return atom("udta", payload)
    }

    // ---- chunk-offset fixup -------------------------------------------

    private fun adjustChunkOffsets(moov: ByteArray, delta: Long) {
        for (trak in children(moov, 8, moov.size)) {
            if (trak.type != "trak") continue
            for (mdia in children(moov, trak.offset + 8, trak.offset + trak.size)) {
                if (mdia.type != "mdia") continue
                for (minf in children(moov, mdia.offset + 8, mdia.offset + mdia.size)) {
                    if (minf.type != "minf") continue
                    for (stbl in children(moov, minf.offset + 8, minf.offset + minf.size)) {
                        if (stbl.type != "stbl") continue
                        for (table in children(moov, stbl.offset + 8, stbl.offset + stbl.size)) {
                            when (table.type) {
                                "stco" -> patchStco(moov, table, delta)
                                "co64" -> patchCo64(moov, table, delta)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun patchStco(moov: ByteArray, table: Box, delta: Long) {
        val base = table.offset + 8 + 4 // skip version/flags
        if (base + 4 > table.offset + table.size) return
        val count = u32(moov, base).toInt()
        var p = base + 4
        repeat(count) {
            if (p + 4 > table.offset + table.size) return
            val value = u32(moov, p) + delta
            putU32(moov, p, value and 0xFFFFFFFFL)
            p += 4
        }
    }

    private fun patchCo64(moov: ByteArray, table: Box, delta: Long) {
        val base = table.offset + 8 + 4
        if (base + 4 > table.offset + table.size) return
        val count = u32(moov, base).toInt()
        var p = base + 4
        repeat(count) {
            if (p + 8 > table.offset + table.size) return
            putU64(moov, p, u64(moov, p) + delta)
            p += 8
        }
    }

    // ---- atom helpers --------------------------------------------------

    private fun children(bytes: ByteArray, start: Int, end: Int): List<Box> {
        val out = ArrayList<Box>()
        var p = start
        while (p + 8 <= end) {
            var size = u32(bytes, p)
            if (size == 0L) size = (end - p).toLong()
            var header = 8
            if (size == 1L) {
                if (p + 16 > end) break
                size = u64(bytes, p + 8)
                header = 16
            }
            if (size < header || p + size > end) break
            val type = String(bytes, p + 4, 4, Charsets.ISO_8859_1)
            out.add(Box(p, size.toInt(), type))
            p += size.toInt()
        }
        return out
    }

    private fun atom(type: String, payload: ByteArray): ByteArray =
        atom(type.toByteArray(Charsets.ISO_8859_1), payload)

    private fun atom(type: ByteArray, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        putU32(out, 0, out.size.toLong())
        System.arraycopy(type, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun dataAtom(text: String): ByteArray {
        val textBytes = text.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(8 + textBytes.size)
        putU32(payload, 0, 1)  // UTF-8
        putU32(payload, 4, 0)  // locale
        System.arraycopy(textBytes, 0, payload, 8, textBytes.size)
        return atom("data", payload)
    }

    private fun concat(parts: List<ByteArray>): ByteArray {
        var total = 0
        parts.forEach { total += it.size }
        val out = ByteArray(total)
        var p = 0
        parts.forEach {
            System.arraycopy(it, 0, out, p, it.size)
            p += it.size
        }
        return out
    }

    private fun copyRange(raf: RandomAccessFile, out: java.io.OutputStream, start: Long, end: Long) {
        raf.seek(start)
        val buf = ByteArray(1 shl 20)
        var pos = start
        while (pos < end) {
            val want = minOf(buf.size.toLong(), end - pos).toInt()
            val n = raf.read(buf, 0, want)
            if (n < 0) break
            out.write(buf, 0, n)
            pos += n
        }
    }

    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or
            ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or
            (b[o + 3].toLong() and 0xFF)

    private fun u64(b: ByteArray, o: Int): Long = (u32(b, o) shl 32) or u32(b, o + 4)

    private fun putU32(b: ByteArray, o: Int, v: Long) {
        b[o] = ((v ushr 24) and 0xFF).toByte()
        b[o + 1] = ((v ushr 16) and 0xFF).toByte()
        b[o + 2] = ((v ushr 8) and 0xFF).toByte()
        b[o + 3] = (v and 0xFF).toByte()
    }

    private fun putU64(b: ByteArray, o: Int, v: Long) {
        putU32(b, o, v ushr 32)
        putU32(b, o + 4, v and 0xFFFFFFFFL)
    }
}
