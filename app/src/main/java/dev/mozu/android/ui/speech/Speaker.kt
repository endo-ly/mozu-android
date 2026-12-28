package dev.mozu.android.ui.speech

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.audio.AudioPlayer
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.ui.components.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 文章を音声にして再生する。 */
class Speaker(private val engines: EngineManager, private val scope: CoroutineScope) {
    enum class Phase { IDLE, PREPARING, PLAYING }

    data class State(val phase: Phase = Phase.IDLE, val error: UiText? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    fun speak(text: String, onFinished: () -> Unit = {}) {
        stop()
        _state.value = State(Phase.PREPARING)
        job = scope.launch {
            withContext(Dispatchers.IO) { engines.synthesizePcm16(text) }.fold(
                onSuccess = { speech ->
                    _state.value = State(Phase.PLAYING)
                    withContext(Dispatchers.IO) {
                        AudioPlayer.playPcm16Blocking(speech.pcm16, speech.sampleRate)
                    }
                    _state.value = State()
                    onFinished()
                },
                onFailure = { _state.value = State(error = UiText.of(it, R.string.speak_failed)) },
            )
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        AudioPlayer.stop()
        _state.value = State()
    }
}

/** 1 つの用途だけで使うシート用。シートを閉じると止まる。 */
@Composable
fun rememberSpeaker(container: AppContainer): Speaker {
    val scope = rememberCoroutineScope()
    val speaker = remember { Speaker(container.engines, scope) }
    DisposableEffect(speaker) { onDispose { speaker.stop() } }
    return speaker
}
