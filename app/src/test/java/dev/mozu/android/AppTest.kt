package dev.mozu.android

import androidx.annotation.StringRes
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class AppTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun screenStateSurvivesTabSwitchesAndRecreation() {
        composeRule.onNode(hasSetTextAction()).performTextInput("買い物メモ")
        onTab(R.string.tab_settings).performClick()
        onText(R.string.memory_title).performScrollTo().performClick()
        onText(R.string.memory_loaded_section).assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()

        onTab(R.string.tab_settings).assertIsSelected()
        onText(R.string.memory_loaded_section).assertIsDisplayed()
        onTab(R.string.tab_home).performClick()
        composeRule.onNodeWithText("買い物メモ").assertIsDisplayed()
    }

    @Test
    fun backReturnsToHomeThenLeavesTheApp() {
        onTab(R.string.tab_settings).performClick()
        onText(R.string.about_title).performScrollTo().performClick()
        onText(R.string.about_source).assertIsDisplayed()

        pressBack()
        onText(R.string.settings_speech).performScrollTo().assertIsDisplayed()
        pressBack()
        onTab(R.string.tab_home).assertIsSelected()
        pressBack()
        assertTrue(composeRule.activity.isFinishing)
    }

    /** 横向きなど高さのない画面でも、メモがマイクに押されて消えないこと。 */
    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    fun memoStaysVisibleInLandscape() {
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("買い物メモ")
        composeRule.onNodeWithText("買い物メモ").assertIsDisplayed()
    }

    @Test
    fun changedSettingIsSavedAndShownInTheSummary() {
        onTab(R.string.tab_settings).performClick()
        onText(R.string.memory_title).performScrollTo().performClick()
        onText(R.string.memory_idle_minutes, 10).performScrollTo().performClick()
        pressBack()

        onText(R.string.settings_memory_release, 10).performScrollTo().assertIsDisplayed()
        assertEquals(10, composeRule.activity.container.settings.idleTimeoutMins)
    }

    private fun onText(@StringRes id: Int, vararg args: Any): SemanticsNodeInteraction =
        composeRule.onNodeWithText(composeRule.activity.getString(id, *args))

    // タブと画面の見出しは同じ文言なので、選択できるほうを選ぶ
    private fun onTab(@StringRes label: Int): SemanticsNodeInteraction =
        composeRule.onNode(hasText(composeRule.activity.getString(label)) and isSelectable())

    private fun pressBack() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }
}
