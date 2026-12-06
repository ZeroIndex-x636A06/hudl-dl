package dev.caleb.hudlgrab.library

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Thumbnails {
    private val cache = LruCache<String, ImageBitmap>(40)

    suspend fun load(context: Context, video: LibraryVideo): ImageBitmap? {
        cache.get(video.key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            try {
                val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= 29) {
                    context.contentResolver.loadThumbnail(video.uri, Size(320, 180), null)
                } else {
                    legacyFile(video)?.let {
                        @Suppress("DEPRECATION")
                        ThumbnailUtils.createVideoThumbnail(it.path, MediaStore.Video.Thumbnails.MINI_KIND)
                    }
                }
                bmp?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
        if (bitmap != null) cache.put(video.key, bitmap)
        return bitmap
    }

    private fun legacyFile(video: LibraryVideo): File? = LegacyDirSource.fileFor(video.displayName, video.size)
}
