package dev.mozu.android.service

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.util.Log
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.WavEncoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android OS 標準の TextToSpeechService 実装。
 * 設定 → テキスト読み上げの出力 で「Mozu」を選ぶと端末全体から使われる。
 */
class MozuTtsService : TextToSpeechService() {
    companion object {
        private const val TAG = "MozuTtsService"
    }

    private val stopped = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        EngineManager.init(this)
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = lang?.lowercase().orEmpty()
        return when {
            l == "jpn" || l == "ja" -> {
                if (country.equals("JPN", ignoreCase = true) || country.equals("JP", ignoreCase = true)) {
                    TextToSpeech.LANG_COUNTRY_AVAILABLE
                } else {
                    TextToSpeech.LANG_AVAILABLE
                }
            }
            else -> TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onGetLanguage(): Array<String> = arrayOf("jpn", "JPN", "")

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onStop() {
        stopped.set(true)
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        stopped.set(false)

        val text = request.charSequenceText?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            callback.start(24000, AudioFormat.ENCODING_PCM_16BIT, 1)
            callback.done()
            return
        }

        val requestRate = (request.speechRate / 100.0f).coerceIn(0.5f, 2.0f)
        val res = EngineManager.synthesizePcm16(this, text, speedMultiplier = requestRate)
        if (res.isFailure) {
            Log.e(TAG, "TTS 合成失敗", res.exceptionOrNull())
            callback.error()
            return
        }
        val tts = res.getOrThrow()

        if (stopped.get()) {
            callback.done()
            return
        }
        if (tts.pcm16.isEmpty()) {
            callback.start(tts.sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)
            callback.done()
            return
        }

        Log.i(
            TAG,
            "合成完了: ${"%.0f".format(tts.elapsedMs)}ms / 音声 ${"%.2f".format(tts.durationSec)}s (RTFx ${"%.2f".format(tts.rtfx)})"
        )

        callback.start(tts.sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)

        val bytes = WavEncoder.pcm16ToLittleEndianBytes(tts.pcm16)

        val maxChunk = callback.maxBufferSize.coerceAtLeast(1024)
        var offset = 0
        while (offset < bytes.size) {
            if (stopped.get()) break
            val len = minOf(maxChunk, bytes.size - offset)
            val status = callback.audioAvailable(bytes, offset, len)
            if (status == TextToSpeech.ERROR) {
                Log.w(TAG, "callback.audioAvailable ERROR で中断")
                break
            }
            offset += len
        }
        callback.done()
    }
}
