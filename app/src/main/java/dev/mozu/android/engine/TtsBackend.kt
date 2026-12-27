package dev.mozu.android.engine

import java.io.File

data class TtsRequest(
    val text: String,
    val voice: String,
    val decoder: String,
    val speed: Float,
    val instructions: String,
    val caption: String
)

/** TTS エンジンの実装。モデルの選択、声の管理、排他は TtsEngine が行う。 */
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
