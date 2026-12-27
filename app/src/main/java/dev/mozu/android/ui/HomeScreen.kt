package dev.mozu.android.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AudioPlayback
import dev.mozu.android.engine.AudioRecorderFactory
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.TtsEngine
import dev.mozu.android.engine.VoiceActivityDetector
import dev.mozu.android.engine.WavEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val PAD_SAMPLE_RATE = VoiceActivityDetector.DEFAULT_SAMPLE_RATE
private const val PAD_CHUNK_SAMPLES = VoiceActivityDetector.DEFAULT_CHUNK_SAMPLES
private const val PAD_INITIAL_SILENCE_TIMEOUT_MS = 10_000L

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasMic by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var asrAvailable by remember { mutableStateOf(false) }
    var ttsAvailable by remember { mutableStateOf(false) }
    var activeVoiceName by remember {
        mutableStateOf(TtsEngine.formatVoiceDisplayName(TtsEngine.activeVoice(context)))
    }

    // ボイスパッド状態
    var padText by rememberSaveable { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var micLevel by remember { mutableFloatStateOf(0f) }
    var statusCaption by remember { mutableStateOf<String?>(null) }
    var speakBusy by remember { mutableStateOf(false) }

    val stopRecFlag = remember { AtomicBoolean(false) }
    val activeRecorder = remember { AtomicReference<AudioRecord?>(null) }

    fun refreshCapabilities() {
        hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        activeVoiceName = TtsEngine.formatVoiceDisplayName(TtsEngine.activeVoice(context))
        EngineManager.refreshSnapshot()
        scope.launch(Dispatchers.IO) {
            val asrOk = EngineManager.isAsrAvailable(context)
            val ttsOk = TtsEngine.isModelAvailable(context)
            withContext(Dispatchers.Main) {
                asrAvailable = asrOk
                ttsAvailable = ttsOk
            }
        }
    }

    LaunchedEffect(Unit) { refreshCapabilities() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshCapabilities()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopRecFlag.set(true)
            activeRecorder.get()?.let { runCatching { it.stop() } }
            AudioPlayback.stop()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMic = granted
    }

    fun startPadRecording() {
        if (isRecording || !asrAvailable) return
        val pauseLimitSamples = (MozuPrefs.getAsrPauseSecs(context) * PAD_SAMPLE_RATE).toInt()

        stopRecFlag.set(false)
        isRecording = true
        micLevel = 0f
        statusCaption = "聞き取り中 · 話し終わると自動で変換します"

        scope.launch(Dispatchers.IO) {
            launch { EngineManager.warmAsr(context) }
            val recorder = AudioRecorderFactory.createMonoPcm16(
                context = context,
                sampleRate = PAD_SAMPLE_RATE,
                minChunkSamples = PAD_CHUNK_SAMPLES
            )
            if (recorder == null) {
                withContext(Dispatchers.Main) {
                    isRecording = false
                    statusCaption = "マイクの初期化に失敗しました"
                }
                return@launch
            }

            activeRecorder.set(recorder)
            val vad = VoiceActivityDetector(
                sampleRate = PAD_SAMPLE_RATE,
                pauseLimitSamples = pauseLimitSamples
            )
            val startMs = System.currentTimeMillis()
            val buf = ShortArray(PAD_CHUNK_SAMPLES)
            var capturedPcm: ShortArray? = null

            try {
                recorder.startRecording()
                while (isActive && !stopRecFlag.get()) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read <= 0 || stopRecFlag.get()) break

                    val slice = if (read == buf.size) buf else buf.copyOf(read)
                    val rms = WavEncoder.calculateRms(slice)
                    withContext(Dispatchers.Main) {
                        micLevel = (rms * 7.5f).coerceIn(0f, 1f)
                    }

                    when (val step = vad.feed(slice, rms)) {
                        VoiceActivityDetector.StepResult.Silence -> {
                            if (System.currentTimeMillis() - startMs > PAD_INITIAL_SILENCE_TIMEOUT_MS) {
                                break
                            }
                        }
                        VoiceActivityDetector.StepResult.SpeechStarted -> {
                            withContext(Dispatchers.Main) {
                                statusCaption = "音声を検出中..."
                            }
                        }
                        VoiceActivityDetector.StepResult.SpeechContinuing -> Unit
                        is VoiceActivityDetector.StepResult.UtteranceReady -> {
                            capturedPcm = step.pcm
                            break
                        }
                    }
                }
            } finally {
                activeRecorder.compareAndSet(recorder, null)
                runCatching { recorder.stop() }
                recorder.release()
            }

            val pcm = capturedPcm ?: vad.flush()
            withContext(Dispatchers.Main) {
                isRecording = false
                micLevel = 0f
            }

            if (pcm == null) {
                withContext(Dispatchers.Main) {
                    statusCaption = "音声を検出できませんでした"
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                statusCaption = "文字に変換中..."
            }

            val res = EngineManager.transcribePcm16(context, pcm, PAD_SAMPLE_RATE)
            withContext(Dispatchers.Main) {
                res.fold(
                    onSuccess = { r ->
                        if (r != null && r.text.isNotBlank()) {
                            padText = if (padText.isBlank()) {
                                r.text
                            } else {
                                "${padText.trimEnd()}\n${r.text}"
                            }
                            statusCaption = "変換完了 · ${"%.0f".format(r.elapsedMs)} ms"
                        } else {
                            statusCaption = "音声を聞き取れませんでした"
                        }
                    },
                    onFailure = { e ->
                        statusCaption = "エラー: ${e.message}"
                    }
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 1. テキスト入力・結果カード
        MozuCard(shape = MaterialTheme.shapes.extraLarge) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(text = "ボイス · $activeVoiceName", active = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        enabled = padText.isNotBlank(),
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Mozu", padText))
                            statusCaption = "クリップボードにコピーしました"
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "コピー",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    TextButton(
                        enabled = padText.isNotEmpty() && !speakBusy,
                        onClick = {
                            padText = ""
                            statusCaption = null
                        }
                    ) {
                        Text("クリア")
                    }
                }
            }

            MozuTonalTextField(
                value = padText,
                onValueChange = { padText = it },
                singleLine = false,
                minLines = 5,
                maxLines = 9,
                placeholder = "下のマイクで話すとここに文字起こしされます。直接入力して読み上げることもできます。"
            )

            if (speakBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    enabled = ttsAvailable && padText.isNotBlank(),
                    shape = MaterialTheme.shapes.medium,
                    onClick = {
                        if (speakBusy) {
                            AudioPlayback.stop()
                            speakBusy = false
                            statusCaption = "読み上げを停止しました"
                        } else {
                            speakBusy = true
                            statusCaption = "音声を生成しています..."
                            val textToSpeak = padText.trim()
                            scope.launch(Dispatchers.IO) {
                                val res = EngineManager.synthesizePcm16(context, textToSpeak)
                                res.fold(
                                    onSuccess = { tts ->
                                        val stillBusy = withContext(Dispatchers.Main) {
                                            if (speakBusy) {
                                                statusCaption = "読み上げ中 (${"%.1f".format(tts.durationSec)} 秒)"
                                            }
                                            speakBusy
                                        }
                                        if (!stillBusy) return@launch
                                        val completed = AudioPlayback.playPcm16Blocking(tts.pcm16, tts.sampleRate)
                                        withContext(Dispatchers.Main) {
                                            if (completed) {
                                                speakBusy = false
                                                statusCaption = "読み上げ完了 · ${"%.0f".format(tts.elapsedMs)} ms"
                                            }
                                        }
                                    },
                                    onFailure = { e ->
                                        withContext(Dispatchers.Main) {
                                            speakBusy = false
                                            statusCaption = "エラー: ${e.message}"
                                        }
                                    }
                                )
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (speakBusy) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp).padding(end = 2.dp)
                    )
                    Text(if (speakBusy) "停止" else "読み上げる", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 2. 音声入力コントロール（親指の届きやすい位置）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            VoiceWaveform(
                level = micLevel,
                active = isRecording,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .padding(horizontal = 24.dp)
            )

            Box(contentAlignment = Alignment.Center) {
                if (isRecording) {
                    MicPulseHalo()
                }
                FilledIconButton(
                    onClick = {
                        if (isRecording) {
                            stopRecFlag.set(true)
                            activeRecorder.get()?.let { runCatching { it.stop() } }
                        } else if (hasMic) {
                            startPadRecording()
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    enabled = asrAvailable,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isRecording) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (isRecording) {
                            MaterialTheme.colorScheme.onError
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    )
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecording) "録音停止" else "話して入力",
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Text(
                text = statusCaption ?: if (asrAvailable) {
                    "タップして話すと、話し終わりを自動検出して文字にします"
                } else {
                    "音声認識モデルがありません（設定からダウンロードできます）"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun MicPulseHalo() {
    val pulseTransition = rememberInfiniteTransition(label = "micPulse")
    val pulseScaleState = pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    Box(
        modifier = Modifier
            .size(84.dp)
            .graphicsLayer {
                val s = pulseScaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.22f))
    )
}
