package dev.caleb.hudlgrab.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.DlState
import dev.caleb.hudlgrab.DownloadBus
import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.R
import dev.caleb.hudlgrab.StartRoute
import dev.caleb.hudlgrab.StreamRepo
import dev.caleb.hudlgrab.UpdateBus
import dev.caleb.hudlgrab.ui.browse.BrowseScreen
import dev.caleb.hudlgrab.ui.home.HomeScreen
import dev.caleb.hudlgrab.ui.signin.SignInScreen
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.BrowseRules
import dev.caleb.hudlgrab.web.PasteAction
import dev.caleb.hudlgrab.web.PasteRules
import kotlinx.coroutines.flow.SharedFlow

@Composable
fun AppRoot(vm: AppViewModel, dialogs: AppDialogs, pendingIntentUrl: SharedFlow<String>) {
    val start by vm.startRoute.collectAsStateWithLifecycle()
    val update by UpdateBus.state.collectAsStateWithLifecycle()

    LaunchedEffect(update) { dialogs.renderUpdate(update) }

    Box(Modifier.fillMaxSize().background(Brand.ink)) {
        // startRoute latches: null (splash) until the library first loads, then fixed.
        when (val s = start) {
            null -> Image(
                painterResource(R.drawable.ic_logo_mark),
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).height(48.dp),
            )
            else -> AppNav(vm, dialogs, pendingIntentUrl, if (s == StartRoute.SIGNIN) Routes.SIGNIN else Routes.HOME)
        }
        (update as? UpdateBus.State.Progress)?.let { p ->
            val modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth().height(2.dp)
            val pct = p.percent
            if (pct == null) {
                LinearProgressIndicator(modifier = modifier, color = Brand.accent, trackColor = Brand.stroke)
            } else {
                LinearProgressIndicator(
                    progress = { pct / 100f },
                    modifier = modifier,
                    color = Brand.accent,
                    trackColor = Brand.stroke,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun AppNav(
    vm: AppViewModel,
    dialogs: AppDialogs,
    pendingIntentUrl: SharedFlow<String>,
    startDestination: String,
) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun goHome() {
        if (!nav.popBackStack(Routes.HOME, false)) {
            nav.navigate(Routes.HOME) { popUpTo(nav.graph.id) { inclusive = true } }
        }
    }

    LaunchedEffect(Unit) {
        pendingIntentUrl.collect { nav.navigate(Routes.browse(it)) { launchSingleTop = true } }
    }

    // Done/Failed are one-shot. Home and Browse will draw them in Tasks 9 and 10; a toast does for now.
    LaunchedEffect(Unit) {
        DownloadBus.result.collect { result ->
            when (result) {
                is DlState.Done -> toast("Saved to ${result.path}")
                is DlState.Failed -> toast("Download failed: ${result.message}")
                is DlState.Running, null -> return@collect
            }
            DownloadBus.clearResult()
        }
    }

    val onMenu: (MenuItem) -> Unit = { item ->
        when (item) {
            MenuItem.CHECK_UPDATES -> {
                vm.prefs.lastUpdateCheck = 0
                dialogs.checkForUpdates(manual = true)
            }
            MenuItem.UPDATE_SETTINGS -> dialogs.showUpdateSettings()
            MenuItem.UPDATE_YTDLP -> dialogs.updateYtDlpNow()
            MenuItem.ABOUT -> dialogs.showAbout()
            MenuItem.SIGN_OUT -> dialogs.confirmSignOut {
                vm.signOut()
                vm.web.load(Prefs.DEFAULT_START)
                toast("Signed out")
                goHome()
            }
            MenuItem.RELOAD -> vm.web.reload()
            MenuItem.CLEAR_CAPTURED -> {
                StreamRepo.clear()
                toast("Captured list cleared")
            }
            MenuItem.COPY_STREAM -> {
                val stream = BrowseRules.streamsForPage(StreamRepo.items.value, vm.web.url.value).firstOrNull()
                if (stream == null) {
                    toast("No stream on this page yet")
                } else {
                    copyToClipboard(context, stream)
                    toast("Link copied")
                }
            }
        }
    }

    NavHost(
        navController = nav,
        startDestination = startDestination,
        // The one WebView moves between screens, so no cross-fades with two screens alive at once.
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable(Routes.SIGNIN) { SignInScreen(vm, onSignedIn = { goHome() }) }
        composable(Routes.HOME) {
            HomeScreen(
                signedIn = signedIn,
                onOpenHudl = {
                    if (signedIn) nav.navigate(Routes.browse()) else nav.navigate(Routes.SIGNIN)
                },
                onPasteLink = { pasteFromClipboard(context, vm, nav) },
                onMenu = onMenu,
            )
        }
        composable(
            Routes.BROWSE_PATTERN,
            arguments = listOf(
                navArgument("url") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            // Navigation has already decoded the argument; do not decode it again.
            BrowseScreen(vm, entry.arguments?.getString("url"), onHome = { goHome() }, onMenu = onMenu)
        }
    }
}

private fun copyToClipboard(context: Context, stream: FoundStream) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("stream", stream.url))
}

/** Interim Paste link (Task 11 builds the sheet): act on the clipboard like the old Paste button. */
private fun pasteFromClipboard(context: Context, vm: AppViewModel, nav: NavHostController) {
    val clip = context.getSystemService(ClipboardManager::class.java)
        ?.primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
    when (val action = PasteRules.parse(clip.orEmpty())) {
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
            Toast.makeText(context, "Download started", Toast.LENGTH_SHORT).show()
        }
        is PasteAction.Open -> nav.navigate(Routes.browse(action.url))
        PasteAction.Invalid -> Toast.makeText(context, "Copy a link first", Toast.LENGTH_SHORT).show()
    }
}
