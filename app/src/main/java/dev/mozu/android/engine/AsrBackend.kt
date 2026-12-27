package dev.mozu.android.engine

import com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import dev.mozu.android.model.ModelSpec
import java.io.File

data class AsrOptions(
    val language: String,
    val usePunct: Boolean,
    val useItn: Boolean,
    val numThreads: Int
)

/** モデル形式ごとの ASR 実装。対応形式を増やすときは実装を作り、AsrBackends に登録する。 */
fun interface AsrBackend {
    fun open(spec: ModelSpec, dir: File, options: AsrOptions): AsrSession
}

/** 読み込み済みのモデル。スレッドセーフではなく、排他は AsrEngine が行う。 */
interface AsrSession {
    fun transcribe(samples: FloatArray, sampleRate: Int): String
    fun release()
}

object AsrBackends {
    private val backends: Map<String, AsrBackend> = mapOf(
        "sherpa-cohere" to AsrBackend(::openSherpaCohere)
    )

    val ids: Set<String> get() = backends.keys

    fun get(id: String): AsrBackend =
        backends[id] ?: throw IllegalStateException("未対応の ASR 形式です: $id")
}

private fun openSherpaCohere(spec: ModelSpec, dir: File, options: AsrOptions): AsrSession {
    fun path(role: String) = File(dir, spec.fileName(role)).absolutePath
    val recognizer = OfflineRecognizer(
        assetManager = null,
        config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                cohereTranscribe = OfflineCohereTranscribeModelConfig(
                    encoder = path("encoder"),
                    decoder = path("decoder"),
                    language = options.language,
                    usePunct = options.usePunct,
                    useItn = options.useItn
                ),
                tokens = path("tokens"),
                numThreads = options.numThreads,
                debug = false,
                provider = "cpu"
            )
        )
    )
    return object : AsrSession {
        override fun transcribe(samples: FloatArray, sampleRate: Int): String {
            val stream = recognizer.createStream()
            return try {
                stream.acceptWaveform(samples, sampleRate)
                recognizer.decode(stream)
                recognizer.getResult(stream).text
            } finally {
                stream.release()
            }
        }

        override fun release() = recognizer.release()
    }
}
