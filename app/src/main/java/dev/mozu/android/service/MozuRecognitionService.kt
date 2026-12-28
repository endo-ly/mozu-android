package dev.mozu.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import dev.mozu.android.R
import dev.mozu.android.audio.UtteranceRecorder
import dev.mozu.android.container
import dev.mozu.android.engine.EngineManager
import java.util.concurrent.Executors

/**
 * OS 標準の音声認識（SpeechRecognizer）として、他のアプリからの依頼を処理する。
 *
 * Android 11 以降はバックグラウンドでマイクを使えないため、録音中はフォアグラウンドサービスになる。
 * 1 発話だけの認識と、API 33 以降の連続認識（EXTRA_SEGMENTED_SESSION）に対応する。
 */
class MozuRecognitionService : RecognitionService() {
    private val recordExecutor = Executors.newSingleThreadExecutor {
        Thread(it, "mozu-recog-audio")
    }
    private val warmExecutor = Executors.newSingleThreadExecutor { Thread(it, "mozu-recog-warm") }

    private val engines: EngineManager by lazy { container.engines }

    @Volatile
    private var recorder: UtteranceRecorder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.label_recognition_service),
            NotificationManager.IMPORTANCE_LOW,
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
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(getString(R.string.label_recognition_service))
                .setContentText(getString(R.string.recognition_listening))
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
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        if (listener == null) return
        engines.touchAsr()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            safeCallback { listener.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) }
            return
        }
        if (!engines.isAsrAvailable()) {
            Log.w(TAG, "モデルもサーバーも設定されていません")
            safeCallback { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }

        promoteToMicrophoneForeground()
        recorder?.cancel()
        val current = container.utteranceRecorder()
        recorder = current
        val segmented = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            recognizerIntent?.hasExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION) == true

        warmExecutor.execute {
            engines.warmAsr().onFailure { Log.e(TAG, "モデルを読み込めませんでした", it) }
        }
        recordExecutor.execute {
            try {
                if (segmented) runSegmented(current, listener) else runSingle(current, listener)
            } finally {
                if (recorder === current) {
                    recorder = null
                    demoteForeground()
                }
            }
        }
    }

    override fun onStopListening(listener: Callback?) {
        recorder?.stop()
    }

    override fun onCancel(listener: Callback?) {
        recorder?.cancel()
    }

    override fun onDestroy() {
        recorder?.cancel()
        demoteForeground()
        recordExecutor.shutdownNow()
        warmExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun runSingle(current: UtteranceRecorder, listener: Callback) {
        var pcm: ShortArray? = null
        val end = record(current, listener, UtteranceRecorder.DEFAULT_SPEECH_TIMEOUT_MS) {
            pcm = it
            false
        }
        val utterance = pcm
        when {
            end == UtteranceRecorder.End.CANCELLED -> return
            end == UtteranceRecorder.End.MIC_UNAVAILABLE -> safeCallback {
                listener.error(SpeechRecognizer.ERROR_AUDIO)
            }
            end == UtteranceRecorder.End.SPEECH_TIMEOUT ->
                safeCallback { listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }
            utterance == null -> safeCallback { listener.error(SpeechRecognizer.ERROR_NO_MATCH) }
            else -> {
                safeCallback { listener.endOfSpeech() }
                val result = transcribe(utterance)
                if (current.isCancelled) return
                result.fold(
                    onSuccess = { text ->
                        safeCallback {
                            if (text.isEmpty()) {
                                listener.error(SpeechRecognizer.ERROR_NO_MATCH)
                            } else {
                                listener.results(resultBundle(text))
                            }
                        }
                    },
                    onFailure = { safeCallback { listener.error(SpeechRecognizer.ERROR_CLIENT) } },
                )
            }
        }
    }

    private fun runSegmented(current: UtteranceRecorder, listener: Callback) {
        val end = record(current, listener, speechTimeoutMs = null) { pcm ->
            val text = transcribe(pcm).getOrDefault("")
            if (text.isNotEmpty() &&
                !current.isCancelled &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ) {
                safeCallback { listener.segmentResults(resultBundle(text)) }
            }
            true
        }
        when (end) {
            UtteranceRecorder.End.CANCELLED -> Unit
            UtteranceRecorder.End.MIC_UNAVAILABLE -> safeCallback {
                listener.error(SpeechRecognizer.ERROR_AUDIO)
            }
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                safeCallback { listener.endOfSegmentedSession() }
            }
        }
    }

    private fun record(
        current: UtteranceRecorder,
        listener: Callback,
        speechTimeoutMs: Long?,
        onUtterance: (ShortArray) -> Boolean,
    ): UtteranceRecorder.End = current.record(
        speechTimeoutMs = speechTimeoutMs,
        onReady = { safeCallback { listener.readyForSpeech(Bundle()) } },
        // SpeechRecognizer の慣例的な範囲（-2〜10 dB）に合わせる
        onLevel = { rms ->
            safeCallback { listener.rmsChanged(-2f + (rms * 140f).coerceIn(0f, 12f)) }
        },
        onSpeechStarted = { safeCallback { listener.beginningOfSpeech() } },
        onUtterance = onUtterance,
    )

    private fun transcribe(pcm: ShortArray): Result<String> =
        engines.transcribePcm16(pcm, UtteranceRecorder.SAMPLE_RATE)
            .map { it?.text?.trim().orEmpty() }
            .onFailure { Log.e(TAG, "文字起こしに失敗しました", it) }

    private fun resultBundle(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
        putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(1.0f))
    }

    private inline fun safeCallback(block: () -> Unit) {
        runCatching { block() }.onFailure { Log.w(TAG, "呼び出し元へ通知できませんでした: ${it.message}") }
    }

    private companion object {
        const val TAG = "MozuRecognitionSvc"
        const val CHANNEL_ID = "mozu_voice_recognition"
        const val NOTIF_ID = 4101
    }
}
