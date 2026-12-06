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
        val key: String,
        val position: Int,
        val total: Int,
        val etaMs: Long?,
        val stage: Stage = Stage.DOWNLOAD,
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
        val kind: ErrorKind = ErrorKind.OTHER,
        val details: String = "",
    ) : DlState()
}

data class Waiting(val key: String, val title: String)

/** Tiny in-process bus so the activity can mirror service progress without binders. */
object DownloadBus {
    private val _state = MutableStateFlow<DlState.Running?>(null)

    /** Only [DlState.Running] or null. */
    val state: StateFlow<DlState.Running?> = _state.asStateFlow()
    fun set(next: DlState.Running?) {
        _state.value = next
    }

    private val _queue = MutableStateFlow<List<Waiting>>(emptyList())
    val queue: StateFlow<List<Waiting>> = _queue.asStateFlow()
    fun setQueue(next: List<Waiting>) {
        _queue.value = next
    }

    private val _result = MutableStateFlow<DlState?>(null)

    /** The last [DlState.Done] or [DlState.Failed]. */
    val result: StateFlow<DlState?> = _result.asStateFlow()
    fun setResult(next: DlState) {
        _result.value = next
    }
    fun clearResult() {
        _result.value = null
    }
}
