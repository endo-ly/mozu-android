package dev.mozu.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MozuPrefsEnumTest {
    @Test
    fun asrMode_fromKey_roundTripsAndFallsBackToLocal() {
        for (mode in AsrMode.entries) {
            assertEquals(mode, AsrMode.fromKey(mode.storageKey))
        }
        assertEquals(AsrMode.LOCAL, AsrMode.fromKey(null))
        assertEquals(AsrMode.LOCAL, AsrMode.fromKey("unknown"))
    }

    @Test
    fun ttsDecoder_fromKey_roundTripsAndFallsBackToFast24k() {
        for (decoder in TtsDecoder.entries) {
            assertEquals(decoder, TtsDecoder.fromKey(decoder.storageKey))
        }
        assertEquals(TtsDecoder.FAST_24K, TtsDecoder.fromKey(null))
        assertEquals(TtsDecoder.FAST_24K, TtsDecoder.fromKey("unknown"))
    }
}
