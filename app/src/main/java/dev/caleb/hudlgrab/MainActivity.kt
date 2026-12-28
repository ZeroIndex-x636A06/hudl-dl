package dev.caleb.hudlgrab

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dev.caleb.hudlgrab.ui.AppDialogs
import dev.caleb.hudlgrab.ui.AppRoot
import dev.caleb.hudlgrab.ui.theme.HudlDlTheme
import dev.caleb.hudlgrab.web.PasteAction
import dev.caleb.hudlgrab.web.PasteRules
import dev.caleb.hudlgrab.web.WebEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val vm: AppViewModel by viewModels()
    private lateinit var dialogs: AppDialogs
    private val pendingUrls = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 4)

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Read once, at the app's first HTTP request. A film loads over up to 12 connections (video and
        // audio); keeping only the default 5 open means a new TLS handshake for most segments.
        System.setProperty("http.maxConnections", "12")
        vm.attachWeb(this)
        dialogs = AppDialogs(this, vm.prefs)

        // Collect for the Activity's whole life so OpenExternal and Toast are never dropped.
        lifecycleScope.launch {
            vm.webEvents.collect { event ->
                when (event) {
                    is WebEvent.Toast -> toast(event.text)
                    is WebEvent.OpenExternal -> openExternally(event.url)
                    // Browse shows its own "video found" snackbar.
                    is WebEvent.Captured -> Unit
                }
            }
        }

        setContent { HudlDlTheme { AppRoot(vm, dialogs, pendingUrls) } }

        requestNotificationPermission()
        if (savedInstanceState == null) handleIntent(intent)
        dialogs.checkForUpdates(manual = false)
        lifecycleScope.launch(Dispatchers.IO) {
            YtDlpUpdater.ensureLatest(applicationContext, vm.prefs, force = false)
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

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val raw = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }?.trim().orEmpty()
        if (raw.isBlank()) return

        when (val action = PasteRules.parse(raw)) {
            is PasteAction.Download -> {
                val stream = FoundStream(
                    url = action.url,
                    kind = action.kind,
                    pageUrl = Prefs.DEFAULT_START,
                    pageTitle = "Shared link",
                    source = "intent",
                )
                StreamRepo.add(stream)
                // Test hook: `adb shell am start ... --ez force_ytdlp true` skips the native engine.
                val queued = DownloadBus.state.value != null
                vm.download(stream, forceYtDlp = intent.getBooleanExtra("force_ytdlp", false))
                toast(if (queued) "Added to queue" else "Download started — you can keep browsing.")
            }
            is PasteAction.Open -> pendingUrls.tryEmit(action.url)
            PasteAction.Invalid -> Unit
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.setActivityResumed(true)
        dialogs.resumePendingInstall()
    }

    override fun onPause() {
        vm.setActivityResumed(false)
        super.onPause()
    }

    override fun onDestroy() {
        // The ViewModel outlives a rotation; just stop pointing the WebView at this Activity.
        vm.detachWeb()
        super.onDestroy()
    }

    private fun openExternally(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            .onFailure { toast("No app can open that link") }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
