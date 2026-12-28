package dev.mozu.android.audio

/**
 * 音量ベースの簡易 VAD（Voice Activity Detector）ステートマシン。
 * プリロール保持、発話開始検出、無音区切り、最大発話長による自動確定を一元化する。
 */
class VoiceActivityDetector(
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    private val vadThreshold: Float = DEFAULT_VAD_THRESHOLD,
    private val pauseLimitSamples: Int = (sampleRate * 1.2f).toInt(),
    private val maxUtteranceSamples: Int = sampleRate * 20,
    private val minUtteranceSamples: Int = sampleRate / 4,
    private val preRollChunks: Int = 3,
) {
    companion object {
        const val DEFAULT_SAMPLE_RATE = 16000
        const val DEFAULT_CHUNK_SAMPLES = 1600 // 0.1s
        const val DEFAULT_VAD_THRESHOLD = 0.015f
    }

    sealed interface StepResult {
        data object Silence : StepResult
        data object SpeechStarted : StepResult
        data object SpeechContinuing : StepResult
        data class UtteranceReady(val pcm: ShortArray) : StepResult
    }

    private val speechBuf = ArrayList<Short>(sampleRate * 10)
    private val preRoll = ArrayDeque<ShortArray>(preRollChunks + 1)
    private var inSpeech = false
    private var silenceSamples = 0

    val isInSpeech: Boolean
        get() = inSpeech

    fun feed(chunk: ShortArray, rms: Float = WavEncoder.calculateRms(chunk)): StepResult {
        if (chunk.isEmpty()) return StepResult.Silence

        if (!inSpeech) {
            if (rms >= vadThreshold) {
                inSpeech = true
                silenceSamples = 0
                for (prev in preRoll) {
                    appendAll(prev)
                }
                preRoll.clear()
                appendAll(chunk)
                return StepResult.SpeechStarted
            } else {
                if (preRoll.size >= preRollChunks) {
                    preRoll.removeFirst()
                }
                preRoll.addLast(chunk.copyOf())
                return StepResult.Silence
            }
        }

        appendAll(chunk)
        if (rms < vadThreshold) {
            silenceSamples += chunk.size
        } else {
            silenceSamples = 0
        }

        if (silenceSamples >= pauseLimitSamples || speechBuf.size >= maxUtteranceSamples) {
            val pcm = flush()
            return if (pcm != null) StepResult.UtteranceReady(pcm) else StepResult.Silence
        }
        return StepResult.SpeechContinuing
    }

    /**
     * 蓄積中の発話を確定して取り出す。最小長未満なら破棄して null を返す。
     */
    fun flush(): ShortArray? {
        val result = if (speechBuf.size >= minUtteranceSamples) {
            ShortArray(speechBuf.size) { speechBuf[it] }
        } else {
            null
        }
        reset()
        return result
    }

    fun reset() {
        speechBuf.clear()
        preRoll.clear()
        inSpeech = false
        silenceSamples = 0
    }

    private fun appendAll(samples: ShortArray) {
        speechBuf.ensureCapacity(speechBuf.size + samples.size)
        for (sample in samples) {
            speechBuf.add(sample)
        }
    }
}
