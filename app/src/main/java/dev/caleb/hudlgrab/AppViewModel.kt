package dev.caleb.hudlgrab

import android.app.Activity
import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.caleb.hudlgrab.data.FilmDb
import dev.caleb.hudlgrab.data.MarkStore
import dev.caleb.hudlgrab.library.LegacyDirSource
import dev.caleb.hudlgrab.library.LibraryRepository
import dev.caleb.hudlgrab.library.MediaStoreSource
import dev.caleb.hudlgrab.library.VideoSource
import dev.caleb.hudlgrab.library.mediaAccess
import dev.caleb.hudlgrab.web.BrowseRules
import dev.caleb.hudlgrab.web.HudlWebView
import dev.caleb.hudlgrab.web.WebEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class StartRoute { SIGNIN, HOME }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)

    val webEvents = MutableSharedFlow<WebEvent>(extraBufferCapacity = 16)
    private var webActivity: Activity? = null
    private var activityResumed = false

    // Loading the browser engine is most of a cold start, and Home doesn't need it: it is created
    // when a screen first shows a web page. Main thread only.
    private val lazyWeb = lazy(LazyThreadSafetyMode.NONE) {
        HudlWebView(app, webEvents).also { w ->
            webActivity?.let(w::attach)
            if (activityResumed) w.onResume()
        }
    }
    val web: HudlWebView by lazyWeb
    private val webOrNull: HudlWebView? get() = if (lazyWeb.isInitialized()) web else null

    fun attachWeb(activity: Activity) {
        webActivity = activity
        webOrNull?.attach(activity)
    }

    fun detachWeb() {
        webActivity = null
        webOrNull?.detach()
    }

    fun setActivityResumed(resumed: Boolean) {
        activityResumed = resumed
        if (resumed) webOrNull?.onResume() else webOrNull?.onPause()
    }

    val store = MarkStore(FilmDb(app))
    private val source: VideoSource =
        if (Build.VERSION.SDK_INT >= 29) MediaStoreSource(app) else LegacyDirSource(app)
    val library = LibraryRepository(source, store) { mediaAccess(app) }

    private val _signedIn = MutableStateFlow(prefs.signedIn)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    fun setSignedIn(value: Boolean) {
        prefs.signedIn = value
        _signedIn.value = value
    }

    private val _startRoute = MutableStateFlow<StartRoute?>(null)

    /** Null until the library first loads, then fixed for the ViewModel's life (latched). */
    val startRoute: StateFlow<StartRoute?> = _startRoute.asStateFlow()

    init {
        viewModelScope.launch {
            library.loaded.first { it }
            _startRoute.value =
                if (!signedIn.value && library.videos.value.isEmpty()) StartRoute.SIGNIN else StartRoute.HOME
        }
    }

    private var refreshJob: Job? = null

    private fun refreshLibrary() {
        viewModelScope.launch { library.refresh() }
    }

    private fun refreshLibraryDebounced() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            delay(500)
            library.refresh()
        }
    }

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) = refreshLibraryDebounced()
    }

    init {
        app.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        refreshLibrary()
        viewModelScope.launch(Dispatchers.Main) {
            DownloadBus.result.collect { if (it is DlState.Done) refreshLibrary() }
        }
    }

    fun download(stream: FoundStream, forceYtDlp: Boolean = false) {
        DownloadService.start(getApplication(), stream, stream.url, BrowseRules.displayTitle(stream), forceYtDlp)
    }

    fun signOut() {
        web.signOut()
        setSignedIn(false)
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
        webOrNull?.destroy()
    }
}
