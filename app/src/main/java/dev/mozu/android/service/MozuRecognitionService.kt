package dev.mozu.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioRecord
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import dev.mozu.android.R
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AsrEngine
import dev.mozu.android.engine.AudioRecorderFactory
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.VoiceActivityDetector
import dev.mozu.android.engine.WavEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Android OS 標準の RecognitionService 実装。
 * 対応キーボードや他アプリの SpeechRecognizer 呼び出しを Mozu で処理する。
 *
 * Android 11+ のバックグラウンドマイク制限を回避するため、録音中は
 * FOREGROUND_SERVICE_TYPE_MICROPHONE として動作する。
 * API 33+ の EXTRA_SEGMENTED_SESSION（連続音声入力）と単発認識の両方に対応。
 */
class MozuRecognitionService : RecognitionService() {
    companion object {
        private const val TAG = "MozuRecognitionSvc"
        private const val CHANNEL_ID = "mozu_voice_recognition"
        private const val NOTIF_ID = 4101
        private const val SAMPLE_RATE = VoiceActivityDetector.DEFAULT_SAMPLE_RATE
        private const val CHUNK_SAMPLES = VoiceActivityDetector.DEFAULT_CHUNK_SAMPLES
        private const val INITIAL_SILENCE_TIMEOUT_MS = 10_000L
    }

    private val recordExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mozu-recog-audio").apply { isDaemon = true }
    }
    private val warmExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mozu-recog-warm").apply { isDaemon = true }
    }

    private val sessionSeq = AtomicLong(0L)
    private val stopRequested = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    private val activeRecorder = AtomicReference<AudioRecord?>(null)

    override fun onCreate() {
        super.onCreate()
        EngineManager.init(this)
        ensureNotificationChannel()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Mozu 音声認識",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun promoteToMicrophoneForeground() {
        runCatching {
            val notif = Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Mozu 音声認識")
                .setContentText("聞き取り中...")
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }.onFailure { e ->
            Log.w(TAG, "Foreground 昇格に失敗（継続を試行）: ${e.message}")
        }
    }

    private fun demoteForeground() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        if (listener == null) return
        EngineManager.touchAsr()
        Log.i(TAG, "onStartListening called: extras=${recognizerIntent?.extras?.keySet()}")

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO 権限なし")
            safeCallback { listener.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) }
            return
        }
        if (!EngineManager.isAsrAvailable(this)) {
            Log.e(TAG, "ASR 未設定（モデル未配置・リモート未設定）")
            safeCallback { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }

        promoteToMicrophoneForeground()

        stopCurrentRecorder()
        val mySession = sessionSeq.incrementAndGet()
        stopRequested.set(false)
        cancelRequested.set(false)

        val segmented = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            recognizerIntent?.hasExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION) == true

        val pauseLimitSamples = (MozuPrefs.getAsrPauseSecs(this) * SAMPLE_RATE).toInt()

        if (!EngineManager.isRemoteAsrActive(this) && !AsrEngine.isLoaded()) {
            runCatching {
                warmExecutor.execute {
                    EngineManager.warmAsr(this).onFailure { e ->
                        Log.e(TAG, "モデルウォームアップ失敗", e)
                    }
                }
            }
        }

        runCatching {
            recordExecutor.execute {
                runSession(
                    mySession = mySession,
                    listener = listener,
                    segmented = segmented,
                    pauseLimitSamples = pauseLimitSamples
                )
            }
        }.onFailure {
            demoteForeground()
            safeCallback { listener.error(SpeechRecognizer.ERROR_CLIENT) }
        }
    }

    override fun onStopListening(listener: Callback?) {
        Log.i(TAG, "onStopListening called")
        stopRequested.set(true)
        stopCurrentRecorder()
    }

    override fun onCancel(listener: Callback?) {
        Log.i(TAG, "onCancel called")
        cancelRequested.set(true)
        stopRequested.set(true)
        stopCurrentRecorder()
    }

    override fun onDestroy() {
        cancelRequested.set(true)
        stopRequested.set(true)
        stopCurrentRecorder()
        demoteForeground()
        recordExecutor.shutdownNow()
        warmExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun stopCurrentRecorder() {
        activeRecorder.get()?.let { rec ->
            runCatching { rec.stop() }
        }
    }

    private fun runSession(
        mySession: Long,
        listener: Callback,
        segmented: Boolean,
        pauseLimitSamples: Int
    ) {
        val recorder = AudioRecorderFactory.createMonoPcm16(
            context = this,
            sampleRate = SAMPLE_RATE,
            minChunkSamples = CHUNK_SAMPLES
        )
        if (recorder == null) {
            Log.e(TAG, "AudioRecord 初期化失敗")
            demoteForeground()
            safeCallback { listener.error(SpeechRecognizer.ERROR_AUDIO) }
            return
        }

        activeRecorder.set(recorder)
        safeCallback { listener.readyForSpeech(Bundle()) }
        Log.i(TAG, "音声認識セッション開始 (id=$mySession, segmented=$segmented)")

        val vad = VoiceActivityDetector(
            sampleRate = SAMPLE_RATE,
            pauseLimitSamples = pauseLimitSamples
        )
        var deliveredAny = false
        var peakRms = 0f
        var readChunks = 0
        var lastSpeechActivityMs = System.currentTimeMillis()
        val buffer = ShortArray(CHUNK_SAMPLES)

        fun isStale(): Boolean = sessionSeq.get() != mySession || cancelRequested.get()

        fun decodeAndDeliver(pcm: ShortArray, finalFlush: Boolean) {
            if (!segmented) {
                safeCallback { listener.endOfSpeech() }
            }
            val res = EngineManager.transcribePcm16(this, pcm, SAMPLE_RATE)
            if (isStale()) return

            res.fold(
                onSuccess = { asr ->
                    val text = asr?.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        deliveredAny = true
                        val bundle = Bundle().apply {
                            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
                            putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(1.0f))
                        }
                        if (segmented && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            safeCallback { listener.segmentResults(bundle) }
                        } else {
                            safeCallback { listener.results(bundle) }
                        }
                        Log.i(TAG, "認識結果返却 (${"%.0f".format(asr?.elapsedMs ?: 0.0)}ms): len=${text.length}")
                    } else if (!segmented && finalFlush) {
                        safeCallback { listener.error(SpeechRecognizer.ERROR_NO_MATCH) }
                    }
                },
                onFailure = { e ->
                    Log.e(TAG, "音声認識失敗", e)
                    if (!segmented) {
                        safeCallback { listener.error(SpeechRecognizer.ERROR_CLIENT) }
                    }
                }
            )
        }

        try {
            recorder.startRecording()
            while (!isStale() && !stopRequested.get()) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0 || isStale() || stopRequested.get()) break

                readChunks++
                val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                val rms = WavEncoder.calculateRms(slice)
                if (rms > peakRms) peakRms = rms
                // 標準的な SpeechRecognizer の dB レンジ (-2..10 dB) に合わせたレベル変換
                val rmsDb = (-2f + (rms * 140f).coerceIn(0f, 12f))
                safeCallback { listener.rmsChanged(rmsDb) }

                when (val step = vad.feed(slice, rms)) {
                    VoiceActivityDetector.StepResult.Silence -> {
                        if (!segmented && System.currentTimeMillis() - lastSpeechActivityMs > INITIAL_SILENCE_TIMEOUT_MS) {
                            safeCallback { listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }
                            return
                        }
                    }
                    VoiceActivityDetector.StepResult.SpeechStarted -> {
                        lastSpeechActivityMs = System.currentTimeMillis()
                        safeCallback { listener.beginningOfSpeech() }
                    }
                    VoiceActivityDetector.StepResult.SpeechContinuing -> {
                        if (rms >= VoiceActivityDetector.DEFAULT_VAD_THRESHOLD) {
                            lastSpeechActivityMs = System.currentTimeMillis()
                        }
                    }
                    is VoiceActivityDetector.StepResult.UtteranceReady -> {
                        decodeAndDeliver(step.pcm, finalFlush = !segmented)
                        if (!segmented) return
                    }
                }
            }

            if (!isStale()) {
                val remaining = vad.flush()
                if (remaining != null) {
                    decodeAndDeliver(remaining, finalFlush = true)
                } else if (!segmented && !deliveredAny) {
                    safeCallback { listener.error(SpeechRecognizer.ERROR_NO_MATCH) }
                }
                if (segmented && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    safeCallback { listener.endOfSegmentedSession() }
                }
            }
        } finally {
            activeRecorder.compareAndSet(recorder, null)
            runCatching { recorder.stop() }
            recorder.release()
            if (sessionSeq.get() == mySession) {
                demoteForeground()
            }
            Log.i(TAG, "音声認識セッション終了 (id=$mySession, chunks=$readChunks, peakRms=${"%.4f".format(peakRms)})")
        }
    }

    private inline fun safeCallback(block: () -> Unit) {
        runCatching { block() }.onFailure { Log.w(TAG, "Callback 送信失敗: ${it.message}") }
    }
}
