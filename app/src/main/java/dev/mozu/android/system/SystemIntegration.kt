package dev.mozu.android.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat

/** スマホの各機能で Mozu が有効になっているか。 */
data class IntegrationStatus(
    val microphone: Boolean,
    val keyboard: Boolean,
    val textToSpeech: Boolean,
    val recognizer: Boolean,
) {
    private val all get() = listOf(microphone, keyboard, textToSpeech, recognizer)
    val total: Int get() = all.size
    val enabledCount: Int get() = all.count { it }
}

class SystemIntegration(private val context: Context) {
    fun status() = IntegrationStatus(
        microphone = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED,
        keyboard = context.getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.any { it.packageName == context.packageName },
        textToSpeech = secureSetting("tts_default_synth") == context.packageName,
        recognizer = secureSetting(
            "voice_recognition_service",
        ).startsWith("${context.packageName}/"),
    )

    private fun secureSetting(name: String): String = runCatching {
        Settings.Secure.getString(context.contentResolver, name)
    }.getOrNull().orEmpty()
}
