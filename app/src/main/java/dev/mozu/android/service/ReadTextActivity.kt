package dev.mozu.android.service

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AudioPlayback
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.ui.MozuBrandBadge
import dev.mozu.android.ui.MozuModalSheetContainer
import dev.mozu.android.ui.MozuTheme
import dev.mozu.android.ui.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 任意アプリで文字を範囲選択 → 「Mozuで読み上げ」から起動する Material 3 モーダルボトムシート。
 */
class ReadTextActivity : ComponentActivity() {
    private val cancelled = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        EngineManager.init(this)

        val selectedText = intent
            ?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()
            ?.trim()
            .orEmpty()

        if (selectedText.isEmpty()) {
            finish()
            return
        }

        val dynamicColor = MozuPrefs.getDynamicColor(this)

        setContent {
            MozuTheme(useDynamicColor = dynamicColor) {
                var status by remember { mutableStateOf("音声を合成中...") }
                var error by remember { mutableStateOf<String?>(null) }
                var busy by remember { mutableStateOf(true) }

                LaunchedEffect(selectedText) {
                    val res = withContext(Dispatchers.IO) {
                        EngineManager.synthesizePcm16(this@ReadTextActivity, selectedText)
                    }
                    if (cancelled.get()) return@LaunchedEffect

                    res.fold(
                        onSuccess = { tts ->
                            status = "再生中 (${"%.1f".format(tts.durationSec)}s · RTFx ${"%.2f".format(tts.rtfx)})"
                            withContext(Dispatchers.IO) {
                                AudioPlayback.playPcm16Blocking(tts.pcm16, tts.sampleRate)
                            }
                            busy = false
                            if (!cancelled.get()) finish()
                        },
                        onFailure = { e ->
                            busy = false
                            error = e.message ?: "読み上げに失敗しました"
                            status = "エラー"
                        }
                    )
                }

                MozuModalSheetContainer(onDismiss = { stopAndClose() }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MozuBrandBadge(size = 32.dp)
                            Text(
                                "Mozu 読み上げ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        StatusPill(text = status, active = error == null)
                    }

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = selectedText,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }

                    if (busy) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                        )
                    }

                    error?.let {
                        Text(
                            text = it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        onClick = { stopAndClose() }
                    ) {
                        Icon(
                            Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).padding(end = 2.dp)
                        )
                        Text(if (busy) "停止して閉じる" else "閉じる", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    private fun stopAndClose() {
        cancelled.set(true)
        AudioPlayback.stop()
        finish()
    }

    override fun onDestroy() {
        cancelled.set(true)
        AudioPlayback.stop()
        super.onDestroy()
    }
}
