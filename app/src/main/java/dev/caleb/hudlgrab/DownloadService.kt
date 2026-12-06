package dev.caleb.hudlgrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class DownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIF_PROGRESS = 0x51
        private const val NOTIF_RESULT = 0x52

        const val ACTION_START = "dev.caleb.hudlgrab.START"
        const val ACTION_CANCEL = "dev.caleb.hudlgrab.CANCEL"

        private const val EXTRA_STREAM = "stream"
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_FORCE_YTDLP = "forceYtDlp"
        private const val TAG = "HudlGrab"

        fun start(
            context: Context,
            stream: FoundStream,
            url: String,
            title: String,
            forceYtDlp: Boolean = false,
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_STREAM, stream)
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_FORCE_YTDLP, forceYtDlp)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var currentTitle: String = "Video"

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            DownloadBus.set(null)
            stopEverything()
            return START_NOT_STICKY
        }

        // Started via startForegroundService(), so we must reach startForeground()
        // before stopping, even for a malformed intent.
        goForeground(buildProgress(currentTitle, "Preparing…", null, null))
        val stream = intent?.parcelable<FoundStream>(EXTRA_STREAM)
        if (stream == null) {
            stopEverything()
            return START_NOT_STICKY
        }
        val url = intent.getStringExtra(EXTRA_URL) ?: stream.url
        currentTitle = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: stream.pageTitle.takeIf { it.isNotBlank() }
            ?: "Hudl video"
        val forceYtDlp = intent.getBooleanExtra(EXTRA_FORCE_YTDLP, false)

        job?.cancel()
        updateProgress(buildProgress(currentTitle, "Preparing…", null, null))
        startDownload(stream, url, currentTitle, forceYtDlp)
        return START_NOT_STICKY
    }

    private fun startDownload(
        stream: FoundStream,
        url: String,
        title: String,
        forceYtDlp: Boolean,
    ) {
        // LAZY so `job` is assigned before the body can reach finish(): a download
        // replaced by a newer one must not stop the service out from under it.
        val launched = scope.launch(start = CoroutineStart.LAZY) {
            val self = this
            var ytdlpReason: String? = null
            var lastNotify = 0L
            var lastPercent: Int? = -1
            fun progress(p: Progress) {
                DownloadBus.set(DlState.Running(title, p.phase, p.percent, p.detail))
                // The system drops notification updates past ~5/s; per-segment ticks exceed that.
                val now = System.currentTimeMillis()
                if (now - lastNotify >= 500 || p.percent != lastPercent) {
                    lastNotify = now
                    lastPercent = p.percent
                    updateProgress(buildProgress(title, p.phase, p.percent, p.detail))
                }
            }
            fun isCurrent() = job === self.coroutineContext[Job]
            fun finish() {
                if (isCurrent()) stopEverything()
            }
            var leftover: File? = null
            try {
                val net = buildNet(stream, url)
                val request = DownloadRequest(
                    url = url,
                    kind = stream.kind,
                    pageUrl = stream.pageUrl,
                    headers = stream.headers,
                    title = title,
                )
                val engine: DownloadEngine = when (stream.kind) {
                    StreamKind.HLS -> HlsDownloader(cacheDir, net)
                    StreamKind.MP4 -> DirectDownloader(cacheDir, net)
                }

                suspend fun runYtDlp(): DownloadOutcome? {
                    return try {
                        YtDlpBridge.download(
                            context = this@DownloadService,
                            cacheDir = cacheDir,
                            request = request,
                            onProgress = ::progress,
                            cancelCheck = { !self.isActive },
                        )
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        ytdlpReason = t.message ?: t.javaClass.simpleName
                        Log.w(TAG, "yt-dlp failed for $url", t)
                        null
                    }
                }

                val outcome = if (forceYtDlp) {
                    progress(Progress("yt-dlp", null, "Starting yt-dlp…"))
                    runYtDlp() ?: throw IOException(
                        "yt-dlp could not download this stream." +
                            (ytdlpReason?.let { " ($it)" } ?: ""),
                    )
                } else try {
                    engine.download(request, ::progress)
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    Log.w(TAG, "Native ${engine.name} engine failed for $url", t)
                    progress(Progress("Native engine failed", null, "Trying yt-dlp fallback…"))
                    runYtDlp() ?: throw IOException(
                        "Native download failed: ${t.message ?: t.javaClass.simpleName}. " +
                            "The yt-dlp fallback could not finish either" +
                            (ytdlpReason?.let { " ($it)" } ?: "") + ".",
                        t,
                    )
                }

                var file = outcome.file
                leftover = file
                var mime = outcome.mime
                // yt-dlp writes raw MPEG-TS bytes into a file named .mp4 when it has
                // no ffmpeg to remux with, so trust the content over the extension.
                if (mime != "video/mp2t" && looksLikeTs(file)) mime = "video/mp2t"
                if (mime == "video/mp2t") {
                    DownloadBus.set(DlState.Running(title, "Finishing…", 99, "Remuxing to MP4"))
                    updateProgress(buildProgress(title, "Finishing…", 99, "Remuxing to MP4"))
                    // Never derive this from the input's name: TS bytes in a ".mp4" file
                    // would make input and output the same path.
                    val mp4 = File(cacheDir, "remux_${System.currentTimeMillis()}.mp4")
                    if (TsRemuxer.remux(file, mp4)) {
                        file.delete()
                        file = mp4
                        leftover = mp4
                        mime = "video/mp4"
                    }
                    // else: saved as .ts to Downloads; still playable in VLC/MX.
                }
                if (mime == "video/mp4") {
                    DownloadBus.set(DlState.Running(title, "Finishing…", 99, "Writing title metadata"))
                    updateProgress(buildProgress(title, "Finishing…", 99, "Writing title metadata"))
                    val tagged = Mp4Metadata.write(
                        file,
                        Mp4Metadata.Tags(
                            title = title,
                            artist = "Hudl",
                            comment = stream.pageUrl.takeIf { it.startsWith("http") },
                            date = java.text.SimpleDateFormat("yyyy", java.util.Locale.US)
                                .format(java.util.Date()),
                            encoder = "Hudl Grab",
                        ),
                    )
                    if (!tagged) Log.w(TAG, "Could not write MP4 tags to ${file.name}")
                }

                val saved = MediaSaver.save(
                    context = this@DownloadService,
                    src = file,
                    baseName = title,
                    mime = mime,
                    toDownloads = mime == "video/mp2t",
                )
                file.delete()

                DownloadBus.set(DlState.Done(title, saved.displayPath, saved.uri, mime, outcome.engine, outcome.note))
                showResult(title, saved, mime, outcome.note)
                finish()
            } catch (t: Throwable) {
                leftover?.delete()
                if (t is CancellationException || !self.isActive) {
                    // Cancelled by the user, or replaced by a newer download.
                    if (isCurrent()) DownloadBus.set(null)
                    finish()
                    return@launch
                }
                Log.w(TAG, "Download failed for $url", t)
                val message = friendly(t)
                DownloadBus.set(DlState.Failed(title, message, stream))
                showFailure(title, message)
                finish()
            }
        }
        job = launched
        launched.start()
    }

    private fun buildNet(stream: FoundStream, url: String): Net = NetFactory.forStream(stream, url)

    /** MPEG-TS always repeats its 0x47 sync byte every 188 bytes. */
    private fun looksLikeTs(file: File): Boolean = runCatching {
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(377)
            var n = 0
            while (n < buf.size) {
                val r = input.read(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            fun sync(off: Int) = off < n && buf[off] == 0x47.toByte()
            sync(0) && (sync(188) || sync(192)) && (n < 377 || sync(376))
        }
    }.getOrDefault(false)

    private fun friendly(t: Throwable): String = when (t) {
        is HttpStatusException -> when (t.code) {
            401, 403 -> "Hudl refused the stream (HTTP ${t.code}). The signed link has likely expired — go back, press play again, then download the fresh capture."
            404 -> "Stream not found (HTTP 404). It may have expired or been removed."
            429 -> "Hudl rate-limited the download (HTTP 429). Wait a minute and retry."
            else -> "The video server returned HTTP ${t.code}."
        }
        is UnknownHostException -> "Couldn't reach the video server. Check your connection."
        is SocketTimeoutException -> "The video server timed out. Try a fresh capture."
        else -> t.message ?: t.javaClass.simpleName
    }

    // ---- notifications -------------------------------------------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Video downloads"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        2,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildProgress(title: String, phase: String, percent: Int?, detail: String?): Notification {
        val text = listOf(phase, detail).filterNotNull().filter { it.isNotBlank() }.joinToString("  •  ")
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .setProgress(100, percent ?: 0, percent == null)
            .addAction(0, "Open", openAppIntent())
            .addAction(0, "Cancel", cancelIntent())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun goForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_PROGRESS, notification)
        }
    }

    private fun updateProgress(notification: Notification) {
        postNotification(NOTIF_PROGRESS, notification)
    }

    private fun showResult(title: String, saved: MediaSaver.Saved, mime: String, note: String?) {
        val body = listOfNotNull(title, saved.displayPath, note).joinToString("\n")
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Saved to ${saved.displayPath.substringBeforeLast('/')}")
            .setContentText(note ?: title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(saved.uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pending = runCatching {
            PendingIntent.getActivity(this, 3, view, PendingIntent.FLAG_IMMUTABLE)
        }.getOrNull()
        if (pending != null) builder.setContentIntent(pending)
        if (pending != null) builder.addAction(0, "Play", pending)

        postNotification(NOTIF_RESULT, builder.build())
    }

    private fun showFailure(title: String, message: String) {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Download failed")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        postNotification(NOTIF_RESULT, builder.build())
    }

    private fun stopEverything() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.parcelable(key: String): T? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(key, T::class.java)
    } else {
        getParcelableExtra(key) as? T
    }
