package dev.mozu.android.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.system.IntegrationStatus
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.BadgeIcon
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.ListGroupScope
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.actionRow
import dev.mozu.android.ui.theme.MozuTheme

@Composable
fun SystemIntegrationScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val viewModel = viewModel { SystemIntegrationViewModel(container.systemIntegration) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refresh()
        // 拒否を繰り返すと許可の画面が出なくなるため、そのときはアプリの設定を開く
        val canAskAgain =
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        if (!granted && canAskAgain == false) context.openAppSettings()
    }
    RefreshOnResume(viewModel::refresh)

    SystemIntegrationScreen(
        status = uiState,
        onBack = onBack,
        onMicrophoneClick = {
            if (uiState?.microphone == false) {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                context.openAppSettings()
            }
        },
        onKeyboardClick = { context.openFirst(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
        onRecognizerClick = {
            context.openFirst(
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
        },
        onTextToSpeechClick = {
            context.openFirst(
                Intent("com.android.settings.TTS_SETTINGS"),
                Intent(Settings.ACTION_SETTINGS),
            )
        },
    )
}

@Composable
private fun SystemIntegrationScreen(
    status: IntegrationStatus?,
    onBack: () -> Unit,
    onMicrophoneClick: () -> Unit,
    onKeyboardClick: () -> Unit,
    onRecognizerClick: () -> Unit,
    onTextToSpeechClick: () -> Unit,
) {
    AppScreen(title = stringResource(R.string.integration_title), onBack = onBack) {
        val micTitle = stringResource(R.string.integration_mic)
        val micDetail = stringResource(R.string.integration_mic_detail)
        val keyboardTitle = stringResource(R.string.keyboard_title)
        val keyboardDetail = stringResource(R.string.integration_keyboard_detail)
        val recognizerTitle = stringResource(R.string.integration_recognizer)
        val recognizerDetail = stringResource(R.string.integration_recognizer_detail)
        ListGroup(title = stringResource(R.string.integration_input_section)) {
            integrationRow(
                R.drawable.ic_mic,
                micTitle,
                micDetail,
                status?.microphone,
                onMicrophoneClick,
            )
            integrationRow(
                R.drawable.ic_keyboard,
                keyboardTitle,
                keyboardDetail,
                status?.keyboard,
                onKeyboardClick,
            )
            integrationRow(
                R.drawable.ic_graphic_eq,
                recognizerTitle,
                recognizerDetail,
                status?.recognizer,
                onRecognizerClick,
            )
        }

        val ttsTitle = stringResource(R.string.integration_tts)
        val ttsDetail = stringResource(R.string.integration_tts_detail)
        ListGroup(
            title = stringResource(R.string.integration_output_section),
            footer = stringResource(R.string.integration_footer),
        ) {
            integrationRow(
                R.drawable.ic_volume_up,
                ttsTitle,
                ttsDetail,
                status?.textToSpeech,
                onTextToSpeechClick,
            )
        }
    }
}

private fun ListGroupScope.integrationRow(
    @DrawableRes icon: Int,
    title: String,
    supporting: String,
    enabled: Boolean?,
    onClick: () -> Unit,
) = actionRow(
    title = title,
    supporting = supporting,
    leading = {
        if (enabled == true) {
            BadgeIcon(
                icon,
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            BadgeIcon(
                icon,
                MaterialTheme.colorScheme.surfaceContainerHighest,
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    },
    trailing = {
        when (enabled) {
            true -> MozuIcon(
                R.drawable.ic_check_circle,
                stringResource(R.string.integration_enabled),
            )
            false -> Text(
                text = stringResource(R.string.integration_set_up),
                color = MaterialTheme.colorScheme.primary,
            )
            null -> Unit
        }
    },
    onClick = onClick,
)

private fun Context.openAppSettings() = openFirst(
    Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    ),
)

/** 機種によって存在しない設定画面があるため、開けるものを順に試す。 */
private fun Context.openFirst(vararg intents: Intent) {
    for (intent in intents) {
        if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { startActivity(intent) }.isSuccess) return
    }
}

@PreviewLightDark
@Composable
private fun SystemIntegrationScreenPreview() {
    MozuTheme {
        SystemIntegrationScreen(
            status = IntegrationStatus(
                microphone = true,
                keyboard = true,
                textToSpeech = false,
                recognizer = false,
            ),
            onBack = {},
            onMicrophoneClick = {},
            onKeyboardClick = {},
            onRecognizerClick = {},
            onTextToSpeechClick = {},
        )
    }
}
