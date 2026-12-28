package dev.mozu.android.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/** 声を作るための見本。録音か取り込みで作り、声ができたら消す。 */
class VoiceSamples(private val context: Context) {
    val recorded = File(context.cacheDir, "voice_sample_recorded.wav")
    val imported = File(context.cacheDir, "voice_sample_imported.wav")

    fun recorder() = VoiceSampleRecorder(context)

    /** WAV を写し、元のファイル名を返す。 */
    fun import(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("ファイルを開けませんでした")
        input.use { source -> imported.outputStream().use { source.copyTo(it) } }
        check(WavEncoder.isWav(imported)) { "WAV 形式のファイルを選んでください" }
        return context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: imported.name
    }

    fun clear() {
        recorded.delete()
        imported.delete()
    }
}
