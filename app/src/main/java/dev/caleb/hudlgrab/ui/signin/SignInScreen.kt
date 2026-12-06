package dev.caleb.hudlgrab.ui.signin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caleb.hudlgrab.AppViewModel
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.R
import dev.caleb.hudlgrab.ui.WebHost
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.BrowseRules
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

@Composable
fun SignInScreen(vm: AppViewModel, onSignedIn: () -> Unit) {
    val web = vm.web
    val progress by web.progress.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        web.load(Prefs.DEFAULT_START)
        // The WebView may still hold a stale Hudl page from before: only trust a landing seen
        // after this load has started.
        var sawLoad = false
        web.url.combine(web.progress) { url, p -> url to p }.first { (url, p) ->
            if (p in 1..99) sawLoad = true
            sawLoad && BrowseRules.isSignedInLanding(url)
        }
        web.webView.clearHistory()
        vm.setSignedIn(true)
        onSignedIn()
    }

    BackHandler(enabled = web.canGoBack()) { web.goBack() }

    Column(Modifier.fillMaxSize().background(Brand.ink).imePadding()) {
        Column(Modifier.background(Brand.surface)) {
            Row(
                Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.ic_logo_mark), contentDescription = null, Modifier.height(28.dp))
                Text(
                    "Hudl-dl",
                    Modifier.padding(start = 12.dp),
                    color = Brand.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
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
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = Brand.accent)
                Text(
                    "Sign in with email & password — Google sign-in isn't supported here.",
                    Modifier.padding(start = 12.dp),
                    color = Brand.muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        WebHost(web, Modifier.weight(1f).fillMaxWidth().navigationBarsPadding())
    }
}
