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

class DownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIF_PROGRESS = 0x51
        private const val NOTIF_RESULT_BASE = 0x100

        const val ACTION_START = "dev.caleb.hudlgrab.START"
        const val ACTION_CANCEL = "dev.caleb.hudlgrab.CANCEL"
        const val ACTION_REMOVE = "dev.caleb.hudlgrab.REMOVE"
        private const val EXTRA_KEY = "key"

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

        fun remove(context: Context, key: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_REMOVE
                putExtra(EXTRA_KEY, key)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelCurrent(context: Context) {
            val intent = Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var job: Job? = null
    private val queue = DownloadQueue()
    private val eta = EtaEstimator()
    private var resultCount = 0

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started via startForegroundService(), so we must reach startForeground()
        // before stopping, even for a malformed intent.
        val shown = queue.current?.title ?: "Video"
        goForeground(buildProgress(shown, "Preparing…", null, null))
        when (intent?.action) {
            ACTION_CANCEL -> {
                if (queue.current == null) {
                    stopEverything()
                } else {
                    job?.cancel()
                    job = null
                    onItemFinished()
                }
                return START_NOT_STICKY
            }
            ACTION_REMOVE -> {
                intent.getStringExtra(EXTRA_KEY)?.let { queue.remove(it) }
                publishQueue()
                if (queue.current == null) stopEverything()
                return START_NOT_STICKY
            }
        }

        val stream = intent?.parcelable<FoundStream>(EXTRA_STREAM)
        if (stream == null) {
            if (queue.current == null) stopEverything()
            return START_NOT_STICKY
        }
        val url = intent.getStringExtra(EXTRA_URL) ?: stream.url
        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: stream.pageTitle.takeIf { it.isNotBlank() }
            ?: "Hudl video"
        val item = QueueItem(
            key = StreamRepo.keyOf(url),
            stream = stream,
            url = url,
            title = title,
            forceYtDlp = intent.getBooleanExtra(EXTRA_FORCE_YTDLP, false),
            queued = false,
        )
        when (queue.enqueue(item)) {
            Enqueue.Started -> {
                publishQueue()
                startDownload(queue.current!!)
            }
            is Enqueue.Queued, Enqueue.Duplicate -> publishQueue()
        }
        return START_NOT_STICKY
    }

    private fun publishQueue() {
        DownloadBus.setQueue(queue.waiting.map { Waiting(it.key, it.title) })
    }

    /** Main thread only: moves on to the next waiting item, or shuts down. */
    private fun onItemFinished() {
        val next = queue.advance()
        publishQueue()
        if (next != null) {
            startDownload(next)
        } else {
            DownloadBus.set(null)
            stopEverything()
        }
    }

    private fun startDownload(item: QueueItem) {
        val stream = item.stream
        val url = item.url
        val title = item.title
        val forceYtDlp = item.forceYtDlp
        val key = item.key
        eta.reset()
        val position = queue.position
        val total = queue.total
        fun notifTitle() = if (queue.total > 1) "Downloading ${queue.position} of ${queue.total} · $title" else title
        DownloadBus.clearResult() // a Saved or Failed card ends when the next download starts
        DownloadBus.set(DlState.Running(title, "Preparing…", null, "", key, position, total, null))
        updateProgress(buildProgress(notifTitle(), "Preparing…", null, null))
        // LAZY so `job` is assigned before the body can reach finish(): a download
        // replaced by a newer one must not stop the service out from under it.
        val launched = scope.launch(start = CoroutineStart.LAZY) {
            val self = this
            var ytdlpReason: String? = null
            var lastNotify = 0L
            var lastPercent: Int? = -1
            var sawData = false
            var etaStage = Stage.DOWNLOAD
            fun isCurrent() = job === self.coroutineContext[Job]
            fun progress(p: Progress) {
                if ((p.percent ?: 0) > 0) sawData = true
                // Queue and ETA state belong to the main thread: hop there, then re-check.
                mainScope.launch {
                    if (!isCurrent()) return@launch
                    val now = System.currentTimeMillis()
                    // Each step runs at its own speed, so the estimate starts over with each one.
                    if (p.stage != etaStage) {
                        etaStage = p.stage
                        eta.reset()
                    }
                    val etaMs = eta.add(now, p.percent)
                    DownloadBus.set(
                        DlState.Running(title, p.phase, p.percent, p.detail, key, queue.position, queue.total, etaMs, p.stage),
                    )
                    // The system drops notification updates past ~5/s; per-segment ticks exceed that.
                    if (now - lastNotify >= 500 || p.percent != lastPercent) {
                        lastNotify = now
                        lastPercent = p.percent
                        updateProgress(buildProgress(notifTitle(), p.phase, p.percent, p.detail))
                    }
                }
            }
            fun finish() {
                mainScope.launch { if (isCurrent()) onItemFinished() }
            }
            var leftover: File? = null
            try {
                sweepCache()
                val net = buildNet(stream, url)
                val request = DownloadRequest(
                    url = url,
                    kind = stream.kind,
                    pageUrl = stream.pageUrl,
                    headers = stream.headers,
                    title = title,
                )
                val engine: DownloadEngine = when (stream.kind) {
                    StreamKind.HLS -> HlsDownloader(workDir, net)
                    StreamKind.MP4 -> DirectDownloader(workDir, net)
                }

                suspend fun runYtDlp(): DownloadOutcome? {
                    return try {
                        YtDlpBridge.download(
                            context = this@DownloadService,
                            workDir = workDir,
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
                    // yt-dlp needs the same space, and would only fail again after a long wait.
                    if (DownloadErrors.isStorage(t)) throw t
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
                requirePresent(file)
                var mime = outcome.mime
                // yt-dlp writes raw MPEG-TS bytes into a file named .mp4 when it has
                // no ffmpeg to remux with, so trust the content over the extension.
                if (mime != "video/mp2t" && looksLikeTs(file)) mime = "video/mp2t"
                if (mime == "video/mp2t") {
                    progress(Progress("Converting", 0, "Converting to MP4", Stage.CONVERT))
                    // Never derive this from the input's name: TS bytes in a ".mp4" file
                    // would make input and output the same path.
                    val mp4 = File(workDir, "remux_${System.currentTimeMillis()}.mp4")
                    val remuxed = TsRemuxer.remux(file, mp4) { pct ->
                        progress(Progress("Converting", pct, "Converting to MP4", Stage.CONVERT))
                    }
                    if (remuxed) {
                        file.delete()
                        file = mp4
                        leftover = mp4
                        mime = "video/mp4"
                    }
                    // else: saved as .ts to Downloads; still playable in VLC/MX.
                }
                if (mime == "video/mp4") {
                    progress(Progress("Saving", 0, "Writing the title", Stage.SAVE))
                    val tagged = Mp4Metadata.write(
                        file,
                        Mp4Metadata.Tags(
                            title = title,
                            artist = "Hudl",
                            comment = stream.pageUrl.takeIf { it.startsWith("http") },
                            date = java.text.SimpleDateFormat("yyyy", java.util.Locale.US)
                                .format(java.util.Date()),
                            encoder = "Hudl-dl",
                        ),
                    )
                    if (!tagged) Log.w(TAG, "Could not write MP4 tags to ${file.name}")
                }

                requirePresent(file)
                val saved = MediaSaver.save(
                    context = this@DownloadService,
                    src = file,
                    baseName = title,
                    mime = mime,
                    toDownloads = mime == "video/mp2t",
                ) { pct ->
                    progress(Progress("Saving", pct, "Saving to your phone", Stage.SAVE))
                }
                file.delete()

                if (isCurrent()) {
                    DownloadBus.set(null)
                    DownloadBus.setResult(
                        DlState.Done(title, saved.displayPath, saved.uri, mime, outcome.engine, outcome.note),
                    )
                }
                showResult(title, saved, mime, outcome.note)
                finish()
            } catch (t: Throwable) {
                leftover?.delete()
                if (t is CancellationException || !self.isActive) {
                    // Cancelled by the user; the service already moved on.
                    finish()
                    return@launch
                }
                Log.w(TAG, "Download failed for $url", t)
                val error = DownloadErrors.describe(t, item.queued, sawData)
                if (isCurrent()) {
                    DownloadBus.set(null)
                    DownloadBus.setResult(DlState.Failed(title, error.message, stream, error.kind, error.details))
                }
                showFailure(title, error.message)
                finish()
            }
        }
        job = launched
        launched.start()
    }

    /**
     * Where films are downloaded, converted and tagged before they are saved. Not [getCacheDir]:
     * Android deletes cache files when storage runs low, even mid-download, and a film plus its
     * converted copy is exactly what runs storage low.
     */
    private val workDir: File
        get() = File(noBackupFilesDir, "downloads").apply { mkdirs() }

    private fun requirePresent(file: File) {
        if (!file.isFile || file.length() == 0L) throw WorkFileMissingException(file)
    }

    /**
     * Deletes partial files a crash or force-stop left behind; on a long film they can be gigabytes.
     * Only one download runs at a time, so nothing here is still in use. Also clears the cache
     * folder that versions before 1.2.1 used.
     */
    private fun sweepCache() {
        val prefixes = listOf("hls_", "remux_", "direct_", "ytdlp_")
        for (dir in listOf(workDir, cacheDir)) {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && (prefixes.any { f.name.startsWith(it) } || f.name.endsWith(".tags.tmp"))) {
                    val size = f.length()
                    if (f.delete()) Log.i(TAG, "Removed leftover ${f.name} (${Fmt.bytes(size)})")
                }
            }
            File(dir, "ytdlp").deleteRecursively()
        }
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
            .setSmallIcon(R.drawable.ic_notification)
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
            .setSmallIcon(R.drawable.ic_notification)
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

        postNotification(NOTIF_RESULT_BASE + resultCount++, builder.build())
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
        postNotification(NOTIF_RESULT_BASE + resultCount++, builder.build())
    }

    private fun stopEverything() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        mainScope.cancel()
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
