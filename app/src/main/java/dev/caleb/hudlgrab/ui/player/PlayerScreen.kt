package dev.caleb.hudlgrab.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.OrientationEventListener
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.data.Mark
import dev.caleb.hudlgrab.library.LibraryVideo
import dev.caleb.hudlgrab.player.FineScrubStrip
import dev.caleb.hudlgrab.player.PlayerController
import dev.caleb.hudlgrab.player.PlayerMath
import dev.caleb.hudlgrab.player.PlayerState
import dev.caleb.hudlgrab.player.Timeline
import dev.caleb.hudlgrab.player.VideoSurface
import dev.caleb.hudlgrab.ui.theme.Brand
import android.widget.Toast
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun PlayerScreen(vm: AppViewModel, videoKey: String, onBack: () -> Unit) {
    val loaded by vm.library.loaded.collectAsState()
    val videos by vm.library.videos.collectAsState()
    val video = videos.firstOrNull { it.key == videoKey }
    when {
        video != null -> PlayerBody(vm, video, onBack)
        !loaded -> Box(Modifier.fillMaxSize().background(Brand.ink))
        else -> Column(
            Modifier.fillMaxSize().background(Brand.ink).statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Video not found", color = Brand.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("The file may have been moved or deleted.", color = Brand.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = onBack, modifier = Modifier.padding(top = 12.dp)) { Text("Back", color = Brand.accent) }
        }
    }
}

@Composable
private fun PlayerBody(vm: AppViewModel, video: LibraryVideo, onBack: () -> Unit) {
    val context = LocalContext.current
    val controller = remember(video.key) { PlayerController(context, video, vm.store, vm.viewModelScope) }
    DisposableEffect(controller) { onDispose { controller.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { controller.pauseAndSave() }

    val state by controller.state.collectAsState()
    val version by vm.store.version.collectAsState()
    val marks by produceState(emptyList<Mark>(), video.key, version) {
        value = withContext(Dispatchers.IO) { runCatching { vm.store.marks(video.key) }.getOrDefault(emptyList()) }
    }

    val config = LocalConfiguration.current
    val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Phones (and a folded foldable's cover screen) go fullscreen by turning sideways. Larger
    // screens keep their orientation and only hide the system bars.
    val isPhone = config.smallestScreenWidthDp < 600
    // Tablets and laptops have room for the video beside the marks list.
    val wide = config.screenWidthDp >= 600 && config.screenWidthDp > config.screenHeightDp * 1.25f
    // A sideways phone, or a sideways near-square screen (an unfolded foldable), opens fullscreen.
    // On a larger screen the exit button drops back to the stacked layout until the next rotation.
    var fullscreen by rememberSaveable(landscape) { mutableStateOf(!isPhone && landscape && !wide) }
    val immersive = fullscreen || (isPhone && landscape)
    val activity = context.findActivity()
    val view = LocalView.current
    LaunchedEffect(immersive) {
        val window = activity?.window ?: return@LaunchedEffect
        val c = WindowCompat.getInsetsController(window, view)
        if (immersive) {
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.let {
                it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(it.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    // After leaving fullscreen on a phone the screen is held upright until the phone is, so it
    // doesn't flip straight back to landscape; then auto-rotate takes over again.
    var unlockWhenUpright by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(unlockWhenUpright) {
        if (!unlockWhenUpright) return@DisposableEffect onDispose {}
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN && (degrees < 25 || degrees > 335)) {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    unlockWhenUpright = false
                }
            }
        }
        if (listener.canDetectOrientation()) {
            listener.enable()
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            unlockWhenUpright = false
        }
        onDispose { listener.disable() }
    }
    val toggleFullscreen: () -> Unit = {
        if (immersive) {
            fullscreen = false
            if (isPhone) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                unlockWhenUpright = true
            }
        } else {
            fullscreen = true
            unlockWhenUpright = false
            if (isPhone) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    BackHandler(enabled = immersive) { toggleFullscreen() }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var editingId by remember { mutableStateOf<Long?>(null) }
    val store = vm.store
    val actions = remember(controller, marks) {
        MarkActions(
            onPrev = { PlayerMath.prevMark(marks, controller.state.value.positionMs)?.let { controller.seekTo(it.startMs) } },
            onNext = { PlayerMath.nextMark(marks, controller.state.value.positionMs)?.let { controller.seekTo(it.startMs) } },
            onTap = { m -> if (m.endMs != null) controller.loopRange(m.startMs, m.endMs) else controller.seekTo(m.startMs) },
            onEdit = { editingId = it.id },
            onCommitLabel = { m, label ->
                if (editingId == m.id) editingId = null
                if (label != m.label) vm.viewModelScope.launch(Dispatchers.IO) { runCatching { store.rename(m.id, label) } }
            },
            onDelete = { m, onFailed ->
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) { runCatching { store.delete(m.id) }.getOrNull() }
                    if (deleted == null) {
                        onFailed()
                        return@launch
                    }
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar("Mark deleted", "Undo", duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) {
                        val restored = withContext(Dispatchers.IO) {
                            runCatching {
                                store.restore(deleted)
                                store.marks(video.key).any { it.id == deleted.id }
                            }.getOrDefault(false)
                        }
                        if (!restored) Toast.makeText(context, "Couldn't restore mark", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }
    val onAddMark = {
        val s = controller.state.value
        val start = if (s.ab.active) s.ab.a!! else s.positionMs
        val end = if (s.ab.active) s.ab.b else null
        scope.launch {
            val mark = withContext(Dispatchers.IO) {
                runCatching { store.addMark(video.key, video.displayName, video.size, start, end, "") }.getOrNull()
            }
            when {
                mark == null -> Toast.makeText(context, "Couldn't add mark", Toast.LENGTH_SHORT).show()
                // No marks list in fullscreen: confirm instead of opening the label editor.
                immersive -> {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar("Mark added", duration = SnackbarDuration.Short)
                }
                else -> editingId = mark.id
            }
        }
        Unit
    }

    Box(Modifier.fillMaxSize()) {
        when {
            immersive -> Fullscreen(controller, state, marks, video.title, toggleFullscreen, onAddMark)
            // Two panes only when there's width to spare (tablets, laptops); a near-square
            // unfolded foldable is better served by the stacked layout with a full-width video.
            wide -> TwoPane(controller, state, marks, video.title, onBack, toggleFullscreen, actions, editingId, onAddMark)
            else -> Portrait(controller, state, marks, video.title, onBack, toggleFullscreen, actions, editingId, onAddMark)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)) {
            Snackbar(it, containerColor = Brand.surfaceHi, contentColor = Brand.text, actionColor = Brand.accent)
        }
    }
}

@Composable
private fun Portrait(
    c: PlayerController,
    state: PlayerState,
    marks: List<Mark>,
    title: String,
    onBack: () -> Unit,
    onFullscreen: () -> Unit,
    actions: MarkActions,
    editingId: Long?,
    onAddMark: () -> Unit,
) {
    val listState = rememberLazyListState()
    ScrollToEditing(listState, marks, editingId, 2)
    // One scrolling list: player and controls first, then the marks, so the marks are always reachable.
    LazyColumn(Modifier.fillMaxSize().background(Brand.ink).statusBarsPadding().navigationBarsPadding().imePadding(), state = listState) {
        item(key = "player") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TopBar(title, onBack, onFullscreen)
                VideoSurface(c.player, onScrub = { c.skip(it) }, onTap = {}, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Column(Modifier.widthIn(max = 680.dp).padding(horizontal = 16.dp).padding(top = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Position(state, Modifier.weight(1f))
                        SpeedChips(state.speed, c::setSpeed)
                    }
                    Timeline(state, marks, onSeek = c::seekTo, modifier = Modifier.padding(top = 4.dp))
                    FineScrubStrip(state, marks, onScrub = c::seekTo)
                    Transport(c, Modifier.fillMaxWidth().padding(vertical = 10.dp), playing = state.playing, big = 76)
                    Tools(c, state, landscape = false, onAddMark = onAddMark)
                }
            }
        }
        item(key = "header") { Box(Modifier.padding(top = 8.dp)) { MarksHeader(marks.size, actions) } }
        markItems(marks, state.positionMs, editingId, actions)
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, onFullscreen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Brand.text) }
        Text(title, color = Brand.text, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = onFullscreen) { Icon(Icons.Filled.Fullscreen, "Fullscreen", tint = Brand.text, modifier = Modifier.size(28.dp)) }
    }
}

/** Wide screens: video and controls on the left, the marks list beside them. */
@Composable
private fun TwoPane(
    c: PlayerController,
    state: PlayerState,
    marks: List<Mark>,
    title: String,
    onBack: () -> Unit,
    onFullscreen: () -> Unit,
    actions: MarkActions,
    editingId: Long?,
    onAddMark: () -> Unit,
) {
    Row(Modifier.fillMaxSize().background(Brand.ink).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).fillMaxSize()) {
            TopBar(title, onBack, onFullscreen)
            VideoSurface(c.player, onScrub = { c.skip(it) }, onTap = {}, modifier = Modifier.weight(1f).fillMaxWidth())
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Position(state, Modifier.weight(1f))
                    SpeedChips(state.speed, c::setSpeed)
                }
                Timeline(state, marks, onSeek = c::seekTo)
                FineScrubStrip(state, marks, onScrub = c::seekTo)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Transport(c, Modifier.weight(1f), playing = state.playing, big = 64)
                    Tools(c, state, landscape = true, onAddMark = onAddMark, modifier = Modifier.weight(1f))
                }
            }
        }
        MarksPanel(
            marks, state.positionMs, editingId, actions,
            Modifier.width(320.dp).fillMaxHeight().background(Brand.surface).imePadding().padding(top = 8.dp),
        )
    }
}

/**
 * Full-bleed video. Tap to show or hide the controls; they hide themselves after 3 s while playing.
 * Any touch on the controls restarts that timer.
 */
@Composable
private fun Fullscreen(
    c: PlayerController,
    state: PlayerState,
    marks: List<Mark>,
    title: String,
    onExit: () -> Unit,
    onAddMark: () -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    LaunchedEffect(controlsVisible, interactions, state.playing) {
        if (controlsVisible && state.playing) {
            delay(3_000)
            controlsVisible = false
        }
    }
    val scrim = Color(0xB30B0D10)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        interactions++
                    }
                }
            },
    ) {
        VideoSurface(c.player, onScrub = { c.skip(it) }, onTap = { controlsVisible = !controlsVisible }, modifier = Modifier.fillMaxSize())
        if (!controlsVisible) return@Box
        val safe = Modifier.windowInsetsPadding(WindowInsets.displayCutout)
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(scrim, Color.Transparent)))
                .then(safe).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Exit fullscreen", tint = Brand.text) }
            Text(title, color = Brand.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onExit) { Icon(Icons.Filled.FullscreenExit, "Exit fullscreen", tint = Brand.text, modifier = Modifier.size(30.dp)) }
        }
        Transport(
            c, Modifier.align(Alignment.Center).widthIn(max = 480.dp).fillMaxWidth(),
            playing = state.playing, big = 76, dim = true,
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, scrim, scrim)))
                .then(safe).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(PlayerMath.formatTime(state.positionMs), color = Brand.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Timeline(state, marks, onSeek = c::seekTo, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                Text(PlayerMath.formatTime(state.durationMs), color = Color(0xFFC9CED6), fontSize = 14.sp)
            }
            FineScrubStrip(state, marks, onScrub = c::seekTo)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Tools(c, state, landscape = true, onAddMark = onAddMark, modifier = Modifier.weight(1f))
                SpeedChips(state.speed, c::setSpeed)
            }
        }
    }
}

@Composable
private fun Position(state: PlayerState, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(PlayerMath.formatTime(state.positionMs), color = Brand.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(" / " + PlayerMath.formatTime(state.durationMs), color = Brand.muted, fontSize = 17.sp)
    }
}

@Composable
private fun SpeedChips(speed: Float, onSpeed: (Float) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.background(Brand.surface, RoundedCornerShape(16.dp)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (s in PlayerMath.SPEED_CHIPS) {
            val on = speed == s
            Box(
                Modifier
                    .background(if (on) Brand.accent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable { onSpeed(s) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(speedLabel(s), color = if (on) Color(0xFF131313) else Brand.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        Box {
            val other = speed !in PlayerMath.SPEED_CHIPS
            Box(
                Modifier
                    .background(if (other) Brand.accent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable { menu = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                if (other) {
                    Text(speedLabel(speed), color = Color(0xFF131313), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 2.dp))
                } else {
                    Icon(Icons.Filled.MoreHoriz, "More speeds", tint = Brand.muted)
                }
            }
            DropdownMenu(menu, { menu = false }) {
                for (s in PlayerMath.SPEEDS) {
                    DropdownMenuItem(
                        text = { Text(speedLabel(s), color = if (s == speed) Brand.accent else Brand.text) },
                        onClick = {
                            onSpeed(s)
                            menu = false
                        },
                    )
                }
            }
        }
    }
}

private fun speedLabel(s: Float): String = (if (s == s.toInt().toFloat()) "%d".format(s.toInt()) else s.toString().trimEnd('0')) + "×"

@Composable
private fun Transport(
    c: PlayerController,
    modifier: Modifier,
    playing: Boolean,
    big: Int,
    dim: Boolean = false,
    onInteract: () -> Unit = {},
) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        TransportButton(Icons.Filled.Replay10, "Back 10 seconds", dim) { onInteract(); c.skip(-10_000) }
        TransportButton(Icons.Filled.SkipPrevious, "Previous frame", dim) { onInteract(); c.stepFrames(-1) }
        Box(
            Modifier.size(big.dp).background(Brand.text, CircleShape).clickable { onInteract(); c.togglePlay() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                if (playing) "Pause" else "Play",
                tint = Color(0xFF131313),
                modifier = Modifier.size((big * 0.5f).dp),
            )
        }
        TransportButton(Icons.Filled.SkipNext, "Next frame", dim) { onInteract(); c.stepFrames(1) }
        TransportButton(Icons.Filled.Forward10, "Forward 10 seconds", dim) { onInteract(); c.skip(10_000) }
    }
}

@Composable
private fun TransportButton(icon: ImageVector, description: String, dim: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .background(if (dim) Color(0x990B0D10) else Color.Transparent, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = Brand.text, modifier = Modifier.size(34.dp)) }
}

@Composable
private fun Tools(c: PlayerController, state: PlayerState, landscape: Boolean, onAddMark: () -> Unit, modifier: Modifier = Modifier) {
    val abLabel = if (landscape) "A–B" else "A–B loop"
    val abText = when {
        state.ab.a != null && state.ab.b == null -> "Set B"
        else -> abLabel
    }
    val abOn = state.ab.a != null
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = if (landscape) Arrangement.Start else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolButton(Icons.Filled.Replay, if (landscape) "5s" else "Back 5s", false, landscape, c::back5)
        ToolButton(Icons.Filled.Repeat, abText, abOn, landscape, c::tapAb)
        Row(
            Modifier.background(Brand.accent, if (landscape) RoundedCornerShape(24.dp) else CircleShape).clickable(onClick = onAddMark)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Add, "Mark", tint = Color(0xFF131313), modifier = Modifier.size(26.dp))
            Text(" Mark", color = Color(0xFF131313), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, on: Boolean, row: Boolean, onClick: () -> Unit) {
    val tint = if (on) Brand.accent else Brand.text
    val shape = RoundedCornerShape(16.dp)
    val mod = Modifier
        .background(if (on) Color(0xFF2B2415) else Color.Transparent, shape)
        .clickable(onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp)
    if (row) {
        Row(mod, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(28.dp))
            Text(" $label", color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        }
    } else {
        Column(mod, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(28.dp))
            Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
