package dev.mozu.android.tts

import dev.mozu.android.settings.AppSettings
import java.io.File

/** 登録した声のファイル。声の作成は合成エンジンが要るため TtsEngine が行う。 */
class VoiceStore(val dir: File, private val settings: AppSettings) {
    /** 登録した声。NONE は含まない。 */
    fun list(): List<String> =
        dir.listFiles { f -> f.isFile && isVoiceFile(f.name) }?.map { it.name }?.sorted().orEmpty()

    /** 選択中の声。未選択または削除済みなら先頭の声を使う。 */
    fun active(): String {
        val selected = settings.ttsVoice
        val voices = list()
        return if (selected == NONE ||
            selected in voices
        ) {
            selected
        } else {
            voices.firstOrNull() ?: NONE
        }
    }

    fun rename(voice: String, newName: String): String {
        val safeName = sanitizeName(newName)
        require(safeName.isNotEmpty()) { "名前を入力してください" }
        val renamed = fileName(safeName)
        if (renamed == voice) return voice
        val target = File(dir, renamed)
        check(!target.exists()) { "同じ名前の声がすでにあります" }
        check(File(dir, voice).renameTo(target)) { "名前を変更できませんでした" }
        return renamed
    }

    fun delete(voice: String) {
        check(File(dir, voice).delete()) { "声を削除できませんでした" }
    }

    companion object {
        /** 登録した声を使わず、文章での指定から声を作る。 */
        const val NONE = "none"

        private const val SUFFIX = ".voice.gguf"

        fun isVoiceFile(name: String): Boolean = name.endsWith(SUFFIX)

        fun isNameChar(c: Char): Boolean =
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-'

        /** 使えない文字を _ に置き換える。使える文字がなければ空文字。 */
        fun sanitizeName(name: String): String =
            name.trim().map { if (isNameChar(it)) it else '_' }.joinToString("").trim('_')

        fun fileName(safeName: String): String = safeName + SUFFIX

        fun baseName(voice: String): String = voice.removeSuffix(SUFFIX)
    }
}
