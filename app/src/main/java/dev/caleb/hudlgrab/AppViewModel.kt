package dev.caleb.hudlgrab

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StartRoute { SIGNIN, HOME }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val web = HudlWebView(app)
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

    /** Null until the library has loaded once, then where the app should open. */
    val startRoute: StateFlow<StartRoute?> =
        combine(library.loaded, signedIn, library.videos) { loaded, signed, videos ->
            when {
                !loaded -> null
                !signed && videos.isEmpty() -> StartRoute.SIGNIN
                else -> StartRoute.HOME
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
        web.destroy()
    }
}
