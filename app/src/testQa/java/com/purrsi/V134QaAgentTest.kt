package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.diag.DexQaAgent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v13.4 — on-device QA agent: whitelisted router, secrets never leak, safe defaults. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V134QaAgentTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val realKey = "AIzaSyA1b2C3d4E5f6G7h8I9j0K_LmNoPqRs-TU"

    @Test
    fun agent_isOffByDefault() {
        assertFalse(DexQaAgent.isEnabled(context))
    }

    @Test
    fun router_unknownCommandReturnsHelp_noExecution() = runBlocking {
        val out = DexQaAgent.execute(context, "rm -rf /")
        assertTrue(out.startsWith("unknown command"))
        assertTrue(out.contains("/dex selftest"))
    }

    @Test
    fun info_masksApiKeyEverywhere() {
        PurrsiPreferences.getPrefs(context).edit().putString("gemini_api_key", realKey).commit()
        val out = DexQaAgent.cmdInfo(context)
        assertFalse("raw key leaked", out.contains(realKey))
        assertTrue(out.contains("app"))
    }

    @Test
    fun exitInfo_handlesEmptyHistory() {
        val out = DexQaAgent.cmdExitInfo(context, 5)
        assertTrue(out.isNotBlank())
    }
}
