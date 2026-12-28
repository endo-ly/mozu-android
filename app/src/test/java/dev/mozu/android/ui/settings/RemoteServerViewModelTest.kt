package dev.mozu.android.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.mozu.android.MainDispatcherRule
import dev.mozu.android.settings.AppSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteServerViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val settings = AppSettings.open(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun connectionTestUsesTheTrimmedInput() = runTest {
        val viewModel = RemoteServerViewModel(settings) { url, apiKey ->
            Result.success("$url|$apiKey")
        }
        viewModel.setUrl(" https://example.com ")
        viewModel.setApiKey(" key ")

        viewModel.testConnection()

        val state = viewModel.uiState.first { it.test is ConnectionTest.Succeeded }
        assertEquals(ConnectionTest.Succeeded("https://example.com|key"), state.test)
        assertEquals("https://example.com", settings.remoteAsrUrl)
    }

    @Test
    fun editingTheUrlDiscardsThePreviousResult() = runTest {
        val viewModel = RemoteServerViewModel(settings) { _, _ ->
            Result.failure(IllegalStateException("応答エラー"))
        }
        viewModel.setUrl("https://example.com")
        viewModel.testConnection()
        viewModel.uiState.first { it.test is ConnectionTest.Failed }

        viewModel.setUrl("https://example.org")

        assertNull(
            viewModel.uiState.first {
                it.url == "https://example.org" && it.test == null
            }.test,
        )
    }
}
