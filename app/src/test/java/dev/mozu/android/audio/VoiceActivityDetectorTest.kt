package dev.mozu.android.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceActivityDetectorTest {
    private fun silentChunk(size: Int = 1600): ShortArray = ShortArray(size)
    private fun voicedChunk(size: Int = 1600, amp: Short = 4000): ShortArray =
        ShortArray(size) { amp }

    @Test
    fun silenceOnly_remainsIdleAndFlushesNull() {
        val vad = VoiceActivityDetector(sampleRate = 16000, pauseLimitSamples = 3200)
        repeat(5) {
            assertEquals(VoiceActivityDetector.StepResult.Silence, vad.feed(silentChunk()))
        }
        assertFalse(vad.isInSpeech)
        assertNull(vad.flush())
    }

    @Test
    fun speechFollowedByPause_emitsUtteranceIncludingPreRoll() {
        val vad = VoiceActivityDetector(
            sampleRate = 16000,
            pauseLimitSamples = 3200,
            minUtteranceSamples = 1600,
            preRollChunks = 2,
        )

        // 2 pre-roll chunks of silence
        assertEquals(VoiceActivityDetector.StepResult.Silence, vad.feed(silentChunk()))
        assertEquals(VoiceActivityDetector.StepResult.Silence, vad.feed(silentChunk()))

        // Voice starts
        assertEquals(VoiceActivityDetector.StepResult.SpeechStarted, vad.feed(voicedChunk()))
        assertTrue(vad.isInSpeech)
        assertEquals(VoiceActivityDetector.StepResult.SpeechContinuing, vad.feed(voicedChunk()))

        // Pause of 2 chunks (3200 samples) triggers UtteranceReady
        assertEquals(VoiceActivityDetector.StepResult.SpeechContinuing, vad.feed(silentChunk()))
        val step = vad.feed(silentChunk())
        assertTrue(step is VoiceActivityDetector.StepResult.UtteranceReady)

        val pcm = (step as VoiceActivityDetector.StepResult.UtteranceReady).pcm
        // 2 pre-roll + 2 voiced + 2 trailing silence = 6 chunks = 9600 samples
        assertEquals(9600, pcm.size)
        assertFalse(vad.isInSpeech)
    }

    @Test
    fun maxUtteranceSamples_forcesUtteranceReady() {
        val vad = VoiceActivityDetector(
            sampleRate = 16000,
            pauseLimitSamples = 16000,
            maxUtteranceSamples = 4800,
            minUtteranceSamples = 1600,
            preRollChunks = 0,
        )

        assertEquals(VoiceActivityDetector.StepResult.SpeechStarted, vad.feed(voicedChunk(1600)))
        assertEquals(VoiceActivityDetector.StepResult.SpeechContinuing, vad.feed(voicedChunk(1600)))
        val step = vad.feed(voicedChunk(1600))
        assertTrue(step is VoiceActivityDetector.StepResult.UtteranceReady)
        assertEquals(4800, (step as VoiceActivityDetector.StepResult.UtteranceReady).pcm.size)
    }

    @Test
    fun flush_returnsNullIfTooShortAndReturnsPcmIfLongEnough() {
        val vad = VoiceActivityDetector(
            sampleRate = 16000,
            minUtteranceSamples = 4000,
            preRollChunks = 0,
        )

        vad.feed(voicedChunk(1600))
        assertNull(vad.flush())

        vad.feed(voicedChunk(2000))
        vad.feed(voicedChunk(2000))
        val flushed = vad.flush()
        assertNotNull(flushed)
        assertEquals(4000, flushed!!.size)
    }
}
