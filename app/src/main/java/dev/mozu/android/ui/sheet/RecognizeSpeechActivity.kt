package dev.mozu.android.ui.sheet

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mozu.android.R
import dev.mozu.android.container
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.UiText
import dev.mozu.android.ui.components.Waveform
import dev.mozu.android.ui.components.asString
import dev.mozu.android.ui.speech.Dictation
import dev.mozu.android.ui.speech.rememberDictation
import dev.mozu.android.ui.theme.MozuTheme

/** 他のアプリから ACTION_RECOGNIZE_SPEECH で呼ばれ、1 つの発話を文字にして返す。 */
class RecognizeSpeechActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)
        val prompt = intent.getStringExtra(RecognizerIntent.EXTRA_PROMPT)?.takeIf {
            it.isNotBlank()
        }
        setContent {
            MozuTheme(container.settings) {
                SpeechSheet(prompt ?: stringResource(R.string.speak_now))
            }
        }
    }

    private fun finishWith(text: String) {
        setResult(
            RESULT_OK,
            Intent()
                .putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text))
                .putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(1.0f)),
        )
        finish()
    }

    @Composable
    private fun SpeechSheet(prompt: String) {
        val dictation = rememberDictation(container)
        val phase by dictation.phase.collectAsStateWithLifecycle()
        var error by remember { mutableStateOf<UiText?>(null) }

        val micPermission =
            rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted ->
                when {
                    !granted -> error = UiText.Resource(R.string.mic_denied)
                    !container.engines.isAsrAvailable() ->
                        error =
                            UiText.Resource(R.string.recognize_needs_model)
                    else -> dictation.start { outcome ->
                        when (outcome) {
                            is Dictation.Outcome.Text -> finishWith(outcome.text)
                            Dictation.Outcome.NoSpeech -> finish()
                            is Dictation.Outcome.Failed -> error = outcome.message
                        }
                    }
                }
            }
        // 許可済みなら、画面を出さずにすぐ結果が返る
        LaunchedEffect(Unit) { micPermission.launch(Manifest.permission.RECORD_AUDIO) }

        MozuSheet(onClosed = ::finish) {
            Text(
                text = error?.asString()
                    ?: if (phase ==
                        Dictation.Phase.TRANSCRIBING
                    ) {
                        stringResource(R.string.transcribing)
                    } else {
                        prompt
                    },
                style = MaterialTheme.typography.titleLargeEmphasized,
                textAlign = TextAlign.Center,
                color = if (error !=
                    null
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            if (error == null) {
                Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                    if (phase == Dictation.Phase.TRANSCRIBING) {
                        LinearWavyProgressIndicator()
                    } else {
                        Waveform(dictation.level, Modifier.fillMaxSize())
                    }
                }
                FilledIconButton(
                    onClick = dictation::stop,
                    enabled = phase == Dictation.Phase.LISTENING,
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.size(80.dp),
                ) {
                    MozuIcon(
                        R.drawable.ic_stop,
                        stringResource(R.string.action_finish_speaking),
                        Modifier.size(36.dp),
                    )
                }
            }
        }
    }
}
