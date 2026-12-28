package dev.mozu.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.asString
import dev.mozu.android.ui.components.contentRow
import dev.mozu.android.ui.components.rememberSavedTextFieldState
import dev.mozu.android.ui.components.sliderRow
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing
import kotlin.math.roundToInt

@Composable
fun RemoteServerScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel = viewModel { RemoteServerViewModel(container.settings) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RemoteServerScreen(
        uiState = uiState,
        onBack = onBack,
        onUrlChange = viewModel::setUrl,
        onApiKeyChange = viewModel::setApiKey,
        onModelChange = viewModel::setModel,
        onTimeoutSecsChange = viewModel::setTimeoutSecs,
        onTest = viewModel::testConnection,
    )
}

@Composable
private fun RemoteServerScreen(
    uiState: RemoteServerUiState,
    onBack: () -> Unit,
    onUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onTimeoutSecsChange: (Int) -> Unit,
    onTest: () -> Unit,
) {
    AppScreen(title = stringResource(R.string.server_title), onBack = onBack) {
        ListGroup(
            title = stringResource(R.string.server_section),
            footer = stringResource(R.string.server_footer),
        ) {
            contentRow { ServerFields(uiState, onUrlChange, onApiKeyChange, onModelChange) }
            contentRow { ConnectionTestPanel(uiState, onTest) }
        }

        val timeoutTitle = stringResource(R.string.server_timeout)
        val timeoutDetail = stringResource(R.string.server_timeout_detail)
        val timeoutValue = stringResource(R.string.server_timeout_value, uiState.timeoutSecs)
        ListGroup(title = stringResource(R.string.server_timeout_section)) {
            sliderRow(
                title = timeoutTitle,
                supporting = timeoutDetail,
                value = uiState.timeoutSecs.toFloat(),
                valueLabel = timeoutValue,
                range = 5f..60f,
                steps = 10,
                onValueChange = { onTimeoutSecsChange((it / 5).roundToInt() * 5) },
            )
        }
    }
}

@Composable
private fun ServerFields(
    uiState: RemoteServerUiState,
    onUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        OutlinedTextField(
            state = rememberSavedTextFieldState(uiState.url, onUrlChange),
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.server_url)) },
            placeholder = { Text(stringResource(R.string.server_url_example)) },
            supportingText = if (uiState.url.startsWith("http://")) {
                { Text(stringResource(R.string.server_url_insecure)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            lineLimits = TextFieldLineLimits.SingleLine,
        )
        OutlinedSecureTextField(
            state = rememberSavedTextFieldState(uiState.apiKey, onApiKeyChange),
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.server_api_key)) },
        )
        OutlinedTextField(
            state = rememberSavedTextFieldState(uiState.model, onModelChange),
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.server_model)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

@Composable
private fun ConnectionTestPanel(uiState: RemoteServerUiState, onTest: () -> Unit) {
    val running = uiState.test == ConnectionTest.Running
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        FilledTonalButton(
            onClick = onTest,
            shapes = ButtonDefaults.shapes(),
            enabled = uiState.url.isNotBlank() && !running,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.server_test)) }
        when (val test = uiState.test) {
            ConnectionTest.Running -> LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            is ConnectionTest.Succeeded ->
                Text(test.message, color = MaterialTheme.colorScheme.primary)
            is ConnectionTest.Failed ->
                Text(test.message.asString(), color = MaterialTheme.colorScheme.error)
            null -> Unit
        }
    }
}

@PreviewLightDark
@Composable
private fun RemoteServerScreenPreview() {
    MozuTheme {
        RemoteServerScreen(
            uiState = RemoteServerUiState("http://192.0.2.1:8080", "", "", 20),
            onBack = {},
            onUrlChange = {},
            onApiKeyChange = {},
            onModelChange = {},
            onTimeoutSecsChange = {},
            onTest = {},
        )
    }
}
