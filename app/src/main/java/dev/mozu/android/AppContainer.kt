package dev.mozu.android

import android.content.Context
import dev.mozu.android.asr.AsrEngine
import dev.mozu.android.audio.UtteranceRecorder
import dev.mozu.android.audio.VoiceSamples
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.model.ModelCatalog
import dev.mozu.android.model.ModelDownloads
import dev.mozu.android.model.ModelStore
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.system.SystemIntegration
import dev.mozu.android.tts.TtsBackends
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.tts.VoiceStore
import java.io.File

/** アプリ全体で共有するオブジェクトを作る場所。画面と OS から呼ばれるサービスの両方が使う。 */
class AppContainer(private val context: Context) {
    val settings = AppSettings.open(context)
    val models =
        ModelStore(File(context.getExternalFilesDir(null), "models"), ModelCatalog.load(context))
    val downloads = ModelDownloads(context)
    val voices = VoiceStore(File(models.ttsDir, "voices"), settings)
    val asr = AsrEngine(models, settings)
    val tts = TtsEngine(models, voices, settings) { id ->
        TtsBackends.create(id, File(context.applicationInfo.nativeLibraryDir), models.ttsDir)
    }
    val engines = EngineManager(settings, asr, tts)
    val systemIntegration = SystemIntegration(context)

    fun utteranceRecorder() = UtteranceRecorder(context, settings.asrPauseSecs)

    fun voiceSamples() = VoiceSamples(context)
}

val Context.container: AppContainer get() = (applicationContext as MozuApp).container
