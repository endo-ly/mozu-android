package dev.mozu.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AudioPlayback
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.TtsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val INSTRUCTION_PRESETS = listOf(
    "標準" to "",
    "早口・明瞭" to "少し早口で、はきはきと明瞭に話す",
    "落ち着いた声" to "落ち着いた優しいトーンでゆっくり話す",
    "元気よく" to "明るく元気よく、聞き取りやすく話す"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoicesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var voices by remember { mutableStateOf<List<String>>(emptyList()) }
    var ttsAvailable by remember { mutableStateOf(false) }
    var selectedVoice by remember { mutableStateOf(MozuPrefs.getTtsVoice(context)) }
    var speed by remember { mutableFloatStateOf(MozuPrefs.getTtsSpeed(context)) }
    var instructions by remember { mutableStateOf(MozuPrefs.getTtsInstructions(context)) }
    var caption by remember { mutableStateOf(MozuPrefs.getTtsCaption(context)) }

    var showCloneDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }

    var playingVoice by remember { mutableStateOf<String?>(null) }
    var statusNote by remember { mutableStateOf<String?>(null) }
    var previewJob by remember { mutableStateOf<Job?>(null) }

    fun reloadVoices() {
        scope.launch(Dispatchers.IO) {
            val list = TtsEngine.listVoices(context)
            val modelReady = TtsEngine.isModelAvailable(context)
            withContext(Dispatchers.Main) {
                voices = list
                ttsAvailable = modelReady
                if (selectedVoice !in list && list.isNotEmpty()) {
                    selectedVoice = list.first()
                    MozuPrefs.setTtsVoice(context, selectedVoice)
                }
            }
        }
    }

    LaunchedEffect(Unit) { reloadVoices() }

    DisposableEffect(Unit) {
        onDispose {
            previewJob?.cancel()
            AudioPlayback.stop()
        }
    }

    fun previewVoice(file: String) {
        if (playingVoice == file) {
            previewJob?.cancel()
            AudioPlayback.stop()
            playingVoice = null
            statusNote = null
            return
        }
        previewJob?.cancel()
        AudioPlayback.stop()

        selectedVoice = file
        MozuPrefs.setTtsVoice(context, file)
        playingVoice = file
        statusNote = "試聴音声を生成しています..."

        previewJob = scope.launch(Dispatchers.IO) {
            val res = EngineManager.synthesizePcm16(
                context,
                "こんにちは。この声でテキストを読み上げます。"
            )
            res.fold(
                onSuccess = { tts ->
                    val stillTarget = withContext(Dispatchers.Main) {
                        val match = playingVoice == file
                        if (match) {
                            statusNote = "試聴中 (${"%.1f".format(tts.durationSec)} 秒)"
                        }
                        match
                    }
                    if (!stillTarget) return@launch
                    val completed = AudioPlayback.playPcm16Blocking(tts.pcm16, tts.sampleRate)
                    withContext(Dispatchers.Main) {
                        if (completed && playingVoice == file) {
                            playingVoice = null
                            statusNote = null
                        }
                    }
                },
                onFailure = { e ->
                    withContext(Dispatchers.Main) {
                        if (playingVoice == file) {
                            playingVoice = null
                            statusNote = "エラー: ${e.message}"
                        }
                    }
                }
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (playingVoice != null) {
            item(key = "playing_progress") {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                )
            }
        }
        statusNote?.let { note ->
            item(key = "status_note") {
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        // 1. ボイスライブラリ見出し
        item(key = "voices_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionLabel("ボイス一覧")
                if (ttsAvailable) {
                    FilledTonalButton(
                        onClick = { showCloneDialog = true },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).padding(end = 2.dp)
                        )
                        Text("追加")
                    }
                }
            }
        }

        items(items = voices, key = { it }) { file ->
            val isSelected = selectedVoice == file
            val isPlaying = playingVoice == file
            val displayName = if (file == MozuPrefs.VOICE_NONE) {
                "声の指定なし"
            } else {
                TtsEngine.formatVoiceDisplayName(file)
            }
            val subtitle = if (file == MozuPrefs.VOICE_NONE) {
                "文章での特徴指定から生成"
            } else {
                "ローカル音声プロファイル"
            }
            var menuOpen by remember(file) { mutableStateOf(false) }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable {
                        selectedVoice = file
                        MozuPrefs.setTtsVoice(context, file)
                    },
                shape = RoundedCornerShape(20.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = if (isSelected) {
                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                } else {
                    null
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = displayName.firstOrNull()?.uppercase() ?: "M",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "選択中",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        enabled = ttsAvailable,
                        onClick = { previewVoice(file) }
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "停止" else "試聴",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (file != MozuPrefs.VOICE_NONE) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "その他")
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("名前を変更") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null)
                                    },
                                    onClick = {
                                        menuOpen = false
                                        renameTarget = file
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("削除", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        deleteTarget = file
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. スタイルと速度
        item(key = "style_and_speed") {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionLabel("スタイルと速度")
                MozuCard(verticalSpacing = 16.dp) {
                    if (selectedVoice == MozuPrefs.VOICE_NONE) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("声のイメージ", style = MaterialTheme.typography.labelLarge)
                            MozuTonalTextField(
                                value = caption,
                                onValueChange = {
                                    caption = it
                                    MozuPrefs.setTtsCaption(context, it)
                                },
                                placeholder = "例: 落ち着いた自然な女性の声"
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("雰囲気プリセット", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            INSTRUCTION_PRESETS.forEach { (label, prompt) ->
                                FilterChip(
                                    selected = instructions == prompt,
                                    onClick = {
                                        instructions = prompt
                                        MozuPrefs.setTtsInstructions(context, prompt)
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                        MozuTonalTextField(
                            value = instructions,
                            onValueChange = {
                                instructions = it
                                MozuPrefs.setTtsInstructions(context, it)
                            },
                            placeholder = "話し方の指示を自由に入力（任意）"
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("話す速さ", style = MaterialTheme.typography.labelLarge)
                            StatusPill(text = "${"%.2f".format(speed)}x", active = true)
                        }
                        Slider(
                            value = speed,
                            onValueChange = {
                                val rounded = (it * 20f).roundToInt() / 20f
                                speed = rounded
                                MozuPrefs.setTtsSpeed(context, rounded)
                            },
                            valueRange = 0.7f..1.5f
                        )
                    }
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showCloneDialog) {
        VoiceCloneDialog(
            onDismiss = { showCloneDialog = false },
            onVoiceCreated = { created ->
                showCloneDialog = false
                reloadVoices()
                selectedVoice = created
                MozuPrefs.setTtsVoice(context, created)
                statusNote = "声を追加しました: ${TtsEngine.formatVoiceDisplayName(created)}"
            }
        )
    }
    renameTarget?.let { target ->
        RenameVoiceDialog(
            currentFileName = target,
            onDismiss = { renameTarget = null },
            onRenamed = { renamed ->
                renameTarget = null
                reloadVoices()
                if (selectedVoice == target) {
                    selectedVoice = renamed
                    MozuPrefs.setTtsVoice(context, renamed)
                }
            }
        )
    }
    deleteTarget?.let { target ->
        DeleteVoiceDialog(
            fileName = target,
            onDismiss = { deleteTarget = null },
            onDeleted = {
                deleteTarget = null
                reloadVoices()
            }
        )
    }
}
