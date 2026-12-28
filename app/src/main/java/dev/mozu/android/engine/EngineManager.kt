package dev.mozu.android.engine

import android.util.Log
import dev.mozu.android.asr.AsrEngine
import dev.mozu.android.asr.AsrResult
import dev.mozu.android.asr.RemoteAsrClient
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.settings.AsrMode
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.tts.TtsResult
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EngineSnapshot(
    val asrLoaded: Boolean = false,
    val asrActive: Boolean = false,
    val asrLastUsedMs: Long = 0L,
    val ttsRunning: Boolean = false,
    val ttsActive: Boolean = false,
    val ttsLastUsedMs: Long = 0L,
)

/**
 * ASR・TTS エンジンのライフサイクルとアイドル自動解放（既定 5 分）を一元管理する。
 */
class EngineManager(
    private val settings: AppSettings,
    private val asr: AsrEngine,
    private val tts: TtsEngine,
) {
    private val asrActiveCount = AtomicInteger(0)
    private val ttsActiveCount = AtomicInteger(0)

    @Volatile
    private var lastAsrUsedMs: Long = 0L

    @Volatile
    private var lastTtsUsedMs: Long = 0L

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "mozu-idle-reaper").apply { isDaemon = true }
    }

    init {
        scheduler.scheduleWithFixedDelay({ checkIdleUnload() }, 30, 30, TimeUnit.SECONDS)
    }

    fun isAsrAvailable(): Boolean {
        val mode = settings.asrMode
        val hasRemote = settings.remoteAsrUrl.isNotBlank()
        val hasLocal = asr.isModelAvailable()
        return when (mode) {
            AsrMode.REMOTE_ONLY -> hasRemote
            AsrMode.REMOTE_FALLBACK -> hasRemote || hasLocal
            AsrMode.LOCAL -> hasLocal
        }
    }

    fun isRemoteAsrActive(): Boolean {
        val mode = settings.asrMode
        return (mode == AsrMode.REMOTE_ONLY || mode == AsrMode.REMOTE_FALLBACK) &&
            settings.remoteAsrUrl.isNotBlank()
    }

    fun warmAsr(): Result<Unit> {
        // リモートモード時はローカルモデルを無駄にメモリ展開しない
        if (isRemoteAsrActive()) {
            return Result.success(Unit)
        }
        asrActiveCount.incrementAndGet()
        refreshSnapshot()
        return try {
            val res = asr.ensureInitialized()
            if (res.isSuccess) lastAsrUsedMs = System.currentTimeMillis()
            res
        } finally {
            asrActiveCount.decrementAndGet()
            refreshSnapshot()
        }
    }

    fun transcribePcm16(samples: ShortArray, sampleRate: Int = 16000): Result<AsrResult?> {
        val mode = settings.asrMode
        val hasRemote = settings.remoteAsrUrl.isNotBlank()

        if (mode == AsrMode.REMOTE_ONLY) {
            return RemoteAsrClient.transcribePcm16(settings, samples, sampleRate)
        }

        if (mode == AsrMode.REMOTE_FALLBACK && hasRemote) {
            val remoteRes = RemoteAsrClient.transcribePcm16(settings, samples, sampleRate)
            if (remoteRes.isSuccess) {
                return remoteRes
            }
            Log.w(
                TAG,
                "リモート ASR に失敗したためローカルへフォールバックします: ${remoteRes.exceptionOrNull()?.message}",
            )
            if (!asr.isModelAvailable()) {
                return remoteRes
            }
        }

        asrActiveCount.incrementAndGet()
        lastAsrUsedMs = System.currentTimeMillis()
        refreshSnapshot()
        return try {
            val res = asr.recognizePcm16(samples, sampleRate)
            lastAsrUsedMs = System.currentTimeMillis()
            res
        } finally {
            asrActiveCount.decrementAndGet()
            refreshSnapshot()
        }
    }

    fun synthesizePcm16(text: String, speedMultiplier: Float = 1.0f): Result<TtsResult> {
        ttsActiveCount.incrementAndGet()
        lastTtsUsedMs = System.currentTimeMillis()
        refreshSnapshot()
        return try {
            val res = tts.synthesizePcm16(text, speedMultiplier)
            lastTtsUsedMs = System.currentTimeMillis()
            res
        } finally {
            ttsActiveCount.decrementAndGet()
            refreshSnapshot()
        }
    }

    fun touchAsr() {
        lastAsrUsedMs = System.currentTimeMillis()
        refreshSnapshot()
    }

    fun releaseAsr() {
        if (asrActiveCount.get() > 0) return
        asr.release()
        refreshSnapshot()
    }

    fun releaseTts() {
        if (ttsActiveCount.get() > 0) return
        tts.stop()
        refreshSnapshot()
    }

    fun releaseAll() {
        releaseAsr()
        releaseTts()
    }

    fun releaseIdleOnMemoryPressure() {
        if (asrActiveCount.get() == 0 && asr.isLoaded()) {
            Log.i(TAG, "メモリ圧迫のため未使用の ASR を解放します")
            asr.release()
        }
        if (ttsActiveCount.get() == 0 && tts.isRunning()) {
            Log.i(TAG, "メモリ圧迫のため未使用の TTS を停止します")
            tts.stop()
        }
        refreshSnapshot()
    }

    private fun checkIdleUnload() {
        val timeoutMins = settings.idleTimeoutMins
        if (timeoutMins <= 0) {
            refreshSnapshot()
            return
        }
        val timeoutMs = timeoutMins * 60_000L
        val now = System.currentTimeMillis()

        if (asr.isLoaded() &&
            asrActiveCount.get() == 0 &&
            lastAsrUsedMs > 0L &&
            now - lastAsrUsedMs >= timeoutMs
        ) {
            Log.i(TAG, "ASR が $timeoutMins 分未使用のため自動アンロードします")
            asr.release()
        }
        if (tts.isRunning() &&
            ttsActiveCount.get() == 0 &&
            lastTtsUsedMs > 0L &&
            now - lastTtsUsedMs >= timeoutMs
        ) {
            Log.i(TAG, "TTS が $timeoutMins 分未使用のため自動停止します")
            tts.stop()
        }
        refreshSnapshot()
    }

    fun refreshSnapshot() {
        _snapshot.value = EngineSnapshot(
            asrLoaded = asr.isLoaded(),
            asrActive = asrActiveCount.get() > 0,
            asrLastUsedMs = lastAsrUsedMs,
            ttsRunning = tts.isRunning(),
            ttsActive = ttsActiveCount.get() > 0,
            ttsLastUsedMs = lastTtsUsedMs,
        )
    }

    private companion object {
        const val TAG = "MozuEngineManager"
    }
}

/** 推論に使うスレッド数。 */
fun inferenceThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
