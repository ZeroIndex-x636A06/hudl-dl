package dev.caleb.hudlgrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class UpdateService : Service() {

    companion object {
        private const val CHANNEL_PROGRESS = "update_progress"
        private const val CHANNEL_READY = "update_ready"
        private const val NOTIF_PROGRESS = 0x61
        private const val NOTIF_READY = 0x62

        const val ACTION_START = "dev.caleb.hudlgrab.UPDATE_START"
        const val ACTION_CANCEL = "dev.caleb.hudlgrab.UPDATE_CANCEL"

        private const val EXTRA_URL = "apkUrl"
        private const val EXTRA_VERSION = "version"
        private const val EXTRA_DIGEST = "digest"
        private const val EXTRA_SIZE = "size"

        fun start(context: Context, apkUrl: String, version: String, digest: String?, size: Long) {
            val intent = Intent(context, UpdateService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URL, apkUrl)
                putExtra(EXTRA_VERSION, version)
                putExtra(EXTRA_DIGEST, digest)
                putExtra(EXTRA_SIZE, size)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            UpdateBus.set(null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_URL)
        val version = intent?.getStringExtra(EXTRA_VERSION) ?: "update"
        val digest = intent?.getStringExtra(EXTRA_DIGEST)
        val size = intent?.getLongExtra(EXTRA_SIZE, 0L) ?: 0L
        // startForegroundService() requires startForeground() even if we bail out.
        goForeground(buildProgress("Preparing update…", null, 0, size))
        if (url.isNullOrBlank()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        job?.cancel()
        job = scope.launch { runUpdate(url, version, digest, size) }
        return START_NOT_STICKY
    }

    private suspend fun runUpdate(url: String, version: String, digest: String?, expectedSize: Long) {
        val dir = File(cacheDir, "update").apply { mkdirs() }
        val part = File(dir, "download.part")
        val apk = File(dir, "hudlgrab-$version.apk")
        try {
            part.delete()
            val sha = MessageDigest.getInstance("SHA-256")

            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "HudlGrab/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw IOException("Download failed with HTTP $code")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedSize
                conn.inputStream.use { input ->
                    FileOutputStream(part).buffered(1 shl 20).use { out ->
                        val buf = ByteArray(256 * 1024)
                        var done = 0L
                        var lastTick = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            sha.update(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastTick > 250) {
                                lastTick = now
                                val pct = if (total > 0) ((done * 100) / total).toInt() else null
                                UpdateBus.set(UpdateBus.State.Progress(pct, done, total))
                                updateNotification(buildProgress("Downloading update $version", pct, done, total))
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (digest?.startsWith("sha256:") == true) {
                val actual = sha.digest().joinToString("") { "%02x".format(it) }
                val expected = digest.removePrefix("sha256:").lowercase()
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IOException("Checksum mismatch — the download may be corrupted")
                }
            }

            val signatureProblem = verifyApk(part)
            if (signatureProblem != null) throw IOException(signatureProblem)

            if (apk.exists()) apk.delete()
            if (!part.renameTo(apk)) {
                part.copyTo(apk, overwrite = true)
                part.delete()
            }

            UpdateBus.set(UpdateBus.State.Ready(apk))
            showReady(apk, version)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } catch (_: CancellationException) {
            part.delete()
            UpdateBus.set(null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } catch (t: Throwable) {
            part.delete()
            val message = t.message ?: "Update download failed"
            UpdateBus.set(UpdateBus.State.Error(message))
            showError(message)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Ensures the APK is really ours, so a tampered asset can never be installed. */
    private fun verifyApk(file: File): String? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }
        val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: return "Downloaded file is not a valid APK"
        if (archive.packageName != packageName) {
            return "Downloaded APK is for a different app"
        }
        val downloaded = signaturesOf(archive)
        val installed = runCatching {
            signaturesOf(packageManager.getPackageInfo(packageName, flags))
        }.getOrDefault(emptyList())
        if (installed.isEmpty()) return "Could not read the installed app signature"
        val matches = downloaded.any { d -> installed.any { i -> i.contentEquals(d) } }
        return if (matches) null else "APK signature doesn't match this app — refusing to install"
    }

    private fun signaturesOf(info: PackageInfo): List<ByteArray> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptyList()
            val signers = if (signing.hasMultipleSigners()) {
                signing.apkContentsSigners
            } else {
                signing.signingCertificateHistory
            }
            signers?.map { it.toByteArray() } ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() } ?: emptyList()
        }
    }

    // ---- notifications -------------------------------------------------

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_PROGRESS, "App updates", NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_READY, "Update ready", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun installIntent(file: File): PendingIntent {
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            // CLEAR_TASK: a leftover installer task for the same file would otherwise just be
            // brought to the front (showing its old result) instead of starting this install.
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK,
            )
        }
        return PendingIntent.getActivity(
            this, 10, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this, 11,
        Intent(this, UpdateService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildProgress(title: String, percent: Int?, done: Long, total: Long): Notification {
        val text = buildString {
            append(if (percent != null) "$percent%  •  " else "")
            append(Fmt.bytes(done))
            if (total > 0) append(" / ").append(Fmt.bytes(total))
        }
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, percent ?: 0, percent == null)
            .addAction(0, "Cancel", cancelIntent())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun goForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_PROGRESS, notification)
        }
    }

    private fun updateNotification(notification: Notification) {
        postNotification(NOTIF_PROGRESS, notification)
    }

    private fun showReady(file: File, version: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_READY)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Update $version ready")
            .setContentText("Tap to install")
            .setAutoCancel(true)
            .setContentIntent(installIntent(file))
            .addAction(0, "Install", installIntent(file))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        postNotification(NOTIF_READY, notification)
    }

    private fun showError(message: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_READY)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Update failed")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        postNotification(NOTIF_READY, notification)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
