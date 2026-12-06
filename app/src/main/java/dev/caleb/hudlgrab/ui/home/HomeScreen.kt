package dev.caleb.hudlgrab.ui.home

import android.Manifest
import android.app.Activity
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.R
import dev.caleb.hudlgrab.StreamRepo
import dev.caleb.hudlgrab.library.DeleteResult
import dev.caleb.hudlgrab.library.LibraryVideo
import dev.caleb.hudlgrab.library.mediaAccess
import dev.caleb.hudlgrab.library.shouldShowOlderRow
import dev.caleb.hudlgrab.ui.AppMenu
import dev.caleb.hudlgrab.ui.HOME_MENU
import dev.caleb.hudlgrab.ui.MenuItem
import dev.caleb.hudlgrab.ui.common.DownloadDock
import dev.caleb.hudlgrab.ui.common.shareVideo
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.PasteAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class MarkInfo(val counts: Map<String, Int>, val orphans: Int)

@Composable
fun HomeScreen(
    vm: AppViewModel,
    signedIn: Boolean,
    onOpenHudl: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onPlay: (videoKey: String) -> Unit,
    onMenu: (MenuItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rawVideos by vm.library.videos.collectAsStateWithLifecycle()
    // The same name and size in the current and a legacy folder share a key: keep the first (current folder).
    val videos = remember(rawVideos) { rawVideos.distinctBy { it.key } }
    val version by vm.store.version.collectAsStateWithLifecycle()
    var accessTick by remember { mutableIntStateOf(0) }
    val marks by produceState(MarkInfo(emptyMap(), 0), videos, version) {
        value = withContext(Dispatchers.IO) {
            MarkInfo(vm.store.markCounts(), vm.store.orphanCount(videos.map { it.key }.toSet()))
        }
    }
    var olderDismissed by remember { mutableStateOf(vm.prefs.olderRowDismissed) }
    val showOlder = remember(videos, marks, accessTick, olderDismissed) {
        shouldShowOlderRow(Build.VERSION.SDK_INT, mediaAccess(context), marks.orphans, olderDismissed)
    }

    var menuKey by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryVideo?>(null) }
    var consentFor by remember { mutableStateOf<LibraryVideo?>(null) }
    var showPaste by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        scope.launch { vm.library.refresh(); accessTick++ }
        onPauseOrDispose {}
    }

    fun finishDelete(video: LibraryVideo) {
        scope.launch {
            withContext(Dispatchers.IO) { vm.store.deleteVideo(video.key) }
            vm.library.refresh()
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val video = consentFor
        consentFor = null
        if (video != null && r.resultCode == Activity.RESULT_OK) {
            if (Build.VERSION.SDK_INT >= 30) {
                finishDelete(video)
            } else {
                // API 29 consent only grants write access: retry the delete, then drop the marks.
                scope.launch {
                    when (val again = withContext(Dispatchers.IO) { vm.library.delete(context, video) }) {
                        DeleteResult.Deleted -> finishDelete(video)
                        is DeleteResult.Failed -> Toast.makeText(context, again.message, Toast.LENGTH_SHORT).show()
                        is DeleteResult.NeedsConsent -> Toast.makeText(context, "Could not delete the video", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { vm.library.refresh(); accessTick++ }
    }

    fun delete(video: LibraryVideo) {
        scope.launch {
            when (val r = withContext(Dispatchers.IO) { vm.library.delete(context, video) }) {
                DeleteResult.Deleted -> finishDelete(video)
                is DeleteResult.NeedsConsent -> {
                    consentFor = video
                    consentLauncher.launch(IntentSenderRequest.Builder(r.sender).build())
                }
                is DeleteResult.Failed -> Toast.makeText(context, r.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun requestOlder() {
        val perms = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT == 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms)
    }

    val older: (@Composable () -> Unit)? = if (showOlder) {
        {
            OlderRow(
                onShow = { requestOlder() },
                onNotNow = {
                    vm.prefs.olderRowDismissed = true
                    olderDismissed = true
                },
            )
        }
    } else null

    fun rowActions(v: LibraryVideo) = RowActions(
        marks = marks.counts[v.key] ?: 0,
        menuOpen = menuKey == v.key,
        onClick = { onPlay(v.key) },
        onLongClick = { menuKey = v.key },
        onDismissMenu = { menuKey = null },
        onShare = { shareVideo(context, v.uri, v.mime) },
        onDelete = { confirmDelete = v },
    )

    val openHudlLabel = if (signedIn) "Open Hudl" else "Sign in to Hudl"
    val openHudlSub = if (signedIn) "Browse Hudl and download a video" else "Sign in to browse and download"

    Column(Modifier.fillMaxSize().background(Brand.ink)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= 600.dp) {
                Row(Modifier.fillMaxSize().statusBarsPadding()) {
                    Column(Modifier.width(320.dp).fillMaxSize().padding(24.dp)) {
                        Image(painterResource(R.drawable.logo_wordmark), null, Modifier.height(36.dp))
                        Text("Save Hudl film. Break down every play.", Modifier.padding(top = 8.dp, bottom = 24.dp), color = Brand.muted, fontSize = 15.sp)
                        BigCards(openHudlLabel, openHudlSub, onOpenHudl) { showPaste = true }
                        Spacer(Modifier.weight(1f))
                        Text("Saving to Movies/Hudl-dl", color = Brand.muted, fontSize = 13.sp)
                    }
                    Column(Modifier.weight(1f).fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("Your film · ${videos.size}", Modifier.weight(1f).padding(start = 8.dp))
                            HeaderActions(onMenu)
                        }
                        if (videos.isEmpty()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                older?.invoke()
                                EmptyBox()
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                older?.let { item(span = { GridItemSpan(maxLineSpan) }) { it() } }
                                items(videos, key = { it.key }) { v ->
                                    val a = rowActions(v)
                                    FilmCard(v, a.marks, a.menuOpen, a.onClick, a.onLongClick, a.onDismissMenu, a.onShare, a.onDelete)
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().statusBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.logo_wordmark), null, Modifier.weight(1f, false).height(32.dp))
                            Spacer(Modifier.weight(1f))
                            HeaderActions(onMenu)
                        }
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        if (videos.isEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                BigCards(openHudlLabel, openHudlSub, onOpenHudl) { showPaste = true }
                                Spacer(Modifier.height(4.dp))
                                SectionLabel("Your film · 0")
                                EmptyBox()
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                CompactButtons(openHudlLabel, onOpenHudl) { showPaste = true }
                                SectionLabel("Your film · ${videos.size}")
                            }
                        }
                    }
                    older?.let { item { it() } }
                    items(videos, key = { it.key }) { v ->
                        val a = rowActions(v)
                        FilmRow(v, a.marks, a.menuOpen, a.onClick, a.onLongClick, a.onDismissMenu, a.onShare, a.onDelete)
                    }
                }
            }
        }
        Box(Modifier.background(Brand.surface).navigationBarsPadding()) { DownloadDock(vm, onPlay) }
    }

    confirmDelete?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this video and its marks?") },
            text = { Text(v.title) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; delete(v) }) { Text("Delete", color = Color(0xFFFF8A80)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }

    if (showPaste) {
        PasteLinkSheet(
            onDismiss = { showPaste = false },
            onAction = { action ->
                showPaste = false
                when (action) {
                    is PasteAction.Download -> {
                        val stream = FoundStream(
                            url = action.url,
                            kind = action.kind,
                            pageUrl = Prefs.DEFAULT_START,
                            pageTitle = "Pasted link",
                            source = "paste",
                        )
                        StreamRepo.add(stream)
                        vm.download(stream)
                    }
                    is PasteAction.Open -> onOpenUrl(action.url)
                    PasteAction.Invalid -> Unit
                }
            },
        )
    }
}

private class RowActions(
    val marks: Int,
    val menuOpen: Boolean,
    val onClick: () -> Unit,
    val onLongClick: () -> Unit,
    val onDismissMenu: () -> Unit,
    val onShare: () -> Unit,
    val onDelete: () -> Unit,
)

@Composable
private fun HeaderActions(onMenu: (MenuItem) -> Unit) {
    IconButton(onClick = { onMenu(MenuItem.OPEN_FOLDER) }) {
        Icon(Icons.Rounded.FolderOpen, contentDescription = "Open film folder", tint = Brand.text)
    }
    IconButton(onClick = { onMenu(MenuItem.CHECK_UPDATES) }) {
        Icon(Icons.Rounded.Update, contentDescription = "Check for updates", tint = Brand.text)
    }
    AppMenu(HOME_MENU, onMenu)
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, color = Brand.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
}

@Composable
private fun EmptyBox(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(140.dp)
            .border(1.dp, Brand.stroke, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Nothing saved yet — open a video on Hudl and tap Download.",
            Modifier.padding(24.dp),
            color = Brand.muted,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun BigCards(openLabel: String, openSub: String, onOpen: () -> Unit, onPaste: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.accent).clickable(onClick = onOpen).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Language, null, tint = Color(0xFF131313), modifier = Modifier.padding(end = 16.dp))
            Column {
                Text(openLabel, color = Color(0xFF131313), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(openSub, color = Color(0xCC131313), fontSize = 13.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.surface).border(1.dp, Brand.stroke, RoundedCornerShape(16.dp))
                .clickable(onClick = onPaste).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Link, null, tint = Brand.accent, modifier = Modifier.padding(end = 16.dp))
            Column {
                Text("Paste link", color = Brand.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("A Hudl video page or stream link", color = Brand.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun CompactButtons(openLabel: String, onOpen: () -> Unit, onPaste: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onOpen,
            modifier = Modifier.weight(1f).height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Brand.accent),
        ) {
            Icon(Icons.Filled.Language, null)
            Text(openLabel, Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = onPaste,
            modifier = Modifier.weight(1f).height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(Icons.Filled.Link, null, tint = Brand.accent)
            Text("Paste link", Modifier.padding(start = 8.dp), color = Brand.text, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun OlderRow(onShow: () -> Unit, onNotNow: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Brand.surface, RoundedCornerShape(14.dp)).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Show older downloads", Modifier.weight(1f).clickable(onClick = onShow).padding(vertical = 14.dp), color = Brand.text)
        TextButton(onClick = onNotNow) { Text("Not now", color = Brand.muted) }
    }
}
