package dev.mozu.android.tts

import dev.mozu.android.TestEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoiceStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val environment by lazy { TestEnvironment(tmp.root) }
    private val voices get() = environment.voices

    @Test
    fun sanitizeName_keepsOnlySafeCharacters() {
        assertEquals("my_voice-1", VoiceStore.sanitizeName(" my voice-1 "))
        assertEquals("a_b", VoiceStore.sanitizeName("../a/b"))
        assertEquals("", VoiceStore.sanitizeName("さくら"))
    }

    @Test
    fun missingSelectionFallsBackToTheFirstVoice() {
        assertEquals(VoiceStore.NONE, voices.active())

        val alice = environment.addVoice("alice")
        environment.addVoice("bob")
        environment.settings.ttsVoice = "deleted.voice.gguf"
        assertEquals(alice, voices.active())

        environment.settings.ttsVoice = VoiceStore.NONE
        assertEquals(VoiceStore.NONE, voices.active())
    }

    @Test
    fun renameNeverOverwritesAnotherVoice() {
        val alice = environment.addVoice("alice")
        val bob = environment.addVoice("bob")

        assertThrows(IllegalStateException::class.java) { voices.rename(alice, "bob") }
        assertEquals(listOf(alice, bob), voices.list())
    }
}
