package dev.mozu.android.audio

import android.content.Context
import android.media.AudioRecord
import dev.mozu.android.util.ignoreFailure
import java.util.concurrent.atomic.AtomicReference

/**
 * マイクから録音し、発話ごとに区切って渡す。1 回の録音につき 1 つ作る。
 * record はブロックするのでワーカースレッドで呼ぶ。stop と cancel はどのスレッドからも呼べる。
 */
class UtteranceRecorder(private val context: Context, private val pauseSecs: Float) {
    enum class End { FINISHED, SPEECH_TIMEOUT, CANCELLED, MIC_UNAVAILABLE }

    private enum class Request { STOP, CANCEL }

    private val request = AtomicReference<Request?>(null)

    @Volatile
    private var recorder: AudioRecord? = null

    val isCancelled: Boolean get() = request.get() == Request.CANCEL

    /** 録音を終える。話している途中の音声も発話として渡す。 */
    fun stop() {
        request.compareAndSet(null, Request.STOP)
        interruptRead()
    }

    /** 録音を終え、途中の音声を捨てる。 */
    fun cancel() {
        request.set(Request.CANCEL)
        interruptRead()
    }

    private fun interruptRead() {
        recorder?.let { ignoreFailure { it.stop() } }
    }

    /**
     * @param speechTimeoutMs 話し始めるまで待つ時間。null なら待ち続ける。
     * @param onLevel チャンクごとの音量（RMS、0〜1）。
     * @param onUtterance 発話の音声。続けて録音するなら true を返す。
     */
    fun record(
        speechTimeoutMs: Long? = null,
        onReady: () -> Unit = {},
        onLevel: (Float) -> Unit = {},
        onSpeechStarted: () -> Unit = {},
        onUtterance: (ShortArray) -> Boolean,
    ): End {
        val vad =
            VoiceActivityDetector(
                SAMPLE_RATE,
                pauseLimitSamples = (pauseSecs * SAMPLE_RATE).toInt(),
            )
        val mic = AudioRecorderFactory.createMonoPcm16(context, SAMPLE_RATE, CHUNK_SAMPLES)
            ?: return End.MIC_UNAVAILABLE
        recorder = mic
        try {
            onReady()
            mic.startRecording()
            var lastSpeechMs = System.currentTimeMillis()
            val buffer = ShortArray(CHUNK_SAMPLES)
            while (request.get() == null) {
                val read = mic.read(buffer, 0, buffer.size)
                if (read <= 0 || request.get() != null) break

                val chunk = if (read == buffer.size) buffer else buffer.copyOf(read)
                val rms = WavEncoder.calculateRms(chunk)
                onLevel(rms)
                if (rms >=
                    VoiceActivityDetector.DEFAULT_VAD_THRESHOLD
                ) {
                    lastSpeechMs =
                        System.currentTimeMillis()
                }

                when (val step = vad.feed(chunk, rms)) {
                    VoiceActivityDetector.StepResult.Silence ->
                        if (speechTimeoutMs != null &&
                            System.currentTimeMillis() - lastSpeechMs > speechTimeoutMs
                        ) {
                            return End.SPEECH_TIMEOUT
                        }
                    VoiceActivityDetector.StepResult.SpeechStarted -> onSpeechStarted()
                    VoiceActivityDetector.StepResult.SpeechContinuing -> Unit
                    is VoiceActivityDetector.StepResult.UtteranceReady ->
                        if (!onUtterance(
                                step.pcm,
                            )
                        ) {
                            return if (isCancelled) End.CANCELLED else End.FINISHED
                        }
                }
            }
        } finally {
            recorder = null
            ignoreFailure { mic.stop() }
            mic.release()
        }
        if (isCancelled) return End.CANCELLED
        val remaining = vad.flush()
        // 録音は終わっているため、続けるかどうかの返事は使わない
        @Suppress("RETURN_VALUE_NOT_USED")
        if (remaining != null) onUtterance(remaining)
        return if (isCancelled) End.CANCELLED else End.FINISHED
    }

    /** 1 つの発話だけを録音する。話さなければ null。 */
    fun recordOne(
        speechTimeoutMs: Long = DEFAULT_SPEECH_TIMEOUT_MS,
        onLevel: (Float) -> Unit = {},
        onSpeechStarted: () -> Unit = {},
    ): Capture {
        var pcm: ShortArray? = null
        val end = record(speechTimeoutMs, onLevel = onLevel, onSpeechStarted = onSpeechStarted) {
            pcm = it
            false
        }
        return Capture(end, pcm.takeIf { end == End.FINISHED })
    }

    class Capture(val end: End, val pcm: ShortArray?)

    companion object {
        const val SAMPLE_RATE = VoiceActivityDetector.DEFAULT_SAMPLE_RATE
        const val DEFAULT_SPEECH_TIMEOUT_MS = 10_000L
        private const val CHUNK_SAMPLES = VoiceActivityDetector.DEFAULT_CHUNK_SAMPLES

        /** 音量を波形表示用の 0〜1 に広げる。 */
        fun displayLevel(rms: Float): Float = (rms * 7.5f).coerceIn(0f, 1f)
    }
}
