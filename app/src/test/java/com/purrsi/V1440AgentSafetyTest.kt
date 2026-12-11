package com.purrsi

import com.purrsi.feature.control.DexAgent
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
