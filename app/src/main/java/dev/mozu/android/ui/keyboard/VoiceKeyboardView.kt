package dev.mozu.android.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import dev.mozu.android.R

/** 音声入力キーボードの見た目。操作はすべて Listener に渡す。 */
@SuppressLint("ViewConstructor")
internal class VoiceKeyboardView(
    context: Context,
    private val colors: ColorScheme,
    private val listener: Listener,
) : LinearLayout(context) {
    interface Listener {
        fun onMic()
        fun onBackspace()
        fun onNewline()
        fun onSend()
        fun onSwitchKeyboard()
        fun onPickKeyboard()
        fun onOpenApp()
    }

    enum class MicState { IDLE, RECORDING, NEEDS_SETUP }

    private val message = TextView(context).apply {
        textSize = 16f
        setTextColor(colors.onSurface.toArgb())
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.START
    }
    private val waveform =
        WaveformView(context, colors.primary.toArgb(), colors.outlineVariant.toArgb())
    private val mic =
        iconButton(
            R.drawable.ic_mic,
            R.string.action_speak,
            colors.primary.toArgb(),
            colors.onPrimary.toArgb(),
            36,
        )
    private var state = MicState.IDLE

    private var repeatCount = 0
    private val repeatBackspace = object : Runnable {
        override fun run() {
            listener.onBackspace()
            repeatCount++
            postDelayed(this, if (repeatCount >= 12) 35L else 55L)
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(colors.surfaceContainer.toArgb())
        setPadding(dp(12), dp(8), dp(12), dp(16))

        val settings = iconButton(
            R.drawable.ic_settings,
            R.string.keyboard_open_app,
            Color.TRANSPARENT,
            colors.onSurfaceVariant.toArgb(),
            24,
        ) { listener.onOpenApp() }
        addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, 0, 0)
                addView(message, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(settings, LayoutParams(dp(48), dp(48)))
            },
        )
        addView(
            waveform,
            LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply {
                setMargins(dp(40), dp(4), dp(40), dp(16))
            },
        )
        addView(keyRow())
    }

    private fun keyRow() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        val keyColor = colors.surfaceContainerHighest.toArgb()
        val keyIcon = colors.onSurface.toArgb()
        val switch =
            iconButton(R.drawable.ic_keyboard, R.string.keyboard_switch, keyColor, keyIcon, 24) {
                listener.onSwitchKeyboard()
            }
        switch.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            listener.onPickKeyboard()
            true
        }
        mic.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (state == MicState.NEEDS_SETUP) listener.onOpenApp() else listener.onMic()
        }
        val newline =
            iconButton(
                R.drawable.ic_keyboard_return,
                R.string.keyboard_newline,
                keyColor,
                keyIcon,
                24,
            ) {
                listener.onNewline()
            }
        val send = iconButton(
            R.drawable.ic_send,
            R.string.keyboard_send,
            colors.secondaryContainer.toArgb(),
            colors.onSecondaryContainer.toArgb(),
            24,
        ) { listener.onSend() }

        fun add(view: View, weight: Float, height: Int) = addView(
            view,
            LayoutParams(0, dp(height), weight).apply {
                setMargins(dp(3), 0, dp(3), 0)
            },
        )
        add(switch, 1f, 56)
        add(newline, 1f, 56)
        add(mic, 1.8f, 72)
        add(backspaceKey(keyColor, keyIcon), 1f, 56)
        add(send, 1f, 56)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun backspaceKey(keyColor: Int, keyIcon: Int): ImageButton =
        iconButton(R.drawable.ic_backspace, R.string.action_delete, keyColor, keyIcon, 24) {
            listener.onBackspace()
        }.apply {
            // 押した瞬間に 1 文字消し、押し続けると連続で消す
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        repeatCount = 0
                        listener.onBackspace()
                        this@VoiceKeyboardView.postDelayed(repeatBackspace, 380L)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        stopRepeating()
                    }
                }
                true
            }
        }

    fun stopRepeating() {
        removeCallbacks(repeatBackspace)
    }

    fun setMessage(text: String) {
        message.text = text
    }

    fun setLevel(level: Float) = waveform.setLevel(level)

    fun setMicState(newState: MicState) {
        if (state == newState) return
        state = newState
        val recording = newState == MicState.RECORDING
        waveform.setActive(recording)
        val (container, content) = if (recording) {
            colors.error to colors.onError
        } else {
            colors.primary to
                colors.onPrimary
        }
        mic.setImageResource(
            when (newState) {
                MicState.IDLE -> R.drawable.ic_mic
                MicState.RECORDING -> R.drawable.ic_stop
                MicState.NEEDS_SETUP -> R.drawable.ic_settings
            },
        )
        mic.imageTintList = ColorStateList.valueOf(content.toArgb())
        mic.background = pill(container.toArgb(), if (recording) 20 else 36)
        mic.contentDescription = context.getString(
            when (newState) {
                MicState.IDLE -> R.string.action_speak
                MicState.RECORDING -> R.string.action_finish_speaking
                MicState.NEEDS_SETUP -> R.string.keyboard_set_up
            },
        )
    }

    private fun iconButton(
        @DrawableRes icon: Int,
        @StringRes description: Int,
        container: Int,
        content: Int,
        iconSize: Int,
        onClick: (() -> Unit)? = null,
    ) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(content)
        scaleType = ImageView.ScaleType.CENTER
        if (iconSize != 24) {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, dp((72 - iconSize) / 2), 0, dp((72 - iconSize) / 2))
        }
        contentDescription = context.getString(description)
        background = pill(container, 28)
        if (onClick != null) {
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    private fun pill(color: Int, radius: Int): Drawable {
        fun shape(fill: Int) = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
        }
        val ripple = ColorStateList.valueOf(colors.onSurface.copy(alpha = 0.12f).toArgb())
        return RippleDrawable(ripple, shape(color), shape(Color.WHITE))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
