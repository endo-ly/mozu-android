package dev.mozu.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.mozu.android.asr.AsrEngine
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.model.ModelStore
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.tts.TtsBackend
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.tts.TtsRequest
import dev.mozu.android.tts.TtsResult
import dev.mozu.android.tts.VoiceStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** 一時フォルダーと偽の合成エンジンで動く、アプリの中身。Robolectric のテストで使う。 */
class TestEnvironment(root: File) {
    val settings = AppSettings.open(ApplicationProvider.getApplicationContext<Context>())
    val models = ModelStore(root, catalog = emptyList())
    val voices = VoiceStore(File(models.ttsDir, "voices").apply { mkdirs() }, settings)
    val ttsBackend = FakeTtsBackend()
    val asr = AsrEngine(models, settings)
    val tts = TtsEngine(models, voices, settings) { ttsBackend }
    val engines = EngineManager(settings, asr, tts)

    fun addVoice(name: String): String =
        VoiceStore.fileName(name).also { File(voices.dir, it).writeText("voice") }

    fun installTtsModel() = File(models.ttsDir, "model.gguf").writeText("model")
}

class FakeTtsBackend : TtsBackend {
    val requests = mutableListOf<TtsRequest>()

    override var isRunning = false
        private set

    override fun isReady(model: File) = isRunning

    override fun start(model: File) {
        isRunning = true
    }

    override fun stop() {
        isRunning = false
    }

    override fun synthesize(request: TtsRequest): TtsResult {
        requests += request
        return TtsResult(ShortArray(0), sampleRate = 24_000, elapsedMs = 1.0)
    }

    override fun createVoice(model: File, wav: File, output: File) = output.writeText("voice")
}

/** viewModelScope が使う Dispatchers.Main を差し替える。 */
// Dispatchers.Main を差し替える API に、安定版の代替がない。
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) =
        Dispatchers.setMain(UnconfinedTestDispatcher())

    override fun finished(description: Description) = Dispatchers.resetMain()
}
