package dev.caleb.hudlgrab.web

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.caleb.hudlgrab.BuildConfig
import dev.caleb.hudlgrab.FoundStream
import dev.caleb.hudlgrab.StreamClassifier
import dev.caleb.hudlgrab.StreamKind
import dev.caleb.hudlgrab.StreamRepo
import dev.caleb.hudlgrab.userAgentForWebView
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface WebEvent {
    data class Toast(val text: String) : WebEvent
    data class OpenExternal(val url: String) : WebEvent
    data class Captured(val stream: FoundStream) : WebEvent
}

/**
 * Owns the WebView and the stream-capture logic so Compose screens can host it. The view is created
 * on a [MutableContextWrapper]; [attach]/[detach] swap in the current Activity as its base context.
 */
@SuppressLint("SetJavaScriptEnabled")
class HudlWebView(app: Application) {
    private val wrapper = MutableContextWrapper(app)
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false

    @Volatile private var pageUrl: String = ""
    @Volatile private var pageTitle: String = ""

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()
    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()
    private val _progress = MutableStateFlow(0)
    val progress: StateFlow<Int> = _progress.asStateFlow()
    private val _events = MutableSharedFlow<WebEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<WebEvent> = _events.asSharedFlow()

    val webView: WebView = WebView(wrapper)

    init {
        setupWebView()
    }

    fun attach(activity: Activity) {
        wrapper.baseContext = activity
    }

    fun detach() {
        wrapper.baseContext = wrapper.applicationContext
    }

    fun load(url: String) = webView.loadUrl(url)
    fun reload() = webView.reload()
    fun canGoBack(): Boolean = webView.canGoBack()
    fun goBack() = webView.goBack()

    fun onResume() {
        if (destroyed) return
        webView.onResume()
        handler.removeCallbacks(injectLoop)
        handler.post(injectLoop)
    }

    fun onPause() {
        if (destroyed) return
        handler.removeCallbacks(injectLoop)
        webView.onPause()
    }

    fun signOut() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        webView.clearCache(true)
        webView.clearFormData()
        webView.clearHistory()
        StreamRepo.clear()
    }

    fun destroy() {
        destroyed = true
        detach()
        handler.removeCallbacksAndMessages(null)
        runCatching { webView.destroy() }
    }

    private fun toast(message: String) {
        _events.tryEmit(WebEvent.Toast(message))
    }

    private fun openExternally(url: String) {
        _events.tryEmit(WebEvent.OpenExternal(url))
    }

    private fun setupWebView() {
        val web = webView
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
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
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
                _url.value = url
            }

            // Hudl is a single-page app: pushState navigations never fire onPageStarted,
            // so keep the page URL (used as Referer and as the stream's source) current here.
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                pageUrl = url
                _url.value = url
            }

            override fun onPageFinished(view: WebView, url: String) {
                pageUrl = view.url ?: url
                pageTitle = view.title.orEmpty()
                _url.value = pageUrl
                _title.value = pageTitle
                StreamRepo.retitle(pageUrl, pageTitle)
                injectSniffer(view)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                if (request.isForMainFrame) {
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
                            capture(url, kind, CaptureRules.normalizeHeaders(request.requestHeaders), "network")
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
                _progress.value = if (newProgress in 1..99) newProgress else 0
            }

            override fun onReceivedTitle(view: WebView, title: String) {
                pageTitle = title
                _title.value = title
                StreamRepo.retitle(pageUrl, title)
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
            if (!destroyed) {
                injectSniffer(webView)
                handler.postDelayed(this, 2000)
            }
        }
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
        if (StreamRepo.add(stream)) _events.tryEmit(WebEvent.Captured(stream))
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
