package dev.mozu.android.audio

import android.content.Context
import android.media.AudioRecord
import android.media.MediaRecorder
import dev.mozu.android.util.ignoreFailure
import java.io.ByteArrayOutputStream
import java.io.File

/** 声を作るための見本を WAV に録音する。1 回の録音につき 1 つ作る。 */
class VoiceSampleRecorder(private val context: Context) {
    @Volatile
    private var stopped = false

    @Volatile
    private var recorder: AudioRecord? = null

    fun stop() {
        stopped = true
        recorder?.let { ignoreFailure { it.stop() } }
    }

    /** stop が呼ばれるか上限に達するまでブロックし、録音した秒数を返す。 */
    fun record(output: File, onProgress: (seconds: Float, rms: Float) -> Unit): Float {
        val mic = AudioRecorderFactory.createMonoPcm16(
            context,
            SAMPLE_RATE,
            CHUNK_SAMPLES,
            MediaRecorder.AudioSource.MIC,
        ) ?: throw IllegalStateException("マイクを使えませんでした")
        recorder = mic
        val pcm = ByteArrayOutputStream()
        var samples = 0
        try {
            mic.startRecording()
            val buffer = ShortArray(CHUNK_SAMPLES)
            while (!stopped && samples < SAMPLE_RATE * MAX_SECONDS) {
                val read = mic.read(buffer, 0, buffer.size)
                if (read <= 0) break
                samples += read
                pcm.write(WavEncoder.pcm16ToLittleEndianBytes(buffer.copyOf(read)))
                onProgress(samples.toFloat() / SAMPLE_RATE, WavEncoder.calculateRms(buffer, read))
            }
        } finally {
            recorder = null
            ignoreFailure { mic.stop() }
            mic.release()
        }
        WavEncoder.writePcm16Mono(output, pcm.toByteArray(), SAMPLE_RATE)
        return samples.toFloat() / SAMPLE_RATE
    }

    companion object {
        const val MAX_SECONDS = 30
        private const val SAMPLE_RATE = 24_000
        private const val CHUNK_SAMPLES = 2_400
    }
}
