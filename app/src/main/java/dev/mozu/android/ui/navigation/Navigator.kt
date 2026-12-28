/*
 * Copyright 2025 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0: https://www.apache.org/licenses/LICENSE-2.0
 *
 * Adapted from the official "multiple back stacks" recipe:
 * https://github.com/android/nav3-recipes/tree/main/app/src/main/java/com/example/nav3recipes/multiplestacks
 */
package dev.mozu.android.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavKeySerializer

/** 画面の作り直しやプロセスの終了後も状態が残る [Navigator] を作る。 */
@Composable
fun rememberNavigator(startRoute: NavKey, topLevelRoutes: Set<NavKey>): Navigator {
    val topLevelRoute = rememberSerializable(stateSerializer = NavKeySerializer()) {
        mutableStateOf(startRoute)
    }
    val backStacks = topLevelRoutes.associateWith { rememberNavBackStack(it) }

    return remember(startRoute, topLevelRoutes) { Navigator(startRoute, topLevelRoute, backStacks) }
}

/** タブごとに履歴を持つ。アプリを終えるときは、必ず [startRoute] を経由する。 */
class Navigator(
    private val startRoute: NavKey,
    topLevelRoute: MutableState<NavKey>,
    private val backStacks: Map<NavKey, NavBackStack<NavKey>>,
) {
    var topLevelRoute: NavKey by topLevelRoute
        private set

    /** タブなら切り替え、それ以外は今の画面に重ねて開く。 */
    fun navigate(route: NavKey) {
        if (route in backStacks) {
            topLevelRoute = route
        } else {
            // 遷移中の連打で同じ画面を重ねない
            val stack = backStacks.getValue(topLevelRoute)
            if (stack.last() != route) stack.add(route)
        }
    }

    /** 今の画面を閉じる。タブの最初の画面なら [startRoute] に戻る。 */
    fun goBack() {
        val stack = backStacks.getValue(topLevelRoute)
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        } else {
            topLevelRoute = startRoute
        }
    }

    /** `NavDisplay` に渡す画面。隠れているタブの状態も残すため、すべての履歴を作る。 */
    @Composable
    fun entries(entryProvider: (NavKey) -> NavEntry<NavKey>): List<NavEntry<NavKey>> {
        val entries = backStacks.mapValues { (_, stack) ->
            rememberDecoratedNavEntries(
                backStack = stack,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider,
            )
        }
        return setOf(startRoute, topLevelRoute).flatMap(entries::getValue)
    }
}
