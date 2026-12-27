package dev.mozu.android.service

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AudioRecorderFactory
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.VoiceActivityDetector
import dev.mozu.android.engine.WavEncoder
import dev.mozu.android.ui.MozuModalSheetContainer
import dev.mozu.android.ui.MozuTheme
import dev.mozu.android.ui.VoiceWaveform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * ACTION_RECOGNIZE_SPEECH で他アプリから呼ばれる軽量な音声認識モーダルシート。
 */
class RecognizeSpeechActivity : ComponentActivity() {
    companion object {
        private const val SAMPLE_RATE = VoiceActivityDetector.DEFAULT_SAMPLE_RATE
        private const val CHUNK_SAMPLES = VoiceActivityDetector.DEFAULT_CHUNK_SAMPLES
        private const val INITIAL_SILENCE_TIMEOUT_MS = 10_000L
    }

    private val stopFlag = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    private val activeRecorder = AtomicReference<AudioRecord?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        EngineManager.init(this)

        val prompt = intent?.getStringExtra(RecognizerIntent.EXTRA_PROMPT)?.takeIf { it.isNotBlank() }
            ?: "お話しください"
        val dynamicColor = MozuPrefs.getDynamicColor(this)

        setContent {
            MozuTheme(useDynamicColor = dynamicColor) {
                var status by remember { mutableStateOf("聞き取り中...") }
                var level by remember { mutableFloatStateOf(0f) }
                var errorMsg by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    if (ContextCompat.checkSelfPermission(
                            this@RecognizeSpeechActivity,
                            Manifest.permission.RECORD_AUDIO
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        errorMsg = "Mozu アプリでマイク権限を許可してください"
                        return@LaunchedEffect
                    }
                    if (!EngineManager.isAsrAvailable(this@RecognizeSpeechActivity)) {
                        errorMsg = "Mozu アプリの設定で音声認識モデルをダウンロードしてください"
                        return@LaunchedEffect
                    }

                    // 並列でモデルウォームアップ
                    launch(Dispatchers.IO) { EngineManager.warmAsr(this@RecognizeSpeechActivity) }

                    val pauseLimitSamples = (MozuPrefs.getAsrPauseSecs(this@RecognizeSpeechActivity) * SAMPLE_RATE).toInt()
                    val pcm = withContext(Dispatchers.IO) {
                        recordSingleUtterance(pauseLimitSamples) { rms ->
                            runOnUiThread { level = (rms * 7.5f).coerceIn(0f, 1f) }
                        }
                    }

                    if (cancelled.get()) return@LaunchedEffect
                    if (pcm == null || pcm.isEmpty()) {
                        setResult(RESULT_CANCELED)
                        finish()
                        return@LaunchedEffect
                    }

                    status = "文字に変換中..."
                    level = 0f
                    val res = withContext(Dispatchers.IO) {
                        EngineManager.transcribePcm16(this@RecognizeSpeechActivity, pcm, SAMPLE_RATE)
                    }
                    if (cancelled.get()) return@LaunchedEffect

                    res.fold(
                        onSuccess = { asr ->
                            val text = asr?.text?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                val data = Intent().apply {
                                    putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text))
                                    putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(1.0f))
                                }
                                setResult(RESULT_OK, data)
                            } else {
                                setResult(RESULT_CANCELED)
                            }
                            finish()
                        },
                        onFailure = { e ->
                            errorMsg = e.message ?: "認識に失敗しました"
                        }
                    )
                }

                MozuModalSheetContainer(
                    onDismiss = { cancelAndFinish() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalSpacing = 14.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Mozu 音声認識",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(onClick = { cancelAndFinish() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "閉じる")
                        }
                    }

                    Text(
                        text = errorMsg ?: prompt,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (errorMsg != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )

                    VoiceWaveform(
                        level = level,
                        active = errorMsg == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    )

                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FilledIconButton(
                        onClick = {
                            stopFlag.set(true)
                            activeRecorder.get()?.let { runCatching { it.stop() } }
                        },
                        modifier = Modifier.size(64.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(
                            Icons.Rounded.Stop,
                            contentDescription = "録音終了",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        }
    }

    private fun cancelAndFinish() {
        cancelled.set(true)
        stopFlag.set(true)
        activeRecorder.get()?.let { runCatching { it.stop() } }
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun recordSingleUtterance(pauseLimitSamples: Int, onRms: (Float) -> Unit): ShortArray? {
        val recorder = AudioRecorderFactory.createMonoPcm16(
            context = this,
            sampleRate = SAMPLE_RATE,
            minChunkSamples = CHUNK_SAMPLES
        ) ?: return null

        activeRecorder.set(recorder)
        val vad = VoiceActivityDetector(
            sampleRate = SAMPLE_RATE,
            pauseLimitSamples = pauseLimitSamples
        )
        val startMs = System.currentTimeMillis()
        val buf = ShortArray(CHUNK_SAMPLES)
        try {
            recorder.startRecording()
            while (!stopFlag.get() && !cancelled.get()) {
                val read = recorder.read(buf, 0, buf.size)
                if (read <= 0) break
                val slice = if (read == buf.size) buf else buf.copyOf(read)
                val rms = WavEncoder.calculateRms(slice)
                onRms(rms)

                when (val step = vad.feed(slice, rms)) {
                    VoiceActivityDetector.StepResult.Silence -> {
                        if (System.currentTimeMillis() - startMs > INITIAL_SILENCE_TIMEOUT_MS) {
                            break
                        }
                    }
                    is VoiceActivityDetector.StepResult.UtteranceReady -> {
                        return step.pcm
                    }
                    else -> Unit
                }
            }
        } finally {
            activeRecorder.compareAndSet(recorder, null)
            runCatching { recorder.stop() }
            recorder.release()
        }
        return if (cancelled.get()) null else vad.flush()
    }

    override fun onDestroy() {
        cancelled.set(true)
        stopFlag.set(true)
        activeRecorder.get()?.let { runCatching { it.stop() } }
        super.onDestroy()
    }
}
