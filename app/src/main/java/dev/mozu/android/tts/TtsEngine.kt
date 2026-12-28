package dev.mozu.android.tts

import dev.mozu.android.model.ModelKind
import dev.mozu.android.model.ModelStore
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.settings.TtsDecoder
import java.io.File

class TtsResult(val pcm16: ShortArray, val sampleRate: Int, val elapsedMs: Double) {
    val durationSec: Double
        get() = if (sampleRate > 0) pcm16.size.toDouble() / sampleRate else 0.0
    val rtfx: Double
        get() = if (elapsedMs > 0.0) durationSec / (elapsedMs / 1000.0) else 0.0
}

/**
 * 端末内の音声合成。モデル形式ごとの処理は TtsBackend に任せる。
 * ライフサイクル（アイドル自動停止など）は EngineManager が管理する。
 */
class TtsEngine(
    private val models: ModelStore,
    private val voices: VoiceStore,
    private val settings: AppSettings,
    private val createBackend: (id: String) -> TtsBackend,
) {
    private class Active(val id: String, val backend: TtsBackend)

    private val lock = Any()

    @Volatile
    private var active: Active? = null

    /** 配置済みモデルのファイル名。カタログにないものも含む。 */
    private fun installedModels(): List<String> = models.ttsDir.listFiles { f ->
        f.isFile && f.name.endsWith(".gguf") && !VoiceStore.isVoiceFile(f.name)
    }?.map { it.name }?.sorted().orEmpty()

    /** 使用するモデルのファイル名。未選択または削除済みなら、配置済みの先頭を使う。 */
    fun activeModel(): String? {
        val installed = installedModels()
        return settings.ttsModelFile.takeIf { it in installed } ?: installed.firstOrNull()
    }

    fun isModelAvailable(): Boolean = activeModel() != null

    fun hasFastDecoder(): Boolean = IrodoriTtsBackend.hasFastDecoder(models.ttsDir)

    /** 高速デコーダーが未配置なら、モデル内蔵のデコーダーに切り替える。 */
    fun effectiveDecoder(): TtsDecoder {
        val decoder = settings.ttsDecoder
        return if (decoder == TtsDecoder.FAST_24K &&
            !hasFastDecoder()
        ) {
            TtsDecoder.W384_48K
        } else {
            decoder
        }
    }

    /** プロセスの生存だけを見る。メインスレッドから呼べる。 */
    fun isRunning(): Boolean = active?.backend?.isRunning == true

    fun stop() {
        synchronized(lock) { active?.backend?.stop() }
    }

    private fun requireModel(): File = File(
        models.ttsDir,
        activeModel() ?: throw IllegalStateException("音声合成モデルがありません。設定からダウンロードしてください"),
    )

    private fun backendFor(model: File): TtsBackend = synchronized(lock) {
        val id = models.catalog
            .firstOrNull { spec ->
                spec.kind == ModelKind.TTS &&
                    spec.files.any { it.name == model.name }
            }?.backend
            ?: TtsBackends.DEFAULT_ID
        active?.let { if (it.id == id) return it.backend else it.backend.stop() }
        createBackend(id).also { active = Active(id, it) }
    }

    fun synthesizePcm16(text: String, speedMultiplier: Float = 1.0f): Result<TtsResult> =
        runCatching {
            val model = requireModel()
            val backend = backendFor(model)
            if (!backend.isReady(model)) {
                synchronized(lock) { if (!backend.isReady(model)) backend.start(model) }
            }

            val voice = voices.active()
            backend.synthesize(
                TtsRequest(
                    text = text,
                    voice = voice,
                    decoder = effectiveDecoder().storageKey,
                    speed = (settings.ttsSpeed * speedMultiplier).coerceIn(0.5f, 2.0f),
                    instructions = settings.ttsInstructions,
                    caption = if (voice == VoiceStore.NONE) settings.ttsCaption else "",
                ),
            )
        }

    /** WAV から声を作り、そのファイル名を返す。 */
    fun createVoice(wav: File, name: String): Result<String> = synchronized(lock) {
        runCatching {
            val model = requireModel()
            val safeName = VoiceStore.sanitizeName(name)
                .ifEmpty { "voice_${System.currentTimeMillis() / 1000}" }
            val output = File(voices.dir.apply { mkdirs() }, VoiceStore.fileName(safeName))
            check(!output.exists()) { "同じ名前の声がすでにあります" }
            // 合成と声の作成を同時に行うとメモリが足りなくなるため、先に止める
            stop()
            backendFor(model).createVoice(model, wav, output)
            output.name
        }
    }

    fun renameVoice(voice: String, newName: String): Result<String> = synchronized(lock) {
        runCatching {
            stop()
            voices.rename(voice, newName)
        }
    }

    fun deleteVoice(voice: String): Result<Unit> = synchronized(lock) {
        runCatching {
            stop()
            voices.delete(voice)
        }
    }
}
