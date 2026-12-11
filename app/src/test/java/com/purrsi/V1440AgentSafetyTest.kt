package com.purrsi

import com.purrsi.feature.control.DexAgent
import com.purrsi.feature.control.DexRoutines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Regression coverage for the agent's confirmation boundary and completion claims. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1440AgentSafetyTest {

    @Test
    fun phoneAndSmsLinksAreSensitiveButOrdinaryNavigationIsNot() {
        assertTrue(DexAgent.isSensitiveLink("tel:+15551234567"))
        assertTrue(DexAgent.isSensitiveLink("sms:+15551234567"))
        assertTrue(DexAgent.isSensitiveLink("smsto:+15551234567"))
        assertFalse(DexAgent.isSensitiveLink("https://example.com"))
        assertFalse(DexAgent.isSensitiveLink("geo:0,0"))
    }

    @Test
    fun unlabeledAndSensitiveTransitionsAlwaysRequireConfirmation() {
        assertTrue(DexAgent.isSensitive("", false))
        assertTrue(DexAgent.isSensitive("(no label)", false))
        assertTrue(DexAgent.isSensitive("Continue", false))
        assertTrue(DexAgent.isSensitive("Allow", false))
        assertTrue(DexAgent.isSensitive("Install", false))
    }

    @Test
    fun sendingAndDestructiveLabelsRequireConfirmation() {
        listOf("Send", "Delete", "Pay now", "Publish", "Call", "Next", "Subscribe", "Save").forEach {
            assertTrue("$it must be confirmed", DexAgent.isSensitive(it, false))
        }
    }

    @Test
    fun harmlessNavigationCanSkipConfirmationButAiWarningWins() {
        assertFalse(DexAgent.isSensitive("Search", false))
        assertFalse(DexAgent.isSensitive("Settings", false))
        assertTrue(DexAgent.isSensitive("Search", true))
    }

    @Test
    fun routineReplayRequiresExactStoredTargetAndKind() {
        val step = DexRoutines.RStep("type", label = "Message", kind = "edit", vid = "message_input")
        val nodes = listOf(
            DexRoutines.NodeKey("Search", "edit", "search_input"),
            DexRoutines.NodeKey("Message", "button", "send_button"),
            DexRoutines.NodeKey("Message", "edit", "message_input")
        )
        assertEquals(2, DexRoutines.findStepNodeIndex(step, nodes))
        assertEquals(null, DexRoutines.findStepNodeIndex(step, nodes.take(2)))
        assertEquals(null, DexRoutines.findStepNodeIndex(step.copy(label = ""), nodes))
        assertEquals(null, DexRoutines.findStepNodeIndex(step.copy(kind = ""), nodes))
    }

    @Test
    fun routineReplayDoesNotGuessWhenSavedViewIdDisappears() {
        val step = DexRoutines.RStep("type", label = "Message", kind = "edit", vid = "old_message_input")
        val nodes = listOf(
            DexRoutines.NodeKey("Message", "edit", "new_message_input"),
            DexRoutines.NodeKey("Message", "edit", "other_message_input")
        )
        assertEquals(null, DexRoutines.findStepNodeIndex(step, nodes))
        assertEquals(null, DexRoutines.findStepNodeIndex(step.copy(vid = ""), nodes))
    }

    @Test
    fun legacyRoutineReplayRejectsAmbiguousDuplicateTargets() {
        val step = DexRoutines.RStep("tap", label = "Continue", kind = "button")
        val nodes = listOf(
            DexRoutines.NodeKey("Continue", "button", "continue_primary"),
            DexRoutines.NodeKey("Continue", "button", "continue_secondary")
        )
        assertEquals(null, DexRoutines.findStepNodeIndex(step, nodes))
        assertEquals(1, DexRoutines.findStepNodeIndex(step.copy(vid = "continue_secondary"), nodes))
    }

    @Test
    fun routineReplayNeverSubstitutesTheFirstEditField() {
        val step = DexRoutines.RStep("type", label = "Old recipient", kind = "edit")
        val currentScreen = listOf(
            DexRoutines.NodeKey("Search", "edit", "search"),
            DexRoutines.NodeKey("Message", "edit", "message")
        )
        assertEquals(null, DexRoutines.findStepNodeIndex(step, currentScreen))
    }

    @Test
    fun staleAgentRunCannotOwnCurrentRunState() {
        assertFalse(DexAgent.ownsRun(7L, 8L))
        assertTrue(DexAgent.ownsRun(8L, 8L))
    }

    @Test
    fun completionClaimIsRejectedWhenWrongAppIsForeground() {
        assertEquals("wrongapp", DexAgent.verifyDone(0, true, setOf("com.example.target"), "com.android.settings"))
    }

    @Test
    fun completionClaimIsRejectedWhenActionsHadNoVisibleEffect() {
        assertEquals("noeffect", DexAgent.verifyDone(1, false, emptySet(), "com.example.target"))
    }

    @Test
    fun completionCanPassWhenNoActionWasNeededOrScreenChanged() {
        assertEquals("ok", DexAgent.verifyDone(0, false, emptySet(), "com.example.target"))
        assertEquals("ok", DexAgent.verifyDone(2, true, setOf("com.example.target"), "com.example.target"))
    }
}
