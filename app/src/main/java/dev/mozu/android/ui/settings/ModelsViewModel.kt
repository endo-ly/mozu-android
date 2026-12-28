package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.asr.AsrEngine
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.model.DownloadState
import dev.mozu.android.model.ModelDownloads
import dev.mozu.android.model.ModelKind
import dev.mozu.android.model.ModelSpec
import dev.mozu.android.model.ModelStore
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelsUiState(
    /** 読み込みが終わるまでは null。 */
    val models: List<Model>? = null,
    /** カタログにない、手動で置いたモデルを使っているときのファイル名。 */
    val manualTtsModel: String? = null,
) {
    data class Model(
        val spec: ModelSpec,
        val installed: Boolean,
        val active: Boolean,
        val download: DownloadState? = null,
    )
}

/** モデルの追加、切り替え、削除。 */
class ModelsViewModel(
    private val store: ModelStore,
    private val downloads: ModelDownloads,
    private val settings: AppSettings,
    private val asr: AsrEngine,
    private val tts: TtsEngine,
    private val engines: EngineManager,
) : ViewModel() {
    private val reload = MutableStateFlow(0)

    // 進捗のたびにファイルを調べ直さないよう、増減したときだけ読み込む
    private val installed = combine(
        downloads.states.map { it.keys }.distinctUntilChanged(),
        settings.observe { asrModelId to ttsModelFile },
        reload,
    ) { _, _, _ -> load() }.flowOn(Dispatchers.IO)

    val uiState: StateFlow<ModelsUiState> = uiStateOf(
        combine(installed, downloads.states) { state, downloads ->
            state.copy(models = state.models?.map { it.copy(download = downloads[it.spec.id]) })
        },
        ModelsUiState(),
    )

    private fun load(): ModelsUiState {
        val activeAsr = asr.activeModel()?.id
        val activeTts = tts.activeModel()
        val models = store.catalog.map { spec ->
            ModelsUiState.Model(
                spec = spec,
                installed = store.isInstalled(spec),
                active = when (spec.kind) {
                    ModelKind.ASR -> spec.id == activeAsr
                    ModelKind.TTS -> spec.files.any { it.name == activeTts }
                },
            )
        }
        val isCatalogTts = models.any { it.spec.kind == ModelKind.TTS && it.active }
        return ModelsUiState(models, activeTts.takeUnless { isCatalogTts })
    }

    fun refresh() = reload.update { it + 1 }

    fun use(spec: ModelSpec) = when (spec.kind) {
        ModelKind.ASR -> settings.asrModelId = spec.id
        ModelKind.TTS -> settings.ttsModelFile = spec.fileName("model")
    }

    fun download(spec: ModelSpec) = downloads.start(spec)

    fun cancelDownload(spec: ModelSpec) = downloads.cancel(spec)

    fun delete(spec: ModelSpec) {
        viewModelScope.launch(Dispatchers.IO) {
            when (spec.kind) {
                ModelKind.ASR -> asr.release()
                ModelKind.TTS -> tts.stop()
            }
            store.delete(spec)
            engines.refreshSnapshot()
            refresh()
        }
    }
}
