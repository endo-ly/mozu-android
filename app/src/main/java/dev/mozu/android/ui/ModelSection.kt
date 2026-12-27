package dev.mozu.android.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AsrEngine
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.TtsEngine
import dev.mozu.android.model.DownloadState
import dev.mozu.android.model.ModelCatalog
import dev.mozu.android.model.ModelDownloads
import dev.mozu.android.model.ModelKind
import dev.mozu.android.model.ModelSpec
import dev.mozu.android.model.ModelStore
import dev.mozu.android.model.formatGb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ModelRowState(val spec: ModelSpec, val installed: Boolean, val active: Boolean)

/** モデルのダウンロード、切り替え、削除。 */
@Composable
fun ModelSection(onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloads by ModelDownloads.states.collectAsStateWithLifecycle()

    var rows by remember { mutableStateOf<List<ModelRowState>>(emptyList()) }
    var manualTtsModel by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var downloadTarget by remember { mutableStateOf<ModelSpec?>(null) }
    var deleteTarget by remember { mutableStateOf<ModelSpec?>(null) }

    LaunchedEffect(downloads.keys, reloadKey) {
        withContext(Dispatchers.IO) {
            val activeAsr = AsrEngine.activeModel(context)?.id
            val activeTts = TtsEngine.resolveModelName(context)
            val loaded = ModelCatalog.models(context).map { spec ->
                ModelRowState(
                    spec = spec,
                    installed = ModelStore.isInstalled(context, spec),
                    active = when (spec.kind) {
                        ModelKind.ASR -> spec.id == activeAsr
                        ModelKind.TTS -> spec.files.any { it.name == activeTts }
                    }
                )
            }
            val manual = activeTts?.takeIf { loaded.none { r -> r.spec.kind == ModelKind.TTS && r.active } }
            withContext(Dispatchers.Main) {
                rows = loaded
                manualTtsModel = manual
                onChanged()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("モデル")
        MozuCard(verticalSpacing = 14.dp) {
            ModelKind.entries.forEachIndexed { index, kind ->
                if (index > 0) MozuDivider()
                Text(
                    text = if (kind == ModelKind.ASR) "音声認識" else "音声合成",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                rows.filter { it.spec.kind == kind }.forEach { row ->
                    ModelRow(
                        row = row,
                        download = downloads[row.spec.id],
                        onDownload = { downloadTarget = row.spec },
                        onCancel = { ModelDownloads.cancel(row.spec) },
                        onDelete = { deleteTarget = row.spec },
                        onUse = {
                            when (kind) {
                                ModelKind.ASR -> MozuPrefs.setAsrModel(context, row.spec.id)
                                ModelKind.TTS -> MozuPrefs.setTtsModel(context, row.spec.fileName("model"))
                            }
                            reloadKey++
                        }
                    )
                }
                if (kind == ModelKind.TTS) {
                    manualTtsModel?.let {
                        Text("手動配置: $it（使用中）", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    downloadTarget?.let { spec ->
        DownloadDialog(
            spec = spec,
            onDismiss = { downloadTarget = null },
            onConfirm = {
                downloadTarget = null
                ModelDownloads.start(context, spec)
            }
        )
    }

    deleteTarget?.let { spec ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("モデルを削除") },
            text = {
                Text(
                    if (spec.isDownloadable) {
                        "「${spec.name}」を端末から削除します。もう一度使うにはダウンロードが必要です。"
                    } else {
                        "「${spec.name}」を端末から削除します。アプリからは再取得できず、手動での配置が必要です。"
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    deleteTarget = null
                    scope.launch(Dispatchers.IO) {
                        when (spec.kind) {
                            ModelKind.ASR -> AsrEngine.release()
                            ModelKind.TTS -> TtsEngine.stop()
                        }
                        ModelStore.delete(ModelStore.root(context), spec)
                        EngineManager.refreshSnapshot()
                        withContext(Dispatchers.Main) { reloadKey++ }
                    }
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("キャンセル") } }
        )
    }
}

@Composable
private fun ModelRow(
    row: ModelRowState,
    download: DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onUse: () -> Unit
) {
    val spec = row.spec
    val busy = download is DownloadState.Queued || download is DownloadState.Running
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(spec.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = "${spec.description} · ${formatGb(spec.totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when {
                busy -> TextButton(onClick = onCancel) { Text("中止") }
                !row.installed && !spec.isDownloadable -> StatusPill(text = "公開準備中", active = false)
                !row.installed -> TextButton(onClick = onDownload) {
                    Text(if (download is DownloadState.Failed) "再開" else "ダウンロード")
                }
                row.active -> StatusPill(text = "使用中", active = true)
                else -> TextButton(onClick = onUse) { Text("使う") }
            }
            if (row.installed && !busy) TextButton(onClick = onDelete) { Text("削除") }
        }
        when (download) {
            is DownloadState.Queued -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            is DownloadState.Running -> {
                LinearProgressIndicator(
                    progress = { download.doneBytes.toFloat() / download.totalBytes },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (download.doneBytes >= download.totalBytes) {
                        "ファイルを確認しています"
                    } else {
                        "${formatGb(download.doneBytes)} / ${formatGb(download.totalBytes)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            is DownloadState.Failed -> Text(
                text = download.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            null -> Unit
        }
    }
}

@Composable
private fun DownloadDialog(spec: ModelSpec, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val metered = remember {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${formatGb(spec.totalBytes)} を Hugging Face からダウンロードします。")
                if (metered) {
                    Text("モバイル通信など、従量制の回線に接続中です。", color = MaterialTheme.colorScheme.error)
                }
                Text("ライセンス: ${spec.license}", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { runCatching { uriHandler.openUri(spec.sourceUrl) } }) {
                    Text("モデルの説明を開く")
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text("ダウンロード") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } }
    )
}
