package dev.caleb.hudlgrab.ui.browse

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.DownloadBus
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.StreamRepo
import dev.caleb.hudlgrab.ui.AppMenu
import dev.caleb.hudlgrab.ui.BROWSE_MENU
import dev.caleb.hudlgrab.ui.MenuItem
import dev.caleb.hudlgrab.ui.WebHost
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.BrowseBar
import dev.caleb.hudlgrab.web.BrowseRules
import dev.caleb.hudlgrab.web.DownloadAction

/** Stub: Task 10 builds the full Browse (bottom-bar states, chooser, queue). */
@Composable
fun BrowseScreen(
    vm: AppViewModel,
    url: String?,
    onHome: () -> Unit,
    onMenu: (MenuItem) -> Unit,
) {
    val web = vm.web
    val context = LocalContext.current
    val pageUrl by web.url.collectAsStateWithLifecycle()
    val progress by web.progress.collectAsStateWithLifecycle()
    val items by StreamRepo.items.collectAsStateWithLifecycle()
    val running by DownloadBus.state.collectAsStateWithLifecycle()
    val queue by DownloadBus.queue.collectAsStateWithLifecycle()

    LaunchedEffect(url) {
        if (url != null) web.load(url) else if (web.url.value.isBlank()) web.load(Prefs.DEFAULT_START)
    }

    BackHandler { if (web.canGoBack()) web.goBack() else onHome() }

    val busy = buildSet {
        running?.let { add(it.key) }
        queue.forEach { add(it.key) }
    }
    val bar = BrowseRules.barState(items, pageUrl, busy, running != null)

    Column(Modifier.fillMaxSize().background(Brand.ink).imePadding()) {
        Row(
            Modifier.background(Brand.surface).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onHome) { Icon(Icons.Filled.Home, contentDescription = "Home") }
            Row(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp))
                    .background(Brand.surfaceHi).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = Brand.muted, modifier = Modifier.height(14.dp))
                Text(
                    BrowseRules.addressLabel(pageUrl),
                    Modifier.padding(start = 8.dp),
                    color = Brand.text,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { web.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Reload") }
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
        WebHost(web, Modifier.weight(1f).fillMaxWidth())

        Row(
            Modifier.fillMaxWidth().background(Brand.surface).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val running = running
            val text = when {
                running != null -> running.percent?.let { "Downloading $it%" } ?: "Downloading…"
                bar is BrowseBar.Ready -> bar.title
                bar is BrowseBar.Idle -> bar.hint
                else -> ""
            }
            Text(
                text,
                Modifier.weight(1f).padding(end = 12.dp),
                color = if (bar is BrowseBar.Ready) Brand.text else Brand.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val ready = bar as? BrowseBar.Ready
            Button(
                enabled = ready != null && ready.action != DownloadAction.QUEUED,
                onClick = {
                    ready?.streams?.firstOrNull()?.let {
                        vm.download(it)
                        Toast.makeText(context, "Download started — you can keep browsing.", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Brand.accent),
            ) {
                Text(
                    when (ready?.action) {
                        DownloadAction.ADD_TO_QUEUE -> "Add to queue"
                        DownloadAction.QUEUED -> "Queued"
                        else -> "Download"
                    },
                )
            }
        }
    }
}
