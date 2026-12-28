package dev.mozu.android.asr

import android.util.Log
import dev.mozu.android.engine.inferenceThreads
import dev.mozu.android.model.ModelKind
import dev.mozu.android.model.ModelSpec
import dev.mozu.android.model.ModelStore
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.util.ignoreFailure

data class AsrResult(
    val text: String,
    val durationSec: Double,
    val elapsedMs: Double,
    val source: String = "local",
) {
    val rtfx: Double
        get() = if (elapsedMs > 0.0) durationSec / (elapsedMs / 1000.0) else 0.0
}

/**
 * 端末内の音声認識。モデル形式ごとの処理は AsrBackend に任せる。
 * ライフサイクル（アイドル自動解放など）は EngineManager が管理する。
 */
class AsrEngine(
    private val models: ModelStore,
    private val settings: AppSettings,
    private val backendFor: (id: String) -> AsrBackend = AsrBackends::get,
) {

    private data class LoadKey(val modelId: String, val options: AsrOptions)

    private val lock = Any()

    @Volatile
    private var session: AsrSession? = null

    @Volatile
    private var loadedKey: LoadKey? = null

    /** 選択中のモデル。未選択または未配置なら、配置済みの先頭を使う。 */
    fun activeModel(): ModelSpec? {
        val installed = models.installed(ModelKind.ASR)
        val selected = settings.asrModelId
        return installed.firstOrNull { it.id == selected } ?: installed.firstOrNull()
    }

    fun isModelAvailable(): Boolean = activeModel() != null

    fun isLoaded(): Boolean = session != null

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        session?.let {
            Log.i(TAG, "${loadedKey?.modelId} をアンロードしました")
            ignoreFailure { it.release() }
        }
        session = null
        loadedKey = null
    }

    fun ensureInitialized(): Result<Unit> =
        synchronized(lock) { runCatching { openLocked() } }.map { }

    private fun openLocked(): AsrSession {
        val spec = activeModel()
            ?: throw IllegalStateException("音声認識モデルがありません。設定からダウンロードしてください")
        val key = LoadKey(
            modelId = spec.id,
            options = AsrOptions(
                language = resolveLanguage(spec, settings.asrLanguage),
                numThreads = inferenceThreads(),
            ),
        )
        session?.let { if (loadedKey == key) return it }
        releaseLocked()

        val t0 = System.nanoTime()
        val opened = backendFor(spec.backend).open(spec, models.dir(spec), key.options)
        session = opened
        loadedKey = key
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        Log.i(TAG, "${spec.id} 初期化完了 (${"%.0f".format(ms)} ms, lang=${key.options.language})")
        return opened
    }

    fun recognizePcm16(samples: ShortArray, sampleRate: Int = 16000): Result<AsrResult?> {
        if (samples.isEmpty()) return Result.success(null)

        // ネイティブ側の解放・再初期化と競合しないようロック内で推論を実行する
        synchronized(lock) {
            return runCatching {
                val current = openLocked()
                val floats = FloatArray(samples.size) { samples[it] / 32768.0f }
                val durationSec = samples.size.toDouble() / sampleRate

                val t0 = System.nanoTime()
                val text = current.transcribe(floats, sampleRate).trim()
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                Log.i(
                    TAG,
                    "認識完了 (${"%.0f".format(
                        elapsedMs,
                    )} ms / 音声 ${"%.2f".format(durationSec)} s): len=${text.length}",
                )
                if (text.isEmpty()) null else AsrResult(text, durationSec, elapsedMs)
            }
        }
    }

    companion object {
        private const val TAG = "MozuAsrEngine"

        /** モデルが対応しない言語が設定されていれば、そのモデルの主言語を使う。 */
        fun resolveLanguage(spec: ModelSpec, preferred: String): String =
            if (preferred in spec.languages) preferred else spec.languages.first()
    }
}
