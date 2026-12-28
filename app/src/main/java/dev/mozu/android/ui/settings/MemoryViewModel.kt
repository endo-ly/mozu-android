package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class MemoryUiState(
    val idleMins: Int,
    val asrLoaded: Boolean = false,
    val ttsLoaded: Boolean = false,
)

class MemoryViewModel(private val settings: AppSettings, private val engines: EngineManager) :
    ViewModel() {
    val uiState: StateFlow<MemoryUiState> = uiStateOf(
        combine(settings.observe { idleTimeoutMins }, engines.snapshot) { idleMins, engines ->
            MemoryUiState(idleMins, engines.asrLoaded, engines.ttsRunning)
        },
        MemoryUiState(settings.idleTimeoutMins),
    )

    fun refresh() = engines.refreshSnapshot()

    fun setIdleMins(minutes: Int) {
        settings.idleTimeoutMins = minutes
    }

    fun releaseAll() {
        viewModelScope.launch(Dispatchers.IO) { engines.releaseAll() }
    }
}
