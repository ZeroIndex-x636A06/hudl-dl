package dev.caleb.hudlgrab

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Segment fetching against a real local server: order, retries, limits and cancelling. */
class HlsDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: HttpServer
    private val pool = Executors.newCachedThreadPool()
    private val active = AtomicInteger()
    private val peak = AtomicInteger()
    private val hits = ConcurrentHashMap<String, AtomicInteger>()
    @Volatile private var delayMs: (Int) -> Long = { 0 }
    @Volatile private var fails: (Int, Int) -> Boolean = { _, _ -> false }
    @Volatile private var chunked = false

    private fun body(i: Int) = ByteArray(1000 + i * 37) { (it * 31 + i).toByte() }

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = pool
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            if (path == "/v.m3u8") {
                val text = buildString {
                    append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n")
                    repeat(SEGMENTS) { append("#EXTINF:6,\n$it.ts\n") }
                    append("#EXT-X-ENDLIST\n")
                }.toByteArray()
                ex.sendResponseHeaders(200, text.size.toLong())
                ex.responseBody.use { it.write(text) }
                return@createContext
            }
            val i = path.trim('/').removeSuffix(".ts").toInt()
            val attempt = hits.getOrPut(path) { AtomicInteger() }.incrementAndGet()
            peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            try {
                Thread.sleep(delayMs(i))
                if (fails(i, attempt)) {
                    ex.sendResponseHeaders(503, -1)
                } else {
                    // Length 0 means chunked: the client can't know the size up front.
                    ex.sendResponseHeaders(200, if (chunked) 0 else body(i).size.toLong())
                    ex.responseBody.use { it.write(body(i)) }
                }
            } finally {
                active.decrementAndGet()
                ex.close()
            }
        }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
        pool.shutdownNow()
    }

    private val expected: ByteArray
        get() = ByteArrayOutputStream().apply { repeat(SEGMENTS) { write(body(it)) } }.toByteArray()

    private suspend fun download(onProgress: (Progress) -> Unit = {}): DownloadOutcome {
        val url = "http://127.0.0.1:${server.address.port}/v.m3u8"
        return HlsDownloader(tmp.root, Net("test", null, null))
            .download(DownloadRequest(url, StreamKind.HLS, "", emptyMap(), "t"), onProgress)
    }

    @Test
    fun segmentsAreWrittenInOrderWhenTheyArriveOutOfOrder() = runBlocking {
        delayMs = { if (it % 5 == 0) 120 else 5 }
        val ticks = ArrayList<Int>()
        val out = download { p -> p.percent?.let { synchronized(ticks) { ticks += it } } }
        assertArrayEquals(expected, out.file.readBytes())
        assertEquals(100, ticks.last())
        assertEquals(ticks.sorted(), ticks)
        assertTrue("peak ${peak.get()}", peak.get() in 2..6)
    }

    @Test
    fun unknownLengthsAndRetriesGiveTheSameFile() = runBlocking {
        chunked = true
        fails = { i, attempt -> i == 7 && attempt < 3 }
        assertArrayEquals(expected, download().file.readBytes())
        assertEquals(3, hits["/7.ts"]!!.get())
    }

    @Test
    fun aSegmentThatNeverLoadsFailsTheDownloadAndLeavesNoFiles() = runBlocking {
        fails = { i, _ -> i == 9 }
        val error = runCatching { download() }.exceptionOrNull()
        assertTrue("$error", error is IOException && error.message!!.contains("Segment 9"))
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test
    fun cancellingStopsRequestsAndLeavesNoFiles() = runBlocking {
        delayMs = { 40 }
        val job = launch(Dispatchers.IO) { download() }
        while (hits.size < 8) delay(5)
        job.cancel()
        withTimeout(5_000) { job.join() }
        val after = hits.size
        delay(200)
        assertEquals(after, hits.size)
        assertTrue(after < SEGMENTS)
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    private companion object {
        const val SEGMENTS = 30
    }
}
