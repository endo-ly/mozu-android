package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.system.IntegrationStatus
import dev.mozu.android.system.SystemIntegration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SystemIntegrationViewModel(private val integration: SystemIntegration) : ViewModel() {
    private val _uiState = MutableStateFlow<IntegrationStatus?>(null)

    /** 確認が終わるまでは null。 */
    val uiState: StateFlow<IntegrationStatus?> = _uiState.asStateFlow()

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) { _uiState.value = integration.status() }
    }
}
