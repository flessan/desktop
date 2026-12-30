package io.github.flessan.desktop

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationAndThemeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun bottomNavigationUsesVectorIcons() {
        composeRule.onNodeWithTag("nav-icon-repositories", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("nav-icon-github", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("nav-icon-settings", useUnmergedTree = true).assertExists()
    }

    @Test
    fun themeCanSwitchBetweenDarkAndLight() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Preferences").assertExists()

        composeRule.onNodeWithTag("theme-mode-dark").performClick()
        composeRule.onNodeWithTag("theme-mode-dark").assertIsSelected()

        composeRule.onNodeWithTag("theme-mode-light").performClick()
        composeRule.onNodeWithTag("theme-mode-light").assertIsSelected()
    }
}
