package dev.mozu.android.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavEncoderTest {
    @Test
    fun calculateRms_handlesEmptyAndSilence() {
        assertEquals(0f, WavEncoder.calculateRms(ShortArray(0)), 1e-6f)
        assertEquals(0f, WavEncoder.calculateRms(ShortArray(160)), 1e-6f)
    }

    @Test
    fun calculateRms_computesNormalizedAmplitude() {
        val samples = ShortArray(100) { 16384 } // 0.5 of full scale
        assertEquals(0.5f, WavEncoder.calculateRms(samples), 1e-3f)
    }

    @Test
    fun encodePcm16Mono_writesValidRiffWavHeaderAndPayload() {
        val samples = shortArrayOf(0, 1000, -1000, Short.MAX_VALUE)
        val wav = WavEncoder.encodePcm16Mono(samples, 16000)

        assertEquals(44 + samples.size * 2, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))

        val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + samples.size * 2, bb.getInt(4))
        assertEquals(1.toShort(), bb.getShort(20)) // PCM
        assertEquals(1.toShort(), bb.getShort(22)) // mono
        assertEquals(16000, bb.getInt(24))
        assertEquals(samples.size * 2, bb.getInt(40))
        assertEquals(1000.toShort(), bb.getShort(46))
        assertEquals((-1000).toShort(), bb.getShort(48))
        assertTrue(bb.getShort(50) == Short.MAX_VALUE)
    }
}
