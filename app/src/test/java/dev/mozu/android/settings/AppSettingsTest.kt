package dev.mozu.android.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** 公開済みの版で保存した設定を、更新後も読めること。 */
    @Test
    fun storedKeysStayCompatible() {
        context.getSharedPreferences("mozu_prefs", Context.MODE_PRIVATE).edit()
            .putString("asr_mode", "remote_fallback")
            .putString("tts_voice", "alice.voice.gguf")
            .putFloat("asr_pause_secs", 1.5f)
            .commit()

        val settings = AppSettings.open(context)

        assertEquals(AsrMode.REMOTE_FALLBACK, settings.asrMode)
        assertEquals("alice.voice.gguf", settings.ttsVoice)
        assertEquals(1.5f, settings.asrPauseSecs)
    }
}
