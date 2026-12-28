package dev.mozu.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mozu.android.settings.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** 画面が見えている間だけ flow を集める画面状態を作る。 */
internal fun <T> ViewModel.uiStateOf(flow: Flow<T>, initial: T): StateFlow<T> =
    flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

/** 設定の値だけからできている画面状態を作る。 */
internal fun <T> ViewModel.uiStateOf(
    settings: AppSettings,
    read: AppSettings.() -> T,
): StateFlow<T> = uiStateOf(settings.observe(read), settings.read())
