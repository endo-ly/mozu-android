package dev.mozu.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.home.HomeScreen
import dev.mozu.android.ui.navigation.rememberNavigator
import dev.mozu.android.ui.settings.AboutScreen
import dev.mozu.android.ui.settings.LicensesScreen
import dev.mozu.android.ui.settings.MemoryScreen
import dev.mozu.android.ui.settings.ModelsScreen
import dev.mozu.android.ui.settings.RemoteServerScreen
import dev.mozu.android.ui.settings.SettingsScreen
import dev.mozu.android.ui.settings.SpeechInputScreen
import dev.mozu.android.ui.settings.SpeechOutputScreen
import dev.mozu.android.ui.settings.SystemIntegrationScreen
import dev.mozu.android.ui.voices.AddVoiceScreen
import dev.mozu.android.ui.voices.VoicesScreen
import kotlinx.serialization.Serializable

@Serializable
internal data object Home : NavKey

@Serializable
internal data object Voices : NavKey

@Serializable
internal data object AddVoice : NavKey

@Serializable
internal data object Settings : NavKey

@Serializable
internal data object Models : NavKey

@Serializable
internal data object SpeechInput : NavKey

@Serializable
internal data object RemoteServer : NavKey

@Serializable
internal data object SpeechOutput : NavKey

@Serializable
internal data object SystemIntegration : NavKey

@Serializable
internal data object Memory : NavKey

@Serializable
internal data object About : NavKey

@Serializable
internal data object Licenses : NavKey

private class Tab(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
)

private val TOP_LEVEL_TABS = mapOf<NavKey, Tab>(
    Home to Tab(R.string.tab_home, R.drawable.ic_home, R.drawable.ic_home_filled),
    Voices to Tab(
        R.string.tab_voices,
        R.drawable.ic_record_voice_over,
        R.drawable.ic_record_voice_over_filled,
    ),
    Settings to Tab(R.string.tab_settings, R.drawable.ic_settings, R.drawable.ic_settings_filled),
)

// Navigation 3 の既定は 700 ミリ秒で、もたついて見える
private const val TRANSITION_MILLIS = 300

// 入力中だけタブを隠すための isImeVisible に、安定版の代替がない。
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App(container: AppContainer) {
    val navigator = rememberNavigator(startRoute = Home, topLevelRoutes = TOP_LEVEL_TABS.keys)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        bottomBar = {
            if (!WindowInsets.isImeVisible) {
                ShortNavigationBar {
                    TOP_LEVEL_TABS.forEach { (route, tab) ->
                        val selected = route == navigator.topLevelRoute
                        ShortNavigationBarItem(
                            selected = selected,
                            onClick = { navigator.navigate(route) },
                            icon = { MozuIcon(if (selected) tab.selectedIcon else tab.icon) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
        // 残りの余白は各画面が扱う
        contentWindowInsets = WindowInsets(),
    ) { innerPadding ->
        val back = navigator::goBack
        NavDisplay(
            entries = navigator.entries(
                entryProvider {
                    entry<Home> {
                        HomeScreen(container, onOpenModels = { navigator.navigate(Models) })
                    }
                    entry<Voices> {
                        VoicesScreen(
                            container = container,
                            onAddVoice = { navigator.navigate(AddVoice) },
                            onOpenModels = { navigator.navigate(Models) },
                        )
                    }
                    entry<AddVoice> { AddVoiceScreen(container, back) }
                    entry<Settings> { SettingsScreen(container, onOpen = navigator::navigate) }
                    entry<Models> { ModelsScreen(container, back) }
                    entry<SpeechInput> {
                        SpeechInputScreen(
                            container = container,
                            onBack = back,
                            onOpenServer = { navigator.navigate(RemoteServer) },
                        )
                    }
                    entry<RemoteServer> { RemoteServerScreen(container, back) }
                    entry<SpeechOutput> { SpeechOutputScreen(container, back) }
                    entry<SystemIntegration> { SystemIntegrationScreen(container, back) }
                    entry<Memory> { MemoryScreen(container, back) }
                    entry<About> {
                        AboutScreen(back, onOpenLicenses = { navigator.navigate(Licenses) })
                    }
                    entry<Licenses> { LicensesScreen(back) }
                },
            ),
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            transitionSpec = { crossfade() },
            popTransitionSpec = { crossfade() },
            onBack = back,
        )
    }
}

private fun crossfade(): ContentTransform =
    fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS))
