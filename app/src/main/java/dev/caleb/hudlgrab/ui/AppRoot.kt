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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.R
import dev.caleb.hudlgrab.StartRoute
import dev.caleb.hudlgrab.StreamRepo
import dev.caleb.hudlgrab.UpdateBus
import dev.caleb.hudlgrab.ui.browse.BrowseScreen
import dev.caleb.hudlgrab.ui.home.HomeScreen
import dev.caleb.hudlgrab.ui.player.PlayerScreen
import dev.caleb.hudlgrab.ui.signin.SignInScreen
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.ui.common.openFilmFolder
import dev.caleb.hudlgrab.web.BrowseRules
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
    // A link opened from Paste while signed out: Browse opens it once sign-in succeeds.
    var pendingUrl by rememberSaveable { mutableStateOf<String?>(null) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun goHome() {
        if (!nav.popBackStack(Routes.HOME, false)) {
            nav.navigate(Routes.HOME) { popUpTo(nav.graph.id) { inclusive = true } }
        }
    }

    LaunchedEffect(Unit) {
        pendingIntentUrl.collect { nav.navigate(Routes.browse(it)) { launchSingleTop = true } }
    }

    val onMenu: (MenuItem) -> Unit = { item ->
        when (item) {
            MenuItem.OPEN_FOLDER -> openFilmFolder(context)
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
                    ?: StreamRepo.items.value.maxByOrNull { it.foundAt }
                if (stream == null) {
                    toast("No stream captured yet")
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
        composable(Routes.SIGNIN) { SignInScreen(vm, onSignedIn = {
                goHome()
                pendingUrl?.let { url ->
                    pendingUrl = null
                    nav.navigate(Routes.browse(url))
                }
            }) }
        composable(Routes.HOME) {
            HomeScreen(
                vm = vm,
                signedIn = signedIn,
                onOpenHudl = {
                    if (signedIn) nav.navigate(Routes.browse()) else nav.navigate(Routes.SIGNIN)
                },
                onOpenUrl = { url ->
                    if (signedIn) {
                        nav.navigate(Routes.browse(url))
                    } else {
                        pendingUrl = url
                        nav.navigate(Routes.SIGNIN)
                    }
                },
                onPlay = { key -> nav.navigate(Routes.player(key)) },
                onMenu = onMenu,
            )
        }
        composable(Routes.PLAYER_PATTERN) { entry ->
            // Navigation has already decoded the argument; do not decode it again.
            PlayerScreen(vm, entry.arguments?.getString("videoKey").orEmpty(), onBack = { nav.popBackStack() })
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
            BrowseScreen(
                vm,
                entry.arguments?.getString("url"),
                onHome = { goHome() },
                onMenu = onMenu,
                onPlay = { key -> nav.navigate(Routes.player(key)) },
                onSessionExpired = { nav.navigate(Routes.SIGNIN) },
            )
        }
    }
}

private fun copyToClipboard(context: Context, stream: FoundStream) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("stream", stream.url))
}
