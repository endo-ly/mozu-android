package dev.mozu.android.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

enum class AsrMode(val storageKey: String) {
    LOCAL("local"),
    REMOTE_FALLBACK("remote_fallback"),
    REMOTE_ONLY("remote_only"),
    ;

    companion object {
        fun fromKey(key: String?): AsrMode = entries.firstOrNull { it.storageKey == key } ?: LOCAL
    }
}

enum class TtsDecoder(val storageKey: String) {
    FAST_24K("fast-24k"),
    W384_48K("w384-48k"),
    W768_48K("w768-48k"),
    ;

    companion object {
        fun fromKey(key: String?): TtsDecoder =
            entries.firstOrNull { it.storageKey == key } ?: FAST_24K
    }
}

/** 端末に保存する設定。文字列のキーは保存済みの値と結び付いているため、変更しない。 */
class AppSettings(private val prefs: SharedPreferences) {
    // 全体
    var dynamicColor by boolean("dynamic_color", false)

    /** 0 なら自動解放しない。 */
    var idleTimeoutMins by int("idle_timeout_mins", 5, 0..60)

    // 音声認識
    /** 未選択なら空文字。 */
    var asrModelId by string("asr_model")
    var asrLanguage by string("asr_language", "ja")
    var asrMode by enum("asr_mode", AsrMode::fromKey, AsrMode::storageKey)
    var asrPauseSecs by float("asr_pause_secs", 1.2f, PAUSE_SECS_RANGE)
    var remoteAsrUrl by string("asr_remote_url")
    var remoteAsrApiKey by string("asr_remote_api_key")
    var remoteAsrModel by string("asr_remote_model")
    var remoteAsrTimeoutSecs by int("asr_remote_timeout_secs", 20, 5..60)

    // 音声入力キーボード
    var keyboardAutoStart by boolean("ime_auto_start", true)
    var keyboardAutoReturn by boolean("ime_auto_return", false)

    // 音声合成
    /** モデルのファイル名。未選択なら空文字。 */
    var ttsModelFile by string("tts_model")

    /** 声のファイル名か VoiceStore.NONE。未選択なら空文字。 */
    var ttsVoice by string("tts_voice")
    var ttsDecoder by enum("tts_decoder", TtsDecoder::fromKey, TtsDecoder::storageKey)
    var ttsSpeed by float("tts_speed", 1.0f, 0.5f..2.0f)
    var ttsInstructions by string("tts_instructions")
    var ttsCaption by string("tts_caption", "落ち着いた自然な女性の声")

    /** read の結果が変わるたびに流す。最初に現在の値を流す。 */
    fun <T> observe(read: AppSettings.() -> T): Flow<T> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(read())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(read())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    private fun boolean(key: String, default: Boolean) =
        Entry({ prefs.getBoolean(key, default) }, { prefs.edit { putBoolean(key, it) } })

    private fun string(key: String, default: String = "") =
        Entry({ prefs.getString(key, default) ?: default }, { prefs.edit { putString(key, it) } })

    private fun int(key: String, default: Int, range: IntRange) = Entry({
        prefs.getInt(key, default).coerceIn(range)
    }, { prefs.edit { putInt(key, it.coerceIn(range)) } })

    private fun float(key: String, default: Float, range: ClosedFloatingPointRange<Float>) = Entry({
        prefs.getFloat(key, default).coerceIn(range)
    }, { prefs.edit { putFloat(key, it.coerceIn(range)) } })

    private fun <T> enum(key: String, fromKey: (String?) -> T, toKey: (T) -> String) =
        Entry({ fromKey(prefs.getString(key, null)) }, { prefs.edit { putString(key, toKey(it)) } })

    private class Entry<T>(val read: () -> T, val write: (T) -> Unit) :
        ReadWriteProperty<AppSettings, T> {
        override fun getValue(thisRef: AppSettings, property: KProperty<*>): T = read()
        override fun setValue(thisRef: AppSettings, property: KProperty<*>, value: T) = write(value)
    }

    companion object {
        val PAUSE_SECS_RANGE = 0.5f..2.5f

        private const val PREFS_NAME = "mozu_prefs"

        fun open(context: Context) =
            AppSettings(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }
}
