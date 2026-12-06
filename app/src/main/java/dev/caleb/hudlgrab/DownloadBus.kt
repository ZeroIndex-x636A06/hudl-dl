package dev.caleb.hudlgrab

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class DlState {
    abstract val title: String

    data class Running(
        override val title: String,
        val phase: String,
        val percent: Int?,
        val detail: String,
    ) : DlState()

    data class Done(
        override val title: String,
        val path: String,
        val uri: Uri?,
        val mime: String,
        val engine: String,
        val note: String? = null,
    ) : DlState()

    data class Failed(
        override val title: String,
        val message: String,
        val stream: FoundStream,
    ) : DlState()
}

/** Tiny in-process bus so the activity can mirror service progress without binders. */
object DownloadBus {
    private val _state = MutableStateFlow<DlState?>(null)
    val state: StateFlow<DlState?> = _state.asStateFlow()
    fun set(next: DlState?) {
        _state.value = next
    }
}
