package dev.mozu.android.ui.sheet

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mozu.android.R
import dev.mozu.android.container
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.asString
import dev.mozu.android.ui.speech.Speaker
import dev.mozu.android.ui.speech.rememberSpeaker
import dev.mozu.android.ui.theme.MozuTheme

/** 他のアプリで選択した文章を読み上げる（ACTION_PROCESS_TEXT）。 */
class ReadTextActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val text = intent.getCharSequenceExtra(
            Intent.EXTRA_PROCESS_TEXT,
        )?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            finish()
            return
        }
        setContent {
            MozuTheme(container.settings) { ReadSheet(text) }
        }
    }

    @Composable
    private fun ReadSheet(text: String) {
        val speaker = rememberSpeaker(container)
        val state by speaker.state.collectAsStateWithLifecycle()
        LaunchedEffect(text) { speaker.speak(text, onFinished = ::finish) }

        MozuSheet(onClosed = ::finish) {
            Text(
                text = stringResource(
                    when {
                        state.error != null -> R.string.speak_failed
                        state.phase == Speaker.Phase.PLAYING -> R.string.read_playing
                        else -> R.string.read_preparing
                    },
                ),
                style = MaterialTheme.typography.titleLargeEmphasized,
            )
            Text(
                text = state.error?.asString() ?: text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (state.error !=
                    null
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.fillMaxWidth().heightIn(
                    max = 240.dp,
                ).verticalScroll(rememberScrollState()),
            )
            if (state.phase == Speaker.Phase.PREPARING) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
            Button(
                onClick = ::finish,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                MozuIcon(
                    if (state.error != null) R.drawable.ic_close else R.drawable.ic_stop,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Text(
                    text = stringResource(
                        if (state.error !=
                            null
                        ) {
                            R.string.action_close
                        } else {
                            R.string.action_stop
                        },
                    ),
                    modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
                )
            }
        }
    }
}
