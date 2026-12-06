package dev.caleb.hudlgrab.library

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dev.caleb.hudlgrab.SaveFolders
import dev.caleb.hudlgrab.data.MarkStore
import dev.caleb.hudlgrab.data.videoKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

fun interface VideoSource {
    fun query(): List<LibraryVideo>
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data class NeedsConsent(val sender: IntentSender) : DeleteResult
    data class Failed(val message: String) : DeleteResult
}

/** The title is TITLE unless it is blank or just the file-name stem. */
internal fun pickTitle(title: String?, displayName: String): String {
    val stem = displayName.substringBeforeLast('.')
    return title?.takeIf { it.isNotBlank() && it != stem } ?: stem
}

class LibraryRepository(
    private val source: VideoSource,
    private val store: MarkStore,
    private val access: () -> MediaAccess,
) {
    private val _videos = MutableStateFlow<List<LibraryVideo>>(emptyList())
    val videos: StateFlow<List<LibraryVideo>> = _videos.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val list = try {
            source.query()
        } catch (_: Exception) {
            // Keep the old list, skip recordSeen/prune, but let the app leave the splash.
            _loaded.value = true
            return@withContext
        }
        val keys = list.map { it.key }.toSet()
        store.recordSeen(keys)
        store.prune(keys, access() == MediaAccess.FULL)
        _videos.value = list
        _loaded.value = true
    }

    fun find(key: String): LibraryVideo? = _videos.value.firstOrNull { it.key == key }

    /**
     * Matches by media id: MediaSaver inserts under external_primary while the library lists under external,
     * so the same row has two different URIs.
     */
    fun keyFor(uri: Uri): String? {
        val id = mediaId(uri)
        return _videos.value.firstOrNull { it.uri == uri || (id != null && mediaId(it.uri) == id) }?.key
    }

    /** [keyFor], refreshing the library once if a just-saved video isn't listed yet. */
    suspend fun keyForRefreshing(uri: Uri): String? = keyFor(uri) ?: run {
        refresh()
        keyFor(uri)
    }

    private fun mediaId(uri: Uri): Long? = runCatching { ContentUris.parseId(uri) }.getOrNull()

    /** Marks are deleted by the caller after [DeleteResult.Deleted] or once consent succeeds. */
    fun delete(context: Context, video: LibraryVideo): DeleteResult {
        val sdk = Build.VERSION.SDK_INT
        return try {
            when {
                sdk >= 30 -> DeleteResult.NeedsConsent(
                    MediaStore.createDeleteRequest(context.contentResolver, listOf(video.uri)).intentSender
                )
                sdk == 29 -> try {
                    if (context.contentResolver.delete(video.uri, null, null) > 0) DeleteResult.Deleted
                    else DeleteResult.Failed("Could not delete the video")
                } catch (e: RecoverableSecurityException) {
                    DeleteResult.NeedsConsent(e.userAction.actionIntent.intentSender)
                }
                else -> {
                    val file = LegacyDirSource.fileFor(video.displayName, video.size)
                    if (file != null && file.delete()) DeleteResult.Deleted
                    else DeleteResult.Failed("Could not delete the video")
                }
            }
        } catch (e: Exception) {
            DeleteResult.Failed(e.message ?: "Could not delete the video")
        }
    }
}

/** API 29+: MediaStore rows under the four save folders, newest first. */
class MediaStoreSource(private val context: Context) : VideoSource {
    override fun query(): List<LibraryVideo> {
        val folders = SaveFolders.ALL
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.MIME_TYPE,
        )
        val placeholders = folders.joinToString(",") { "?" }
        val out = ArrayList<LibraryVideo>()
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.MediaColumns.RELATIVE_PATH} IN ($placeholders)",
            folders.toTypedArray(),
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val size = c.getLong(5)
                out += LibraryVideo(
                    key = videoKey(name, size),
                    uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)),
                    displayName = name,
                    title = pickTitle(c.getString(2), name),
                    dateAddedMs = c.getLong(3) * 1000,
                    durationMs = c.getLong(4),
                    size = size,
                    mime = c.getString(6) ?: "video/mp4",
                )
            }
        }
        return out
    }
}

/** API < 29: lists the public Movies and Download dirs (current and legacy names). */
class LegacyDirSource(private val context: Context) : VideoSource {
    override fun query(): List<LibraryVideo> {
        val out = ArrayList<LibraryVideo>()
        for (dir in dirs()) {
            for (f in dir.listFiles().orEmpty()) {
                if (!f.isFile || !f.name.endsWith(".mp4", ignoreCase = true)) continue
                var title: String? = null
                var duration = 0L
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(f.path)
                    title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } catch (_: Exception) {
                } finally {
                    mmr.release()
                }
                out += LibraryVideo(
                    key = videoKey(f.name, f.length()),
                    uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f),
                    displayName = f.name,
                    title = pickTitle(title, f.name),
                    dateAddedMs = f.lastModified(),
                    durationMs = duration,
                    size = f.length(),
                    mime = "video/mp4",
                )
            }
        }
        return out.sortedByDescending { it.dateAddedMs }
    }

    companion object {
        @Suppress("DEPRECATION")
        private fun dirs(): List<File> = SaveFolders.ALL.map { rel ->
            val root = if (rel.startsWith("Movies/")) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS
            File(Environment.getExternalStoragePublicDirectory(root), rel.substringAfter('/'))
        }

        fun fileFor(displayName: String, size: Long): File? =
            dirs().map { File(it, displayName) }.firstOrNull { it.isFile && it.length() == size }
    }
}
