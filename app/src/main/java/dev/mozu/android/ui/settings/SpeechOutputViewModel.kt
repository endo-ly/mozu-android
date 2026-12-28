package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.settings.TtsDecoder
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update

/** 確認が終わるまでは、どちらも既定の値のままにする。 */
data class SpeechOutputUiState(val decoder: TtsDecoder? = null, val hasFastDecoder: Boolean = true)

class SpeechOutputViewModel(private val settings: AppSettings, private val tts: TtsEngine) :
    ViewModel() {
    private val reload = MutableStateFlow(0)

    val uiState: StateFlow<SpeechOutputUiState> = uiStateOf(
        combine(settings.observe { ttsDecoder }, reload) { _, _ ->
            SpeechOutputUiState(tts.effectiveDecoder(), tts.hasFastDecoder())
        }.flowOn(Dispatchers.IO),
        SpeechOutputUiState(),
    )

    fun refresh() = reload.update { it + 1 }

    fun setDecoder(decoder: TtsDecoder) {
        settings.ttsDecoder = decoder
    }
}
