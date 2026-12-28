package dev.mozu.android.tts

import android.util.Log
import dev.mozu.android.engine.inferenceThreads
import dev.mozu.android.util.ignoreFailure
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject

/** irodori-cpu をローカル HTTP サーバーとして起動して使う TTS 実装。 */
class IrodoriTtsBackend(nativeLibraryDir: File, private val baseDir: File) : TtsBackend {
    private val binary = File(nativeLibraryDir, "libirodori_cpu.so")
    private val voicesDir = File(baseDir, "voices")
    private val cacheDir = File(baseDir, CACHE_DIR)

    private class Server(val process: Process, val model: File, val baseUrl: String)

    @Volatile
    private var server: Server? = null

    override val isRunning: Boolean
        get() = server?.process?.isAlive == true

    override fun isReady(model: File): Boolean {
        val current = server ?: return false
        return current.process.isAlive && current.model == model && checkHealth(current.baseUrl)
    }

    override fun start(model: File) {
        stop()
        requireBinary()
        voicesDir.mkdirs()
        cacheDir.mkdirs()

        val port = ServerSocket(0, 1, InetAddress.getByName(HOST)).use { it.localPort }
        val cmd = listOf(
            binary.absolutePath,
            "serve",
            model.absolutePath,
            "--host", HOST,
            "--port", port.toString(),
            "--threads", inferenceThreads().toString(),
            "--low-memory",
            "--voices-dir", voicesDir.absolutePath,
        )
        Log.i(TAG, "TTS 起動中: ${cmd.joinToString(" ")}")
        val process = ProcessBuilder(cmd)
            .directory(baseDir)
            .redirectErrorStream(true)
            .apply { environment()["SPEECH_MODEL_DIR"] = cacheDir.absolutePath }
            .start()
        val started = Server(process, model, "http://$HOST:$port")
        server = started

        Thread({
            ignoreFailure {
                process.inputStream.bufferedReader().forEachLine { Log.d(TAG, it) }
            }
        }, "mozu-tts-stdout").apply {
            isDaemon = true
            start()
        }

        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) {
                val code = process.exitValue()
                stop()
                throw IllegalStateException("irodori-cpu が起動途中で終了しました (exit=$code)")
            }
            if (checkHealth(started.baseUrl)) {
                Log.i(TAG, "TTS 準備完了 (model=${model.name}, port=$port)")
                return
            }
            Thread.sleep(200)
        }
        stop()
        throw IllegalStateException("irodori-cpu の起動がタイムアウトしました")
    }

    override fun stop() {
        server?.process?.let { p ->
            ignoreFailure { p.destroy() }
            ignoreFailure { if (p.isAlive) p.destroyForcibly() }
        }
        server = null
    }

    override fun synthesize(request: TtsRequest): TtsResult {
        val baseUrl = server?.baseUrl ?: throw IllegalStateException("TTS エンジンが起動していません")
        val body = JSONObject().apply {
            put("input", request.text)
            put("voice", request.voice)
            put("response_format", "pcm")
            put("speed", request.speed.toDouble())
            put("codec_decoder", request.decoder)
            if (request.instructions.isNotBlank()) put("instructions", request.instructions.trim())
            if (request.caption.isNotBlank()) put("voice_caption", request.caption.trim())
        }

        val t0 = System.nanoTime()
        val conn = (
            URI.create(
                "$baseUrl/v1/audio/speech",
            ).toURL().openConnection() as HttpURLConnection
            ).apply {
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
                val detail = runCatching {
                    conn.errorStream?.bufferedReader()?.readText()
                }.getOrNull().orEmpty()
                throw IllegalStateException("HTTP $code: $detail")
            }
            val sampleRate = conn.getHeaderField("X-Sample-Rate")?.toIntOrNull() ?: 24000
            val rawBytes = conn.inputStream.use { it.readBytes() }
            val pcm = ShortArray(rawBytes.size / 2)
            ByteBuffer.wrap(rawBytes, 0, pcm.size * 2)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asShortBuffer()
                .get(pcm)
            return TtsResult(pcm, sampleRate, (System.nanoTime() - t0) / 1_000_000.0)
        } finally {
            conn.disconnect()
        }
    }

    override fun createVoice(model: File, wav: File, output: File) {
        requireBinary()
        val process = ProcessBuilder(
            binary.absolutePath,
            "voice",
            "--model",
            model.absolutePath,
            "--threads",
            inferenceThreads().toString(),
            wav.absolutePath,
            output.absolutePath,
        ).directory(baseDir).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        if (exitCode != 0 || !output.isFile) {
            Log.w(TAG, "声の作成に失敗 (exit=$exitCode): $log")
            output.delete()
            throw IllegalStateException("声を作成できませんでした。別の録音で試してください")
        }
    }

    private fun requireBinary() {
        if (!binary.exists()) throw IllegalStateException("irodori-cpu バイナリが見つかりません")
    }

    private fun checkHealth(baseUrl: String): Boolean = try {
        val conn = (
            URI.create(
                "$baseUrl/health",
            ).toURL().openConnection() as HttpURLConnection
            ).apply {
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

    companion object {
        private const val TAG = "MozuIrodoriTts"
        private const val HOST = "127.0.0.1"
        private const val CACHE_DIR = "cache"

        /** irodori-cpu が cache フォルダー内で探す場所。ハッシュ部分は irodori-cpu 側の固定値。 */
        private const val FAST_DECODER_PATH =
            "Aratako--Semantic-DACVAE-Japanese-32dim-Fast-Decoder/" +
                "33e334342605e2ae3374aea0a0da0b47a51da34c9f883fe07278762a8584db35/fast-24k.gguf"

        fun hasFastDecoder(ttsDir: File): Boolean =
            File(ttsDir, "$CACHE_DIR/$FAST_DECODER_PATH").isFile
    }
}
