package com.chencohen.ptt.uilab

import androidx.compose.ui.test.assertIsDisplayed
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.chencohen.ptt.talk.live.CallCard.Way
import com.chencohen.ptt.ui.style.LibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The UI lab driven by its test tags on the JVM, no emulator (docs/emulator-driving.md, "Compose UI tests"): the
 * pattern for checking a flow by script instead of tapping and looking. `./gradlew :androidApp:testDebugUnitTest
 * --tests '*UiLabTest*'`. The clock is moved by hand: the lab's rings and glows never stop, so it never idles.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w411dp-h914dp-xxhdpi")
class UiLabTest {
    // Robolectric's own activity (unit tests have no merged manifest for the rule's), found by the empty rule.
    @get:Rule val rule = createEmptyComposeRule()

    private val state = LabState()

    @Before
    fun show() {
        rule.mainClock.autoAdvance = false
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            .setContent { LibraryTheme(dark = false) { UiLab(state) } }
        settle()
    }

    private fun settle(ms: Long = 1_000) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun tap(tag: String) {
        rule.onNodeWithTag(tag, useUnmergedTree = true).performClick()
        settle()
    }

    @Test
    fun opensOnTheCallsChatWithItsWritingRow() {
        assertEquals(LabScreen.CALL_CHAT, state.screen)
        rule.onNodeWithTag("lab-writing", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("lab-writing", useUnmergedTree = true).performTextInput("hi")
        settle()
    }

    @Test
    fun twoHandsFreeAreACallAndHangUpEndsIt() {
        tap("lab-dana-voice")
        assertFalse("one hands-free alone is no call", state.plan().call)
        tap("lab-${LabState.ME}-voice")
        assertTrue(state.plan().call)

        tap("lab-hangup")
        assertEquals(Way.OFF, state.person(LabState.ME).way)
        assertEquals(Way.OFF, state.person("dana").way)
        assertTrue("Hang up shows the call-ended pill", state.ending != null)
    }

    @Test
    fun theirPushOutsideTheAppOpensTheDrawerOnATap() {
        tap("lab-go-outside")
        assertEquals(LabScreen.OUTSIDE, state.screen)
        tap("lab-dana-push")
        tap("lab-pill-tap-dana")
        assertEquals("dana", state.drawer)
        rule.onNodeWithTag("lab-drawer", useUnmergedTree = true).assertExists()
    }
}
