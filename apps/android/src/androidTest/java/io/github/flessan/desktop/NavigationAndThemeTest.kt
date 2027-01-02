package io.github.flessan.desktop

import android.content.Context
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
class NavigationAndThemeTest {
    /**
     * Preferences live on the device between tests, so each test starts from the defaults.
     * This runs before the activity launches, which the compose rule does at the start of the test.
     */
    private val clearPreferences = object : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                InstrumentationRegistry.getInstrumentation().targetContext
                    .getSharedPreferences("flessan.preferences.v2", Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
                base.evaluate()
            }
        }
    }

    @get:Rule(order = 0)
    val resetState = clearPreferences

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun openPreferences() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Preferences").assertExists()
    }

    private fun scrollToThemeRow(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo()
    }

    @Test
    fun bottomNavigationUsesVectorIcons() {
        composeRule.onNodeWithTag("nav-icon-repositories", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("nav-icon-github", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("nav-icon-settings", useUnmergedTree = true).assertExists()
    }

    @Test
    fun themeCanSwitchBetweenDarkAndLight() {
        openPreferences()

        composeRule.onNodeWithTag("theme-mode-dark").performClick()
        composeRule.onNodeWithTag("theme-mode-dark").assertIsSelected()

        composeRule.onNodeWithTag("theme-mode-light").performClick()
        composeRule.onNodeWithTag("theme-mode-light").assertIsSelected()
    }

    @Test
    fun themeListScrollsToCustomLastAndEveryNewThemeSelects() {
        openPreferences()

        // Custom is the last row, so it must sit below every built-in theme.
        scrollToThemeRow("theme-mode-custom")
        val custom = composeRule.onNodeWithTag("theme-mode-custom").fetchSemanticsNode().positionInRoot.y
        val highContrast = composeRule.onNodeWithTag("theme-mode-high_contrast").fetchSemanticsNode().positionInRoot.y
        assertTrue("Custom must be below High contrast", custom > highContrast)

        val newThemes = listOf(
            "theme-mode-nord",
            "theme-mode-dracula",
            "theme-mode-solarized_dark",
            "theme-mode-solarized_light",
            "theme-mode-gruvbox_dark",
            "theme-mode-high_contrast",
        )
        newThemes.forEach { tag ->
            scrollToThemeRow(tag)
            composeRule.onNodeWithTag(tag).performClick()
            composeRule.onNodeWithTag(tag).assertIsSelected()
        }
    }

    @Test
    fun customThemeBuilderRendersAndRejectsBadColours() {
        openPreferences()
        scrollToThemeRow("theme-mode-custom")
        composeRule.onNodeWithTag("theme-mode-custom").performClick()
        composeRule.onNodeWithTag("theme-mode-custom").assertIsSelected()

        // The builder lists all five tokens. The default palette is valid, so the preview shows.
        listOf("background", "surface", "text", "primary", "accent").forEach { token ->
            scrollToThemeRow("theme-color-$token")
            composeRule.onNodeWithTag("theme-color-$token").assertExists()
        }
        scrollToThemeRow("theme-custom-preview")
        composeRule.onNodeWithTag("theme-custom-preview").assertExists()
        composeRule.onNodeWithText("Save and use").assertIsEnabled()

        // An invalid colour hides the preview, shows the message, and disables Save.
        scrollToThemeRow("theme-color-background")
        composeRule.onNodeWithTag("theme-color-background").performTextClearance()
        composeRule.onNodeWithTag("theme-color-background").performTextInput("nothex")
        composeRule.onNodeWithText("Use #RRGGBB", substring = true).assertExists()
        composeRule.onNodeWithTag("theme-custom-preview").assertDoesNotExist()
        composeRule.onNodeWithText("Save and use").assertIsNotEnabled()

        // A valid colour brings the preview back, and Save selects Custom.
        composeRule.onNodeWithTag("theme-color-background").performTextClearance()
        composeRule.onNodeWithTag("theme-color-background").performTextInput("#102030")
        scrollToThemeRow("theme-custom-preview")
        composeRule.onNodeWithTag("theme-custom-preview").assertExists()
        composeRule.onNodeWithText("Save and use").performScrollTo().performClick()
        composeRule.onNodeWithTag("theme-mode-custom").assertIsSelected()
    }

    @Test
    fun celebrationAnimationsToggleIsOnByDefaultAndCanBeTurnedOff() {
        openPreferences()

        scrollToThemeRow("celebration-switch")
        composeRule.onNodeWithTag("celebration-switch").assertIsOn()
        composeRule.onNodeWithTag("celebration-switch").performClick()
        composeRule.onNodeWithTag("celebration-switch").assertIsOff()
    }
}
