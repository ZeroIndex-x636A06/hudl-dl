package dev.caleb.hudlgrab

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3u8Test {
    private val base = "https://cdn.example.com/v/master.m3u8?sig=abc"

    @Test
    fun audioRenditionDeclaredAfterVariantStillResolves() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2",AUDIO="aud"
            v1080/index.m3u8
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",DEFAULT=YES,URI="a/en.m3u8"
        """.trimIndent()
        val v = M3u8.parseMaster(text, base).single()
        assertEquals("https://cdn.example.com/v/v1080/index.m3u8", v.url)
        assertEquals(1080, v.height)
        assertEquals("aud", v.audioGroup)
        assertEquals("https://cdn.example.com/v/a/en.m3u8", v.audioUrl)
    }

    @Test
    fun defaultRenditionWithoutUriMeansMuxedAudio() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="Main",DEFAULT=YES,AUTOSELECT=YES
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="Commentary",DEFAULT=NO,URI="comm.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,AUDIO="aac"
            v360.m3u8
        """.trimIndent()
        val v = M3u8.parseMaster(text, base).single()
        assertEquals("aac", v.audioGroup)
        assertNull("muxed default must not pull the commentary track", v.audioUrl)
    }

    @Test
    fun pickAudioPrefersDefaultThenChannels() {
        fun r(def: Boolean, ch: Int, url: String?) = AudioRendition("g", url, null, null, def, ch)
        val stereoDefault = r(true, 2, "s.m3u8")
        val surround = r(false, 6, "6.m3u8")
        assertEquals(stereoDefault, M3u8.pickAudio(listOf(surround, stereoDefault)))

        val surroundDefault = r(true, 6, "6d.m3u8")
        assertEquals(surroundDefault, M3u8.pickAudio(listOf(stereoDefault, surroundDefault)))

        // No DEFAULT=YES anywhere: most channels wins.
        assertEquals(surround, M3u8.pickAudio(listOf(r(false, 2, "a"), surround)))
        assertNull(M3u8.pickAudio(emptyList()))
        assertNull(M3u8.pickAudio(null))
    }

    @Test
    fun channelsParsing() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Atmos",CHANNELS="16/JOC",URI="atmos.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Stereo",CHANNELS="2",URI="st.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1280x720,AUDIO="a"
            v.m3u8
        """.trimIndent()
        assertEquals("https://cdn.example.com/v/atmos.m3u8", M3u8.parseMaster(text, base).single().audioUrl)
    }

    @Test
    fun groupIdMatchingIsExactAndUnknownGroupMeansNoSeparateAudio() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="hi",NAME="x",DEFAULT=YES,URI="hi.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="lo",NAME="x",DEFAULT=YES,URI="lo.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="lo",NAME="subs",URI="subs.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2,RESOLUTION=1280x720,AUDIO="lo"
            a.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=640x360,AUDIO="missing"
            b.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=640x360
            c.m3u8
        """.trimIndent()
        val (a, b, c) = M3u8.parseMaster(text, base)
        assertEquals("https://cdn.example.com/v/lo.m3u8", a.audioUrl)
        assertNull(b.audioUrl)
        assertEquals("missing", b.audioGroup)
        assertNull(c.audioGroup)
        assertNull(c.audioUrl)
    }

    @Test
    fun quotedAttributeValuesMayContainCommasAndEquals() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="g",NAME="a, b=c",DEFAULT=YES,URI="https://other.example/a.m3u8?x=1,y=2"
            #EXT-X-STREAM-INF:BANDWIDTH=1,CODECS="avc1.4d401f,mp4a.40.2",RESOLUTION=1280x720,AUDIO="g"
            v.m3u8
        """.trimIndent()
        val v = M3u8.parseMaster(text, base).single()
        assertEquals("avc1.4d401f,mp4a.40.2", v.codecs)
        assertEquals("https://other.example/a.m3u8?x=1,y=2", v.audioUrl)
    }

    @Test
    fun iFrameStreamsAreNotMasterVariants() {
        val media = """
            #EXTM3U
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI="iframe.m3u8"
            #EXTINF:4,
            s0.ts
        """.trimIndent()
        assertFalse(M3u8.isMaster(media))
        assertTrue(M3u8.isMaster("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8"))
    }

    @Test
    fun mediaPlaylistKeysRangesAndMap() {
        val text = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:7
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXT-X-KEY:METHOD=AES-128,URI="k.key",IV=0x000102030405060708090A0B0C0D0E0F
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:1000@720
            seg.m4s
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:5.5,
            #EXT-X-BYTERANGE:500
            seg.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = M3u8.parseMedia(text, "https://cdn.example.com/v/a.m3u8")
        assertTrue(p.endList)
        assertTrue(p.isFmp4)
        assertEquals(ByteRange(720, 0), p.map!!.range)
        assertEquals(2, p.segments.size)
        val (s0, s1) = p.segments
        assertEquals(7L, s0.sequence)
        assertEquals(8L, s1.sequence)
        assertEquals(ByteRange(1000, 720), s0.range)
        assertEquals(ByteRange(500, 1720), s1.range)
        assertEquals("https://cdn.example.com/v/k.key", s0.key!!.uri)
        assertArrayEquals(ByteArray(16) { it.toByte() }, s0.key!!.iv)
        assertNull(s1.key)
        assertEquals(11.5, p.totalDurationSec, 1e-9)
    }
}
