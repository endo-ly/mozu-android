package dev.mozu.android.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.flow.StateFlow

/** 音量に合わせて動く波形。音量の変化で画面全体を作り直さないよう、StateFlow のまま受け取る。 */
@Composable
fun Waveform(
    levels: StateFlow<Float>,
    modifier: Modifier = Modifier,
    barCount: Int = 21,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val level by levels.collectAsStateWithLifecycle()
    val smoothLevel = animateFloatAsState(level, tween(100), label = "level")
    val phase = rememberInfiniteTransition(label = "wave").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "phase",
    )
    Canvas(modifier) {
        val pitch = size.width / barCount
        val barWidth = pitch * 0.5f
        val center = (barCount - 1) / 2f
        for (i in 0 until barCount) {
            val envelope = 1f - abs(i - center) / (center + 1f)
            val ripple = 0.6f + 0.4f * sin(phase.value + i * 0.9f)
            val height = (size.height * (0.12f + smoothLevel.value * envelope * ripple)).coerceIn(
                barWidth,
                size.height,
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(i * pitch + (pitch - barWidth) / 2f, (size.height - height) / 2f),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}
