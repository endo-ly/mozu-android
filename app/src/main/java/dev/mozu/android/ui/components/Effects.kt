package dev.mozu.android.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.drop

/** ファイルや OS の設定は変更を通知しないため、画面に戻るたびに読み直す。 */
@Composable
fun RefreshOnResume(refresh: () -> Unit) {
    val currentRefresh by rememberUpdatedState(refresh)
    LifecycleResumeEffect(Unit) {
        currentRefresh()
        onPauseOrDispose { }
    }
}

/** 別の画面へ移ったら止める。画面の回転では止めない。 */
@Composable
fun StopOnLeave(stop: () -> Unit) {
    val activity = LocalActivity.current
    val currentStop by rememberUpdatedState(stop)
    DisposableEffect(Unit) {
        onDispose { if (activity?.isChangingConfigurations != true) currentStop() }
    }
}

/**
 * 入力欄の文字を正とし、変更を onChange に渡す。
 * 保存した値を入力欄へ書き戻すと、日本語の変換中に文字が重複するため、書き戻さない。
 */
@Composable
fun rememberSavedTextFieldState(initialText: String, onChange: (String) -> Unit): TextFieldState {
    val state = rememberTextFieldState(initialText)
    val currentOnChange by rememberUpdatedState(onChange)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.drop(1).collect { currentOnChange(it) }
    }
    return state
}
