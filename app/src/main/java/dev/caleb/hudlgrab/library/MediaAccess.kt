package dev.caleb.hudlgrab.library

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

enum class MediaAccess { FULL, PARTIAL, OWN_ONLY }

fun mediaAccess(context: Context): MediaAccess {
    fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val sdk = Build.VERSION.SDK_INT
    return when {
        sdk < 29 -> MediaAccess.FULL
        sdk >= 33 && granted(Manifest.permission.READ_MEDIA_VIDEO) -> MediaAccess.FULL
        sdk < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccess.FULL
        sdk >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.PARTIAL
        else -> MediaAccess.OWN_ONLY
    }
}

fun shouldShowOlderRow(sdk: Int, access: MediaAccess, orphanRows: Int, dismissed: Boolean): Boolean =
    sdk >= 29 && access != MediaAccess.FULL && (orphanRows > 0 || !dismissed)
