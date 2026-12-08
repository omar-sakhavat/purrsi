package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.diag.DexQaAgent
import com.purrsi.diag.DexQaPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Purrsi 1.1 — tests of the test-build-only QA code (compiled only with -PdexQa=true). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class QaOnlyTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun personalPrefsNeverReachTheChannel() {
        val secret = "سلام، فردا ساعت ۵ دکتر"
        for (k in listOf("purr_v9_recent_notifs_json", "purr_v9_latest_notif_alert", "purr_v12_reminder_alert_text", "purr_v8_memories_json", "purr_relay_url", "user_name")) {
            val shown = DexQaAgent.maskPref(k, secret)
            assertFalse("$k leaked: $shown", shown.contains("دکتر"))
        }
        assertEquals("true", DexQaAgent.maskPref("purr_local_first", true))
        assertEquals("<masked 39 chars>", DexQaAgent.maskPref("purr_api_key", "A".repeat(39)))
        assertEquals("gemini-3.5-flash-lite", DexQaAgent.maskPref("purr_chat_model", "gemini-3.5-flash-lite"))
        assertEquals("<200 chars>", DexQaAgent.maskPref("purr_something_long", "x".repeat(200)))
    }

    @Test
    fun relayPathNeverShown() {
        val shown = DexQaAgent.maskUrl("https://purrsi-relay.example.workers.dev/abcdef0123456789secret")
        assertEquals("https://purrsi-relay.example.workers.dev/<22 chars>", shown)
        assertEquals("https://generativelanguage.googleapis.com", DexQaAgent.maskUrl("https://generativelanguage.googleapis.com"))
    }

    @Test
    fun staleActingCommandsAreSkipped() {
        assertTrue(DexQaAgent.isStaleActing("agent clear the box", 3 * 60_000L))
        assertTrue(DexQaAgent.isStaleActing("phonedo home", 10 * 60_000L))
        assertTrue(DexQaAgent.isStaleActing("phonerun replytest", 2 * 60_000L + 1))
        assertFalse(DexQaAgent.isStaleActing("agent clear the box", 60_000L))
        assertFalse(DexQaAgent.isStaleActing("info", 30 * 60_000L))
        assertFalse(DexQaAgent.isStaleActing("selftest", 30 * 60_000L))
    }

    @Test fun testerChannelIsLockedDown() {
        val prov = org.robolectric.Robolectric.buildContentProvider(com.purrsi.diag.DexQaProvider::class.java).create().get()
        val out = prov.call("dex", "info", null).getString("out").orEmpty()
        // official build: no channel at all; test build: an unsigned/unknown caller is refused — never runs the command
        if (!BuildConfig.DEX_QA_ENABLED) assertEquals("not a test build", out) else assertEquals("refused", out)
        // the 3-hour switch is off → even a trusted tester gets nothing
        assertTrue(DexQaAgent.runForTester(ctx, "info").startsWith("test mode is off"))
    }

    @Test fun phoneQaCommands() {
        assertTrue(DexQaAgent.HELP.contains("/dex phone "))
        val test = DexQaPhone.cmdPhoneTest(null)
        assertTrue(test.lines().size == DexQaPhone.PHRASES.size)
        val status = DexQaPhone.cmdPhone(ctx)
        assertTrue(status, status.contains("group VOICE") && status.contains("lock card"))
    }
}
