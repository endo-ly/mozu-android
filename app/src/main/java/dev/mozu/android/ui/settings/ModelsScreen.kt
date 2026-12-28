package dev.mozu.android.ui.settings

import android.net.ConnectivityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.model.DownloadState
import dev.mozu.android.model.ModelKind
import dev.mozu.android.model.ModelSpec
import dev.mozu.android.model.formatGb
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.ListGroupScope
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.listGroupColors
import dev.mozu.android.ui.components.radioRow
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing
import dev.mozu.android.util.ignoreFailure

/** 確認のために開いているダイアログ。 */
private enum class ModelDialog { DOWNLOAD, DELETE }

private class ModelActions(
    val onUse: (ModelSpec) -> Unit,
    val onDownload: (ModelSpec) -> Unit,
    val onCancel: (ModelSpec) -> Unit,
    val onDelete: (ModelSpec) -> Unit,
)

@Composable
fun ModelsScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel = viewModel {
        ModelsViewModel(
            store = container.models,
            downloads = container.downloads,
            settings = container.settings,
            asr = container.asr,
            tts = container.tts,
            engines = container.engines,
        )
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf<ModelDialog?>(null) }
    var dialogModelId by rememberSaveable { mutableStateOf("") }
    fun ask(kind: ModelDialog, spec: ModelSpec) {
        dialogModelId = spec.id
        dialog = kind
    }
    RefreshOnResume(viewModel::refresh)

    ModelsScreen(
        uiState = uiState,
        onBack = onBack,
        actions = ModelActions(
            onUse = viewModel::use,
            onDownload = { ask(ModelDialog.DOWNLOAD, it) },
            onCancel = viewModel::cancelDownload,
            onDelete = { ask(ModelDialog.DELETE, it) },
        ),
    )

    val spec = uiState.models?.firstOrNull { it.spec.id == dialogModelId }?.spec ?: return
    when (dialog) {
        ModelDialog.DOWNLOAD -> DownloadDialog(
            spec = spec,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                viewModel.download(spec)
            },
        )
        ModelDialog.DELETE -> DeleteDialog(
            spec = spec,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                viewModel.delete(spec)
            },
        )
        null -> Unit
    }
}

@Composable
private fun ModelsScreen(uiState: ModelsUiState, onBack: () -> Unit, actions: ModelActions) {
    AppScreen(title = stringResource(R.string.models_title), onBack = onBack) {
        val models = uiState.models ?: return@AppScreen
        val manualDetail = stringResource(R.string.models_manual)
        ModelKind.entries.forEach { kind ->
            ListGroup(
                title = stringResource(
                    if (kind == ModelKind.ASR) R.string.models_asr else R.string.models_tts,
                ),
            ) {
                models.filter { it.spec.kind == kind }.forEach { modelRow(it, actions) }
                if (kind == ModelKind.TTS && uiState.manualTtsModel != null) {
                    radioRow(
                        title = uiState.manualTtsModel,
                        supporting = manualDetail,
                        selected = true,
                    ) { }
                }
            }
        }
    }
}

private fun ListGroupScope.modelRow(model: ModelsUiState.Model, actions: ModelActions) =
    row { shapes ->
        val spec = model.spec
        val download = model.download
        val busy = download is DownloadState.Queued || download is DownloadState.Running
        val supporting: @Composable () -> Unit = {
            when {
                download != null -> DownloadProgress(download)
                model.installed || spec.isDownloadable -> Text(
                    stringResource(
                        R.string.models_summary,
                        spec.description,
                        formatGb(spec.totalBytes),
                    ),
                )
                else -> Text(stringResource(R.string.models_unavailable))
            }
        }
        val trailing: @Composable () -> Unit = {
            when {
                busy -> IconButton(onClick = {
                    actions.onCancel(spec)
                }) {
                    MozuIcon(R.drawable.ic_close, stringResource(R.string.models_cancel_download))
                }
                model.installed -> IconButton(onClick = {
                    actions.onDelete(spec)
                }) { MozuIcon(R.drawable.ic_delete, stringResource(R.string.action_delete)) }
                spec.isDownloadable -> FilledTonalIconButton(onClick = {
                    actions.onDownload(spec)
                }) {
                    MozuIcon(
                        R.drawable.ic_download,
                        stringResource(
                            if (download is DownloadState.Failed) {
                                R.string.action_resume
                            } else {
                                R.string.action_download
                            },
                        ),
                    )
                }
            }
        }
        if (model.installed) {
            SegmentedListItem(
                selected = model.active,
                onClick = { actions.onUse(spec) },
                shapes = shapes,
                colors = listGroupColors(),
                leadingContent = { RadioButton(selected = model.active, onClick = null) },
                supportingContent = supporting,
                trailingContent = trailing,
            ) { Text(spec.name) }
        } else {
            SegmentedListItem(
                shapes = shapes,
                colors = listGroupColors(),
                supportingContent = supporting,
                trailingContent = trailing,
            ) {
                Text(spec.name)
            }
        }
    }

@Composable
private fun DownloadProgress(state: DownloadState) {
    when (state) {
        DownloadState.Queued -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.models_waiting))
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        }
        is DownloadState.Running -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (state.doneBytes >= state.totalBytes) {
                Text(stringResource(R.string.models_verifying))
            } else {
                Row {
                    Text(
                        text = stringResource(
                            R.string.models_progress,
                            formatGb(state.doneBytes),
                            formatGb(state.totalBytes),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(
                            R.string.models_percent,
                            (state.doneBytes * 100 / state.totalBytes).toInt(),
                        ),
                    )
                }
            }
            LinearWavyProgressIndicator(
                progress = { state.doneBytes.toFloat() / state.totalBytes },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is DownloadState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun DownloadDialog(spec: ModelSpec, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val metered =
        remember {
            context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { MozuIcon(R.drawable.ic_download) },
        title = { Text(stringResource(R.string.models_download_title, spec.name)) },
        text = {
            Column {
                Text(stringResource(R.string.models_download_detail, formatGb(spec.totalBytes)))
                if (metered) {
                    Text(
                        text = stringResource(R.string.models_metered),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )
                }
                TextButton(
                    onClick = { ignoreFailure { uriHandler.openUri(spec.sourceUrl) } },
                    contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
                ) { Text(stringResource(R.string.models_license, spec.license)) }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun DeleteDialog(spec: ModelSpec, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { MozuIcon(R.drawable.ic_delete) },
        title = { Text(stringResource(R.string.delete_title, spec.name)) },
        text = {
            Text(
                if (spec.isDownloadable) {
                    stringResource(R.string.models_delete_detail, formatGb(spec.totalBytes))
                } else {
                    stringResource(R.string.models_delete_manual_detail)
                },
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@PreviewLightDark
@Composable
private fun ModelsScreenPreview() {
    val spec = ModelSpec(
        id = "sample",
        kind = ModelKind.TTS,
        backend = "",
        name = "サンプルのモデル",
        description = "日本語専用",
        languages = listOf("ja"),
        license = "MIT",
        sourceUrl = "",
        dir = "",
        files = emptyList(),
    )
    MozuTheme {
        ModelsScreen(
            uiState = ModelsUiState(
                listOf(ModelsUiState.Model(spec, installed = true, active = true)),
            ),
            onBack = {},
            actions = ModelActions({}, {}, {}, {}),
        )
    }
}
