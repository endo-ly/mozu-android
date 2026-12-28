package dev.mozu.android.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.settings.TtsDecoder
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.radioRow
import dev.mozu.android.ui.theme.MozuTheme

internal val TtsDecoder.label: String
    @Composable get() = stringResource(
        when (this) {
            TtsDecoder.FAST_24K -> R.string.decoder_fast
            TtsDecoder.W384_48K -> R.string.decoder_standard
            TtsDecoder.W768_48K -> R.string.decoder_quality
        },
    )

private val TtsDecoder.detail: String
    @Composable get() = stringResource(
        when (this) {
            TtsDecoder.FAST_24K -> R.string.decoder_fast_detail
            TtsDecoder.W384_48K -> R.string.decoder_standard_detail
            TtsDecoder.W768_48K -> R.string.decoder_quality_detail
        },
    )

@Composable
fun SpeechOutputScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel = viewModel { SpeechOutputViewModel(container.settings, container.tts) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RefreshOnResume(viewModel::refresh)
    SpeechOutputScreen(uiState, onBack, viewModel::setDecoder)
}

@Composable
private fun SpeechOutputScreen(
    uiState: SpeechOutputUiState,
    onBack: () -> Unit,
    onDecoderChange: (TtsDecoder) -> Unit,
) {
    AppScreen(title = stringResource(R.string.speech_output_title), onBack = onBack) {
        val missing = stringResource(R.string.decoder_missing)
        val decoders = TtsDecoder.entries.map { Triple(it, it.label, it.detail) }
        ListGroup(footer = stringResource(R.string.speech_output_footer)) {
            decoders.forEach { (decoder, label, detail) ->
                val available = decoder != TtsDecoder.FAST_24K || uiState.hasFastDecoder
                radioRow(
                    title = label,
                    supporting = if (available) detail else missing,
                    selected = uiState.decoder == decoder,
                    enabled = available,
                ) { onDecoderChange(decoder) }
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun SpeechOutputScreenPreview() {
    MozuTheme {
        SpeechOutputScreen(
            uiState = SpeechOutputUiState(TtsDecoder.W384_48K, hasFastDecoder = false),
            onBack = {},
            onDecoderChange = {},
        )
    }
}
