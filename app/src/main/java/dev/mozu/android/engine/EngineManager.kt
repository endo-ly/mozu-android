package dev.mozu.android.engine

import android.content.Context
import android.util.Log
import dev.mozu.android.data.AsrMode
import dev.mozu.android.data.MozuPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class EngineSnapshot(
    val asrLoaded: Boolean = false,
    val asrActive: Boolean = false,
    val asrLastUsedMs: Long = 0L,
    val ttsRunning: Boolean = false,
    val ttsActive: Boolean = false,
    val ttsLastUsedMs: Long = 0L
)

/**
 * ASR・TTS エンジンのライフサイクルとアイドル自動解放（既定 5 分）を一元管理する。
 */
object EngineManager {
    private const val TAG = "MozuEngineManager"

    @Volatile
    private var appContext: Context? = null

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

    @Volatile
    private var started = false

    fun init(context: Context) {
        appContext = context.applicationContext
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            scheduler.scheduleWithFixedDelay({ checkIdleUnload() }, 30, 30, TimeUnit.SECONDS)
        }
        refreshSnapshot()
    }

    fun isAsrAvailable(context: Context): Boolean {
        val mode = MozuPrefs.getAsrMode(context)
        val hasRemote = MozuPrefs.getAsrRemoteUrl(context).isNotBlank()
        val hasLocal = AsrEngine.isModelAvailable(context)
        return when (mode) {
            AsrMode.REMOTE_ONLY -> hasRemote
            AsrMode.REMOTE_FALLBACK -> hasRemote || hasLocal
            AsrMode.LOCAL -> hasLocal
        }
    }

    fun isRemoteAsrActive(context: Context): Boolean {
        val mode = MozuPrefs.getAsrMode(context)
        return (mode == AsrMode.REMOTE_ONLY || mode == AsrMode.REMOTE_FALLBACK) &&
            MozuPrefs.getAsrRemoteUrl(context).isNotBlank()
    }

    fun warmAsr(context: Context): Result<Unit> {
        init(context)
        // リモートモード時はローカルモデルを無駄にメモリ展開しない
        if (isRemoteAsrActive(context)) {
            return Result.success(Unit)
        }
        asrActiveCount.incrementAndGet()
        refreshSnapshot()
        return try {
            val res = AsrEngine.ensureInitialized(context)
            if (res.isSuccess) lastAsrUsedMs = System.currentTimeMillis()
            res
        } finally {
            asrActiveCount.decrementAndGet()
            refreshSnapshot()
        }
    }

    fun transcribePcm16(context: Context, samples: ShortArray, sampleRate: Int = 16000): Result<AsrResult?> {
        init(context)
        val mode = MozuPrefs.getAsrMode(context)
        val hasRemote = MozuPrefs.getAsrRemoteUrl(context).isNotBlank()

        if (mode == AsrMode.REMOTE_ONLY) {
            return RemoteAsrClient.transcribePcm16(context, samples, sampleRate)
        }

        if (mode == AsrMode.REMOTE_FALLBACK && hasRemote) {
            val remoteRes = RemoteAsrClient.transcribePcm16(context, samples, sampleRate)
            if (remoteRes.isSuccess) {
                return remoteRes
            }
            Log.w(
                TAG,
                "リモート ASR に失敗したためローカルへフォールバックします: ${remoteRes.exceptionOrNull()?.message}"
            )
            if (!AsrEngine.isModelAvailable(context)) {
                return remoteRes
            }
        }

        asrActiveCount.incrementAndGet()
        lastAsrUsedMs = System.currentTimeMillis()
        refreshSnapshot()
        return try {
            val res = AsrEngine.recognizePcm16(context, samples, sampleRate)
            lastAsrUsedMs = System.currentTimeMillis()
            res
        } finally {
            asrActiveCount.decrementAndGet()
            refreshSnapshot()
        }
    }

    fun synthesizePcm16(context: Context, text: String, speedMultiplier: Float = 1.0f): Result<TtsResult> {
        init(context)
        ttsActiveCount.incrementAndGet()
        lastTtsUsedMs = System.currentTimeMillis()
        refreshSnapshot()
        return try {
            val res = TtsEngine.synthesizePcm16(context, text, speedMultiplier)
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
        AsrEngine.release()
        refreshSnapshot()
    }

    fun releaseTts() {
        if (ttsActiveCount.get() > 0) return
        TtsEngine.stop()
        refreshSnapshot()
    }

    fun releaseAll() {
        releaseAsr()
        releaseTts()
    }

    fun releaseIdleOnMemoryPressure() {
        if (asrActiveCount.get() == 0 && AsrEngine.isLoaded()) {
            Log.i(TAG, "メモリ圧迫のため未使用の ASR を解放します")
            AsrEngine.release()
        }
        if (ttsActiveCount.get() == 0 && TtsEngine.isRunning()) {
            Log.i(TAG, "メモリ圧迫のため未使用の TTS を停止します")
            TtsEngine.stop()
        }
        refreshSnapshot()
    }

    private fun checkIdleUnload() {
        val ctx = appContext ?: return
        val timeoutMins = MozuPrefs.getIdleTimeoutMins(ctx)
        if (timeoutMins <= 0) {
            refreshSnapshot()
            return
        }
        val timeoutMs = timeoutMins * 60_000L
        val now = System.currentTimeMillis()

        if (AsrEngine.isLoaded() && asrActiveCount.get() == 0 && lastAsrUsedMs > 0L && now - lastAsrUsedMs >= timeoutMs) {
            Log.i(TAG, "ASR が ${timeoutMins} 分未使用のため自動アンロードします")
            AsrEngine.release()
        }
        if (TtsEngine.isRunning() && ttsActiveCount.get() == 0 && lastTtsUsedMs > 0L && now - lastTtsUsedMs >= timeoutMs) {
            Log.i(TAG, "TTS が ${timeoutMins} 分未使用のため自動停止します")
            TtsEngine.stop()
        }
        refreshSnapshot()
    }

    fun refreshSnapshot() {
        _snapshot.value = EngineSnapshot(
            asrLoaded = AsrEngine.isLoaded(),
            asrActive = asrActiveCount.get() > 0,
            asrLastUsedMs = lastAsrUsedMs,
            ttsRunning = TtsEngine.isRunning(),
            ttsActive = ttsActiveCount.get() > 0,
            ttsLastUsedMs = lastTtsUsedMs
        )
    }
}
