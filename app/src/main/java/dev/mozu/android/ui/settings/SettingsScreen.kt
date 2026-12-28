package dev.mozu.android.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import dev.mozu.android.AppContainer
import dev.mozu.android.BuildConfig
import dev.mozu.android.R
import dev.mozu.android.settings.AsrMode
import dev.mozu.android.ui.About
import dev.mozu.android.ui.Memory
import dev.mozu.android.ui.Models
import dev.mozu.android.ui.SpeechInput
import dev.mozu.android.ui.SpeechOutput
import dev.mozu.android.ui.SystemIntegration
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.BadgeIcon
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.actionRow
import dev.mozu.android.ui.components.switchRow
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.supportsDynamicColor

/** 設定の入口。各行に現在の状態を示し、詳しい項目はそれぞれの画面で変える。 */
@Composable
fun SettingsScreen(container: AppContainer, onOpen: (NavKey) -> Unit) {
    val viewModel = viewModel {
        SettingsViewModel(
            settings = container.settings,
            engines = container.engines,
            asr = container.asr,
            tts = container.tts,
            integration = container.systemIntegration,
        )
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RefreshOnResume(viewModel::refresh)
    SettingsScreen(uiState, onOpen, onDynamicColorChange = viewModel::setDynamicColor)
}

@Composable
private fun SettingsScreen(
    uiState: SettingsUiState,
    onOpen: (NavKey) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    AppScreen(title = stringResource(R.string.tab_settings)) {
        SpeechGroup(uiState, onOpen)
        PhoneGroup(uiState, onOpen, onDynamicColorChange)

        val aboutTitle = stringResource(R.string.about_title)
        val version = stringResource(R.string.about_version, BuildConfig.VERSION_NAME)
        ListGroup {
            actionRow(
                title = aboutTitle,
                supporting = version,
                leading = {
                    BadgeIcon(
                        R.drawable.ic_info,
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                },
            ) { onOpen(About) }
        }
    }
}

@Composable
private fun SpeechGroup(uiState: SettingsUiState, onOpen: (NavKey) -> Unit) {
    val status = uiState.status
    val modelsTitle = stringResource(R.string.models_title)
    val modelsSummary = status?.let { modelsSummary(it) }.orEmpty()
    val inputTitle = stringResource(R.string.speech_input_title)
    val inputReady = status?.asrReady != false
    val inputSummary = when {
        inputReady -> stringResource(
            R.string.settings_input_summary,
            uiState.asrMode.label,
            uiState.pauseSecs,
        )
        uiState.asrMode == AsrMode.LOCAL -> stringResource(R.string.settings_input_needs_model)
        else -> stringResource(R.string.settings_input_needs_server)
    }
    val outputTitle = stringResource(R.string.speech_output_title)
    val outputSummary = status?.decoder?.label.orEmpty()

    ListGroup(title = stringResource(R.string.settings_speech)) {
        actionRow(
            title = modelsTitle,
            supporting = modelsSummary,
            leading = { SpeechBadge(R.drawable.ic_download) },
        ) { onOpen(Models) }
        actionRow(
            title = inputTitle,
            supporting = inputSummary,
            needsAttention = !inputReady,
            leading = { SpeechBadge(R.drawable.ic_mic) },
        ) { onOpen(SpeechInput) }
        actionRow(
            title = outputTitle,
            supporting = outputSummary,
            leading = { SpeechBadge(R.drawable.ic_volume_up) },
        ) { onOpen(SpeechOutput) }
    }
}

@Composable
private fun modelsSummary(status: SettingsUiState.Status): String = stringResource(
    when {
        status.hasAsrModel && status.hasTtsModel -> R.string.settings_models_ready
        status.hasTtsModel -> R.string.settings_models_no_asr
        status.hasAsrModel -> R.string.settings_models_no_tts
        else -> R.string.settings_models_none
    },
)

@Composable
private fun SpeechBadge(@DrawableRes icon: Int) = BadgeIcon(
    icon,
    MaterialTheme.colorScheme.primaryContainer,
    MaterialTheme.colorScheme.onPrimaryContainer,
)

@Composable
private fun PhoneGroup(
    uiState: SettingsUiState,
    onOpen: (NavKey) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    val integrationTitle = stringResource(R.string.integration_title)
    val integrationSummary = uiState.status?.integration?.let {
        stringResource(R.string.settings_integration_summary, it.total, it.enabledCount)
    }.orEmpty()
    val memoryTitle = stringResource(R.string.memory_title)
    val memorySummary = if (uiState.idleMins == 0) {
        stringResource(R.string.settings_memory_keep)
    } else {
        stringResource(R.string.settings_memory_release, uiState.idleMins)
    }
    val colorTitle = stringResource(R.string.settings_dynamic_color)
    val colorDetail = stringResource(R.string.settings_dynamic_color_detail)

    ListGroup(title = stringResource(R.string.settings_phone)) {
        actionRow(
            title = integrationTitle,
            supporting = integrationSummary,
            leading = { BadgeIcon(R.drawable.ic_mobile) },
        ) { onOpen(SystemIntegration) }
        actionRow(
            title = memoryTitle,
            supporting = memorySummary,
            leading = { BadgeIcon(R.drawable.ic_memory) },
        ) { onOpen(Memory) }
        if (supportsDynamicColor) {
            switchRow(
                title = colorTitle,
                supporting = colorDetail,
                leading = { BadgeIcon(R.drawable.ic_palette) },
                checked = uiState.dynamicColor,
                onCheckedChange = onDynamicColorChange,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun SettingsScreenPreview() {
    MozuTheme {
        SettingsScreen(
            uiState = SettingsUiState(
                asrMode = AsrMode.LOCAL,
                pauseSecs = 1.2f,
                idleMins = 5,
                dynamicColor = false,
            ),
            onOpen = {},
            onDynamicColorChange = {},
        )
    }
}
