package dev.mozu.android.asr

import android.util.Log
import dev.mozu.android.audio.WavEncoder
import dev.mozu.android.settings.AppSettings
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import org.json.JSONObject

/**
 * 汎用 OpenAI 互換 Audio Transcriptions API (`POST /v1/audio/transcriptions`) クライアント。
 * PC 版 mozu (speech.cpp)・OpenAI・Groq・whisper.cpp 等、同じ仕様のエンドポイントすべてに接続できる。
 */
object RemoteAsrClient {
    private const val TAG = "MozuRemoteAsr"

    fun resolveTranscriptionsUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.endsWith("/audio/transcriptions") -> trimmed
            trimmed.endsWith("/v1") -> "$trimmed/audio/transcriptions"
            else -> "$trimmed/v1/audio/transcriptions"
        }
    }

    internal fun resolveBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/v1/audio/transcriptions") ->
                trimmed.removeSuffix("/v1/audio/transcriptions")
            trimmed.endsWith("/audio/transcriptions") ->
                trimmed.removeSuffix("/audio/transcriptions")
            trimmed.endsWith("/v1") -> trimmed.removeSuffix("/v1")
            else -> trimmed
        }
    }

    internal fun validateHttpUrl(url: String): URI {
        val uri = runCatching { URI.create(url) }.getOrElse {
            throw IllegalArgumentException("URL の形式が正しくありません: $url")
        }
        val scheme = uri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            throw IllegalArgumentException("http:// または https:// で始まる有効な URL を入力してください")
        }
        return uri
    }

    fun transcribePcm16(
        settings: AppSettings,
        samples: ShortArray,
        sampleRate: Int = 16000,
    ): Result<AsrResult?> {
        if (samples.isEmpty()) return Result.success(null)
        val rawUrl = settings.remoteAsrUrl.trim()
        if (rawUrl.isEmpty()) {
            return Result.failure(IllegalStateException("サーバーの URL が設定されていません"))
        }
        val endpoint = resolveTranscriptionsUrl(rawUrl)
        val apiKey = settings.remoteAsrApiKey.trim()
        val model = settings.remoteAsrModel.trim()
        val language = settings.asrLanguage.trim()
        val timeoutMs = settings.remoteAsrTimeoutSecs * 1000

        return runCatching {
            val uri = validateHttpUrl(endpoint)
            val wav = WavEncoder.encodePcm16Mono(samples, sampleRate)
            val boundary = "----MozuAndroid${UUID.randomUUID().toString().replace("-", "")}"
            val body = buildMultipartBody(
                boundary = boundary,
                wav = wav,
                language = language.takeIf {
                    it.isNotEmpty() &&
                        !it.equals("auto", ignoreCase = true)
                },
                model = model.takeIf { it.isNotEmpty() },
            )

            val t0 = System.nanoTime()
            val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                connectTimeout = timeoutMs.coerceAtMost(8_000)
                readTimeout = timeoutMs
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Connection", "close")
                if (apiKey.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                setFixedLengthStreamingMode(body.size)
            }

            try {
                conn.outputStream.use { out ->
                    out.write(body)
                    out.flush()
                }
                val code = conn.responseCode
                val respText = readBody(conn, code in 200..299)
                if (code !in 200..299) {
                    val detail = extractErrorMessage(respText) ?: respText.take(200)
                    throw IllegalStateException("サーバーのエラー (HTTP $code): $detail")
                }
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                val text = extractTranscriptionText(respText).trim()
                Log.i(
                    TAG,
                    "リモート認識完了 (${"%.0f".format(elapsedMs)} ms, $endpoint): len=${text.length}",
                )
                if (text.isEmpty()) return@runCatching null

                val durationSec = samples.size.toDouble() / sampleRate
                AsrResult(
                    text = text,
                    durationSec = durationSec,
                    elapsedMs = elapsedMs,
                    source = "remote",
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * 設定画面の接続テスト用。`/health`（mozu / speech.cpp）を試し、未対応なら `/v1/models` で確認する。
     */
    fun testConnection(rawUrl: String, apiKey: String): Result<String> {
        val base = resolveBaseUrl(rawUrl)
        if (base.isEmpty()) {
            return Result.failure(IllegalArgumentException("URL を入力してください"))
        }
        return runCatching {
            validateHttpUrl(base)
            val healthResult = probeGet("$base/health", apiKey)
            if (healthResult.code in 200..299) {
                return@runCatching "接続できました"
            }
            if (healthResult.code == 503) {
                when (healthResult.mozuState) {
                    "sleeping" -> return@runCatching "接続できました。サーバーは待機中で、音声入力時に起動します"
                    "starting" -> return@runCatching "接続できました。サーバーは起動中です"
                    "stopped" -> throw IllegalStateException("サーバーは停止中です。PC 側で再開してください")
                }
            }
            // OpenAI / Groq など /health がないサーバーは /v1/models で確認
            val modelsResult = probeGet("$base/v1/models", apiKey)
            if (modelsResult.code in 200..299) {
                return@runCatching "接続できました"
            }
            throw IllegalStateException(
                "応答エラー (HTTP ${modelsResult.code}): ${extractErrorMessage(
                    modelsResult.body,
                ) ?: modelsResult.body.take(120)}",
            )
        }
    }

    private data class ProbeResponse(val code: Int, val mozuState: String?, val body: String)

    private fun probeGet(url: String, apiKey: String): ProbeResponse {
        val conn = (URI.create(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            useCaches = false
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Connection", "close")
            if (apiKey.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
        }
        return try {
            val code = conn.responseCode
            val mozuState = conn.getHeaderField("X-Mozu-State")
            val body = readBody(conn, code in 200..299)
            ProbeResponse(code, mozuState, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection, ok: Boolean): String {
        val stream = if (ok) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }

    internal fun extractTranscriptionText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            val parsed = runCatching { JSONObject(trimmed).optString("text", "") }.getOrNull()
            if (parsed != null) return parsed
        }
        return trimmed
    }

    internal fun extractErrorMessage(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching {
            val obj = JSONObject(trimmed)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun buildMultipartBody(
        boundary: String,
        wav: ByteArray,
        language: String?,
        model: String?,
    ): ByteArray {
        val baos = ByteArrayOutputStream(wav.size + 512)

        fun writeUtf8(text: String) {
            baos.write(text.toByteArray(Charsets.UTF_8))
        }

        fun writeTextField(name: String, value: String) {
            writeUtf8("--$boundary\r\n")
            writeUtf8("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
            writeUtf8(value)
            writeUtf8("\r\n")
        }

        if (model != null) writeTextField("model", model)
        if (language != null) writeTextField("language", language)

        writeUtf8("--$boundary\r\n")
        writeUtf8("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n")
        writeUtf8("Content-Type: audio/wav\r\n\r\n")
        baos.write(wav)
        writeUtf8("\r\n--$boundary--\r\n")
        return baos.toByteArray()
    }
}
