package dev.mozu.android.audio

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * 16bit モノラル PCM の WAV エンコードおよび音量 (RMS) 計算ユーティリティ。
 */
object WavEncoder {
    private const val WAV_HEADER_SIZE = 44

    fun calculateRms(samples: ShortArray, count: Int = samples.size): Float {
        val len = count.coerceIn(0, samples.size)
        if (len == 0) return 0f
        var sum = 0.0
        for (i in 0 until len) {
            val normalized = samples[i] / 32768.0
            sum += normalized * normalized
        }
        return sqrt(sum / len).toFloat()
    }

    fun pcm16ToLittleEndianBytes(samples: ShortArray): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
            .put(samples)
        return bytes
    }

    fun buildHeader(dataBytes: Int, sampleRate: Int): ByteArray =
        ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()

    fun encodePcm16Mono(samples: ShortArray, sampleRate: Int): ByteArray {
        val dataBytes = samples.size * 2
        val buf = ByteBuffer.allocate(WAV_HEADER_SIZE + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(buildHeader(dataBytes, sampleRate))
        for (sample in samples) {
            buf.putShort(sample)
        }
        return buf.array()
    }

    fun writePcm16Mono(file: File, pcmLittleEndianBytes: ByteArray, sampleRate: Int) {
        val header = buildHeader(pcmLittleEndianBytes.size, sampleRate)
        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmLittleEndianBytes)
        }
    }

    /** 先頭の識別子だけで判定する。 */
    fun isWav(file: File): Boolean {
        val header = ByteArray(12)
        val read = file.inputStream().use { it.read(header) }
        return read == header.size &&
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
    }
}
