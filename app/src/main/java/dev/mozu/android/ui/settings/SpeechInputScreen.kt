package dev.mozu.android.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.settings.AsrMode
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.BadgeIcon
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.actionRow
import dev.mozu.android.ui.components.radioRow
import dev.mozu.android.ui.components.sliderRow
import dev.mozu.android.ui.components.switchRow
import dev.mozu.android.ui.theme.MozuTheme
import kotlin.math.roundToInt

internal val AsrMode.label: String
    @Composable get() = stringResource(
        when (this) {
            AsrMode.LOCAL -> R.string.asr_mode_local
            AsrMode.REMOTE_FALLBACK -> R.string.asr_mode_fallback
            AsrMode.REMOTE_ONLY -> R.string.asr_mode_remote
        },
    )

private val AsrMode.detail: String
    @Composable get() = stringResource(
        when (this) {
            AsrMode.LOCAL -> R.string.asr_mode_local_detail
            AsrMode.REMOTE_FALLBACK -> R.string.asr_mode_fallback_detail
            AsrMode.REMOTE_ONLY -> R.string.asr_mode_remote_detail
        },
    )

@Composable
fun SpeechInputScreen(container: AppContainer, onBack: () -> Unit, onOpenServer: () -> Unit) {
    val viewModel = viewModel { SpeechInputViewModel(container.settings) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SpeechInputScreen(
        uiState = uiState,
        onBack = onBack,
        onOpenServer = onOpenServer,
        onModeChange = viewModel::setMode,
        onPauseSecsChange = viewModel::setPauseSecs,
        onAutoStartChange = viewModel::setAutoStart,
        onAutoReturnChange = viewModel::setAutoReturn,
    )
}

@Composable
private fun SpeechInputScreen(
    uiState: SpeechInputUiState,
    onBack: () -> Unit,
    onOpenServer: () -> Unit,
    onModeChange: (AsrMode) -> Unit,
    onPauseSecsChange: (Float) -> Unit,
    onAutoStartChange: (Boolean) -> Unit,
    onAutoReturnChange: (Boolean) -> Unit,
) {
    AppScreen(title = stringResource(R.string.speech_input_title), onBack = onBack) {
        val modes = AsrMode.entries.map { Triple(it, it.label, it.detail) }
        ListGroup(title = stringResource(R.string.asr_mode_title)) {
            modes.forEach { (mode, label, detail) ->
                radioRow(title = label, supporting = detail, selected = uiState.mode == mode) {
                    onModeChange(mode)
                }
            }
        }

        if (uiState.mode != AsrMode.LOCAL) {
            val serverTitle = stringResource(R.string.server_title)
            val notSet = stringResource(R.string.server_not_set)
            ListGroup {
                actionRow(
                    title = serverTitle,
                    supporting = uiState.serverUrl.ifBlank { notSet },
                    needsAttention = uiState.serverUrl.isBlank(),
                    leading = { BadgeIcon(R.drawable.ic_dns) },
                    onClick = onOpenServer,
                )
            }
        }

        val pauseTitle = stringResource(R.string.pause_length)
        val pauseDetail = stringResource(R.string.pause_length_detail)
        val pauseValue = stringResource(R.string.pause_length_value, uiState.pauseSecs)
        ListGroup(title = stringResource(R.string.pause_title)) {
            sliderRow(
                title = pauseTitle,
                supporting = pauseDetail,
                value = uiState.pauseSecs,
                valueLabel = pauseValue,
                range = AppSettings.PAUSE_SECS_RANGE,
                onValueChange = { onPauseSecsChange((it * 10).roundToInt() / 10f) },
            )
        }

        val startTitle = stringResource(R.string.keyboard_auto_start)
        val startDetail = stringResource(R.string.keyboard_auto_start_detail)
        val returnTitle = stringResource(R.string.keyboard_auto_return)
        val returnDetail = stringResource(R.string.keyboard_auto_return_detail)
        ListGroup(title = stringResource(R.string.keyboard_title)) {
            switchRow(
                title = startTitle,
                supporting = startDetail,
                checked = uiState.autoStart,
                onCheckedChange = onAutoStartChange,
            )
            switchRow(
                title = returnTitle,
                supporting = returnDetail,
                checked = uiState.autoReturn,
                onCheckedChange = onAutoReturnChange,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun SpeechInputScreenPreview() {
    MozuTheme {
        SpeechInputScreen(
            uiState = SpeechInputUiState(AsrMode.REMOTE_FALLBACK, "", 1.2f, true, false),
            onBack = {},
            onOpenServer = {},
            onModeChange = {},
            onPauseSecsChange = {},
            onAutoStartChange = {},
            onAutoReturnChange = {},
        )
    }
}
