package dev.caleb.hudlgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class Mp4MetadataTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()) +
            type.toByteArray(Charsets.ISO_8859_1) + payload
    }

    private val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000isommp41".toByteArray(Charsets.ISO_8859_1))
    private val moov = box("moov", box("mvhd", ByteArray(100)))

    /** Writes a 64-bit-size mdat header and leaves its payload as a sparse hole. */
    private fun RandomAccessFile.mdat(at: Long, size: Long) {
        seek(at)
        writeInt(1)
        write("mdat".toByteArray(Charsets.ISO_8859_1))
        writeLong(size)
        setLength(at + size)
    }

    private fun typeAt(f: File, offset: Long): String = RandomAccessFile(f, "r").use { r ->
        r.seek(offset + 4)
        ByteArray(4).also { r.readFully(it) }.toString(Charsets.ISO_8859_1)
    }

    private fun tail(f: File, n: Int): String = RandomAccessFile(f, "r").use { r ->
        r.seek(r.length() - n)
        ByteArray(n).also { r.readFully(it) }.toString(Charsets.ISO_8859_1)
    }

    @Test
    fun tagsAFilmOver2GbWithMoovAtTheEnd() {
        val f = tmp.newFile("big.mp4")
        val mdatSize = 2_300_000_000L
        RandomAccessFile(f, "rw").use { r ->
            r.write(ftyp)
            r.mdat(ftyp.size.toLong(), mdatSize)
            r.seek(r.length())
            r.write(moov)
        }
        val moovAt = ftyp.size + mdatSize
        assertTrue(Mp4Metadata.write(f, Mp4Metadata.Tags(title = "Atkinson vs Lee")))
        assertEquals("moov", typeAt(f, moovAt))
        val newMoovSize = RandomAccessFile(f, "r").use { it.seek(moovAt); it.readInt().toLong() }
        assertEquals(moovAt + newMoovSize, f.length())
        assertTrue(tail(f, 200).contains("Atkinson vs Lee"))
    }

    @Test
    fun moovBeforeMdatIsAppendedWithoutMovingTheMedia() {
        val f = tmp.newFile("front.mp4")
        val mdatAt = (ftyp.size + moov.size).toLong()
        RandomAccessFile(f, "rw").use { r ->
            r.write(ftyp)
            r.write(moov)
            r.mdat(mdatAt, 2_200_000_000L)
        }
        val before = f.length()
        assertTrue(Mp4Metadata.write(f, Mp4Metadata.Tags(title = "Film")))
        assertEquals("free", typeAt(f, ftyp.size.toLong()))
        assertEquals("mdat", typeAt(f, mdatAt))
        assertEquals("moov", typeAt(f, before))
        assertTrue(tail(f, 150).contains("Film"))
    }
}
