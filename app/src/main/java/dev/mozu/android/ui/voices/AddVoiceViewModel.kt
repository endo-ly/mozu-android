package dev.mozu.android.ui.voices

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.R
import dev.mozu.android.audio.UtteranceRecorder
import dev.mozu.android.audio.VoiceSampleRecorder
import dev.mozu.android.audio.VoiceSamples
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.tts.VoiceStore
import dev.mozu.android.ui.components.UiText
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VoiceSample {
    data class Recorded(val seconds: Int) : VoiceSample

    /** suggestedName はファイル名から作った、声の名前の候補。 */
    data class Imported(val fileName: String, val suggestedName: String) : VoiceSample
}

data class AddVoiceUiState(
    val sample: VoiceSample? = null,
    val recording: Boolean = false,
    val recordedSeconds: Int = 0,
    val creating: Boolean = false,
    val created: Boolean = false,
    val error: UiText? = null,
)

/** 録音か音声ファイルから声を作る。 */
class AddVoiceViewModel(
    private val samples: VoiceSamples,
    private val settings: AppSettings,
    private val tts: TtsEngine,
    private val engines: EngineManager,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AddVoiceUiState())
    val uiState: StateFlow<AddVoiceUiState> = _uiState.asStateFlow()

    /** 波形表示用の音量（0〜1）。録音中は頻繁に変わるため、ほかの状態と分ける。 */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private var recorder: VoiceSampleRecorder? = null

    fun record() {
        val current = samples.recorder()
        recorder = current
        _uiState.value = AddVoiceUiState(recording = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    current.record(samples.recorded) { seconds, rms ->
                        _uiState.update { it.copy(recordedSeconds = seconds.toInt()) }
                        _level.value = UtteranceRecorder.displayLevel(rms)
                    }
                }
            }
            recorder = null
            _level.value = 0f
            _uiState.value = result.fold(
                onSuccess = {
                    if (it >= MIN_SECONDS) {
                        AddVoiceUiState(sample = VoiceSample.Recorded(it.toInt()))
                    } else {
                        failed(UiText.Resource(R.string.add_voice_too_short))
                    }
                },
                onFailure = { failed(UiText.of(it, R.string.mic_unavailable)) },
            )
        }
    }

    fun stopRecording() {
        recorder?.stop()
    }

    fun onMicDenied() {
        _uiState.update { it.copy(error = UiText.Resource(R.string.mic_denied)) }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            _uiState.value =
                withContext(Dispatchers.IO) { runCatching { samples.import(uri) } }.fold(
                    onSuccess = {
                        val name = VoiceStore.sanitizeName(it.substringBeforeLast('.'))
                        AddVoiceUiState(sample = VoiceSample.Imported(it, name))
                    },
                    onFailure = { failed(UiText.of(it, R.string.add_voice_open_failed)) },
                )
        }
    }

    fun create(name: String) {
        val source: File = when (_uiState.value.sample) {
            is VoiceSample.Recorded -> samples.recorded
            is VoiceSample.Imported -> samples.imported
            null -> return
        }
        _uiState.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tts.createVoice(source, name).also { engines.refreshSnapshot() }
            }.fold(
                onSuccess = { voice ->
                    settings.ttsVoice = voice
                    _uiState.update { it.copy(creating = false, created = true) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            creating = false,
                            error = UiText.of(error, R.string.add_voice_failed),
                        )
                    }
                },
            )
        }
    }

    private fun failed(message: UiText) = AddVoiceUiState(error = message)

    override fun onCleared() {
        stopRecording()
        // 作成中に画面が破棄された場合、合成エンジンがまだ見本を読んでいる
        if (!_uiState.value.creating) samples.clear()
    }

    private companion object {
        const val MIN_SECONDS = 3f
    }
}
