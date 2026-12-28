package dev.mozu.android.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.R
import dev.mozu.android.asr.RemoteAsrClient
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.ui.components.UiText
import dev.mozu.android.ui.uiStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RemoteServerUiState(
    val url: String,
    val apiKey: String,
    val model: String,
    val timeoutSecs: Int,
    val test: ConnectionTest? = null,
)

sealed interface ConnectionTest {
    data object Running : ConnectionTest
    data class Succeeded(val message: String) : ConnectionTest
    data class Failed(val message: UiText) : ConnectionTest
}

class RemoteServerViewModel(
    private val settings: AppSettings,
    private val testConnection: (url: String, apiKey: String) -> Result<String> =
        RemoteAsrClient::testConnection,
) : ViewModel() {
    private val test = MutableStateFlow<ConnectionTest?>(null)

    val uiState: StateFlow<RemoteServerUiState> = uiStateOf(
        combine(settings.observe { read() }, test) { values, test -> values.copy(test = test) },
        settings.read(),
    )

    private fun AppSettings.read() = RemoteServerUiState(
        url = remoteAsrUrl,
        apiKey = remoteAsrApiKey,
        model = remoteAsrModel,
        timeoutSecs = remoteAsrTimeoutSecs,
    )

    fun setUrl(url: String) {
        settings.remoteAsrUrl = url.trim()
        test.value = null
    }

    fun setApiKey(apiKey: String) {
        settings.remoteAsrApiKey = apiKey.trim()
        test.value = null
    }

    fun setModel(model: String) {
        settings.remoteAsrModel = model.trim()
    }

    fun setTimeoutSecs(seconds: Int) {
        settings.remoteAsrTimeoutSecs = seconds
    }

    fun testConnection() {
        test.value = ConnectionTest.Running
        viewModelScope.launch {
            val url = settings.remoteAsrUrl
            val apiKey = settings.remoteAsrApiKey
            val result = withContext(Dispatchers.IO) { testConnection(url, apiKey) }
            // 確認中に接続先が変わったら、古い結果は出さない
            if (settings.remoteAsrUrl != url || settings.remoteAsrApiKey != apiKey) return@launch
            test.value = result.fold(
                onSuccess = ConnectionTest::Succeeded,
                onFailure = { ConnectionTest.Failed(UiText.of(it, R.string.server_test_failed)) },
            )
        }
    }
}
