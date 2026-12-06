package dev.caleb.hudlgrab

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Posts a notification only if the user allowed notifications (Android 13+).
 * Foreground-service notifications go through startForeground() and don't need this.
 */
fun Context.postNotification(id: Int, notification: Notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    runCatching { NotificationManagerCompat.from(this).notify(id, notification) }
}
