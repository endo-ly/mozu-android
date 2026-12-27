package dev.mozu.android.engine

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import dev.mozu.android.data.MozuPrefs
import java.io.File

data class AsrResult(
    val text: String,
    val durationSec: Double,
    val elapsedMs: Double,
    val source: String = "local"
) {
    val rtfx: Double
        get() = if (elapsedMs > 0.0) durationSec / (elapsedMs / 1000.0) else 0.0
}

/**
 * Cohere Transcribe 2.0 Nano (sherpa-onnx int8) 推論エンジン。
 * ライフサイクル（アイドル自動解放など）は EngineManager が管理する。
 */
object AsrEngine {
    private const val TAG = "MozuAsrEngine"
    private const val ENCODER_FILE = "cohere-encoder.int8.onnx"
    private const val DECODER_FILE = "cohere-decoder.int8.onnx"
    private const val TOKENS_FILE = "tokens.txt"

    private val lock = Any()

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var loadedConfigKey: String? = null

    fun modelDir(context: Context): File =
        File(context.applicationContext.getExternalFilesDir(null), "models/asr")

    fun isModelAvailable(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, ENCODER_FILE).isFile &&
            File(dir, DECODER_FILE).isFile &&
            File(dir, TOKENS_FILE).isFile
    }

    fun modelSizeBytes(context: Context): Long {
        val dir = modelDir(context)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun isLoaded(): Boolean = recognizer != null

    fun release() {
        synchronized(lock) {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        if (recognizer != null) {
            Log.i(TAG, "Cohere Transcribe 2.0 Nano をアンロードしました")
        }
        recognizer?.let { runCatching { it.release() } }
        recognizer = null
        loadedConfigKey = null
    }

    fun ensureInitialized(context: Context): Result<Unit> {
        val language = MozuPrefs.getAsrLanguage(context)
        val usePunct = MozuPrefs.getAsrUsePunct(context)
        val useItn = MozuPrefs.getAsrUseItn(context)
        val key = "$language|$usePunct|$useItn"

        if (recognizer != null && loadedConfigKey == key) {
            return Result.success(Unit)
        }

        synchronized(lock) {
            return ensureInitializedLocked(context, language, usePunct, useItn, key)
        }
    }

    private fun ensureInitializedLocked(
        context: Context,
        language: String,
        usePunct: Boolean,
        useItn: Boolean,
        key: String
    ): Result<Unit> {
        if (recognizer != null && loadedConfigKey == key) {
            return Result.success(Unit)
        }
        return runCatching {
            releaseLocked()

            val dir = modelDir(context)
            val encoderFile = File(dir, ENCODER_FILE)
            val decoderFile = File(dir, DECODER_FILE)
            val tokensFile = File(dir, TOKENS_FILE)
            if (!encoderFile.isFile || !decoderFile.isFile || !tokensFile.isFile) {
                throw IllegalStateException("ASR モデルが見つかりません: ${dir.absolutePath}")
            }

            val t0 = System.nanoTime()
            val config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    cohereTranscribe = OfflineCohereTranscribeModelConfig(
                        encoder = encoderFile.absolutePath,
                        decoder = decoderFile.absolutePath,
                        language = language,
                        usePunct = usePunct,
                        useItn = useItn
                    ),
                    tokens = tokensFile.absolutePath,
                    numThreads = 4,
                    debug = false,
                    provider = "cpu"
                )
            )
            recognizer = OfflineRecognizer(assetManager = null, config = config)
            loadedConfigKey = key
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            Log.i(TAG, "Cohere Transcribe 2.0 Nano 初期化完了 (${"%.0f".format(ms)} ms, lang=$language)")
        }
    }

    fun recognizePcm16(context: Context, samples: ShortArray, sampleRate: Int = 16000): Result<AsrResult?> {
        if (samples.isEmpty()) return Result.success(null)

        val language = MozuPrefs.getAsrLanguage(context)
        val usePunct = MozuPrefs.getAsrUsePunct(context)
        val useItn = MozuPrefs.getAsrUseItn(context)
        val key = "$language|$usePunct|$useItn"

        // ネイティブ OfflineRecognizer の解放・再初期化と競合しないようロック内で推論を実行する
        synchronized(lock) {
            val init = ensureInitializedLocked(context, language, usePunct, useItn, key)
            if (init.isFailure) return Result.failure(init.exceptionOrNull()!!)

            return runCatching {
                val rec = recognizer ?: throw IllegalStateException("ASR エンジンが未初期化です")
                var maxAbs = 0
                val floats = FloatArray(samples.size) { i ->
                    val s = samples[i].toInt()
                    val a = if (s < 0) -s else s
                    if (a > maxAbs) maxAbs = a
                    s / 32768.0f
                }
                Log.i(
                    TAG,
                    "認識開始: samples=${samples.size} (${"%.2f".format(samples.size.toDouble() / sampleRate)}s), maxAmp=$maxAbs"
                )
                val t0 = System.nanoTime()
                val stream = rec.createStream()
                val result = try {
                    stream.acceptWaveform(floats, sampleRate)
                    rec.decode(stream)
                    rec.getResult(stream)
                } finally {
                    stream.release()
                }
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                val text = result.text.trim()
                Log.i(TAG, "認識完了 (${"%.0f".format(elapsedMs)} ms): len=${text.length}, text='$text'")
                if (text.isEmpty()) return@runCatching null

                val durationSec = samples.size.toDouble() / sampleRate
                AsrResult(
                    text = text,
                    durationSec = durationSec,
                    elapsedMs = elapsedMs
                )
            }
        }
    }
}
