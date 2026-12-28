package dev.mozu.android.ui.speech

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.audio.UtteranceRecorder
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.ui.components.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 1 つの発話を録音して文字にする。 */
class Dictation(
    private val engines: EngineManager,
    private val newRecorder: () -> UtteranceRecorder,
    private val scope: CoroutineScope,
) {
    enum class Phase { IDLE, LISTENING, TRANSCRIBING }

    sealed interface Outcome {
        data class Text(val text: String) : Outcome
        data object NoSpeech : Outcome
        data class Failed(val message: UiText) : Outcome
    }

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /** 波形表示用の音量（0〜1）。録音中は頻繁に変わるため、ほかの状態と分ける。 */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private var recorder: UtteranceRecorder? = null

    fun start(onOutcome: (Outcome) -> Unit) {
        if (_phase.value != Phase.IDLE) return
        val current = newRecorder()
        recorder = current
        _phase.value = Phase.LISTENING
        // 話している間に読み込みを済ませ、待ち時間を短くする
        scope.launch(Dispatchers.IO) { engines.warmAsr() }
        scope.launch {
            val capture = withContext(Dispatchers.IO) {
                current.recordOne(onLevel = { _level.value = UtteranceRecorder.displayLevel(it) })
            }
            _level.value = 0f
            if (capture.end == UtteranceRecorder.End.CANCELLED) {
                _phase.value = Phase.IDLE
                return@launch
            }
            val outcome = when {
                capture.end == UtteranceRecorder.End.MIC_UNAVAILABLE ->
                    Outcome.Failed(UiText.Resource(R.string.mic_unavailable))
                capture.pcm == null -> Outcome.NoSpeech
                else -> {
                    _phase.value = Phase.TRANSCRIBING
                    transcribe(capture.pcm)
                }
            }
            _phase.value = Phase.IDLE
            if (!current.isCancelled) onOutcome(outcome)
        }
    }

    private suspend fun transcribe(pcm: ShortArray): Outcome = withContext(Dispatchers.IO) {
        engines.transcribePcm16(pcm, UtteranceRecorder.SAMPLE_RATE).fold(
            onSuccess = { result ->
                val text = result?.text?.trim().orEmpty()
                if (text.isEmpty()) Outcome.NoSpeech else Outcome.Text(text)
            },
            onFailure = { Outcome.Failed(UiText.of(it, R.string.transcribe_failed)) },
        )
    }

    /** 録音を終え、そこまでの音声を文字にする。 */
    fun stop() {
        recorder?.stop()
    }

    fun cancel() {
        recorder?.cancel()
    }
}

/** 1 つの用途だけで使うシート用。シートを閉じると中止する。 */
@Composable
fun rememberDictation(container: AppContainer): Dictation {
    val scope = rememberCoroutineScope()
    val dictation = remember { Dictation(container.engines, container::utteranceRecorder, scope) }
    DisposableEffect(dictation) { onDispose { dictation.cancel() } }
    return dictation
}
