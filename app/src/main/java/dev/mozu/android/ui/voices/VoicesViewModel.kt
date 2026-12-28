package dev.mozu.android.ui.voices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.R
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.tts.VoiceStore
import dev.mozu.android.ui.components.UiText
import dev.mozu.android.ui.speech.Speaker
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VoicesUiState(
    /** 登録した声。読み込みが終わるまでは null。 */
    val voices: List<String>? = null,
    val active: String = VoiceStore.NONE,
    val modelReady: Boolean = true,
    /** 試聴中の声。 */
    val previewing: String? = null,
    val preview: Speaker.State = Speaker.State(),
    val style: SpeakingStyle,
    val dialog: VoiceDialog? = null,
)

data class SpeakingStyle(val caption: String, val instructions: String, val speed: Float)

sealed interface VoiceDialog {
    val voice: String
    val error: UiText?

    data class Rename(override val voice: String, override val error: UiText? = null) : VoiceDialog
    data class Delete(override val voice: String, override val error: UiText? = null) : VoiceDialog
}

class VoicesViewModel(
    private val settings: AppSettings,
    private val voices: VoiceStore,
    private val tts: TtsEngine,
    engines: EngineManager,
) : ViewModel() {
    private data class Files(val voices: List<String>, val active: String, val modelReady: Boolean)

    private val speaker = Speaker(engines, viewModelScope)
    private val reload = MutableStateFlow(0)
    private val previewing = MutableStateFlow<String?>(null)
    private val dialog = MutableStateFlow<VoiceDialog?>(null)

    private val files = combine(settings.observe { ttsVoice }, reload) { _, _ ->
        Files(voices.list(), voices.active(), tts.isModelAvailable())
    }.flowOn(Dispatchers.IO)

    val uiState: StateFlow<VoicesUiState> = uiStateOf(
        combine(
            files,
            settings.observe { style() },
            previewing,
            speaker.state,
            dialog,
        ) { files, style, previewing, preview, dialog ->
            VoicesUiState(
                files.voices,
                files.active,
                files.modelReady,
                previewing,
                preview,
                style,
                dialog,
            )
        },
        VoicesUiState(style = settings.style()),
    )

    private fun AppSettings.style() = SpeakingStyle(ttsCaption, ttsInstructions, ttsSpeed)

    fun refresh() = reload.update { it + 1 }

    fun select(voice: String) {
        settings.ttsVoice = voice
    }

    fun togglePreview(voice: String, text: String) {
        if (previewing.value == voice && speaker.state.value.phase != Speaker.Phase.IDLE) {
            speaker.stop()
            return
        }
        select(voice)
        previewing.value = voice
        speaker.speak(text)
    }

    fun stopPreview() = speaker.stop()

    fun setCaption(caption: String) {
        settings.ttsCaption = caption
    }

    fun setInstructions(instructions: String) {
        settings.ttsInstructions = instructions
    }

    fun setSpeed(speed: Float) {
        settings.ttsSpeed = speed
    }

    fun askRename(voice: String) {
        dialog.value = VoiceDialog.Rename(voice)
    }

    fun askDelete(voice: String) {
        dialog.value = VoiceDialog.Delete(voice)
    }

    fun dismissDialog() {
        dialog.value = null
    }

    fun rename(voice: String, newName: String) {
        val wasActive = uiState.value.active == voice
        viewModelScope.launch {
            withContext(Dispatchers.IO) { tts.renameVoice(voice, newName) }.fold(
                onSuccess = { renamed ->
                    if (wasActive) select(renamed)
                    dismissDialog()
                    refresh()
                },
                onFailure = {
                    dialog.value =
                        VoiceDialog.Rename(voice, UiText.of(it, R.string.voices_rename_failed))
                },
            )
        }
    }

    fun delete(voice: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { tts.deleteVoice(voice) }.fold(
                onSuccess = {
                    dismissDialog()
                    refresh()
                },
                onFailure = {
                    dialog.value =
                        VoiceDialog.Delete(voice, UiText.of(it, R.string.voices_delete_failed))
                },
            )
        }
    }
}
