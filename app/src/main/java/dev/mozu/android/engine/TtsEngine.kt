package dev.mozu.android.engine

import android.content.Context
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.data.TtsDecoder
import dev.mozu.android.model.ModelStore
import java.io.File

data class TtsResult(
    val pcm16: ShortArray,
    val sampleRate: Int,
    val elapsedMs: Double
) {
    val durationSec: Double
        get() = if (sampleRate > 0) pcm16.size.toDouble() / sampleRate else 0.0
    val rtfx: Double
        get() = if (elapsedMs > 0.0) durationSec / (elapsedMs / 1000.0) else 0.0
}

/**
 * 端末内の音声合成。モデルと声のファイルを管理し、合成は TtsBackend に任せる。
 * ライフサイクル（アイドル自動停止など）は EngineManager が管理する。
 */
object TtsEngine {
    private const val VOICE_SUFFIX = ".voice.gguf"

    private val SAFE_NAME_REGEX = Regex("[^a-zA-Z0-9_-]")
    private val lock = Any()

    @Volatile
    private var backend: TtsBackend? = null

    private fun backend(context: Context): TtsBackend = backend ?: synchronized(lock) {
        backend ?: IrodoriTtsBackend(
            binary = File(context.applicationContext.applicationInfo.nativeLibraryDir, "libirodori_cpu.so"),
            baseDir = baseDir(context),
            voicesDir = voicesDir(context),
            cacheDir = cacheDir(context)
        ).also { backend = it }
    }

    fun formatVoiceDisplayName(fileName: String): String {
        if (fileName == MozuPrefs.VOICE_NONE) return "指定なし"
        val raw = fileName.removeSuffix(VOICE_SUFFIX)
        return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    private fun baseDir(context: Context): File = File(ModelStore.root(context), "tts")

    private fun cacheDir(context: Context): File = File(baseDir(context), "cache")

    private fun voicesDir(context: Context): File = File(baseDir(context), "voices")

    fun hasFastDecoder(context: Context): Boolean =
        File(cacheDir(context), IrodoriTtsBackend.FAST_DECODER_PATH).isFile

    /** 高速デコーダーが未配置なら、モデル内蔵のデコーダーに切り替える。 */
    fun effectiveDecoder(context: Context): TtsDecoder {
        val decoder = MozuPrefs.getTtsDecoder(context)
        return if (decoder == TtsDecoder.FAST_24K && !hasFastDecoder(context)) TtsDecoder.W384_48K else decoder
    }

    fun listModels(context: Context): List<String> {
        val dir = baseDir(context)
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f ->
            f.isFile && f.name.endsWith(".gguf") && !f.name.endsWith(VOICE_SUFFIX)
        }?.map { it.name }?.sorted().orEmpty()
    }

    fun resolveModelName(context: Context): String? {
        val configured = MozuPrefs.getTtsModel(context)
        val models = listModels(context)
        if (models.isEmpty()) return null
        return if (configured in models) configured else models.first()
    }

    fun isModelAvailable(context: Context): Boolean = listModels(context).isNotEmpty()

    fun listVoices(context: Context): List<String> {
        val dir = voicesDir(context)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(VOICE_SUFFIX) }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()
        return files + MozuPrefs.VOICE_NONE
    }

    /** 選択中の声。未選択または削除済みなら先頭の声を使う。 */
    fun activeVoice(context: Context): String {
        val voices = listVoices(context)
        val selected = MozuPrefs.getTtsVoice(context)
        return if (selected in voices) selected else voices.first()
    }

    /**
     * プロセスが生存しているかを非ブロッキングで確認する（メインスレッドから呼び出し安全）。
     */
    fun isRunning(): Boolean = backend?.isRunning == true

    private fun ensureStarted(context: Context, modelName: String) {
        val engine = backend(context)
        val model = File(baseDir(context), modelName)
        if (engine.isReady(model)) return
        synchronized(lock) {
            if (!engine.isReady(model)) engine.start(model)
        }
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    private fun stopLocked() {
        backend?.stop()
    }

    fun synthesizePcm16(
        context: Context,
        text: String,
        speedMultiplier: Float = 1.0f
    ): Result<TtsResult> {
        return runCatching {
            val modelName = resolveModelName(context)
                ?: throw IllegalStateException("音声合成モデルがありません。設定からダウンロードしてください")
            ensureStarted(context, modelName)

            val voice = activeVoice(context)
            backend(context).synthesize(
                TtsRequest(
                    text = text,
                    voice = voice,
                    decoder = effectiveDecoder(context).storageKey,
                    speed = (MozuPrefs.getTtsSpeed(context) * speedMultiplier).coerceIn(0.5f, 2.0f),
                    instructions = MozuPrefs.getTtsInstructions(context),
                    caption = if (voice == MozuPrefs.VOICE_NONE) MozuPrefs.getTtsCaption(context) else ""
                )
            )
        }
    }

    fun createVoiceFromWav(context: Context, wavFile: File, rawVoiceName: String): Result<String> {
        synchronized(lock) {
            return runCatching {
                val safeName = rawVoiceName.trim()
                    .replace(SAFE_NAME_REGEX, "_")
                    .ifEmpty { "custom_${System.currentTimeMillis() / 1000}" }
                val modelName = resolveModelName(context)
                    ?: throw IllegalStateException("TTS モデルが見つかりません")
                val model = File(baseDir(context), modelName)

                val voicesDir = voicesDir(context).apply { mkdirs() }
                val outFileName = "$safeName$VOICE_SUFFIX"
                val outFile = File(voicesDir, outFileName)

                stopLocked()

                backend(context).createVoice(model, wavFile, outFile)
                outFileName
            }
        }
    }

    fun renameVoice(context: Context, oldFileName: String, newRawName: String): Result<String> {
        synchronized(lock) {
            return runCatching {
                if (oldFileName == MozuPrefs.VOICE_NONE) {
                    throw IllegalArgumentException("none は名前変更できません")
                }
                val safeName = newRawName.trim()
                    .replace(SAFE_NAME_REGEX, "_")
                    .ifEmpty { throw IllegalArgumentException("有効な名前（英数字・_・-）を入力してください") }
                val newFileName = "$safeName$VOICE_SUFFIX"
                if (newFileName == oldFileName) return@runCatching oldFileName

                val voicesDir = voicesDir(context)
                val oldFile = File(voicesDir, oldFileName)
                val newFile = File(voicesDir, newFileName)
                if (!oldFile.isFile) throw IllegalStateException("元のファイルが見つかりません")
                if (newFile.exists()) throw IllegalStateException("同名のボイスがすでに存在します: $safeName")

                stopLocked()
                if (!oldFile.renameTo(newFile)) {
                    throw IllegalStateException("ファイル名の変更に失敗しました")
                }
                newFileName
            }
        }
    }

    fun deleteVoice(context: Context, fileName: String): Result<Unit> {
        synchronized(lock) {
            return runCatching {
                if (fileName == MozuPrefs.VOICE_NONE) {
                    throw IllegalArgumentException("none は削除できません")
                }
                val target = File(voicesDir(context), fileName)
                if (!target.isFile) throw IllegalStateException("ファイルが見つかりません")
                stopLocked()
                if (!target.delete()) throw IllegalStateException("ファイルの削除に失敗しました")
            }
        }
    }
}
