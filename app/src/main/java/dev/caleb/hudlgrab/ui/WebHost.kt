package dev.caleb.hudlgrab.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.caleb.hudlgrab.web.HudlWebView

/**
 * Hosts the shared WebView. Each host owns a container, so a screen that is leaving never pulls the
 * view out of the screen that has just taken it.
 */
@Composable
fun WebHost(web: HudlWebView, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                (web.webView.parent as? ViewGroup)?.removeView(web.webView)
                addView(
                    web.webView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        },
        onRelease = { it.removeAllViews() },
    )
}
