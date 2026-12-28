package dev.mozu.android.ui.home

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.StopOnLeave
import dev.mozu.android.ui.components.Waveform
import dev.mozu.android.ui.components.asString
import dev.mozu.android.ui.speech.Dictation
import dev.mozu.android.ui.speech.Speaker
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val LogoSize = 36.dp
private val MicSize = 96.dp
private val MicIconSize = 40.dp
private val MicAreaSize = 128.dp
private val StatusMinHeight = 48.dp
private val ShortScreenHeight = 480.dp

/** 話した内容を文字にし、直して、コピーや読み上げができるメモ。 */
@Composable
fun HomeScreen(container: AppContainer, onOpenModels: () -> Unit) {
    val context = LocalContext.current
    val viewModel = viewModel {
        HomeViewModel(container.engines, container.tts, container::utteranceRecorder)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val memo = rememberTextFieldState()
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) viewModel.listen() else viewModel.onMicDenied() }

    RefreshOnResume(viewModel::refresh)
    StopOnLeave(viewModel::stopAll)
    LaunchedEffect(uiState.transcript) {
        val transcript = uiState.transcript ?: return@LaunchedEffect
        val written = memo.text.trimEnd()
        memo.setTextAndPlaceCursorAtEnd(
            if (written.isEmpty()) transcript else "$written\n$transcript",
        )
        viewModel.onTranscriptInserted()
    }

    HomeScreen(
        uiState = uiState,
        memo = memo,
        level = viewModel.level,
        onOpenModels = onOpenModels,
        onMicClick = {
            when {
                uiState.dictation == Dictation.Phase.LISTENING -> viewModel.finishListening()
                hasMicPermission(context) -> viewModel.listen()
                else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onSpeak = { viewModel.speak(memo.text.trim().toString()) },
        onStopSpeaking = viewModel::stopSpeaking,
        onCopy = {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(null, memo.text))
            viewModel.onCopied()
        },
        onClear = {
            memo.clearText()
            viewModel.onMemoCleared()
        },
    )
}

// TopAppBar と、入力中だけマイクを隠すための isImeVisible に、安定版の代替がない。
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HomeScreen(
    uiState: HomeUiState,
    memo: TextFieldState,
    level: StateFlow<Float>,
    onOpenModels: () -> Unit,
    onMicClick: () -> Unit,
    onSpeak: () -> Unit,
    onStopSpeaking: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    // 横向きなど高さのない画面では、メモが隠れないよう見出しを省き、マイクを横に並べる
    val short = LocalWindowInfo.current.containerDpSize.height < ShortScreenHeight
    val needsModel = uiState.canDictate == false
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            if (!short) {
                TopAppBar(
                    title = { AppTitle() },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (needsModel && !short) MissingModelCard(onOpenModels)

            val memoField: @Composable (Modifier) -> Unit = { modifier ->
                Memo(
                    memo = memo,
                    speech = uiState.speech,
                    canSpeak = uiState.canSpeak,
                    onSpeak = onSpeak,
                    onStopSpeaking = onStopSpeaking,
                    onCopy = onCopy,
                    onClear = onClear,
                    modifier = modifier,
                )
            }
            val micPanel: @Composable (Modifier) -> Unit = { modifier ->
                MicPanel(
                    phase = uiState.dictation,
                    level = level,
                    enabled = uiState.canDictate == true,
                    notice = uiState.notice,
                    onClick = onMicClick,
                    modifier = modifier,
                )
            }
            val showsMic = !WindowInsets.isImeVisible
            if (short) {
                Row(
                    modifier = Modifier.weight(1f).padding(top = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    memoField(Modifier.weight(3f).fillMaxHeight())
                    when {
                        needsModel -> MissingModelCard(onOpenModels, Modifier.weight(2f))
                        showsMic -> micPanel(Modifier.weight(2f))
                    }
                }
            } else {
                memoField(Modifier.weight(1f))
                AnimatedVisibility(visible = showsMic) { micPanel(Modifier) }
            }
        }
    }
}

@Composable
private fun AppTitle() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(LogoSize).clip(CircleShape).background(Color.White),
        )
        Text(stringResource(R.string.app_name))
    }
}

@Composable
private fun MissingModelCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MozuIcon(R.drawable.ic_download)
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_needs_model),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                )
                Text(
                    text = stringResource(R.string.home_needs_model_detail),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            MozuIcon(R.drawable.ic_chevron_right)
        }
    }
}

@Composable
private fun Memo(
    memo: TextFieldState,
    speech: Speaker.Phase,
    canSpeak: Boolean,
    onSpeak: () -> Unit,
    onStopSpeaking: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column {
            TextField(
                state = memo,
                modifier = Modifier.fillMaxWidth().weight(1f).padding(Spacing.xs),
                textStyle = MaterialTheme.typography.titleLarge,
                placeholder = {
                    Text(
                        text = stringResource(R.string.home_memo_placeholder),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            if (speech == Speaker.Phase.PREPARING) {
                LinearWavyProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.md),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hasText = memo.text.isNotBlank()
                IconButton(onClick = onCopy, enabled = hasText) {
                    MozuIcon(R.drawable.ic_content_copy, stringResource(R.string.action_copy))
                }
                IconButton(onClick = onClear, enabled = memo.text.isNotEmpty()) {
                    MozuIcon(R.drawable.ic_delete, stringResource(R.string.home_clear))
                }
                Spacer(Modifier.weight(1f))
                val speaking = speech != Speaker.Phase.IDLE
                Button(
                    onClick = if (speaking) onStopSpeaking else onSpeak,
                    shapes = ButtonDefaults.shapes(),
                    enabled = speaking || (canSpeak && hasText),
                ) {
                    MozuIcon(
                        if (speaking) R.drawable.ic_stop else R.drawable.ic_volume_up,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(
                        stringResource(if (speaking) R.string.action_stop else R.string.home_speak),
                    )
                }
            }
        }
    }
}

@Composable
private fun MicPanel(
    phase: Dictation.Phase,
    level: StateFlow<Float>,
    enabled: Boolean,
    notice: Notice?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().heightIn(min = StatusMinHeight),
            contentAlignment = Alignment.Center,
        ) {
            when (phase) {
                Dictation.Phase.LISTENING -> Waveform(
                    levels = level,
                    modifier = Modifier.matchParentSize().padding(horizontal = Spacing.xl),
                )
                Dictation.Phase.TRANSCRIBING -> LinearWavyProgressIndicator()
                Dictation.Phase.IDLE -> MicStatus(notice, enabled)
            }
        }
        MicButton(phase, level, enabled, onClick)
    }
}

@Composable
private fun MicStatus(notice: Notice?, enabled: Boolean) {
    Text(
        text = notice?.text?.asString()
            ?: if (enabled) stringResource(R.string.mic_hint) else "",
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        color = if (notice?.isError == true) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** 録音中は形を変え、声の大きさに合わせて後ろの円が広がる。 */
@Composable
private fun MicButton(
    phase: Dictation.Phase,
    level: StateFlow<Float>,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val listening = phase == Dictation.Phase.LISTENING
    val corner by animateIntAsState(
        targetValue = if (listening) 30 else 50,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "corner",
    )
    val shape = RoundedCornerShape(corner)
    Box(Modifier.size(MicAreaSize), contentAlignment = Alignment.Center) {
        if (listening) {
            val currentLevel by level.collectAsStateWithLifecycle()
            val halo by animateFloatAsState(
                targetValue = 1.05f + currentLevel * 0.35f,
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "halo",
            )
            Box(
                Modifier
                    .size(MicSize)
                    .scale(halo)
                    .background(MaterialTheme.colorScheme.primaryContainer, shape),
            )
        }
        FilledIconButton(
            onClick = onClick,
            enabled = enabled && phase != Dictation.Phase.TRANSCRIBING,
            modifier = Modifier.size(MicSize),
            shape = shape,
        ) {
            MozuIcon(
                if (listening) R.drawable.ic_stop else R.drawable.ic_mic,
                stringResource(
                    if (listening) R.string.action_finish_speaking else R.string.action_speak,
                ),
                Modifier.size(MicIconSize),
            )
        }
    }
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

@PreviewLightDark
@Composable
private fun HomeScreenPreview() {
    MozuTheme {
        HomeScreen(
            uiState = HomeUiState(canDictate = true, canSpeak = true),
            memo = rememberTextFieldState("明日の朝、駅前で待ち合わせましょう。"),
            level = MutableStateFlow(0f),
            onOpenModels = {},
            onMicClick = {},
            onSpeak = {},
            onStopSpeaking = {},
            onCopy = {},
            onClear = {},
        )
    }
}
