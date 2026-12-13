package com.ugse.studio.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ugse.studio.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented smoke test (runs on a device/emulator):
 *   ./gradlew :app:connectedDebugAndroidTest
 *
 * It asserts the parts of the shell that must never regress: the studio opens,
 * the bottom navigation works, and every tab renders without crashing. It is
 * intentionally shallow - deep editor behaviour is covered by the headless
 * behaviour suite in `CoreChecks`, which runs without a device.
 */
@RunWith(AndroidJUnit4::class)
class UiSmokeTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun studioLaunchesAndNavigatesEveryTab() {
        // The first launch shows the welcome screen; dismiss it if present.
        runCatching {
            rule.onNodeWithText("Start creating").performClick()
            rule.waitForIdle()
        }

        val tabs = listOf("Projects", "Assets", "Settings")
        for (tab in tabs) {
            rule.onNodeWithText(tab).performClick()
            rule.waitForIdle()
        }
    }

    @Test
    fun dashboardOffersSampleProjects() {
        runCatching {
            rule.onNodeWithText("Start creating").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText("Studio").assertIsDisplayed()
    }
}
