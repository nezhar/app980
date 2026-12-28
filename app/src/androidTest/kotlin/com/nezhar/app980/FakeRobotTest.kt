package com.nezhar.app980

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.nezhar.app980.robot.Pairing
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Needs tools/fake-robot.mjs running on the emulator's host, see .github/workflows/ci.yml. */
@OptIn(ExperimentalTestApi::class)
class FakeRobotTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun pairAndClean() {
        compose.onNodeWithText("IP address").performTextInput(HOST)
        compose.onNodeWithText("BLID").performTextInput("fake")
        compose.onNodeWithText("Get password from robot").performScrollTo().performClick()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasText("Connect") and androidx.compose.ui.test.isEnabled())
                .fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("pairing")
        compose.onNodeWithText("Connect").performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText("On the dock"), TIMEOUT)
        compose.onNodeWithText("Battery 88%").assertExists()
        compose.onNodeWithText("Save last cleaned room").performScrollTo().performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Hallway"), TIMEOUT)
        screenshot("robot")

        compose.onNodeWithText("Two").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Two") and isSelected(), TIMEOUT)
        compose.onNodeWithText("Edge clean").assertDoesNotExist()
        screenshot("settings")

        compose.onNodeWithText("Save last cleaned room").performScrollTo().performClick()
        compose.onNodeWithText("Name").performTextReplacement("Kitchen")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Kitchen"), TIMEOUT)
        compose.onNodeWithContentDescription("Select Hallway").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Select Kitchen").performScrollTo().performClick()
        compose.onNodeWithText("Clean 2 rooms").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Cleaning"), TIMEOUT)
        compose.onNodeWithText("Stop").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Stopped"), TIMEOUT)

        compose.onNodeWithText("Clean").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Cleaning"), TIMEOUT)
        compose.onNodeWithText("Pause").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Paused"), TIMEOUT)
        compose.onAllNodesWithText("Clean room").onFirst().performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Cleaning"), TIMEOUT)
        compose.onNodeWithText("Dock").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Returning to dock"), TIMEOUT)

        // The robot and its encrypted password survive a restart.
        compose.activityRule.scenario.recreate()
        compose.waitUntilAtLeastOneExists(hasText("Returning to dock"), TIMEOUT)
        assertEquals("secret", RobotStore(compose.activity).robot.value?.password)
    }

    /** Older firmware only offers RSA key exchange. */
    @Test
    fun connectsWithLegacyCiphers() {
        listOf(8884, 8885, 8886).forEach { port ->
            assertEquals("port $port", "secret", Pairing.fetchPassword(HOST, port))
        }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("screencap -p /data/local/tmp/$name.png")
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private companion object {
        const val HOST = "10.0.2.2"
        const val TIMEOUT = 20_000L
    }
}
