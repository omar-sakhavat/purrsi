package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexSecretBox
import com.purrsi.data.DexKeyGuard
import com.purrsi.live.GeminiRegionCloakEngine
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/**
 * Regression guards for bugs reproduced on the GitHub-hosted Android emulators (v13.3.0):
 *  - CRASH  (API 30): IllegalArgumentException "Unexpected char 0x634 in x-goog-api-key" from OkHttp.
 *  - HTTP 429 on every chat message: Search grounding is not on the free tier; quota bodies were not parsed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V133StabilityFixesTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun installDeterministicSecretKey() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
    }

    @After
    fun clearSecretKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    private val realKey = "AIzaSyA1b2C3d4E5f6G7h8I9j0K_LmNoPqRs-TU"

    @Test
    fun keyGuard_stripsInvisibleBidiMarksAndSpaces() {
        val pasted = "\u200F\u202B " + realKey + " \u200E\u200C\n"
        assertEquals(realKey, DexKeyGuard.sanitize(pasted))
        assertFalse(DexKeyGuard.isForeignText(pasted))
    }

    @Test
    fun keyGuard_detectsPastedSentenceAsForeign() {
        val sentence = "شارژ باتری الان 100 درصد است."
        assertTrue(DexKeyGuard.isForeignText(sentence))
        assertEquals("", DexKeyGuard.cleanStored(sentence))
    }

    @Test
    fun keyGuard_mapsPersianDigits() {
        assertEquals("AIza123", DexKeyGuard.sanitize("AIza۱۲۳"))
    }

    @Test
    fun keyGuard_outputIsAlwaysAcceptedByOkHttpHeader() {
        val nasty = listOf(
            "شارژ باتری الان 100 درصد است.",
            "\u200F$realKey\u200F",
            "«$realKey»",
            "\"$realKey\"\r\n",
            "AIza\u00A0Sy\u2028XX"
        )
        nasty.forEach { raw ->
            // Must never throw IllegalArgumentException (the v13.2 crash)
            Request.Builder().url("https://example.com/").header("x-goog-api-key", DexKeyGuard.sanitize(raw)).build()
        }
    }

    @Test
    fun preferences_neverReturnCorruptKey() {
        PurrsiPreferences.setApiKey(context, "شارژ باتری الان 100 درصد است.")
        assertEquals("", PurrsiPreferences.getApiKey(context))
        PurrsiPreferences.setApiKey(context, "\u200F $realKey \u200E")
        assertEquals(realKey, PurrsiPreferences.getApiKey(context))
    }

    @Test
    fun quota_parsesPerDayFreeTier() {
        val body = """
            {"error":{"code":429,"message":"You exceeded your current quota.","status":"RESOURCE_EXHAUSTED",
             "details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[
               {"quotaMetric":"generativelanguage.googleapis.com/generate_content_free_tier_requests",
                "quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier","quotaValue":"20"}]},
              {"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"37s"}]}}
        """.trimIndent()
        val h = GeminiRegionCloakEngine.parseQuotaHint(429, body)
        assertNotNull(h)
        assertTrue(h!!.perDay)
        assertFalse(h.groundingRelated)
        assertEquals("QUOTA_DAY", GeminiRegionCloakEngine.quotaFailureReason(h))
        assertNotNull(GeminiRegionCloakEngine.friendlyQuotaMessage("QUOTA_DAY", true))
    }

    @Test
    fun quota_parsesPerMinuteWithRetryDelay() {
        val body = """
            {"error":{"code":429,"status":"RESOURCE_EXHAUSTED","message":"quota",
             "details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[
               {"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier","quotaValue":"10"}]},
              {"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"7.5s"}]}}
        """.trimIndent()
        val h = GeminiRegionCloakEngine.parseQuotaHint(429, body)!!
        assertFalse(h.perDay)
        assertEquals(7500L, h.retryAfterMs)
        assertEquals("QUOTA_MIN:7", GeminiRegionCloakEngine.quotaFailureReason(h))
    }

    @Test
    fun quota_detectsGroundingNotInFreeTier() {
        val body = """
            {"error":{"code":429,"status":"RESOURCE_EXHAUSTED",
             "message":"Quota exceeded for metric: generativelanguage.googleapis.com/search_grounding_free_tier, limit: 0",
             "details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[
               {"quotaId":"SearchGroundingRequestsPerDay-FreeTier","quotaValue":"0"}]}]}}
        """.trimIndent()
        val h = GeminiRegionCloakEngine.parseQuotaHint(429, body)!!
        assertTrue(h.groundingRelated)
        assertTrue(h.limitZero)
    }

    @Test
    fun grounding_blockIsPerKeyAndExpires() {
        PurrsiPreferences.setGroundingBlockedForKey(context, realKey, 60_000L)
        assertTrue(PurrsiPreferences.isGroundingBlockedForKey(context, realKey))
        assertFalse(PurrsiPreferences.isGroundingBlockedForKey(context, "AIzaSyDIFFERENTkeyDIFFERENTkey0000000"))
        PurrsiPreferences.setGroundingBlockedForKey(context, realKey, -1L)
        assertFalse(PurrsiPreferences.isGroundingBlockedForKey(context, realKey))
    }

    @Test
    fun modelChain_freeTierLiteModelsFirst_deprecatedDropped() {
        val chain = GeminiRegionCloakEngine.defaultMultimodalModelChain
        assertEquals("gemini-3.5-flash-lite", chain[0])
        assertEquals("gemini-3.1-flash-lite", chain[1])
        assertFalse(chain.contains("gemini-3.5-flash"))
    }

    @Test
    fun modelChain_skipsModelsLockedUntilDailyReset() {
        GeminiRegionCloakEngine.markModelTemporarilyUnavailable("gemini-3.5-flash-lite", 6 * 3_600_000L)
        try {
            val chain = GeminiRegionCloakEngine.buildSmartModelChain(context, realKey, null)
            assertFalse(chain.contains("gemini-3.5-flash-lite"))
            assertTrue(chain.isNotEmpty())
        } finally {
            GeminiRegionCloakEngine.markModelTemporarilyUnavailable("gemini-3.5-flash-lite", -1L)
        }
    }
}
