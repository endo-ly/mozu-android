package dev.mozu.android.tts

import java.io.File

data class TtsRequest(
    val text: String,
    val voice: String,
    val decoder: String,
    val speed: Float,
    val instructions: String,
    val caption: String,
)

/** TTS エンジンの実装。モデルの選択と排他は TtsEngine が行う。 */
interface TtsBackend {
    /** プロセスの生存だけを見る。メインスレッドから呼べる。 */
    val isRunning: Boolean

    /** 指定モデルで合成できる状態か。通信を伴う。 */
    fun isReady(model: File): Boolean

    /** 合成できる状態になるまで待つ。失敗時は例外を投げる。 */
    fun start(model: File)

    fun stop()

    fun synthesize(request: TtsRequest): TtsResult

    fun createVoice(model: File, wav: File, output: File)
}

/** model_catalog.json の backend と実装の対応。 */
object TtsBackends {
    /** カタログにない手動配置のモデルに使う形式。 */
    const val DEFAULT_ID = "irodori-cpu"

    private val factories: Map<String, (nativeLibraryDir: File, ttsDir: File) -> TtsBackend> =
        mapOf(DEFAULT_ID to ::IrodoriTtsBackend)

    val ids: Set<String> get() = factories.keys

    fun create(id: String, nativeLibraryDir: File, ttsDir: File): TtsBackend =
        factories[id]?.invoke(nativeLibraryDir, ttsDir)
            ?: throw IllegalStateException("未対応の TTS 形式です: $id")
}
