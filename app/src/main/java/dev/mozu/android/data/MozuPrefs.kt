package dev.mozu.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

enum class AsrMode(val storageKey: String) {
    LOCAL("local"),
    REMOTE_FALLBACK("remote_fallback"),
    REMOTE_ONLY("remote_only");

    companion object {
        fun fromKey(key: String?): AsrMode =
            entries.firstOrNull { it.storageKey == key } ?: LOCAL
    }
}

enum class TtsDecoder(val storageKey: String) {
    FAST_24K("fast-24k"),
    W384_48K("w384-48k"),
    W768_48K("w768-48k");

    companion object {
        fun fromKey(key: String?): TtsDecoder =
            entries.firstOrNull { it.storageKey == key } ?: FAST_24K
    }
}

object MozuPrefs {
    private const val PREFS_NAME = "mozu_prefs"

    // 共通・外観・メモリ管理
    private const val KEY_IDLE_TIMEOUT_MINS = "idle_timeout_mins"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"

    // 音声入力 (ASR / IME)
    private const val KEY_ASR_MODEL = "asr_model"
    private const val KEY_ASR_LANGUAGE = "asr_language"
    private const val KEY_ASR_USE_PUNCT = "asr_use_punct"
    private const val KEY_ASR_USE_ITN = "asr_use_itn"
    private const val KEY_ASR_PAUSE_SECS = "asr_pause_secs"
    private const val KEY_ASR_MODE = "asr_mode"
    private const val KEY_ASR_REMOTE_URL = "asr_remote_url"
    private const val KEY_ASR_REMOTE_API_KEY = "asr_remote_api_key"
    private const val KEY_ASR_REMOTE_MODEL = "asr_remote_model"
    private const val KEY_ASR_REMOTE_TIMEOUT_SECS = "asr_remote_timeout_secs"
    private const val KEY_IME_AUTO_START = "ime_auto_start"
    private const val KEY_IME_AUTO_RETURN = "ime_auto_return"

    // 読み上げ (TTS)
    private const val KEY_TTS_MODEL = "tts_model"
    private const val KEY_TTS_VOICE = "tts_voice"
    private const val KEY_TTS_DECODER = "tts_decoder"
    private const val KEY_TTS_SPEED = "tts_speed"
    private const val KEY_TTS_INSTRUCTIONS = "tts_instructions"
    private const val KEY_TTS_CAPTION = "tts_caption"

    const val VOICE_NONE = "none"
    const val DEFAULT_TTS_CAPTION = "落ち着いた自然な女性の声"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // --- メモリ管理・外観 ---
    fun getIdleTimeoutMins(context: Context): Int = prefs(context).getInt(KEY_IDLE_TIMEOUT_MINS, 5)
    fun setIdleTimeoutMins(context: Context, mins: Int) {
        prefs(context).edit { putInt(KEY_IDLE_TIMEOUT_MINS, mins.coerceAtLeast(0)) }
    }

    fun getDynamicColor(context: Context): Boolean = prefs(context).getBoolean(KEY_DYNAMIC_COLOR, false)
    fun setDynamicColor(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_DYNAMIC_COLOR, enabled) }
    }

    // --- 音声入力 ---
    /** 未選択なら空文字。 */
    fun getAsrModel(context: Context): String = prefs(context).getString(KEY_ASR_MODEL, "") ?: ""
    fun setAsrModel(context: Context, id: String) {
        prefs(context).edit { putString(KEY_ASR_MODEL, id) }
    }

    fun getAsrLanguage(context: Context): String =
        prefs(context).getString(KEY_ASR_LANGUAGE, "ja") ?: "ja"

    fun setAsrLanguage(context: Context, lang: String) {
        prefs(context).edit { putString(KEY_ASR_LANGUAGE, lang) }
    }

    fun getAsrUsePunct(context: Context): Boolean = prefs(context).getBoolean(KEY_ASR_USE_PUNCT, true)
    fun setAsrUsePunct(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ASR_USE_PUNCT, enabled) }
    }

    fun getAsrUseItn(context: Context): Boolean = prefs(context).getBoolean(KEY_ASR_USE_ITN, true)
    fun setAsrUseItn(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ASR_USE_ITN, enabled) }
    }

    fun getAsrPauseSecs(context: Context): Float =
        prefs(context).getFloat(KEY_ASR_PAUSE_SECS, 1.2f).coerceIn(0.5f, 2.5f)

    fun setAsrPauseSecs(context: Context, secs: Float) {
        prefs(context).edit { putFloat(KEY_ASR_PAUSE_SECS, secs.coerceIn(0.5f, 2.5f)) }
    }

    fun getAsrMode(context: Context): AsrMode =
        AsrMode.fromKey(prefs(context).getString(KEY_ASR_MODE, AsrMode.LOCAL.storageKey))

    fun setAsrMode(context: Context, mode: AsrMode) {
        prefs(context).edit { putString(KEY_ASR_MODE, mode.storageKey) }
    }

    fun getAsrRemoteUrl(context: Context): String =
        prefs(context).getString(KEY_ASR_REMOTE_URL, "") ?: ""

    fun setAsrRemoteUrl(context: Context, url: String) {
        prefs(context).edit { putString(KEY_ASR_REMOTE_URL, url.trim()) }
    }

    fun getAsrRemoteApiKey(context: Context): String =
        prefs(context).getString(KEY_ASR_REMOTE_API_KEY, "") ?: ""

    fun setAsrRemoteApiKey(context: Context, apiKey: String) {
        prefs(context).edit { putString(KEY_ASR_REMOTE_API_KEY, apiKey.trim()) }
    }

    fun getAsrRemoteModel(context: Context): String =
        prefs(context).getString(KEY_ASR_REMOTE_MODEL, "") ?: ""

    fun setAsrRemoteModel(context: Context, model: String) {
        prefs(context).edit { putString(KEY_ASR_REMOTE_MODEL, model.trim()) }
    }

    fun getAsrRemoteTimeoutSecs(context: Context): Int =
        prefs(context).getInt(KEY_ASR_REMOTE_TIMEOUT_SECS, 20).coerceIn(5, 60)

    fun setAsrRemoteTimeoutSecs(context: Context, secs: Int) {
        prefs(context).edit { putInt(KEY_ASR_REMOTE_TIMEOUT_SECS, secs.coerceIn(5, 60)) }
    }

    fun getImeAutoStart(context: Context): Boolean = prefs(context).getBoolean(KEY_IME_AUTO_START, true)
    fun setImeAutoStart(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_IME_AUTO_START, enabled) }
    }

    fun getImeAutoReturn(context: Context): Boolean = prefs(context).getBoolean(KEY_IME_AUTO_RETURN, false)
    fun setImeAutoReturn(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_IME_AUTO_RETURN, enabled) }
    }

    // --- 読み上げ ---
    /** 未選択なら空文字。 */
    fun getTtsModel(context: Context): String = prefs(context).getString(KEY_TTS_MODEL, "") ?: ""

    fun setTtsModel(context: Context, model: String) {
        prefs(context).edit { putString(KEY_TTS_MODEL, model) }
    }

    /** 未選択なら空文字。 */
    fun getTtsVoice(context: Context): String = prefs(context).getString(KEY_TTS_VOICE, "") ?: ""

    fun setTtsVoice(context: Context, voice: String) {
        prefs(context).edit { putString(KEY_TTS_VOICE, voice) }
    }

    fun getTtsDecoder(context: Context): TtsDecoder =
        TtsDecoder.fromKey(prefs(context).getString(KEY_TTS_DECODER, TtsDecoder.FAST_24K.storageKey))

    fun setTtsDecoder(context: Context, decoder: TtsDecoder) {
        prefs(context).edit { putString(KEY_TTS_DECODER, decoder.storageKey) }
    }

    fun getTtsSpeed(context: Context): Float =
        prefs(context).getFloat(KEY_TTS_SPEED, 1.0f).coerceIn(0.5f, 2.0f)

    fun setTtsSpeed(context: Context, speed: Float) {
        prefs(context).edit { putFloat(KEY_TTS_SPEED, speed.coerceIn(0.5f, 2.0f)) }
    }

    fun getTtsInstructions(context: Context): String =
        prefs(context).getString(KEY_TTS_INSTRUCTIONS, "") ?: ""

    fun setTtsInstructions(context: Context, instructions: String) {
        prefs(context).edit { putString(KEY_TTS_INSTRUCTIONS, instructions) }
    }

    fun getTtsCaption(context: Context): String =
        prefs(context).getString(KEY_TTS_CAPTION, DEFAULT_TTS_CAPTION) ?: ""

    fun setTtsCaption(context: Context, caption: String) {
        prefs(context).edit { putString(KEY_TTS_CAPTION, caption) }
    }
}
