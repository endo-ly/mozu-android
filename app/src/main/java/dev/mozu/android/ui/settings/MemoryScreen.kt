package dev.mozu.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.contentRow
import dev.mozu.android.ui.components.radioRow
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing

private val IDLE_MINUTES = listOf(1, 3, 5, 10, 0)

@Composable
fun MemoryScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel = viewModel { MemoryViewModel(container.settings, container.engines) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RefreshOnResume(viewModel::refresh)
    MemoryScreen(uiState, onBack, viewModel::setIdleMins, viewModel::releaseAll)
}

@Composable
private fun MemoryScreen(
    uiState: MemoryUiState,
    onBack: () -> Unit,
    onIdleMinsChange: (Int) -> Unit,
    onReleaseAll: () -> Unit,
) {
    AppScreen(title = stringResource(R.string.memory_title), onBack = onBack) {
        ListGroup(
            title = stringResource(R.string.memory_loaded_section),
            footer = stringResource(R.string.memory_footer),
        ) {
            contentRow { LoadedRow(stringResource(R.string.models_asr), uiState.asrLoaded) }
            contentRow { LoadedRow(stringResource(R.string.models_tts), uiState.ttsLoaded) }
            contentRow {
                FilledTonalButton(
                    onClick = onReleaseAll,
                    shapes = ButtonDefaults.shapes(),
                    enabled = uiState.asrLoaded || uiState.ttsLoaded,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.memory_release)) }
            }
        }

        val options = IDLE_MINUTES.map {
            it to if (it == 0) {
                stringResource(R.string.memory_idle_never)
            } else {
                stringResource(R.string.memory_idle_minutes, it)
            }
        }
        ListGroup(title = stringResource(R.string.memory_idle_section)) {
            options.forEach { (minutes, label) ->
                radioRow(title = label, selected = uiState.idleMins == minutes) {
                    onIdleMinsChange(minutes)
                }
            }
        }
    }
}

@Composable
private fun LoadedRow(title: String, loaded: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, modifier = Modifier.weight(1f))
        Text(
            text = stringResource(if (loaded) R.string.memory_loaded else R.string.memory_unused),
            color = if (loaded) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@PreviewLightDark
@Composable
private fun MemoryScreenPreview() {
    MozuTheme { MemoryScreen(MemoryUiState(idleMins = 5, asrLoaded = true), {}, {}, {}) }
}
