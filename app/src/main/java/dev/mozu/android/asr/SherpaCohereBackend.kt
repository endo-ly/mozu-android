package dev.mozu.android.asr

import com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import dev.mozu.android.model.ModelSpec
import java.io.File

/** sherpa-onnx で Cohere Transcribe 系の ONNX モデルを動かす。 */
object SherpaCohereBackend : AsrBackend {
    override fun open(spec: ModelSpec, dir: File, options: AsrOptions): AsrSession {
        fun path(role: String) = File(dir, spec.fileName(role)).absolutePath
        return Session(
            OfflineRecognizer(
                assetManager = null,
                config = OfflineRecognizerConfig(
                    modelConfig = OfflineModelConfig(
                        cohereTranscribe = OfflineCohereTranscribeModelConfig(
                            encoder = path("encoder"),
                            decoder = path("decoder"),
                            language = options.language,
                            usePunct = true,
                            useItn = true,
                        ),
                        tokens = path("tokens"),
                        numThreads = options.numThreads,
                        debug = false,
                        provider = "cpu",
                    ),
                ),
            ),
        )
    }

    private class Session(private val recognizer: OfflineRecognizer) : AsrSession {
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
