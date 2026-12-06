package dev.caleb.hudlgrab

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var web: WebView
    private lateinit var dot: TextView
    private lateinit var statusText: TextView
    private lateinit var hint: TextView
    private lateinit var streamsBtn: MaterialButton
    private lateinit var pasteBtn: MaterialButton
    private lateinit var menuBtn: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var topBar: View
    private lateinit var bottomBar: View

    private val handler = Handler(Looper.getMainLooper())
    private var sheet: StreamSheet? = null
    private var lastSnackAt = 0L
    private var loginHintShown = false

    @Volatile private var pageUrl: String = ""
    @Volatile private var pageTitle: String = ""

    private var pendingRelease: UpdateChecker.Release? = null
    private var pendingApk: File? = null

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        bindViews()
        applyInsets()
        setupWebView()
        setupUi()
        observe()
        requestNotificationPermission()

        val consumed = handleIntent(intent)
        if (!consumed && savedInstanceState == null) {
            web.loadUrl(Prefs.DEFAULT_START)
        }
        maybeShowIntro()
        checkForUpdates(manual = false)
        lifecycleScope.launch(Dispatchers.IO) {
            YtDlpUpdater.ensureLatest(applicationContext, prefs, force = false)
        }
    }

    private fun bindViews() {
        web = findViewById(R.id.web)
        dot = findViewById(R.id.dot)
        statusText = findViewById(R.id.statusText)
        hint = findViewById(R.id.hint)
        streamsBtn = findViewById(R.id.streams)
        pasteBtn = findViewById(R.id.paste)
        menuBtn = findViewById(R.id.menuBtn)
        progress = findViewById(R.id.progress)
        topBar = findViewById(R.id.topBar)
        bottomBar = findViewById(R.id.bottomBar)
    }

    private fun applyInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // ---- WebView -------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = userAgentForWebView()
        }
        CookieManagerHolder.accept(web)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun found(url: String?, type: String?) {
                if (url.isNullOrBlank()) return
                handlePageUrl(url, type.orEmpty())
            }
        }, "AndroidGrab")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") {
                    openExternally(uri.toString())
                    return true
                }
                val host = uri.host.orEmpty()
                if (host.equals("accounts.google.com", true) ||
                    host.equals("appleid.apple.com", true)
                ) {
                    toast("That sign-in provider blocks in-app browsers. Use Hudl email & password instead.")
                    openExternally(uri.toString())
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                pageUrl = url
                statusText.text = "loading…"
                dot.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
            }

            // Hudl is a single-page app: pushState navigations never fire onPageStarted,
            // so keep the page URL (used as Referer and as the stream's source) current here.
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                pageUrl = url
            }

            override fun onPageFinished(view: WebView, url: String) {
                pageUrl = view.url ?: url
                pageTitle = view.title.orEmpty()
                injectSniffer(view)
                maybeLoginHint(pageUrl)
                refreshChrome()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    statusText.text = "page error"
                    toast("Couldn't load page: ${error.description}")
                }
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                if (!request.isForMainFrame) {
                    val url = request.url.toString()
                    if (!StreamClassifier.isNoise(url)) {
                        val kind = StreamClassifier.classify(url)
                        if (kind != null) {
                            capture(url, kind, normalizeHeaders(request.requestHeaders), "network")
                        }
                    }
                }
                return null
            }
        }

        web.setDownloadListener { url, _, _, mimetype, _ ->
            val kind = StreamClassifier.classify(url, mimetype)
            if (kind != null && !StreamClassifier.isNoise(url)) {
                capture(url, kind, emptyMap(), "download")
                toast("Captured a direct video link.")
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (newProgress in 1..99) {
                    progress.visibility = View.VISIBLE
                    progress.isIndeterminate = false
                    progress.setProgressCompat(newProgress, true)
                } else {
                    progress.visibility = View.GONE
                }
            }

            override fun onReceivedTitle(view: WebView, title: String) {
                pageTitle = title
            }
        }
    }

    private object CookieManagerHolder {
        fun accept(web: WebView) {
            android.webkit.CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(web, true)
            }
        }
    }

    private fun injectSniffer(view: WebView) {
        view.evaluateJavascript("!!window.__hgInstalled") { installed ->
            if (installed != "true") view.evaluateJavascript(SNIFFER_JS, null)
        }
    }

    private val injectLoop = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                injectSniffer(web)
                handler.postDelayed(this, 2000)
            }
        }
    }

    private fun maybeLoginHint(url: String) {
        if (!loginHintShown && NetFactory.hostOf(url)?.contains("identity.hudl.com") == true) {
            loginHintShown = true
            Snackbar.make(findViewById(R.id.root), "Tip: if “Continue with Google” fails, sign in with email & password.", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun normalizeHeaders(raw: Map<String, String>): Map<String, String> {
        val keep = setOf("cookie", "referer", "origin", "authorization", "user-agent")
        val out = HashMap<String, String>()
        raw.forEach { (k, v) ->
            val lk = k.lowercase()
            if (lk in keep || lk.startsWith("x-")) out[lk] = v
        }
        return out
    }

    // ---- capture -------------------------------------------------------

    private fun handlePageUrl(url: String, contentType: String) {
        if (StreamClassifier.isNoise(url)) return
        val kind = StreamClassifier.classify(url, contentType) ?: return
        capture(url, kind, emptyMap(), "page")
    }

    private fun capture(url: String, kind: StreamKind, headers: Map<String, String>, source: String) {
        val stream = FoundStream(
            url = url,
            kind = kind,
            pageUrl = pageUrl,
            pageTitle = pageTitle,
            headers = headers,
            source = source,
        )
        val isNew = StreamRepo.add(stream)
        if (isNew) {
            runOnUiThread {
                refreshChrome()
                val now = System.currentTimeMillis()
                if (now - lastSnackAt > 3500) {
                    lastSnackAt = now
                    Snackbar.make(
                        findViewById(R.id.root),
                        "${if (kind == StreamKind.HLS) "HLS" else "MP4"} stream captured",
                        Snackbar.LENGTH_LONG,
                    ).setAction("Download") { beginDownload(stream) }.show()
                }
            }
        }
    }

    // ---- UI ------------------------------------------------------------

    private fun setupUi() {
        pasteBtn.setOnClickListener { onPaste() }
        streamsBtn.setOnClickListener { onStreamsButton() }
        menuBtn.setOnClickListener { showMenu() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    sheet?.isShowing == true -> sheet?.dismiss()
                    web.canGoBack() -> web.goBack()
                    else -> finish()
                }
            }
        })
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { StreamRepo.items.collect { refreshChrome() } }
                launch { DownloadBus.state.collect { renderDownload(it) } }
                launch {
                    DownloadBus.result.collect {
                        if (it != null) {
                            renderDownload(it)
                            DownloadBus.clearResult()
                        }
                    }
                }
                launch { UpdateBus.state.collect { renderUpdate(it) } }
            }
        }
    }

    private fun refreshChrome() {
        val items = StreamRepo.items.value
        val n = items.size
        sheet?.update(items)

        // While a download runs, renderDownload() owns the status line, hint and button.
        if (DownloadBus.state.value is DlState.Running) return

        dot.setTextColor(ContextCompat.getColor(this, if (n > 0) R.color.ok else R.color.muted))
        statusText.text = when (n) {
            0 -> "ready"
            1 -> "1 stream captured"
            else -> "$n streams captured"
        }

        when {
            n == 0 -> {
                hint.text = getString(R.string.capture_hint)
                streamsBtn.text = "0 streams"
                streamsBtn.isEnabled = false
            }
            n == 1 -> {
                hint.text = "Ready — tap to save the full video."
                streamsBtn.text = "⬇  Download now"
                streamsBtn.isEnabled = true
            }
            else -> {
                hint.text = "Multiple angles / qualities captured."
                streamsBtn.text = "Review $n streams"
                streamsBtn.isEnabled = true
            }
        }
    }

    private fun onStreamsButton() {
        val items = StreamRepo.items.value
        when (items.size) {
            0 -> openSheet()
            1 -> beginDownload(items[0])
            else -> openSheet()
        }
    }

    private fun openSheet() {
        val dialog = sheet ?: StreamSheet(this) { stream, action ->
            when (action) {
                StreamSheet.Action.COPY -> {
                    copyToClipboard(stream.url)
                    toast("Link copied")
                }
                StreamSheet.Action.SHARE -> shareText(stream.url)
                StreamSheet.Action.DOWNLOAD -> {
                    sheet?.dismiss()
                    beginDownload(stream)
                }
            }
        }.also { sheet = it }
        dialog.show(StreamRepo.items.value)
    }

    private fun showMenu() {
        val popup = PopupMenu(this, menuBtn)
        val reload = 1
        val startPage = 2
        val changeStart = 3
        val paste = 4
        val checkUpdates = 5
        val updateSettings = 6
        val clearList = 7
        val signOut = 8
        val about = 9
        val updateYtdlp = 10

        popup.menu.apply {
            add(0, reload, 0, "Reload page")
            add(0, startPage, 1, "Open start page")
            add(0, changeStart, 2, "Change start page…")
            add(0, paste, 3, "Paste stream URL…")
            add(0, checkUpdates, 4, "Check for updates")
            add(0, updateSettings, 5, "Update settings…")
            add(0, updateYtdlp, 6, "Update yt-dlp now")
            add(0, clearList, 7, "Clear captured list")
            add(0, signOut, 8, "Sign out / clear cookies")
            add(0, about, 9, "How it works")
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                reload -> web.reload()
                startPage -> web.loadUrl(Prefs.DEFAULT_START)
                changeStart -> changeStartPage()
                paste -> showPasteDialog(null)
                checkUpdates -> {
                    prefs.lastUpdateCheck = 0
                    checkForUpdates(manual = true)
                }
                updateSettings -> showUpdateSettings()
                updateYtdlp -> updateYtDlpNow()
                clearList -> {
                    StreamRepo.clear()
                    toast("Captured list cleared")
                }
                signOut -> confirmSignOut()
                about -> showAbout()
            }
            true
        }
        popup.show()
    }

    private fun updateYtDlpNow() {
        toast("Checking the latest yt-dlp…")
        lifecycleScope.launch {
            val version = withContext(Dispatchers.IO) {
                YtDlpUpdater.ensureLatest(this@MainActivity, prefs, force = true)
            }
            if (isFinishing || isDestroyed) return@launch
            if (version != null) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("yt-dlp ready")
                    .setMessage("Using yt-dlp $version. Updates are checked automatically once a day.")
                    .setPositiveButton("Close", null)
                    .show()
            } else {
                toast("Couldn't update yt-dlp right now.")
            }
        }
    }

    // ---- actions -------------------------------------------------------

    private fun onPaste() {
        val clip = getSystemService(ClipboardManager::class.java)
            ?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()

        if (clip.isNullOrBlank()) {
            showPasteDialog(null)
            return
        }
        val kind = StreamClassifier.classify(clip)
        when {
            kind != null && !StreamClassifier.isNoise(clip) -> {
                val stream = FoundStream(
                    url = clip,
                    kind = kind,
                    pageUrl = (web.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: Prefs.DEFAULT_START),
                    pageTitle = "Pasted link",
                    source = "paste",
                )
                StreamRepo.add(stream)
                beginDownload(stream)
            }
            clip.startsWith("http://") || clip.startsWith("https://") -> web.loadUrl(clip)
            else -> {
                toast("Clipboard isn't a link")
                showPasteDialog(clip)
            }
        }
    }

    private fun showPasteDialog(initial: String?) {
        val input = EditText(this).apply {
            hint = "https://… .m3u8 or .mp4"
            setText(initial.orEmpty())
            setSelection(text.length)
            setPadding(56, 32, 56, 0)
        }
        val box = FrameLayout(this).apply { addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Paste a link")
            .setMessage("A Hudl page will open; a direct .m3u8 / .mp4 link will be grabbed.")
            .setView(box)
            .setPositiveButton("Open page") { _, _ ->
                val v = input.text.toString().trim()
                if (v.startsWith("http")) web.loadUrl(v) else toast("Enter a full URL")
            }
            .setNeutralButton("Grab stream") { _, _ ->
                val v = input.text.toString().trim()
                val kind = StreamClassifier.classify(v)
                if (kind != null) {
                    val stream = FoundStream(
                        url = v,
                        kind = kind,
                        pageUrl = (web.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: Prefs.DEFAULT_START),
                        pageTitle = "Pasted link",
                        source = "paste",
                    )
                    StreamRepo.add(stream)
                    beginDownload(stream)
                } else {
                    toast("That doesn't look like a media link")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** One tap always grabs the best video with its best audio: no prompts, no quality cap. */
    private fun beginDownload(stream: FoundStream, forceYtDlp: Boolean = false) {
        DownloadService.start(this, stream, stream.url, displayTitle(stream), forceYtDlp)
        toast("Download started — you can keep browsing.")
    }

    private fun displayTitle(stream: FoundStream): String {
        val t = stream.pageTitle
            .replace(Regex("\\s*[|\\-•]\\s*Hudl\\s*$", RegexOption.IGNORE_CASE), "")
            .trim()
        if (t.length > 2 && !t.equals("Hudl", true)) return t
        val f = stream.fileName.substringBeforeLast('.').trim()
        return f.ifBlank { "Hudl video" }
    }

    // ---- download state ------------------------------------------------

    private fun renderDownload(state: DlState?) {
        when (state) {
            null -> {
                progress.visibility = View.GONE
                refreshChrome()
            }
            is DlState.Running -> {
                progress.visibility = View.VISIBLE
                val pct = state.percent
                if (pct == null) {
                    progress.isIndeterminate = true
                } else {
                    progress.isIndeterminate = false
                    progress.setProgressCompat(pct, true)
                }
                statusText.text = if (pct != null) "$pct%" else "working…"
                hint.text = listOf(state.phase, state.detail).filter { it.isNotBlank() }.joinToString("  •  ")
                streamsBtn.isEnabled = false
                dot.setTextColor(ContextCompat.getColor(this, R.color.accent))
            }
            // Done/Failed are one-shot: clear them once shown, or the StateFlow would
            // replay the snackbar/dialog every time the activity comes back to the front.
            is DlState.Done -> {
                progress.visibility = View.GONE
                val bar = Snackbar.make(
                    findViewById(R.id.root),
                    "Saved to ${state.path}" + (state.note?.let { "\n$it" } ?: ""),
                    Snackbar.LENGTH_LONG,
                )
                state.uri?.let { uri ->
                    bar.setAction("Open") { openMedia(uri, state.mime) }
                }
                bar.show()
            }
            is DlState.Failed -> {
                progress.visibility = View.GONE
                AlertDialog.Builder(this)
                    .setTitle("Download failed")
                    .setMessage(state.message)
                    .setPositiveButton("Copy stream link") { _, _ -> copyToClipboard(state.stream.url) }
                    .setNeutralButton("Retry") { _, _ -> beginDownload(state.stream) }
                    .setNegativeButton("Close", null)
                    .show()
            }
        }
    }

    private fun openMedia(uri: Uri, mime: String) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }
            .onFailure { toast("No app can open ${mime}") }
    }

    // ---- updates -------------------------------------------------------

    private fun checkForUpdates(manual: Boolean) {
        val repo = prefs.updateRepo
        if (repo.isBlank()) {
            if (manual) toast("No update repo configured. Set one in Update settings…")
            return
        }
        if (!manual && System.currentTimeMillis() - prefs.lastUpdateCheck < UPDATE_INTERVAL_MS) return
        prefs.lastUpdateCheck = System.currentTimeMillis()

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { UpdateChecker(prefs).latest() }
            }
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { release ->
                if (release == null) {
                    if (manual) toast("You're up to date (${BuildConfig.VERSION_NAME})")
                    return@onSuccess
                }
                if (!UpdateChecker.isNewer(release.version, BuildConfig.VERSION_NAME)) {
                    if (manual) toast("You're up to date (${BuildConfig.VERSION_NAME})")
                    return@onSuccess
                }
                if (!manual && release.version == prefs.skippedVersion) return@onSuccess
                showUpdateDialog(release)
            }.onFailure { error ->
                if (manual) toast("Update check failed: ${error.message ?: "unknown error"}")
            }
        }
    }

    private fun showUpdateDialog(release: UpdateChecker.Release) {
        val sizeText = if (release.size > 0) "\n\nDownload size: ${Fmt.bytes(release.size)}" else ""
        val notes = release.notes.trim().take(1400).ifBlank { "No release notes." }
        AlertDialog.Builder(this)
            .setTitle("Update available — v${release.version}")
            .setMessage("Installed: ${BuildConfig.VERSION_NAME}$sizeText\n\n$notes")
            .setPositiveButton("Download & install") { _, _ -> requestInstall(release) }
            .setNeutralButton("Later", null)
            .setNegativeButton("Skip this version") { _, _ -> prefs.skippedVersion = release.version }
            .show()
    }

    private fun requestInstall(release: UpdateChecker.Release) {
        if (!canInstallPackages()) {
            pendingRelease = release
            toast("Allow installs for Hudl-dl, then tap Update again.")
            openUnknownSourcesSettings()
            return
        }
        UpdateService.start(this, release.apkUrl, release.version, release.digest, release.size)
        toast("Downloading update…")
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            runCatching { packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    private fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        "package:$packageName".toUri(),
                    )
                )
            }.onFailure { toast("Open Settings → Apps → Hudl-dl → Install unknown apps") }
        }
    }

    private fun installApk(file: File) {
        if (!file.exists()) {
            toast("Update file is missing — download again.")
            return
        }
        if (!canInstallPackages()) {
            pendingApk = file
            toast("Allow installs for Hudl-dl, then return here.")
            openUnknownSourcesSettings()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            // CLEAR_TASK: a leftover installer task for the same file would otherwise just be
            // brought to the front (showing its old result) instead of starting this install.
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK,
            )
        }
        runCatching { startActivity(install) }
            .onFailure {
                toast("No package installer available on this device.")
                pendingApk = file
            }
    }

    /** True while the status line shows update-download progress that must be undone. */
    private var showingUpdateProgress = false

    /** Hands the progress bar and hint back to whatever normally owns them. */
    private fun endUpdateProgress() {
        if (!showingUpdateProgress) return
        showingUpdateProgress = false
        if (DownloadBus.state.value !is DlState.Running) progress.visibility = View.GONE
        refreshChrome()
    }

    private fun renderUpdate(state: UpdateBus.State?) {
        when (state) {
            null -> endUpdateProgress()
            is UpdateBus.State.Progress -> {
                showingUpdateProgress = true
                progress.visibility = View.VISIBLE
                val pct = state.percent
                if (pct == null) {
                    progress.isIndeterminate = true
                    hint.text = "Downloading update…"
                } else {
                    progress.isIndeterminate = false
                    progress.setProgressCompat(pct, true)
                    hint.text = "Downloading update • $pct% • ${Fmt.bytes(state.done)}"
                }
            }
            is UpdateBus.State.Ready -> {
                endUpdateProgress()
                UpdateBus.set(null)
                pendingApk = state.file
                installApk(state.file)
            }
            is UpdateBus.State.Error -> {
                endUpdateProgress()
                UpdateBus.set(null)
                AlertDialog.Builder(this)
                    .setTitle("Update failed")
                    .setMessage(state.message)
                    .setPositiveButton("Close", null)
                    .show()
            }
        }
    }

    private fun showUpdateSettings() {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(56, 24, 56, 0)
        }
        val repoField = EditText(this).apply {
            hint = "owner/repo"
            setText(prefs.updateRepo)
        }
        val apiField = EditText(this).apply {
            hint = "API base (leave blank for GitHub)"
            setText(prefs.updateApiBase.orEmpty())
        }
        val tokenField = EditText(this).apply {
            hint = "GitHub token (only for private repos)"
            setText(prefs.updateToken.orEmpty())
        }
        container.addView(repoField)
        container.addView(apiField)
        container.addView(tokenField)

        AlertDialog.Builder(this)
            .setTitle("Update settings")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                prefs.updateRepo = repoField.text.toString().trim()
                prefs.updateApiBase = apiField.text.toString().trim().ifBlank { null }
                prefs.updateToken = tokenField.text.toString().trim().ifBlank { null }
                prefs.lastUpdateCheck = 0
                toast("Update source saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- misc ----------------------------------------------------------

    private var introShownThisRun = false

    private fun maybeShowIntro() {
        // Intro flag was dropped from Prefs; Task 8 replaces this screen.
        if (introShownThisRun) return
        introShownThisRun = true
        AlertDialog.Builder(this)
            .setTitle("How Hudl-dl works")
            .setMessage(
                "1. Sign in to Hudl here — the app keeps the session, no cookie export.\n\n" +
                    "2. Open the film and press play.\n\n" +
                    "3. The stream is captured automatically. Tap “Download now”.\n\n" +
                    "Downloads land in Movies/Hudl-dl as MP4."
            )
            .setPositiveButton("Got it", null)
            .show()
    }

    private fun changeStartPage() {
        val input = EditText(this).apply {
            setText(Prefs.DEFAULT_START)
            setSelection(text.length)
            setPadding(56, 32, 56, 0)
        }
        val box = FrameLayout(this).apply { addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Start page")
            .setMessage("The page the app opens on launch (usually your Hudl home or team).")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().trim()
                if (v.startsWith("http")) {
                    web.loadUrl(v)
                } else {
                    toast("Enter a full URL")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Sign out?")
            .setMessage("This clears Hudl cookies and captured streams. You'll need to sign in again.")
            .setPositiveButton("Sign out") { _, _ ->
                android.webkit.CookieManager.getInstance().removeAllCookies(null)
                android.webkit.CookieManager.getInstance().flush()
                web.clearCache(true)
                web.clearFormData()
                web.clearHistory()
                StreamRepo.clear()
                loginHintShown = false
                web.loadUrl(Prefs.DEFAULT_START)
                toast("Signed out")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAbout() {
        lifecycleScope.launch {
            val ytdlp = withContext(Dispatchers.IO) {
                runCatching { YtDlpBridge.version(this@MainActivity) }.getOrNull()
            }
            if (isFinishing || isDestroyed) return@launch
            AlertDialog.Builder(this@MainActivity)
                .setTitle("How it works")
                .setMessage(
                    "Hudl-dl watches the WebView's own network traffic for HLS (.m3u8) " +
                        "and direct MP4 requests. When you press play, it replays that request " +
                        "with the same cookies and headers, downloads every segment and remuxes " +
                        "to MP4 on-device.\n\n" +
                        "If Hudl changes something and the fast engine can't finish, the " +
                        "embedded yt-dlp takes over automatically. It updates itself from " +
                        "PyPI in the background.\n\n" +
                        "The copy button gives you the signed manifest URL if you'd rather use " +
                        "yt-dlp on a computer.\n\n" +
                        "App version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                        "yt-dlp ${ytdlp ?: "unavailable"}"
                )
                .setPositiveButton("Close", null)
                .show()
        }
    }

    private fun copyToClipboard(text: String) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("stream", text))
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { startActivity(Intent.createChooser(send, "Share stream link")) }
    }

    private fun openExternally(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        runCatching { startActivity(intent) }
            .onFailure { toast("No app can open that link") }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun handleIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val raw = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }?.trim().orEmpty()
        if (raw.isBlank()) return false

        val kind = StreamClassifier.classify(raw)
        if (kind != null && !StreamClassifier.isNoise(raw)) {
            val stream = FoundStream(
                url = raw,
                kind = kind,
                pageUrl = Prefs.DEFAULT_START,
                pageTitle = "Shared link",
                source = "intent",
            )
            StreamRepo.add(stream)
            // Test hook: `adb shell am start ... --ez force_ytdlp true` skips the native engine.
            beginDownload(stream, forceYtDlp = intent.getBooleanExtra("force_ytdlp", false))
            return true
        }
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            web.loadUrl(raw)
            return true
        }
        return false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        handler.post(injectLoop)
        pendingRelease?.let { release ->
            if (canInstallPackages()) {
                pendingRelease = null
                requestInstall(release)
            }
        }
        pendingApk?.let { apk ->
            if (canInstallPackages()) {
                pendingApk = null
                installApk(apk)
            }
        }
    }

    override fun onPause() {
        handler.removeCallbacks(injectLoop)
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { web.destroy() }
        super.onDestroy()
    }

    companion object {
        private const val UPDATE_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }

    private val SNIFFER_JS = """
(function(){
  if (window.__hgInstalled) return;
  window.__hgInstalled = true;
  var post = function(u, t){
    try { if (u) AndroidGrab.found(String(u), t ? String(t) : ''); } catch (e) {}
  };
  // Media URLs inside JSON bodies (e.g. GraphQL hlsUrl fields). Undo JSON escaping
  // first, or a signed URL gets cut at its first \u0026 / \/.
  var fromJson = function(txt){
    if (!txt || txt.length > 3000000) return;
    txt = txt.replace(/\\\//g, '/').replace(/\\u0026/gi, '&');
    var m = txt.match(/https?:\/\/[^"'\s\\]+\.(?:m3u8|mp4)[^"'\s\\]*/gi);
    if (m) { for (var i = 0; i < m.length && i < 15; i++) post(m[i], 'json'); }
  };
  var media = /\.(m3u8|mp4|m4v)(\?|#|$)/i;
  var seen = {};
  try {
    var of = window.fetch;
    if (of) {
      window.fetch = function(input, init){
        var u = (typeof input === 'string') ? input : (input && input.url) || '';
        post(u, '');
        var p = of.apply(this, arguments);
        try {
          p.then(function(res){
            try {
              var ct = (res.headers && res.headers.get('content-type')) || '';
              if (/mpegurl|video\//i.test(ct)) post(res.url || u, ct);
              if (/json/i.test(ct) && res.clone) {
                res.clone().text().then(fromJson)['catch'](function(){});
              }
            } catch (e) {}
          })['catch'](function(){});
        } catch (e) {}
        return p;
      };
    }
  } catch (e) {}
  try {
    var oo = XMLHttpRequest.prototype.open;
    var os = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(m, u){
      try { this.__hgUrl = u; post(u, ''); } catch(e){}
      return oo.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function(){
      try {
        var xhr = this;
        xhr.addEventListener('load', function(){
          try {
            var ct = xhr.getResponseHeader('content-type') || '';
            if (/mpegurl|video\//i.test(ct)) post(xhr.responseURL || xhr.__hgUrl, ct);
            if (/json/i.test(ct) && (xhr.responseType === '' || xhr.responseType === 'text')) {
              fromJson(xhr.responseText);
            }
          } catch(e){}
        });
      } catch(e){}
      return os.apply(this, arguments);
    };
  } catch(e){}
  var scan = function(){
    try {
      // Only media-looking URLs, each once: this runs every 1.5 s for the page's lifetime.
      var entries = performance.getEntriesByType('resource');
      for (var i = 0; i < entries.length; i++) {
        var n = entries[i].name;
        if (!seen[n] && media.test(n)) { seen[n] = 1; post(n, ''); }
      }
      var vids = document.querySelectorAll('video');
      for (var j = 0; j < vids.length; j++) {
        var s = vids[j].currentSrc || vids[j].src || '';
        if (s && !seen[s]) { seen[s] = 1; post(s, ''); }
      }
    } catch(e){}
  };
  try { setInterval(scan, 1500); setTimeout(scan, 600); } catch(e){}
})();
""".trimIndent()
}
