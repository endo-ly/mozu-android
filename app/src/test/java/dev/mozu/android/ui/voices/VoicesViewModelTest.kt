package dev.mozu.android.ui.voices

import dev.mozu.android.MainDispatcherRule
import dev.mozu.android.TestEnvironment
import dev.mozu.android.tts.VoiceStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoicesViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val environment by lazy { TestEnvironment(tmp.root) }
    private val viewModel by lazy {
        with(environment) { VoicesViewModel(settings, voices, tts, engines) }
    }

    @Test
    fun renamingTheActiveVoiceKeepsItSelected() = runTest {
        val alice = environment.addVoice("alice")
        environment.addVoice("bob")
        viewModel.select(alice)
        viewModel.uiState.first { it.active == alice }

        viewModel.askRename(alice)
        viewModel.rename(alice, "carol")

        val carol = VoiceStore.fileName("carol")
        val state = viewModel.uiState.first { it.active == carol && it.dialog == null }
        assertEquals(listOf(VoiceStore.fileName("bob"), carol), state.voices)
        assertEquals(carol, environment.settings.ttsVoice)
    }

    @Test
    fun failedRenameKeepsTheDialogWithTheReason() = runTest {
        val alice = environment.addVoice("alice")
        environment.addVoice("bob")

        viewModel.askRename(alice)
        viewModel.rename(alice, "bob")

        val state = viewModel.uiState.first { it.dialog?.error != null }
        assertNotNull(state.dialog)
        assertEquals(2, state.voices?.size)
    }

    @Test
    fun deletedVoiceIsReplacedByTheNextOne() = runTest {
        val alice = environment.addVoice("alice")
        val bob = environment.addVoice("bob")
        viewModel.select(alice)

        viewModel.askDelete(alice)
        viewModel.delete(alice)

        val state = viewModel.uiState.first { it.active == bob && it.dialog == null }
        assertEquals(listOf(bob), state.voices)
    }

    @Test
    fun previewSelectsTheVoiceAndUsesTheStyle() = runTest {
        environment.installTtsModel()
        val bob = environment.addVoice("bob")
        viewModel.setInstructions("ゆっくり話す")

        viewModel.togglePreview(bob, "こんにちは")
        viewModel.uiState.first { environment.ttsBackend.requests.isNotEmpty() }

        val request = environment.ttsBackend.requests.single()
        assertEquals(bob, request.voice)
        assertEquals("ゆっくり話す", request.instructions)
        assertEquals("", request.caption)
        assertEquals(bob, environment.settings.ttsVoice)
    }

    @Test
    fun missingModelIsShownAsAnError() = runTest {
        viewModel.togglePreview(VoiceStore.NONE, "こんにちは")

        assertNotNull(viewModel.uiState.first { it.preview.error != null }.preview.error)
        viewModel.stopPreview()
        assertNull(viewModel.uiState.first { it.preview.error == null }.preview.error)
    }
}
