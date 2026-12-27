package dev.mozu.android.engine

import android.content.Context
import android.util.Log
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.data.TtsDecoder
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
 * Irodori-TTS v5-Small (irodori-cpu) 音声合成エンジン。
 * ライフサイクル（アイドル自動停止など）は EngineManager が管理する。
 */
object TtsEngine {
    private const val TAG = "MozuTtsEngine"
    private const val PORT = 18092
    private const val BASE_URL = "http://127.0.0.1:$PORT"
    private const val VOICE_SUFFIX = ".voice.gguf"
    private const val FAST_DECODER_REL =
        "cache/Aratako--Semantic-DACVAE-Japanese-32dim-Fast-Decoder/33e334342605e2ae3374aea0a0da0b47a51da34c9f883fe07278762a8584db35/fast-24k.gguf"

    private val SAFE_NAME_REGEX = Regex("[^a-zA-Z0-9_-]")
    private val lock = Any()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var activeModelName: String? = null

    fun formatVoiceDisplayName(fileName: String): String {
        if (fileName == MozuPrefs.VOICE_NONE) return "指定なし"
        val raw = fileName.removeSuffix(VOICE_SUFFIX)
        return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    fun baseDir(context: Context): File =
        File(context.applicationContext.getExternalFilesDir(null), "models/tts")

    fun cacheDir(context: Context): File = File(baseDir(context), "cache")

    fun hasFastDecoder(context: Context): Boolean =
        File(baseDir(context), FAST_DECODER_REL).isFile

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

    fun modelSizeBytes(context: Context): Long {
        val dir = baseDir(context)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun listVoices(context: Context): List<String> {
        val dir = File(baseDir(context), "voices")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(VOICE_SUFFIX) }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()
        return files + MozuPrefs.VOICE_NONE
    }

    /**
     * プロセスが生存しているかを非ブロッキングで確認する（メインスレッドから呼び出し安全）。
     */
    fun isRunning(): Boolean {
        val p = process ?: return false
        if (!p.isAlive) {
            process = null
            activeModelName = null
            return false
        }
        return true
    }

    fun ensureStarted(context: Context, modelNameOverride: String? = null): Result<Unit> {
        val modelName = modelNameOverride ?: resolveModelName(context)
            ?: return Result.failure(IllegalStateException("TTS モデルが見つかりません: ${baseDir(context).absolutePath}"))

        if (isRunning() && activeModelName == modelName && checkHealth()) {
            return Result.success(Unit)
        }
        synchronized(lock) {
            if (isRunning() && activeModelName == modelName && checkHealth()) {
                return Result.success(Unit)
            }
            return runCatching {
                stopLocked()

                val bin = File(context.applicationContext.applicationInfo.nativeLibraryDir, "libirodori_cpu.so")
                if (!bin.exists()) {
                    throw IllegalStateException("irodori-cpu バイナリが見つかりません")
                }
                val model = File(baseDir(context), modelName)
                if (!model.isFile) {
                    throw IllegalStateException("TTS モデルが見つかりません: ${model.absolutePath}")
                }
                val voicesDir = File(baseDir(context), "voices").apply { mkdirs() }
                val modelCacheDir = cacheDir(context).apply { mkdirs() }

                val cmd = listOf(
                    bin.absolutePath,
                    "serve",
                    model.absolutePath,
                    "--host", "127.0.0.1",
                    "--port", PORT.toString(),
                    "--threads", "4",
                    "--low-memory",
                    "--voices-dir", voicesDir.absolutePath
                )
                Log.i(TAG, "TTS 起動中 ($modelName): ${cmd.joinToString(" ")}")

                val pb = ProcessBuilder(cmd)
                    .directory(baseDir(context))
                    .redirectErrorStream(true)
                pb.environment()["SPEECH_MODEL_DIR"] = modelCacheDir.absolutePath

                val proc = pb.start()
                process = proc
                activeModelName = modelName

                Thread({
                    runCatching {
                        proc.inputStream.bufferedReader().forEachLine { line ->
                            Log.d(TAG, line)
                        }
                    }
                }, "mozu-tts-stdout").apply {
                    isDaemon = true
                    start()
                }

                val deadline = System.currentTimeMillis() + 30_000L
                while (System.currentTimeMillis() < deadline) {
                    if (!proc.isAlive) {
                        val code = proc.exitValue()
                        stopLocked()
                        throw IllegalStateException("irodori-cpu が起動途中で終了しました (exit=$code)")
                    }
                    if (checkHealth()) {
                        Log.i(TAG, "TTS 準備完了 (model=$modelName, port=$PORT)")
                        return@runCatching
                    }
                    Thread.sleep(200)
                }
                stopLocked()
                throw IllegalStateException("irodori-cpu の起動がタイムアウトしました")
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (process != null) {
                Log.i(TAG, "Irodori TTS サーバーを停止しました")
            }
            stopLocked()
        }
    }

    private fun stopLocked() {
        process?.let { p ->
            runCatching { p.destroy() }
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
        process = null
        activeModelName = null
    }

    private fun checkHealth(): Boolean {
        return try {
            val conn = (URI.create("$BASE_URL/health").toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = 500
                readTimeout = 500
                requestMethod = "GET"
            }
            try {
                conn.responseCode == 200
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            false
        }
    }

    fun synthesizePcm16(
        context: Context,
        text: String,
        speedMultiplier: Float = 1.0f
    ): Result<TtsResult> {
        val modelName = resolveModelName(context)
            ?: return Result.failure(IllegalStateException("TTS モデルが見つかりません"))
        val started = ensureStarted(context, modelName)
        if (started.isFailure) return Result.failure(started.exceptionOrNull()!!)

        return runCatching {
            val configuredVoice = MozuPrefs.getTtsVoice(context)
            val availableVoices = listVoices(context)
            val voice = if (configuredVoice in availableVoices) configuredVoice else availableVoices.first()
            val decoder = MozuPrefs.getTtsDecoder(context)
            val effectiveDecoder = if (decoder == TtsDecoder.FAST_24K && !hasFastDecoder(context)) {
                TtsDecoder.W384_48K
            } else {
                decoder
            }
            val speed = (MozuPrefs.getTtsSpeed(context) * speedMultiplier).coerceIn(0.5f, 2.0f)
            val instructions = MozuPrefs.getTtsInstructions(context)
            val caption = MozuPrefs.getTtsCaption(context)

            val body = JSONObject().apply {
                put("input", text)
                put("voice", voice)
                put("response_format", "pcm")
                put("speed", speed.toDouble())
                put("codec_decoder", effectiveDecoder.storageKey)
                if (instructions.isNotBlank()) {
                    put("instructions", instructions.trim())
                }
                if (voice == MozuPrefs.VOICE_NONE && caption.isNotBlank()) {
                    put("voice_caption", caption.trim())
                }
            }

            val t0 = System.nanoTime()
            val conn = (URI.create("$BASE_URL/v1/audio/speech").toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5_000
                readTimeout = 120_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errText = runCatching {
                        conn.errorStream?.bufferedReader()?.readText()
                    }.getOrNull().orEmpty()
                    throw IllegalStateException("HTTP $code: $errText")
                }
                val sr = conn.getHeaderField("X-Sample-Rate")?.toIntOrNull() ?: 24000
                val rawBytes = conn.inputStream.use { it.readBytes() }
                val sampleCount = rawBytes.size / 2
                val pcm = ShortArray(sampleCount)
                ByteBuffer.wrap(rawBytes, 0, sampleCount * 2)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer()
                    .get(pcm)
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                TtsResult(pcm, sr, elapsedMs)
            } finally {
                conn.disconnect()
            }
        }
    }

    fun createVoiceFromWav(context: Context, wavFile: File, rawVoiceName: String): Result<String> {
        synchronized(lock) {
            return runCatching {
                val safeName = rawVoiceName.trim()
                    .replace(SAFE_NAME_REGEX, "_")
                    .ifEmpty { "custom_${System.currentTimeMillis() / 1000}" }
                val bin = File(context.applicationContext.applicationInfo.nativeLibraryDir, "libirodori_cpu.so")
                if (!bin.exists()) throw IllegalStateException("irodori-cpu バイナリが見つかりません")

                val modelName = resolveModelName(context)
                    ?: throw IllegalStateException("TTS モデルが見つかりません")
                val model = File(baseDir(context), modelName)

                val voicesDir = File(baseDir(context), "voices").apply { mkdirs() }
                val outFileName = "$safeName$VOICE_SUFFIX"
                val outFile = File(voicesDir, outFileName)

                stopLocked()

                val cmd = listOf(
                    bin.absolutePath,
                    "voice",
                    "--model", model.absolutePath,
                    "--threads", "4",
                    wavFile.absolutePath,
                    outFile.absolutePath
                )
                val proc = ProcessBuilder(cmd)
                    .directory(baseDir(context))
                    .redirectErrorStream(true)
                    .start()
                val output = proc.inputStream.bufferedReader().use { it.readText() }
                val exitCode = proc.waitFor()
                if (exitCode != 0 || !outFile.isFile) {
                    throw IllegalStateException("ボイス生成に失敗しました (exit=$exitCode): $output")
                }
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

                val voicesDir = File(baseDir(context), "voices")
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
                val target = File(File(baseDir(context), "voices"), fileName)
                if (!target.isFile) throw IllegalStateException("ファイルが見つかりません")
                stopLocked()
                if (!target.delete()) throw IllegalStateException("ファイルの削除に失敗しました")
            }
        }
    }
}
