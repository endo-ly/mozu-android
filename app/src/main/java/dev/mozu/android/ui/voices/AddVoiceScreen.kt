package dev.mozu.android.ui.voices

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.BadgeIcon
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.ListGroupScope
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.StopOnLeave
import dev.mozu.android.ui.components.Waveform
import dev.mozu.android.ui.components.actionRow
import dev.mozu.android.ui.components.asString
import dev.mozu.android.ui.components.contentRow
import dev.mozu.android.ui.components.listGroupColors
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val WaveformHeight = 40.dp
private val WavMimeTypes = arrayOf("audio/wav", "audio/x-wav", "audio/*")

@Composable
fun AddVoiceScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val viewModel = viewModel {
        AddVoiceViewModel(
            samples = container.voiceSamples(),
            settings = container.settings,
            tts = container.tts,
            engines = container.engines,
        )
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val name = rememberTextFieldState()
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) viewModel.record() else viewModel.onMicDenied() }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.import(uri) }

    StopOnLeave(viewModel::stopRecording)
    BackHandler(enabled = uiState.creating) { }
    LaunchedEffect(uiState.created) { if (uiState.created) onBack() }
    LaunchedEffect(uiState.sample) {
        val sample = uiState.sample
        if (sample is VoiceSample.Imported && name.text.isEmpty()) {
            name.setTextAndPlaceCursorAtEnd(sample.suggestedName)
        }
    }

    AddVoiceScreen(
        uiState = uiState,
        name = name,
        level = viewModel.level,
        onBack = { if (!uiState.creating) onBack() },
        onRecordClick = {
            when {
                uiState.recording -> viewModel.stopRecording()
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED -> viewModel.record()
                else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onPickFile = {
            if (!uiState.recording && !uiState.creating) filePicker.launch(WavMimeTypes)
        },
        onCreate = { viewModel.create(name.text.toString()) },
    )
}

@Composable
private fun AddVoiceScreen(
    uiState: AddVoiceUiState,
    name: TextFieldState,
    level: StateFlow<Float>,
    onBack: () -> Unit,
    onRecordClick: () -> Unit,
    onPickFile: () -> Unit,
    onCreate: () -> Unit,
) {
    AppScreen(
        title = stringResource(R.string.voices_add),
        onBack = onBack,
        bottomBar = {
            CreateBar(
                creating = uiState.creating,
                enabled = uiState.sample != null && !uiState.creating && name.text.isNotEmpty(),
                onCreate = onCreate,
            )
        },
    ) {
        val fileTitle = stringResource(R.string.add_voice_file)
        val fileDetail = stringResource(R.string.add_voice_file_detail)
        ListGroup(
            title = stringResource(R.string.add_voice_sample),
            footer = stringResource(R.string.add_voice_footer),
        ) {
            contentRow { RecordPanel(uiState, level, onRecordClick) }
            actionRow(
                title = fileTitle,
                supporting = fileDetail,
                leading = { MozuIcon(R.drawable.ic_audio_file) },
                onClick = onPickFile,
            )
            uiState.sample?.let { sampleRow(it) }
        }

        ListGroup(title = stringResource(R.string.voice_name)) {
            contentRow { VoiceNameField(name, enabled = !uiState.creating) }
        }

        uiState.error?.let {
            Text(
                text = it.asString(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = Spacing.md),
            )
        }
    }
}

@Composable
private fun CreateBar(creating: Boolean, enabled: Boolean, onCreate: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (creating) {
                Text(
                    text = stringResource(R.string.add_voice_creating),
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
            Button(
                onClick = onCreate,
                shapes = ButtonDefaults.shapes(),
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ButtonDefaults.MediumContainerHeight),
            ) {
                Text(
                    text = stringResource(R.string.add_voice_create),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun RecordPanel(uiState: AddVoiceUiState, level: StateFlow<Float>, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(stringResource(R.string.add_voice_guide))
        Text(
            text = stringResource(R.string.add_voice_script),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (uiState.recording) Waveform(level, Modifier.fillMaxWidth().height(WaveformHeight))
        Button(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            colors = if (uiState.recording) {
                ButtonDefaults.buttonColors()
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
            enabled = !uiState.creating,
            modifier = Modifier.fillMaxWidth(),
        ) {
            MozuIcon(
                if (uiState.recording) R.drawable.ic_stop else R.drawable.ic_mic,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Text(
                text = when {
                    uiState.recording ->
                        stringResource(R.string.add_voice_finish_recording, uiState.recordedSeconds)
                    uiState.sample is VoiceSample.Recorded ->
                        stringResource(R.string.add_voice_record_again)
                    else -> stringResource(R.string.add_voice_record)
                },
                modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
            )
        }
    }
}

private fun ListGroupScope.sampleRow(sample: VoiceSample) = row { shapes ->
    SegmentedListItem(
        shapes = shapes,
        colors = listGroupColors(),
        leadingContent = {
            BadgeIcon(
                R.drawable.ic_check,
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
        supportingContent = { Text(stringResource(R.string.add_voice_uses_sample)) },
    ) {
        Text(
            when (sample) {
                is VoiceSample.Recorded ->
                    stringResource(R.string.add_voice_recorded, sample.seconds)
                is VoiceSample.Imported -> sample.fileName
            },
        )
    }
}

@PreviewLightDark
@Composable
private fun AddVoiceScreenPreview() {
    MozuTheme {
        AddVoiceScreen(
            uiState = AddVoiceUiState(sample = VoiceSample.Recorded(seconds = 8)),
            name = rememberTextFieldState("alice"),
            level = MutableStateFlow(0f),
            onBack = {},
            onRecordClick = {},
            onPickFile = {},
            onCreate = {},
        )
    }
}
