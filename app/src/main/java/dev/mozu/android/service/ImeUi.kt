package dev.mozu.android.service

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.View
import androidx.core.content.ContextCompat
import dev.mozu.android.data.MozuPrefs
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal data class ImePalette(
    val surface: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val error: Int,
    val onError: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outlineVariant: Int,
    val ripple: Int
)

internal fun resolveImePalette(context: Context): ImePalette {
    val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val dynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MozuPrefs.getDynamicColor(context)

    if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        fun sysColor(id: Int) = ContextCompat.getColor(context, id)
        return if (dark) {
            ImePalette(
                surface = sysColor(android.R.color.system_neutral1_900),
                surfaceContainer = sysColor(android.R.color.system_neutral1_800),
                surfaceContainerHigh = sysColor(android.R.color.system_neutral2_700),
                primary = sysColor(android.R.color.system_accent1_200),
                onPrimary = sysColor(android.R.color.system_accent1_800),
                primaryContainer = sysColor(android.R.color.system_accent1_700),
                onPrimaryContainer = sysColor(android.R.color.system_accent1_100),
                error = Color.parseColor("#FFB4AB"),
                onError = Color.parseColor("#690005"),
                onSurface = sysColor(android.R.color.system_neutral1_100),
                onSurfaceVariant = sysColor(android.R.color.system_neutral2_300),
                outlineVariant = sysColor(android.R.color.system_neutral2_600),
                ripple = Color.argb(40, 255, 255, 255)
            )
        } else {
            ImePalette(
                surface = sysColor(android.R.color.system_neutral1_50),
                surfaceContainer = sysColor(android.R.color.system_neutral1_100),
                surfaceContainerHigh = sysColor(android.R.color.system_neutral2_100),
                primary = sysColor(android.R.color.system_accent1_600),
                onPrimary = Color.WHITE,
                primaryContainer = sysColor(android.R.color.system_accent1_100),
                onPrimaryContainer = sysColor(android.R.color.system_accent1_900),
                error = Color.parseColor("#BA1A1A"),
                onError = Color.WHITE,
                onSurface = sysColor(android.R.color.system_neutral1_900),
                onSurfaceVariant = sysColor(android.R.color.system_neutral2_600),
                outlineVariant = sysColor(android.R.color.system_neutral2_300),
                ripple = Color.argb(32, 0, 0, 0)
            )
        }
    }

    return if (dark) {
        ImePalette(
            surface = Color.parseColor("#111417"),
            surfaceContainer = Color.parseColor("#1C2024"),
            surfaceContainerHigh = Color.parseColor("#272C31"),
            primary = Color.parseColor("#5CD4EC"),
            onPrimary = Color.parseColor("#003640"),
            primaryContainer = Color.parseColor("#004E5C"),
            onPrimaryContainer = Color.parseColor("#B4ECFA"),
            error = Color.parseColor("#FFB4AB"),
            onError = Color.parseColor("#690005"),
            onSurface = Color.parseColor("#E3E8EC"),
            onSurfaceVariant = Color.parseColor("#9BA5AF"),
            outlineVariant = Color.parseColor("#3B4249"),
            ripple = Color.argb(40, 255, 255, 255)
        )
    } else {
        ImePalette(
            surface = Color.parseColor("#F6F8FA"),
            surfaceContainer = Color.parseColor("#ECF0F3"),
            surfaceContainerHigh = Color.parseColor("#E2E8ED"),
            primary = Color.parseColor("#006879"),
            onPrimary = Color.WHITE,
            primaryContainer = Color.parseColor("#B4ECFA"),
            onPrimaryContainer = Color.parseColor("#001F26"),
            error = Color.parseColor("#BA1A1A"),
            onError = Color.WHITE,
            onSurface = Color.parseColor("#171C20"),
            onSurfaceVariant = Color.parseColor("#525E68"),
            outlineVariant = Color.parseColor("#C2CCD4"),
            ripple = Color.argb(28, 0, 0, 0)
        )
    }
}

/**
 * Material 3 スタイルの滑らかな音声波形ビジュアライザ（IME 用カスタム View）。
 */
internal class ImeWaveformView(context: Context) : View(context) {
    var activeColor: Int = Color.parseColor("#006879")
    var idleColor: Int = Color.parseColor("#C2CCD4")

    private val barCount = 15
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var active = false
    private var targetLevel = 0f
    private var smoothLevel = 0f
    private var phase = 0f

    private val animator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
        duration = 950L
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            phase = it.animatedValue as Float
            smoothLevel += (targetLevel - smoothLevel) * 0.35f
            invalidate()
        }
    }

    fun setActive(isActive: Boolean) {
        if (active == isActive) return
        active = isActive
        if (isActive) {
            if (!animator.isRunning) animator.start()
        } else {
            animator.cancel()
            targetLevel = 0f
            smoothLevel = 0f
            invalidate()
        }
    }

    fun setLevel(level: Float) {
        targetLevel = level.coerceIn(0f, 1f)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barW = (w / (barCount * 2.2f)).coerceIn(6f, 14f)
        val gap = (w - barW * barCount) / (barCount - 1).coerceAtLeast(1)
        val maxH = h * 0.92f
        val minH = h * 0.16f
        val center = (barCount - 1) / 2f

        paint.color = if (active) activeColor else idleColor
        for (i in 0 until barCount) {
            val dist = 1f - (abs(i - center) / (center + 0.5f))
            val energy = if (active) {
                val ripple = ((sin(phase + i * 0.65f) + 1f) * 0.5f)
                val amp = (0.20f + smoothLevel * 0.80f) * (0.42f + dist * 0.58f)
                (amp * (0.55f + ripple * 0.45f)).coerceIn(0f, 1f)
            } else {
                0f
            }
            val barH = minH + (maxH - minH) * energy
            val left = i * (barW + gap)
            val top = (h - barH) / 2f
            rect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint)
        }
    }
}
