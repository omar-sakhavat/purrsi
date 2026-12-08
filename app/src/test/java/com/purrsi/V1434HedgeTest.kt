package com.purrsi

import androidx.test.core.app.ApplicationProvider
import com.purrsi.live.CloakCancelToken
import com.purrsi.live.CloakHttpResponse
import com.purrsi.live.CloakNode
import com.purrsi.live.GeminiRegionCloakEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v14.3.4 — hedged chat requests ("The Tail at Scale"): a stuck model no longer costs minutes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1434HedgeTest {

    private val node = CloakNode("t", "Test", "تست", "https://example.invalid")
    private fun ok(model: String) = Result.success(CloakHttpResponse(200, "{\"m\":\"$model\"}", true, node, 10))
    private fun http(code: Int) = Result.success(CloakHttpResponse(code, "{}", false, node, 10))

    /** Simulates a model that only answers after [ms] (or never, if cancelled first). */
    private fun waitOrCancel(token: CloakCancelToken, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (token.cancelled) return false
            Thread.sleep(10)
        }
        return true
    }

    @Test fun fastPrimaryIsNotHedged() = runBlocking {
        val asked = mutableListOf<String>()
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(
            ApplicationProvider.getApplicationContext(), "k", "gemini-3.8-flash-a", "p", "gemini-3.5-flash-lite-a", "h",
            hedgeAfterMs = 400
        ) { m, _, _ -> synchronized(asked) { asked += m }; Thread.sleep(50); ok(m) }
        assertEquals("gemini-3.8-flash-a", h.model)
        assertFalse(h.hedged)
        assertEquals(listOf("gemini-3.8-flash-a"), asked) // no extra request on a normal turn
    }

    @Test fun stuckPrimaryLosesToFastHedgeAndIsCancelled() = runBlocking {
        val tokens = HashMap<String, CloakCancelToken>()
        val t0 = System.currentTimeMillis()
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(
            ApplicationProvider.getApplicationContext(), "k", "gemini-3.8-flash-b", "p", "gemini-3.5-flash-lite-b", "h",
            hedgeAfterMs = 300
        ) { m, _, tk ->
            synchronized(tokens) { tokens[m] = tk }
            if (m == "gemini-3.8-flash-b") { if (waitOrCancel(tk, 10_000)) ok(m) else Result.failure(IllegalStateException("CANCELLED")) }
            else { Thread.sleep(100); ok(m) }
        }
        val took = System.currentTimeMillis() - t0
        assertEquals("gemini-3.5-flash-lite-b", h.model)
        assertTrue(h.hedged)
        assertTrue("answered in ${took}ms", took < 3_000)
        assertTrue(tokens["gemini-3.8-flash-b"]!!.cancelled)   // the stuck call is stopped
        assertFalse(GeminiRegionCloakEngine.isModelHealthyNow("gemini-3.8-flash-b")) // set back 2 min
    }

    @Test fun primaryWinsWhenItAnswersBeforeTheHedge() = runBlocking {
        val tokens = HashMap<String, CloakCancelToken>()
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(
            ApplicationProvider.getApplicationContext(), "k", "gemini-3.8-flash-c", "p", "gemini-3.5-flash-lite-c", "h",
            hedgeAfterMs = 200
        ) { m, _, tk ->
            synchronized(tokens) { tokens[m] = tk }
            if (m == "gemini-3.8-flash-c") { Thread.sleep(400); ok(m) }
            else { if (waitOrCancel(tk, 10_000)) ok(m) else Result.failure(IllegalStateException("CANCELLED")) }
        }
        assertEquals("gemini-3.8-flash-c", h.model)
        assertTrue(tokens["gemini-3.5-flash-lite-c"]!!.cancelled)
        assertTrue(GeminiRegionCloakEngine.isModelHealthyNow("gemini-3.8-flash-c"))
    }

    @Test fun failedHedgeKeepsWaitingForPrimary() = runBlocking {
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(
            ApplicationProvider.getApplicationContext(), "k", "gemini-3.8-flash-d", "p", "gemini-3.5-flash-lite-d", "h",
            hedgeAfterMs = 200
        ) { m, _, _ -> if (m == "gemini-3.8-flash-d") { Thread.sleep(600); ok(m) } else http(429) }
        assertEquals("gemini-3.8-flash-d", h.model)
        assertTrue(h.result.getOrThrow().isSuccessful)
    }

    @Test fun bothFailedReturnsPrimaryForNormalErrorHandling() = runBlocking {
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(
            ApplicationProvider.getApplicationContext(), "k", "gemini-3.8-flash-e", "p", "gemini-3.5-flash-lite-e", "h",
            hedgeAfterMs = 200
        ) { m, _, _ -> if (m == "gemini-3.8-flash-e") { Thread.sleep(500); http(503) } else http(429) }
        assertEquals("gemini-3.8-flash-e", h.model)
        assertEquals(503, h.result.getOrThrow().httpCode)
    }

    @Test fun hedgeModelChoice() {
        val chain = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemma-4-26b-a4b-it")
        assertEquals("gemini-3.5-flash-lite", GeminiRegionCloakEngine.hedgeModelFor("gemini-3.8-flash", chain) { 100 })
        // no quota left on the first lite → the next one
        assertEquals("gemini-3.1-flash-lite",
            GeminiRegionCloakEngine.hedgeModelFor("gemini-3.8-flash", chain) { if (it == "gemini-3.5-flash-lite") 0 else 100 })
        // a fast model is never hedged (it IS the fast path)
        assertNull(GeminiRegionCloakEngine.hedgeModelFor("gemini-3.5-flash-lite", chain) { 100 })
        // no lite in the chain → no hedge
        assertNull(GeminiRegionCloakEngine.hedgeModelFor("gemini-3.8-flash", listOf("gemini-3.8-flash", "gemma-4-31b-it")) { 100 })
    }
}
