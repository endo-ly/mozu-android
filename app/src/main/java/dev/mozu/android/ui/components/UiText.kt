package dev.mozu.android.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** 画面に出す文言。ViewModel は Context を持たないため、文字列への変換は画面側で行う。 */
sealed interface UiText {
    data class Resource(@param:StringRes val id: Int) : UiText

    /** エンジンやサーバーが返した説明など、リソースにない文言。 */
    data class Raw(val value: String) : UiText

    companion object {
        fun of(error: Throwable, @StringRes fallback: Int): UiText =
            error.message?.let(::Raw) ?: Resource(fallback)
    }
}

@Composable
fun UiText.asString(): String = when (this) {
    is UiText.Resource -> stringResource(id)
    is UiText.Raw -> value
}
