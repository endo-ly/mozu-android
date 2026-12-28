package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import dev.mozu.android.asr.AsrEngine
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.settings.AsrMode
import dev.mozu.android.settings.TtsDecoder
import dev.mozu.android.system.IntegrationStatus
import dev.mozu.android.system.SystemIntegration
import dev.mozu.android.tts.TtsEngine
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update

data class SettingsUiState(
    val asrMode: AsrMode,
    val pauseSecs: Float,
    val idleMins: Int,
    val dynamicColor: Boolean,
    /** ファイルや OS の状態。確認が終わるまでは null。 */
    val status: Status? = null,
) {
    data class Status(
        val asrReady: Boolean,
        val hasAsrModel: Boolean,
        val hasTtsModel: Boolean,
        val decoder: TtsDecoder,
        val integration: IntegrationStatus,
    )
}

class SettingsViewModel(
    private val settings: AppSettings,
    private val engines: EngineManager,
    private val asr: AsrEngine,
    private val tts: TtsEngine,
    private val integration: SystemIntegration,
) : ViewModel() {
    private val reload = MutableStateFlow(0)
    private val values = settings.observe { read() }

    private val status = combine(values, reload) { _, _ ->
        SettingsUiState.Status(
            asrReady = engines.isAsrAvailable(),
            hasAsrModel = asr.isModelAvailable(),
            hasTtsModel = tts.isModelAvailable(),
            decoder = tts.effectiveDecoder(),
            integration = integration.status(),
        )
    }.flowOn(Dispatchers.IO)

    val uiState: StateFlow<SettingsUiState> = uiStateOf(
        combine(values, status) { values, status -> values.copy(status = status) },
        settings.read(),
    )

    private fun AppSettings.read() =
        SettingsUiState(asrMode, asrPauseSecs, idleTimeoutMins, dynamicColor)

    fun refresh() = reload.update { it + 1 }

    fun setDynamicColor(enabled: Boolean) {
        settings.dynamicColor = enabled
    }
}
