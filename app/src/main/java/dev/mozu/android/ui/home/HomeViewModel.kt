package dev.mozu.android.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.R
import dev.mozu.android.audio.UtteranceRecorder
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.ui.components.UiText
import dev.mozu.android.ui.speech.Dictation
import dev.mozu.android.ui.speech.Speaker
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    /** 確認が終わるまでは null。 */
    val canDictate: Boolean? = null,
    val canSpeak: Boolean = false,
    val dictation: Dictation.Phase = Dictation.Phase.IDLE,
    val speech: Speaker.Phase = Speaker.Phase.IDLE,
    val notice: Notice? = null,
    /** 文字になったが、まだメモに書き込んでいない文章。 */
    val transcript: String? = null,
)

data class Notice(val text: UiText, val isError: Boolean = false)

class HomeViewModel(
    private val engines: EngineManager,
    private val tts: TtsEngine,
    newRecorder: () -> UtteranceRecorder,
) : ViewModel() {
    private val dictation = Dictation(engines, newRecorder, viewModelScope)
    private val speaker = Speaker(engines, viewModelScope)
    private val local = MutableStateFlow(HomeUiState())

    val uiState: StateFlow<HomeUiState> = uiStateOf(
        combine(local, dictation.phase, speaker.state) { state, phase, speech ->
            state.copy(
                dictation = phase,
                speech = speech.phase,
                notice = speech.error?.let { Notice(it, isError = true) } ?: state.notice,
            )
        },
        HomeUiState(),
    )

    val level: StateFlow<Float> = dictation.level

    fun refresh() {
        viewModelScope.launch {
            val canDictate = withContext(Dispatchers.IO) { engines.isAsrAvailable() }
            val canSpeak = withContext(Dispatchers.IO) { tts.isModelAvailable() }
            local.update { it.copy(canDictate = canDictate, canSpeak = canSpeak) }
        }
    }

    fun listen() {
        speaker.stop()
        local.update { it.copy(notice = null) }
        dictation.start { outcome ->
            when (outcome) {
                is Dictation.Outcome.Text -> local.update { it.copy(transcript = outcome.text) }
                Dictation.Outcome.NoSpeech -> notify(R.string.no_speech)
                is Dictation.Outcome.Failed ->
                    local.update { it.copy(notice = Notice(outcome.message, isError = true)) }
            }
        }
    }

    fun finishListening() = dictation.stop()

    fun onTranscriptInserted() = local.update { it.copy(transcript = null) }

    fun onMicDenied() = local.update {
        it.copy(notice = Notice(UiText.Resource(R.string.mic_denied), isError = true))
    }

    fun onCopied() = notify(R.string.home_copied)

    fun speak(text: String) = speaker.speak(text)

    fun stopSpeaking() = speaker.stop()

    /** メモを消したとき。その文章の読み上げと知らせも片付ける。 */
    fun onMemoCleared() {
        speaker.stop()
        local.update { it.copy(notice = null) }
    }

    /** 録音と読み上げをどちらも止める。 */
    fun stopAll() {
        dictation.cancel()
        speaker.stop()
    }

    private fun notify(message: Int) =
        local.update { it.copy(notice = Notice(UiText.Resource(message))) }
}
