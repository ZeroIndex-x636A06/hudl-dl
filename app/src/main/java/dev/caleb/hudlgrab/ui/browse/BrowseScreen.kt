package dev.caleb.hudlgrab.ui.browse

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.DownloadBus
import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.StreamRepo
import dev.caleb.hudlgrab.ui.AppMenu
import dev.caleb.hudlgrab.ui.BROWSE_MENU
import dev.caleb.hudlgrab.ui.MenuItem
import dev.caleb.hudlgrab.ui.WebHost
import dev.caleb.hudlgrab.ui.common.DownloadDock
import dev.caleb.hudlgrab.ui.common.RoundIcons
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.BrowseRules
import dev.caleb.hudlgrab.web.WebEvent
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowseScreen(
    vm: AppViewModel,
    url: String?,
    onHome: () -> Unit,
    onMenu: (MenuItem) -> Unit,
    onPlay: (videoKey: String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val web = vm.web
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val pageUrl by web.url.collectAsStateWithLifecycle()
    val progress by web.progress.collectAsStateWithLifecycle()
    val items by StreamRepo.items.collectAsStateWithLifecycle()
    val running by DownloadBus.state.collectAsStateWithLifecycle()
    val queue by DownloadBus.queue.collectAsStateWithLifecycle()
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var chooserOpen by remember { mutableStateOf(false) }

    // Load the url argument once per navigation (this back-stack entry), not on every re-entry.
    var consumed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(url) {
        if (url != null) {
            if (!consumed) {
                consumed = true
                web.load(url)
            }
        } else if (web.url.value.isBlank()) {
            web.load(Prefs.DEFAULT_START)
        }
    }

    // Hudl bounced us to its login: the session is gone, so go back through Sign-in.
    LaunchedEffect(pageUrl, signedIn) {
        if (signedIn && BrowseRules.isSignInPage(pageUrl)) {
            vm.setSignedIn(false)
            onSessionExpired()
        }
    }

    // "Video found" for the page being viewed, at most every 3.5 s.
    LaunchedEffect(Unit) {
        var last = 0L
        web.events.collect { event ->
            if (event is WebEvent.Captured && event.stream.pageUrl == web.url.value) {
                val now = System.currentTimeMillis()
                if (now - last > 3500) {
                    last = now
                    launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar("Video found — ready to download")
                    }
                }
            }
        }
    }

    BackHandler { if (web.canGoBack()) web.goBack() else onHome() }

    val busy = buildSet {
        running?.let { add(it.key) }
        queue.forEach { add(it.key) }
    }
    val bar = BrowseRules.barState(items, pageUrl, busy, running != null)

    fun startDownload(stream: FoundStream) {
        val queued = running != null
        vm.download(stream)
        Toast.makeText(context, if (queued) "Added to queue" else "Download started — you can keep browsing.", Toast.LENGTH_SHORT).show()
    }

    Column(Modifier.fillMaxSize().background(Brand.ink).imePadding()) {
        Row(
            Modifier.background(Brand.surface).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Tap: the app's Home. Long-press: Hudl's own homepage.
            Box(
                Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                    onClick = onHome,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        web.load(Prefs.DEFAULT_START)
                    },
                    onLongClickLabel = "Open Hudl's homepage",
                    role = Role.Button,
                ),
                contentAlignment = Alignment.Center,
            ) { Icon(RoundIcons.Home, contentDescription = "Home", tint = Brand.text) }
            Row(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp))
                    .background(Brand.surfaceHi).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = Brand.muted, modifier = Modifier.size(14.dp))
                val label = BrowseRules.addressLabel(pageUrl)
                val host = label.substringBefore(" / ")
                val rest = label.removePrefix(host)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = Brand.text)) { append(host) }
                        withStyle(SpanStyle(color = Brand.muted)) { append(rest) }
                    },
                    Modifier.padding(start = 8.dp),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { web.reload() }) { Icon(RoundIcons.Refresh, contentDescription = "Reload", tint = Brand.text) }
            AppMenu(BROWSE_MENU, onMenu)
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Brand.stroke)) {
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = Brand.accent,
                    trackColor = Brand.stroke,
                    drawStopIndicator = {},
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            WebHost(web, Modifier.fillMaxSize())
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                Snackbar(it, containerColor = Brand.surfaceHi, contentColor = Brand.text, actionColor = Brand.accent)
            }
        }
        DownloadDock(vm, onPlay)
        BrowseBottomBar(bar) {
            val ready = bar as? dev.caleb.hudlgrab.web.BrowseBar.Ready ?: return@BrowseBottomBar
            if (ready.streams.size > 1) chooserOpen = true else startDownload(ready.streams.first())
        }
    }

    val ready = bar as? dev.caleb.hudlgrab.web.BrowseBar.Ready
    if (chooserOpen && ready != null) {
        StreamChooserSheet(
            streams = ready.streams,
            onDownload = {
                chooserOpen = false
                startDownload(it)
            },
            onDismiss = { chooserOpen = false },
        )
    }
}
