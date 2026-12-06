package dev.caleb.hudlgrab.library

import android.net.Uri

data class LibraryVideo(
    val key: String,
    val uri: Uri,
    val displayName: String,
    val title: String,
    val dateAddedMs: Long,
    val durationMs: Long,
    val size: Long,
    val mime: String,
)
