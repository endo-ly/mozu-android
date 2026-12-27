package dev.mozu.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.mozu.android.engine.AudioRecorderFactory
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.TtsEngine
import dev.mozu.android.engine.WavEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val CLONE_SAMPLE_RATE = 24000
private const val CLONE_CHUNK_SAMPLES = 2400
private const val TEMP_RECORDED_WAV = "voice_clone_ref.wav"
private const val TEMP_IMPORTED_WAV = "voice_clone_import.wav"

@Composable
fun VoiceCloneDialog(
    onDismiss: () -> Unit,
    onVoiceCreated: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var voiceName by remember { mutableStateOf("myvoice") }
    var isRecording by remember { mutableStateOf(false) }
    var isCreating by remember { mutableStateOf(false) }
    var recordedSamples by remember { mutableIntStateOf(0) }
    var sourceWavFile by remember { mutableStateOf<File?>(null) }
    var sourceLabel by remember { mutableStateOf<String?>(null) }
    var micLevel by remember { mutableFloatStateOf(0f) }
    var statusMsg by remember { mutableStateOf("マイクで 5〜15 秒録音するか、端末内の WAV ファイルを選んでください。自分の声か、本人の同意を得た声だけを使ってください。") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val stopFlag = remember { AtomicBoolean(false) }
    val activeRecorder = remember { AtomicReference<AudioRecord?>(null) }

    fun hasMicPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun stopRecordingNow() {
        stopFlag.set(true)
        activeRecorder.get()?.let { runCatching { it.stop() } }
    }

    fun startRecording() {
        if (isRecording || isCreating) return
        errorMsg = null
        sourceWavFile = null
        sourceLabel = null
        recordedSamples = 0
        stopFlag.set(false)
        isRecording = true
        statusMsg = "録音中... 話し終わったら「録音停止」を押してください"

        scope.launch(Dispatchers.IO) {
            val recorder = AudioRecorderFactory.createMonoPcm16(
                context = context,
                sampleRate = CLONE_SAMPLE_RATE,
                minChunkSamples = CLONE_CHUNK_SAMPLES,
                audioSource = MediaRecorder.AudioSource.MIC
            )
            if (recorder == null) {
                withContext(Dispatchers.Main) {
                    errorMsg = "マイクの初期化に失敗しました"
                    isRecording = false
                }
                return@launch
            }

            activeRecorder.set(recorder)
            val pcmOut = ByteArrayOutputStream()
            val buf = ShortArray(CLONE_CHUNK_SAMPLES)
            var total = 0
            try {
                recorder.startRecording()
                while (isActive && !stopFlag.get() && total < CLONE_SAMPLE_RATE * 30) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read <= 0) break
                    total += read

                    val bytes = ByteArray(read * 2)
                    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until read) {
                        bb.putShort(buf[i])
                    }
                    pcmOut.write(bytes)
                    val rms = WavEncoder.calculateRms(buf, read)
                    withContext(Dispatchers.Main) {
                        recordedSamples = total
                        micLevel = (rms * 6.0f).coerceIn(0f, 1f)
                    }
                }
            } finally {
                activeRecorder.compareAndSet(recorder, null)
                runCatching { recorder.stop() }
                recorder.release()
                if (isActive) {
                    val rawBytes = pcmOut.toByteArray()
                    val wavFile = if (rawBytes.size >= CLONE_SAMPLE_RATE * 2) {
                        val f = File(context.cacheDir, TEMP_RECORDED_WAV)
                        WavEncoder.writePcm16Mono(f, rawBytes, CLONE_SAMPLE_RATE)
                        f
                    } else {
                        null
                    }
                    withContext(Dispatchers.Main) {
                        isRecording = false
                        micLevel = 0f
                        sourceWavFile = wavFile
                        if (wavFile != null) {
                            val sec = total.toDouble() / CLONE_SAMPLE_RATE
                            sourceLabel = "マイク録音 (${"%.1f".format(sec)} 秒)"
                            statusMsg = "準備完了。「声を作成」を押すと .voice.gguf を生成します。"
                        } else {
                            errorMsg = "録音が短すぎます（1 秒以上話してください）"
                        }
                    }
                }
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecording() else errorMsg = "マイク権限が必要です"
    }

    val wavPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        errorMsg = null
        scope.launch(Dispatchers.IO) {
            val copied = runCatching {
                val displayName = queryFileName(context, uri) ?: "imported.wav"
                val dest = File(context.cacheDir, TEMP_IMPORTED_WAV)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("ファイルを開けませんでした")
                if (dest.length() < 44) throw IllegalStateException("WAV ファイルが小さすぎます")
                val header = ByteArray(4)
                dest.inputStream().use { it.read(header) }
                if (String(header, Charsets.US_ASCII) != "RIFF") {
                    throw IllegalStateException("WAV (RIFF) 形式のファイルを選択してください")
                }
                dest to displayName
            }
            withContext(Dispatchers.Main) {
                copied.fold(
                    onSuccess = { (file, name) ->
                        sourceWavFile = file
                        sourceLabel = "WAV: $name"
                        val suggested = name.substringBeforeLast('.')
                            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                            .trim('_')
                        if (suggested.isNotEmpty() && voiceName == "myvoice") {
                            voiceName = suggested
                        }
                        statusMsg = "WAV を読み込みました。「声を作成」を押すと .voice.gguf を生成します。"
                    },
                    onFailure = { e -> errorMsg = e.message }
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopRecordingNow()
            runCatching { File(context.cacheDir, TEMP_RECORDED_WAV).delete() }
            runCatching { File(context.cacheDir, TEMP_IMPORTED_WAV).delete() }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isCreating) {
                stopRecordingNow()
                onDismiss()
            }
        },
        title = { Text("声を追加（録音 / WAV）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = voiceName,
                    onValueChange = { voiceName = it },
                    enabled = !isRecording && !isCreating,
                    label = { Text("声の名前（英数字・_・-）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(statusMsg, style = MaterialTheme.typography.bodySmall)
                sourceLabel?.let { Text("入力ソース: $it", style = MaterialTheme.typography.labelMedium) }
                if (isRecording) {
                    val sec = recordedSamples.toDouble() / CLONE_SAMPLE_RATE
                    Text("録音時間: ${"%.1f".format(sec)} 秒", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { micLevel }, modifier = Modifier.fillMaxWidth())
                }
                if (isCreating) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = !isCreating,
                        colors = if (isRecording) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        onClick = {
                            if (isRecording) {
                                stopRecordingNow()
                            } else if (hasMicPermission(context)) {
                                startRecording()
                            } else {
                                permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    ) {
                        Text(if (isRecording) "録音停止" else "マイク録音")
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !isRecording && !isCreating,
                        onClick = { wavPicker.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) }
                    ) {
                        Text("WAV選択")
                    }
                }
                errorMsg?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = sourceWavFile != null && !isRecording && !isCreating && voiceName.isNotBlank(),
                onClick = {
                    val wav = sourceWavFile ?: return@Button
                    isCreating = true
                    errorMsg = null
                    statusMsg = "声の特徴量を抽出中（数秒かかります）..."
                    scope.launch(Dispatchers.IO) {
                        val res = TtsEngine.createVoiceFromWav(context, wav, voiceName)
                        EngineManager.refreshSnapshot()
                        withContext(Dispatchers.Main) {
                            isCreating = false
                            res.fold(
                                onSuccess = { onVoiceCreated(it) },
                                onFailure = { e ->
                                    errorMsg = e.message
                                    statusMsg = "生成に失敗しました"
                                }
                            )
                        }
                    }
                }
            ) {
                Text(if (isCreating) "生成中..." else "声を作成")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isCreating,
                onClick = {
                    stopRecordingNow()
                    onDismiss()
                }
            ) { Text("閉じる") }
        }
    )
}

@Composable
fun RenameVoiceDialog(
    currentFileName: String,
    onDismiss: () -> Unit,
    onRenamed: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentDisplay = currentFileName.removeSuffix(".voice.gguf")
    var newName by remember { mutableStateOf(currentDisplay) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("声の名前を変更") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("新しい名前（英数字・_・-）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = newName.isNotBlank(),
                onClick = {
                    scope.launch(Dispatchers.IO) {
                        val res = TtsEngine.renameVoice(context, currentFileName, newName)
                        EngineManager.refreshSnapshot()
                        withContext(Dispatchers.Main) {
                            res.fold(
                                onSuccess = { onRenamed(it) },
                                onFailure = { errorMsg = it.message }
                            )
                        }
                    }
                }
            ) { Text("変更") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } }
    )
}

@Composable
fun DeleteVoiceDialog(
    fileName: String,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val display = fileName.removeSuffix(".voice.gguf")
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("声を削除") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("「$display」を削除しますか？この操作は元に戻せません。")
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                onClick = {
                    scope.launch(Dispatchers.IO) {
                        val res = TtsEngine.deleteVoice(context, fileName)
                        EngineManager.refreshSnapshot()
                        withContext(Dispatchers.Main) {
                            res.fold(
                                onSuccess = { onDeleted() },
                                onFailure = { errorMsg = it.message }
                            )
                        }
                    }
                }
            ) { Text("削除") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } }
    )
}

private fun queryFileName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
