package dev.mozu.android.ui.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 音量に合わせて動く波形。
 */
@SuppressLint("ViewConstructor")
internal class WaveformView(
    context: Context,
    private val activeColor: Int,
    private val idleColor: Int,
) : View(context) {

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
