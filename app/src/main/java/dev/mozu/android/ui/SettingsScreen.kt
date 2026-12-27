package dev.mozu.android.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mozu.android.BuildConfig
import dev.mozu.android.data.AsrMode
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.data.TtsDecoder
import dev.mozu.android.engine.AsrEngine
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.RemoteAsrClient
import dev.mozu.android.engine.TtsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val IDLE_SEGMENTS = listOf(
    SegmentItem(1, "1分"),
    SegmentItem(3, "3分"),
    SegmentItem(5, "5分"),
    SegmentItem(10, "10分"),
    SegmentItem(0, "なし")
)

private data class AsrModeOption(
    val mode: AsrMode,
    val label: String,
    val description: String
)

private val ASR_MODE_OPTIONS = listOf(
    AsrModeOption(AsrMode.LOCAL, "ローカル", "端末内のモデルのみで完全オフライン認識"),
    AsrModeOption(AsrMode.REMOTE_FALLBACK, "リモート優先", "サーバーへ送信し、失敗時は端末内で処理"),
    AsrModeOption(AsrMode.REMOTE_ONLY, "リモートのみ", "OpenAI 互換サーバーのみで文字起こし")
)

private data class DecoderOption(
    val decoder: TtsDecoder,
    val label: String,
    val description: String
)

private val DECODER_OPTIONS = listOf(
    DecoderOption(TtsDecoder.FAST_24K, "fast-24k", "24kHz · 最も低遅延（普段使い向け）"),
    DecoderOption(TtsDecoder.W384_48K, "w384-48k", "48kHz · 音質と処理速度のバランス"),
    DecoderOption(TtsDecoder.W768_48K, "w768-48k", "48kHz · 最高音質（生成に時間がかかります）")
)

private data class ModelStorageInfo(
    val asrAvailable: Boolean = false,
    val asrGb: Double = 0.0,
    val ttsModelName: String? = null,
    val ttsGb: Double = 0.0,
    val hasFastDecoder: Boolean = false
)

private data class OsIntegrationState(
    val hasMic: Boolean = false,
    val isImeEnabled: Boolean = false,
    val isDefaultTts: Boolean = false,
    val isDefaultRecognizer: Boolean = false
) {
    val completedCount: Int
        get() = listOf(hasMic, isImeEnabled, isDefaultTts, isDefaultRecognizer).count { it }
}

@Composable
fun SettingsScreen(
    useDynamicColor: Boolean,
    onDynamicColorChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snapshot by EngineManager.snapshot.collectAsStateWithLifecycle()

    var osState by remember { mutableStateOf(OsIntegrationState()) }
    var osExpanded by remember { mutableStateOf(false) }
    var modelInfo by remember { mutableStateOf(ModelStorageInfo()) }

    var idleMins by remember { mutableIntStateOf(MozuPrefs.getIdleTimeoutMins(context)) }
    var autoStart by remember { mutableStateOf(MozuPrefs.getImeAutoStart(context)) }
    var autoReturn by remember { mutableStateOf(MozuPrefs.getImeAutoReturn(context)) }
    var pauseSecs by remember { mutableFloatStateOf(MozuPrefs.getAsrPauseSecs(context)) }
    var usePunct by remember { mutableStateOf(MozuPrefs.getAsrUsePunct(context)) }
    var useItn by remember { mutableStateOf(MozuPrefs.getAsrUseItn(context)) }

    var asrMode by remember { mutableStateOf(MozuPrefs.getAsrMode(context)) }
    var remoteUrl by remember { mutableStateOf(MozuPrefs.getAsrRemoteUrl(context)) }
    var remoteModel by remember { mutableStateOf(MozuPrefs.getAsrRemoteModel(context)) }
    var remoteApiKey by remember { mutableStateOf(MozuPrefs.getAsrRemoteApiKey(context)) }
    var remoteTimeoutSecs by remember { mutableIntStateOf(MozuPrefs.getAsrRemoteTimeoutSecs(context)) }
    var remoteTesting by remember { mutableStateOf(false) }
    var remoteTestMessage by remember { mutableStateOf<String?>(null) }
    var remoteTestOk by remember { mutableStateOf(false) }

    var decoder by remember { mutableStateOf(MozuPrefs.getTtsDecoder(context)) }

    val asrSegments = remember {
        ASR_MODE_OPTIONS.map { SegmentItem(it.mode, it.label) }
    }
    val decoderSegments = remember(modelInfo.hasFastDecoder) {
        DECODER_OPTIONS.map {
            SegmentItem(
                value = it.decoder,
                label = it.label,
                enabled = it.decoder != TtsDecoder.FAST_24K || modelInfo.hasFastDecoder
            )
        }
    }

    fun refreshScreenState() {
        scope.launch(Dispatchers.IO) {
            val os = queryOsIntegration(context)
            val info = ModelStorageInfo(
                asrAvailable = AsrEngine.isModelAvailable(context),
                asrGb = AsrEngine.modelSizeBytes(context) / (1024.0 * 1024.0 * 1024.0),
                ttsModelName = TtsEngine.resolveModelName(context),
                ttsGb = TtsEngine.modelSizeBytes(context) / (1024.0 * 1024.0 * 1024.0),
                hasFastDecoder = TtsEngine.hasFastDecoder(context)
            )
            withContext(Dispatchers.Main) {
                osState = os
                modelInfo = info
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        osState = osState.copy(hasMic = granted)
    }

    LaunchedEffect(Unit) { refreshScreenState() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                EngineManager.refreshSnapshot()
                refreshScreenState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // 1. 音声入力（ASR / 音声キーボード）
        item(key = "section_asr") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("音声入力")
            MozuCard(verticalSpacing = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val modeDesc = ASR_MODE_OPTIONS.firstOrNull { it.mode == asrMode }?.description.orEmpty()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cloud,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "文字起こしエンジン",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = modeDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        ModernSegmentedControl(
                            items = asrSegments,
                            selected = asrMode,
                            onSelect = {
                                asrMode = it
                                MozuPrefs.setAsrMode(context, it)
                            }
                        )
                    }

                    AnimatedVisibility(visible = asrMode != AsrMode.LOCAL) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TonalSettingField(
                                value = remoteUrl,
                                onValueChange = {
                                    remoteUrl = it
                                    MozuPrefs.setAsrRemoteUrl(context, it)
                                    remoteTestMessage = null
                                },
                                label = "エンドポイント URL（OpenAI 互換）",
                                placeholder = "https://host:8445",
                                keyboardType = KeyboardType.Uri,
                                trailing = {
                                    TextButton(
                                        enabled = !remoteTesting && remoteUrl.isNotBlank(),
                                        onClick = {
                                            remoteTesting = true
                                            remoteTestMessage = "接続確認中..."
                                            val urlSnapshot = remoteUrl
                                            val keySnapshot = remoteApiKey
                                            scope.launch {
                                                val result = withContext(Dispatchers.IO) {
                                                    RemoteAsrClient.testConnection(urlSnapshot, keySnapshot)
                                                }
                                                remoteTesting = false
                                                result.fold(
                                                    onSuccess = { msg ->
                                                        remoteTestOk = true
                                                        remoteTestMessage = msg
                                                    },
                                                    onFailure = { e ->
                                                        remoteTestOk = false
                                                        remoteTestMessage = e.message ?: "接続に失敗しました"
                                                    }
                                                )
                                            }
                                        }
                                    ) {
                                        Text(if (remoteTesting) "確認中" else "テスト")
                                    }
                                }
                            )

                            remoteTestMessage?.let { msg ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (remoteTestOk) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (remoteTestOk) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TonalSettingField(
                                    value = remoteModel,
                                    onValueChange = {
                                        remoteModel = it
                                        MozuPrefs.setAsrRemoteModel(context, it)
                                    },
                                    label = "モデル名（任意）",
                                    placeholder = "空欄可",
                                    keyboardType = KeyboardType.Ascii,
                                    modifier = Modifier.weight(1f)
                                )
                                TonalSettingField(
                                    value = remoteApiKey,
                                    onValueChange = {
                                        remoteApiKey = it
                                        MozuPrefs.setAsrRemoteApiKey(context, it)
                                    },
                                    label = "API キー（任意）",
                                    placeholder = "空欄可",
                                    keyboardType = KeyboardType.Password,
                                    isPassword = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Timer,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "リモート応答タイムアウト",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StatusPill(text = "${remoteTimeoutSecs} 秒", active = true)
                                }
                                Slider(
                                    value = remoteTimeoutSecs.toFloat(),
                                    onValueChange = {
                                        val rounded = ((it / 5f).roundToInt() * 5).coerceIn(5, 60)
                                        remoteTimeoutSecs = rounded
                                        MozuPrefs.setAsrRemoteTimeoutSecs(context, rounded)
                                    },
                                    valueRange = 5f..60f,
                                    steps = 10
                                )
                            }
                        }
                    }

                    MozuDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "文の区切りまでの無音時間",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(text = "${"%.1f".format(pauseSecs)} 秒", active = true)
                        }
                        Slider(
                            value = pauseSecs,
                            onValueChange = {
                                val rounded = (it * 10f).roundToInt() / 10f
                                pauseSecs = rounded
                                MozuPrefs.setAsrPauseSecs(context, rounded)
                            },
                            valueRange = 0.5f..2.5f
                        )
                    }

                    MozuDivider()

                    IconSwitchRow(
                        icon = Icons.Rounded.Spellcheck,
                        title = "句読点を自動挿入",
                        subtitle = "話し言葉に合わせて「、」「。」を補完",
                        checked = usePunct,
                        onCheckedChange = {
                            usePunct = it
                            MozuPrefs.setAsrUsePunct(context, it)
                        }
                    )

                    MozuDivider()

                    IconSwitchRow(
                        icon = Icons.Rounded.AutoFixHigh,
                        title = "数字・日付の表記整形（ITN）",
                        subtitle = "金額や時刻を読みやすい表記へ自動変換",
                        checked = useItn,
                        onCheckedChange = {
                            useItn = it
                            MozuPrefs.setAsrUseItn(context, it)
                        }
                    )

                    MozuDivider()

                    IconSwitchRow(
                        icon = Icons.Rounded.Mic,
                        title = "キーボードを開いたら自動録音",
                        subtitle = "Mozu 音声キーボードへ切替直後に録音開始",
                        checked = autoStart,
                        onCheckedChange = {
                            autoStart = it
                            MozuPrefs.setImeAutoStart(context, it)
                        }
                    )

                    MozuDivider()

                    IconSwitchRow(
                        icon = Icons.AutoMirrored.Rounded.KeyboardReturn,
                        title = "入力後に元のキーボードへ戻る",
                        subtitle = "オフにすると連続して音声入力できます",
                        checked = autoReturn,
                        onCheckedChange = {
                            autoReturn = it
                            MozuPrefs.setImeAutoReturn(context, it)
                        }
                    )
            }
        }

        // 2. 音声合成（TTS デコーダー）
        }
        item(key = "section_tts") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("音声合成")
            MozuCard(verticalSpacing = 12.dp) {
                val selectedDesc = DECODER_OPTIONS.firstOrNull { it.decoder == decoder }?.description
                    ?: "音声波形を生成するデコーダーを選択"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HighQuality,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "音声デコーダー（codec_decoder）",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = selectedDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ModernSegmentedControl(
                    items = decoderSegments,
                    selected = decoder,
                    onSelect = {
                        decoder = it
                        MozuPrefs.setTtsDecoder(context, it)
                    }
                )
            }
        }

        // 3. 使用中のモデルとメモリ
        }
        item(key = "section_models") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("使用中のモデルとメモリ")
            MozuCard(verticalSpacing = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp).padding(top = 2.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "音声認識（ASR）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (modelInfo.asrAvailable) {
                                    "hKomi/hkomi-transcribe-nano-ja (INT8 ONNX · ${"%.2f".format(modelInfo.asrGb)} GB)"
                                } else {
                                    "未配置"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "音声合成（TTS）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (modelInfo.ttsModelName != null) {
                                    "${modelInfo.ttsModelName} · decoder: ${decoder.storageKey} (${"%.2f".format(modelInfo.ttsGb)} GB)"
                                } else {
                                    "未配置"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    MozuDivider()

                    val anyLoaded = snapshot.asrLoaded || snapshot.ttsRunning
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "メモリ常駐状態",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            val loadedText = if (anyLoaded) {
                                buildList {
                                    if (snapshot.asrLoaded) add("ASR ロード済み")
                                    if (snapshot.ttsRunning) add("TTS 起動中")
                                }.joinToString(" · ")
                            } else {
                                "未ロード（使用時に自動読み込み）"
                            }
                            Text(
                                text = loadedText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (anyLoaded) {
                            TextButton(
                                onClick = { scope.launch(Dispatchers.IO) { EngineManager.releaseAll() } }
                            ) {
                                Icon(
                                    Icons.Rounded.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp).padding(end = 2.dp)
                                )
                                Text("解放")
                            }
                        }
                    }

                    MozuDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "未使用時のメモリ自動解放",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        ModernSegmentedControl(
                            items = IDLE_SEGMENTS,
                            selected = idleMins,
                            onSelect = {
                                idleMins = it
                                MozuPrefs.setIdleTimeoutMins(context, it)
                            }
                        )
                    }
            }
        }

        // 4. システム連携（折りたたみ式でスッキリ管理）
        }
        item(key = "section_os") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("システム連携")
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { osExpanded = !osExpanded }
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "権限・OS 連携設定",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "マイク・キーボード・TTS・音声認識（${osState.completedCount}/4 設定済み）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (osExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = osExpanded) {
                        Column {
                            MozuDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SetupActionRow(
                                icon = Icons.Rounded.Mic,
                                title = "マイク権限",
                                subtitle = if (osState.hasMic) "音声入力に利用できます" else "タップしてマイクの使用を許可",
                                completed = osState.hasMic,
                                badgeText = if (osState.hasMic) "許可済み" else "要設定",
                                onClick = {
                                    if (!osState.hasMic) micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            )
                            MozuDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SetupActionRow(
                                icon = Icons.Rounded.Keyboard,
                                title = "Mozu 音声キーボード",
                                subtitle = "キーボード切替からどこでも音声入力",
                                completed = osState.isImeEnabled,
                                badgeText = if (osState.isImeEnabled) "有効" else "未設定",
                                onClick = {
                                    if (osState.isImeEnabled) {
                                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                        imm?.showInputMethodPicker()
                                    } else {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                            )
                                        }
                                    }
                                }
                            )
                            MozuDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SetupActionRow(
                                icon = Icons.Rounded.RecordVoiceOver,
                                title = "システムの読み上げ（TTS）",
                                subtitle = "OS の優先エンジンや選択テキスト読み上げ",
                                completed = osState.isDefaultTts,
                                badgeText = if (osState.isDefaultTts) "連携中" else "設定",
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent("com.android.settings.TTS_SETTINGS").apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                            )
                            MozuDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SetupActionRow(
                                icon = Icons.Rounded.GraphicEq,
                                title = "OS の音声認識サービス",
                                subtitle = "標準の音声認識プロバイダ設定を開く",
                                completed = osState.isDefaultRecognizer,
                                badgeText = if (osState.isDefaultRecognizer) "設定済み" else "未設定",
                                onClick = { openVoiceRecognitionSettings(context) }
                            )
                        }
                    }
                }
            }
        }

        // 5. 外観
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            item(key = "section_appearance") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("外観")
                MozuCard {
                    IconSwitchRow(
                        icon = Icons.Rounded.Palette,
                        title = "壁紙に合わせたテーマ色",
                        subtitle = "Dynamic Color をアプリとキーボードに適用",
                        checked = useDynamicColor,
                        onCheckedChange = onDynamicColorChanged
                    )
                }
            }
            }
        }

        item(key = "section_version") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Mozu v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/**
 * 枠線を使わずトーン差と角丸だけで馴染ませる Material 3 トーナル入力欄。
 */
@Composable
private fun TonalSettingField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    MozuTonalTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        keyboardType = keyboardType,
        isPassword = isPassword,
        trailingIcon = trailing,
        modifier = modifier
    )
}

@Composable
private fun IconSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun queryOsIntegration(context: Context): OsIntegrationState {
    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val recSvc = runCatching {
        Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
    }.getOrNull().orEmpty()
    val ttsSvc = runCatching {
        Settings.Secure.getString(context.contentResolver, "tts_default_synth")
    }.getOrNull().orEmpty()
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    val imeEnabled = imm?.enabledInputMethodList?.any { it.packageName == context.packageName } == true

    return OsIntegrationState(
        hasMic = hasMic,
        isImeEnabled = imeEnabled,
        isDefaultTts = ttsSvc == context.packageName,
        isDefaultRecognizer = recSvc.contains(context.packageName)
    )
}

private fun openVoiceRecognitionSettings(context: Context) {
    val candidates = listOf(
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS)
    )
    for (intent in candidates) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
}
