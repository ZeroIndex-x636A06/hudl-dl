package dev.caleb.hudlgrab.data

/** Identifies a local video by its display name and byte size. */
fun videoKey(displayName: String, size: Long): String = "$displayName|$size"
