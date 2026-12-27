package dev.mozu.android.service

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioRecord
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import dev.mozu.android.MainActivity
import dev.mozu.android.R
import dev.mozu.android.data.MozuPrefs
import dev.mozu.android.engine.AsrEngine
import dev.mozu.android.engine.AudioRecorderFactory
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.engine.VoiceActivityDetector
import dev.mozu.android.engine.WavEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * どこからでも使える Mozu 音声入力キーボード (InputMethodService)。
 * Material 3（Dynamic Color 対応）の UI と無音自動検出（VAD）を備える。
 */
class VoiceImeService : InputMethodService() {
    companion object {
        private const val TAG = "MozuVoiceIme"
        private const val SAMPLE_RATE = VoiceActivityDetector.DEFAULT_SAMPLE_RATE
        private const val CHUNK_SAMPLES = VoiceActivityDetector.DEFAULT_CHUNK_SAMPLES
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val recordExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mozu-ime-record").apply { isDaemon = true }
    }
    private val warmExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mozu-ime-warm").apply { isDaemon = true }
    }

    private val isRecording = AtomicBoolean(false)
    private val stopFlag = AtomicBoolean(false)
    private val flushOnStop = AtomicBoolean(true)
    private val activeRecorder = AtomicReference<AudioRecord?>(null)
    private var backspaceRepeatCount = 0
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            deleteOneCharOrSelection()
            backspaceRepeatCount++
            val nextDelay = if (backspaceRepeatCount >= 12) 35L else 55L
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    private lateinit var palette: ImePalette

    // UI 参照
    private var statusDot: View? = null
    private var statusText: TextView? = null
    private var previewText: TextView? = null
    private var waveformView: ImeWaveformView? = null
    private var micHalo: View? = null
    private var micButton: ImageButton? = null
    private var openAppButton: TextView? = null
    private var haloAnimator: ObjectAnimator? = null

    override fun onCreate() {
        super.onCreate()
        EngineManager.init(this)
    }

    override fun onCreateInputView(): View {
        palette = resolveImePalette(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(16), dp(10), dp(16), dp(14))
        }

        // 1. 上段バー（状態ピル + 設定アイコン）
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(palette.surfaceContainer, dp(50).toFloat())
            setPadding(dp(10), dp(5), dp(12), dp(5))
        }
        val dot = View(this).apply {
            background = roundedDrawable(palette.outlineVariant, dp(4).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(7)
            }
        }
        statusDot = dot
        val status = TextView(this).apply {
            text = "待機中"
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
        }
        statusText = status
        statusPill.addView(dot)
        statusPill.addView(status)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val settingsBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_ime_settings)
            imageTintList = ColorStateList.valueOf(palette.onSurfaceVariant)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "Mozu の設定を開く"
            background = rippleRoundedDrawable(Color.TRANSPARENT, palette.ripple, dp(20).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { openMainApp() }
        }

        topBar.addView(statusPill)
        topBar.addView(spacer)
        topBar.addView(settingsBtn)
        root.addView(topBar)

        // 2. プレビュー / ガイド行
        val preview = TextView(this).apply {
            text = "タップして話しかけてください"
            setTextColor(palette.onSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(4)
            }
        }
        previewText = preview
        root.addView(preview)

        // 3. 波形ビジュアライザ
        val wave = ImeWaveformView(this).apply {
            activeColor = palette.primary
            idleColor = palette.outlineVariant
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(30)
            ).apply {
                marginStart = dp(24)
                marginEnd = dp(24)
                bottomMargin = dp(8)
            }
        }
        waveformView = wave
        root.addView(wave)

        // 4. 中央の円形 Material 3 マイク FAB（録音中パルスハロー付き）
        val micRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14)
            }
        }

        val micContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(82), dp(82))
        }
        val halo = View(this).apply {
            background = roundedDrawable(withAlpha(palette.error, 56), dp(41).toFloat())
            visibility = View.INVISIBLE
            layoutParams = FrameLayout.LayoutParams(dp(78), dp(78), Gravity.CENTER)
        }
        micHalo = halo

        val mic = ImageButton(this).apply {
            setImageResource(R.drawable.ic_ime_mic)
            imageTintList = ColorStateList.valueOf(palette.onPrimary)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "音声入力を開始"
            background = rippleRoundedDrawable(palette.primary, palette.ripple, dp(34).toFloat())
            elevation = dp(3).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (isRecording.get()) {
                    stopRecording(flush = true)
                } else {
                    startRecording()
                }
            }
        }
        micButton = mic
        micContainer.addView(halo)
        micContainer.addView(mic)
        micRow.addView(micContainer)

        val openBtn = TextView(this).apply {
            text = "Mozu を開く"
            setTextColor(palette.onPrimaryContainer)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = rippleRoundedDrawable(palette.primaryContainer, palette.ripple, dp(20).toFloat())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(12)
            }
            setOnClickListener { openMainApp() }
        }
        openAppButton = openBtn
        micRow.addView(openBtn)
        root.addView(micRow)

        // 5. 下部 Material 3 キーバー（ベクターアイコン + リップル）
        root.addView(buildActionBar())
        return root
    }

    private fun buildActionBar(): LinearLayout {
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        fun makeKeyButton(
            iconRes: Int,
            desc: String,
            bgColor: Int,
            tintColor: Int,
            weight: Float = 1f
        ): ImageButton = ImageButton(this).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(tintColor)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = desc
            background = rippleRoundedDrawable(bgColor, palette.ripple, dp(14).toFloat())
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, dp(46), weight).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
        }

        val switchBtn = makeKeyButton(
            iconRes = R.drawable.ic_ime_keyboard,
            desc = "元のキーボードへ戻る（長押しで一覧）",
            bgColor = palette.surfaceContainerHigh,
            tintColor = palette.onSurface
        ).apply {
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                stopRecording(flush = false)
                switchBackToPreviousKeyboard()
            }
            setOnLongClickListener {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                stopRecording(flush = false)
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
                true
            }
        }

        val backspaceBtn = makeKeyButton(
            iconRes = R.drawable.ic_ime_backspace,
            desc = "削除（長押しで連続削除）",
            bgColor = palette.surfaceContainerHigh,
            tintColor = palette.onSurface
        ).apply {
            @SuppressLint("ClickableViewAccessibility")
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        backspaceRepeatCount = 0
                        deleteOneCharOrSelection()
                        mainHandler.removeCallbacks(backspaceRepeatRunnable)
                        mainHandler.postDelayed(backspaceRepeatRunnable, 380L)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        mainHandler.removeCallbacks(backspaceRepeatRunnable)
                        true
                    }
                    else -> false
                }
            }
        }

        val newlineBtn = makeKeyButton(
            iconRes = R.drawable.ic_ime_return,
            desc = "改行",
            bgColor = palette.surfaceContainerHigh,
            tintColor = palette.onSurface
        ).apply {
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                currentInputConnection?.commitText("\n", 1)
            }
        }

        val sendBtn = makeKeyButton(
            iconRes = R.drawable.ic_ime_send,
            desc = "完了・送信",
            bgColor = palette.primaryContainer,
            tintColor = palette.onPrimaryContainer,
            weight = 1.15f
        ).apply {
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                stopRecording(flush = false)
                val handled = sendDefaultEditorAction(true)
                if (!handled) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
            }
        }

        actions.addView(switchBtn)
        actions.addView(backspaceBtn)
        actions.addView(newlineBtn)
        actions.addView(sendBtn)
        return actions
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        EngineManager.touchAsr()

        if (!hasMicPermission()) {
            updateUi(
                status = "マイク権限なし",
                preview = "Mozu を開いてマイクの使用を許可してください",
                showOpenApp = true,
                recording = false
            )
            return
        }
        if (!EngineManager.isAsrAvailable(this)) {
            updateUi(
                status = "音声認識未設定",
                preview = "モデルを配置するかリモート URL を設定してください",
                showOpenApp = true,
                recording = false
            )
            return
        }

        updateUi(showOpenApp = false)
        if (MozuPrefs.getImeAutoStart(this)) {
            startRecording()
        } else {
            warmModelInBackground()
            updateUi(status = "待機中", preview = "マイクをタップして話しかけてください", recording = false)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        stopRecording(flush = false)
        stopHaloAnimation()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        stopRecording(flush = false)
        stopHaloAnimation()
        recordExecutor.shutdownNow()
        warmExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun deleteOneCharOrSelection() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
    }

    private fun switchBackToPreviousKeyboard() {
        val switched = runCatching { switchToPreviousInputMethod() }.getOrDefault(false)
        if (!switched) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }
    }

    private fun warmModelInBackground() {
        if (EngineManager.isRemoteAsrActive(this) || AsrEngine.isLoaded()) return
        runCatching {
            warmExecutor.execute {
                EngineManager.warmAsr(this).onFailure { e ->
                    Log.e(TAG, "モデルウォームアップ失敗", e)
                }
            }
        }
    }

    private fun startRecording() {
        if (!hasMicPermission()) {
            updateUi(status = "マイク権限なし", showOpenApp = true, recording = false)
            return
        }
        if (!EngineManager.isAsrAvailable(this)) {
            updateUi(status = "音声認識未設定", showOpenApp = true, recording = false)
            return
        }
        if (!isRecording.compareAndSet(false, true)) return

        stopFlag.set(false)
        flushOnStop.set(true)
        warmModelInBackground()

        val pauseLimitSamples = (MozuPrefs.getAsrPauseSecs(this) * SAMPLE_RATE).toInt()
        val autoReturn = MozuPrefs.getImeAutoReturn(this)

        val ready = EngineManager.isRemoteAsrActive(this) || AsrEngine.isLoaded()
        updateUi(
            status = if (ready) "聞き取り中" else "準備中 · そのまま話せます",
            preview = "話し終わると自動で入力されます",
            recording = true
        )

        runCatching {
            recordExecutor.execute {
                val recorder = AudioRecorderFactory.createMonoPcm16(
                    context = this@VoiceImeService,
                    sampleRate = SAMPLE_RATE,
                    minChunkSamples = CHUNK_SAMPLES
                )
                if (recorder == null) {
                    isRecording.set(false)
                    updateUi(status = "マイク初期化失敗", recording = false, level = 0f)
                    return@execute
                }

                activeRecorder.set(recorder)
                val vad = VoiceActivityDetector(
                    sampleRate = SAMPLE_RATE,
                    pauseLimitSamples = pauseLimitSamples
                )

                fun transcribeAndCommit(pcm: ShortArray): Boolean {
                    updateUi(status = "変換中...", level = 0f)
                    val res = EngineManager.transcribePcm16(this@VoiceImeService, pcm, SAMPLE_RATE)
                    var committed = false
                    res.fold(
                        onSuccess = { asr ->
                            if (asr != null && asr.text.isNotBlank()) {
                                committed = true
                                mainHandler.post {
                                    currentInputConnection?.commitText(asr.text, 1)
                                }
                                updateUi(
                                    status = if (isRecording.get()) {
                                        "聞き取り中 · ${"%.0f".format(asr.elapsedMs)}ms"
                                    } else {
                                        "完了 · ${"%.0f".format(asr.elapsedMs)}ms"
                                    },
                                    preview = asr.text
                                )
                            } else {
                                updateUi(status = if (isRecording.get()) "聞き取り中" else "待機中")
                            }
                        },
                        onFailure = { e ->
                            Log.e(TAG, "音声認識エラー", e)
                            updateUi(status = "エラー", preview = e.message ?: "認識に失敗しました")
                        }
                    )
                    return committed
                }

                val buffer = ShortArray(CHUNK_SAMPLES)
                try {
                    recorder.startRecording()
                    while (!stopFlag.get()) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read <= 0 || stopFlag.get()) break

                        val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                        val rms = WavEncoder.calculateRms(slice)
                        updateUi(level = (rms * 7.5f).coerceIn(0f, 1f))

                        when (val step = vad.feed(slice, rms)) {
                            VoiceActivityDetector.StepResult.SpeechStarted -> {
                                updateUi(status = "音声を検出中")
                            }
                            is VoiceActivityDetector.StepResult.UtteranceReady -> {
                                val didCommit = transcribeAndCommit(step.pcm)
                                if (didCommit && autoReturn) {
                                    stopFlag.set(true)
                                    flushOnStop.set(false)
                                    mainHandler.post { switchBackToPreviousKeyboard() }
                                    break
                                }
                            }
                            else -> Unit
                        }
                    }
                } finally {
                    activeRecorder.compareAndSet(recorder, null)
                    runCatching { recorder.stop() }
                    recorder.release()

                    if (flushOnStop.get()) {
                        vad.flush()?.let { transcribeAndCommit(it) }
                    } else {
                        vad.reset()
                    }
                    isRecording.set(false)
                    updateUi(recording = false, level = 0f)
                }
            }
        }.onFailure {
            isRecording.set(false)
            updateUi(recording = false, level = 0f)
        }
    }

    private fun stopRecording(flush: Boolean) {
        flushOnStop.set(flush)
        stopFlag.set(true)
        activeRecorder.get()?.let { runCatching { it.stop() } }
        if (!flush) {
            updateUi(status = "待機中", recording = false, level = 0f)
        }
    }

    private fun startHaloAnimation() {
        val halo = micHalo ?: return
        halo.visibility = View.VISIBLE
        if (haloAnimator?.isRunning == true) return
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.92f, 1.14f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.92f, 1.14f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.85f, 0.25f)
        haloAnimator = ObjectAnimator.ofPropertyValuesHolder(halo, scaleX, scaleY, alpha).apply {
            duration = 800L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun stopHaloAnimation() {
        haloAnimator?.cancel()
        haloAnimator = null
        micHalo?.apply {
            visibility = View.INVISIBLE
            scaleX = 1f
            scaleY = 1f
            alpha = 1f
        }
    }

    private fun updateUi(
        status: String? = null,
        preview: String? = null,
        level: Float? = null,
        recording: Boolean? = null,
        showOpenApp: Boolean? = null
    ) {
        mainHandler.post {
            if (!::palette.isInitialized) return@post
            if (status != null) statusText?.text = status
            if (preview != null) previewText?.text = preview
            if (level != null) waveformView?.setLevel(level)
            if (recording != null) {
                waveformView?.setActive(recording)
                statusDot?.background = roundedDrawable(
                    if (recording) palette.error else palette.outlineVariant,
                    dp(4).toFloat()
                )
                micButton?.apply {
                    setImageResource(if (recording) R.drawable.ic_ime_stop else R.drawable.ic_ime_mic)
                    imageTintList = ColorStateList.valueOf(if (recording) palette.onError else palette.onPrimary)
                    contentDescription = if (recording) "録音を停止" else "音声入力を開始"
                    background = rippleRoundedDrawable(
                        if (recording) palette.error else palette.primary,
                        palette.ripple,
                        dp(34).toFloat()
                    )
                }
                if (recording) startHaloAnimation() else stopHaloAnimation()
            }
            if (showOpenApp != null) {
                openAppButton?.visibility = if (showOpenApp) View.VISIBLE else View.GONE
            }
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun roundedDrawable(color: Int, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusPx
        }

    private fun rippleRoundedDrawable(bgColor: Int, rippleColor: Int, radiusPx: Float): Drawable {
        val content = roundedDrawable(bgColor, radiusPx)
        val mask = roundedDrawable(Color.WHITE, radiusPx)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }
}
