package dev.caleb.hudlgrab

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

object UpdateBus {
    sealed class State {
        data class Progress(val percent: Int?, val done: Long, val total: Long) : State()
        data class Ready(val file: File) : State()
        data class Error(val message: String) : State()
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    fun set(next: State?) {
        _state.value = next
    }
}
