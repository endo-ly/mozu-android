package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.settings.AsrMode
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.flow.StateFlow

data class SpeechInputUiState(
    val mode: AsrMode,
    val serverUrl: String,
    val pauseSecs: Float,
    val autoStart: Boolean,
    val autoReturn: Boolean,
)

class SpeechInputViewModel(private val settings: AppSettings) : ViewModel() {
    val uiState: StateFlow<SpeechInputUiState> = uiStateOf(settings) {
        SpeechInputUiState(
            mode = asrMode,
            serverUrl = remoteAsrUrl,
            pauseSecs = asrPauseSecs,
            autoStart = keyboardAutoStart,
            autoReturn = keyboardAutoReturn,
        )
    }

    fun setMode(mode: AsrMode) {
        settings.asrMode = mode
    }

    fun setPauseSecs(seconds: Float) {
        settings.asrPauseSecs = seconds
    }

    fun setAutoStart(enabled: Boolean) {
        settings.keyboardAutoStart = enabled
    }

    fun setAutoReturn(enabled: Boolean) {
        settings.keyboardAutoReturn = enabled
    }
}
