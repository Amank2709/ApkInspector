package ai.protectt.apkinspector.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Builds [CodeIndex] once per opened APK and lets any screen watch the progress.
 * Runs on its own scope so rotating the device does not restart the work.
 */
object IndexLoader {

    sealed class State {
        object Idle : State()
        data class Working(val stage: String, val percent: Int) : State()
        object Ready : State()
        data class Failed(val message: String) : State()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    @Volatile
    private var running = false

    fun reset() {
        running = false
        _state.value = State.Idle
        CodeIndex.clear()
    }

    /** Starts indexing if it has not been done for the current session yet. */
    @Synchronized
    fun ensure() {
        if (CodeIndex.isBuilt) {
            _state.value = State.Ready
            return
        }
        if (running) return
        val entries = ApkSession.dexEntries
        if (entries.isEmpty()) {
            _state.value = State.Ready
            return
        }
        running = true
        _state.value = State.Working("Indexing classes…", 0)
        scope.launch {
            try {
                CodeIndex.build(entries) { stage, percent ->
                    _state.value = State.Working(stage, percent)
                }
                _state.value = State.Ready
            } catch (t: Throwable) {
                _state.value = State.Failed(t.message ?: t.javaClass.simpleName)
            } finally {
                running = false
            }
        }
    }
}
