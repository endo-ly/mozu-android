package dev.mozu.android.service

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import dev.mozu.android.MainActivity
import dev.mozu.android.R
import dev.mozu.android.audio.UtteranceRecorder
import dev.mozu.android.container
import dev.mozu.android.engine.EngineManager
import dev.mozu.android.settings.AppSettings
import dev.mozu.android.ui.keyboard.VoiceKeyboardView
import dev.mozu.android.ui.keyboard.VoiceKeyboardView.MicState
import dev.mozu.android.ui.theme.colorScheme
import java.util.concurrent.Executors

/** どのアプリの入力欄でも使える音声入力キーボード。 */
class VoiceImeService :
    InputMethodService(),
    VoiceKeyboardView.Listener {
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 中止した録音の変換が終わるのを待たずに、次の録音を始められるようにする。 */
    private val recordExecutor = Executors.newCachedThreadPool { Thread(it, "mozu-ime-record") }
    private val warmExecutor = Executors.newSingleThreadExecutor { Thread(it, "mozu-ime-warm") }

    private val settings: AppSettings by lazy { container.settings }
    private val engines: EngineManager by lazy { container.engines }

    private var keyboard: VoiceKeyboardView? = null

    /** 録音中または変換中の処理。メインスレッドだけで触る。 */
    private var recorder: UtteranceRecorder? = null

    override fun onCreateInputView(): View =
        VoiceKeyboardView(this, colorScheme(this, settings.dynamicColor), this).also {
            keyboard = it
        }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        engines.touchAsr()
        if (!checkReady()) return
        if (settings.keyboardAutoStart) {
            startRecording()
        } else if (recorder == null) {
            warmUp()
            show(getString(R.string.mic_hint), MicState.IDLE)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboard?.stopRepeating()
        cancelRecording()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        recorder?.cancel()
        recordExecutor.shutdownNow()
        warmExecutor.shutdownNow()
        super.onDestroy()
    }

    // キー操作

    override fun onMic() {
        if (recorder != null) {
            recorder?.stop()
        } else if (checkReady()) {
            startRecording()
        }
    }

    override fun onBackspace() {
        val connection = currentInputConnection ?: return
        if (connection.getSelectedText(0).isNullOrEmpty()) {
            // 絵文字などを途中で切らないよう、コードポイント単位で消す
            connection.deleteSurroundingTextInCodePoints(1, 0)
        } else {
            connection.commitText("", 1)
        }
    }

    override fun onNewline() {
        currentInputConnection?.commitText("\n", 1)
    }

    override fun onSend() {
        cancelRecording()
        if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    override fun onSwitchKeyboard() {
        cancelRecording()
        switchBack()
    }

    override fun onPickKeyboard() {
        cancelRecording()
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    override fun onOpenApp() {
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun switchBack() {
        if (!switchToPreviousInputMethod()) onPickKeyboard()
    }

    // 録音と変換

    private fun checkReady(): Boolean {
        val problem = when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED -> getString(R.string.keyboard_needs_mic)
            !engines.isAsrAvailable() -> getString(R.string.keyboard_needs_model)
            else -> return true
        }
        show(problem, MicState.NEEDS_SETUP)
        return false
    }

    private fun warmUp() {
        warmExecutor.execute {
            engines.warmAsr().onFailure { Log.e(TAG, "モデルを読み込めませんでした", it) }
        }
    }

    private fun startRecording() {
        if (recorder != null) return
        val current = container.utteranceRecorder()
        recorder = current
        val returnAfterInput = settings.keyboardAutoReturn
        warmUp()
        show(getString(R.string.speak_now), MicState.RECORDING)

        recordExecutor.execute {
            var lastMessage: String? = null
            var committed = false
            val end = current.record(
                onLevel = { rms ->
                    mainHandler.post { keyboard?.setLevel(UtteranceRecorder.displayLevel(rms)) }
                },
            ) { pcm ->
                postIfCurrent(current) { keyboard?.setMessage(getString(R.string.transcribing)) }
                val result = engines.transcribePcm16(pcm, UtteranceRecorder.SAMPLE_RATE)
                val text = result.getOrNull()?.text.orEmpty()
                result.onFailure { Log.e(TAG, "文字起こしに失敗しました", it) }
                val message =
                    result.exceptionOrNull()?.let {
                        it.message
                            ?: getString(R.string.transcribe_failed)
                    }
                        ?: text.ifBlank { getString(R.string.no_speech) }
                lastMessage = message
                if (current.isCancelled) return@record false
                if (text.isNotBlank()) committed = true
                postIfCurrent(current) {
                    if (text.isNotBlank()) currentInputConnection?.commitText(text, 1)
                    keyboard?.setMessage(message)
                }
                text.isBlank() || !returnAfterInput
            }
            postIfCurrent(current) {
                recorder = null
                show(
                    if (end == UtteranceRecorder.End.MIC_UNAVAILABLE) {
                        getString(R.string.mic_unavailable)
                    } else {
                        lastMessage ?: getString(R.string.mic_hint)
                    },
                    MicState.IDLE,
                )
                if (returnAfterInput && committed) switchBack()
            }
        }
    }

    /** 中止済みの録音から遅れて届いた結果で、画面や入力欄を書き換えないようにする。 */
    private fun postIfCurrent(expected: UtteranceRecorder, block: () -> Unit) {
        mainHandler.post { if (recorder === expected) block() }
    }

    private fun cancelRecording() {
        recorder?.cancel() ?: return
        recorder = null
        show(getString(R.string.mic_hint), MicState.IDLE)
    }

    private fun show(message: String, state: MicState) {
        keyboard?.setMessage(message)
        keyboard?.setMicState(state)
        if (state != MicState.RECORDING) keyboard?.setLevel(0f)
    }

    private companion object {
        const val TAG = "MozuVoiceIme"
    }
}
