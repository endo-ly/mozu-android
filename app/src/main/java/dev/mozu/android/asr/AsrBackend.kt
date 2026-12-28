package dev.mozu.android.asr

import dev.mozu.android.model.ModelSpec
import java.io.File

data class AsrOptions(val language: String, val numThreads: Int)

/** モデル形式ごとの ASR 実装。対応形式を増やすときは実装を作り、AsrBackends に登録する。 */
fun interface AsrBackend {
    fun open(spec: ModelSpec, dir: File, options: AsrOptions): AsrSession
}

/** 読み込み済みのモデル。スレッドセーフではなく、排他は AsrEngine が行う。 */
interface AsrSession {
    fun transcribe(samples: FloatArray, sampleRate: Int): String
    fun release()
}

/** model_catalog.json の backend と実装の対応。 */
object AsrBackends {
    private val backends: Map<String, AsrBackend> = mapOf("sherpa-cohere" to SherpaCohereBackend)

    val ids: Set<String> get() = backends.keys

    fun get(id: String): AsrBackend =
        backends[id] ?: throw IllegalStateException("未対応の ASR 形式です: $id")
}
