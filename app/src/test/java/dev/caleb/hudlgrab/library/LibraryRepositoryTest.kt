package dev.caleb.hudlgrab.library

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.caleb.hudlgrab.data.FilmDb
import dev.caleb.hudlgrab.data.MarkStore
import dev.caleb.hudlgrab.data.videoKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryRepositoryTest {
    private var clock = 1_000L
    private val store = MarkStore(FilmDb(ApplicationProvider.getApplicationContext(), null)) { clock }

    private fun video(key: String) = LibraryVideo(
        key, Uri.parse("content://media/external/video/media/1"), "a.mp4", "a", 0, 0, 10, "video/mp4",
    )

    @Test
    fun queryFailureNeverPrunes() {
        val k = videoKey("a.mp4", 10)
        store.addMark(k, "a.mp4", 10, 0, null, "")
        clock += MarkStore.GRACE_MS * 2
        val repo = LibraryRepository({ throw IllegalStateException("provider died") }, store) { MediaAccess.FULL }
        runBlocking { repo.refresh() }
        assertEquals(1, store.marks(k).size)
        assertTrue(repo.loaded.value)

        val ok = LibraryRepository({ listOf(video(k)) }, store) { MediaAccess.FULL }
        runBlocking { ok.refresh() }
        assertEquals(listOf(k), ok.videos.value.map { it.key })
        assertTrue(ok.loaded.value)
        assertNotNull(ok.find(k))
        assertEquals(k, ok.keyFor(Uri.parse("content://media/external/video/media/1")))
        assertNull(ok.find("nope"))
        // MediaSaver's external_primary URI is the same row as the library's external URI.
        assertEquals(k, ok.keyFor(Uri.parse("content://media/external_primary/video/media/1")))
        assertNull(ok.keyFor(Uri.parse("content://media/external_primary/video/media/2")))
    }
}
