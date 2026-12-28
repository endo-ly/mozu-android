package dev.mozu.android.util

/** 失敗しても続行してよい後始末などに使う。 */
inline fun ignoreFailure(block: () -> Unit) {
    try {
        block()
    } catch (_: Exception) {
    }
}
