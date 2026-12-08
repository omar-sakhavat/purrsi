package com.purrsi

import com.purrsi.feature.control.DexMessaging
import com.purrsi.feature.control.DexPhoneControl
import com.purrsi.feature.notifs.DigestItem
import com.purrsi.live.DexLiveCameraActivity
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.live.GeminiRegionCloakEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v14.3.6 — fixes from the 14.3.5 phone log: model quota 429 misread as «search tool», repeated camera command,
 * busy live camera, lost spoken screen answer, «no messages» although messages came today.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1436FixesTest {

    private val modelQuotaBody = """{"error":{"code":429,"message":"You exceeded your current quota, please check your plan and billing details.","status":"RESOURCE_EXHAUSTED",
        "details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaMetric":"generativelanguage.googleapis.com/generate_content_free_tier_requests",
        "quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier","quotaValue":"5"}]},{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"21s"}]}}"""
    private val bareQuotaBody = """{"error":{"code":429,"message":"Resource has been exhausted (e.g. check quota).","status":"RESOURCE_EXHAUSTED"}}"""
    private val groundingBody = """{"error":{"code":429,"message":"Quota exceeded for metric: generativelanguage.googleapis.com/search_grounding_requests, limit: 0","status":"RESOURCE_EXHAUSTED"}}"""

    // ---------- 1) a model's own quota is not the search tool
    @Test fun modelQuota429IsNotTool() {
        val q = GeminiRegionCloakEngine.parseQuotaHint(429, modelQuotaBody)
        assertFalse(GeminiChatClient.isGroundingQuota429(q, modelQuotaBody))
    }

    @Test fun bare429IsNotTool() {
        val q = GeminiRegionCloakEngine.parseQuotaHint(429, bareQuotaBody)
        assertFalse(GeminiChatClient.isGroundingQuota429(q, bareQuotaBody))
    }

    @Test fun grounding429IsTool() {
        val q = GeminiRegionCloakEngine.parseQuotaHint(429, groundingBody)
        assertTrue(GeminiChatClient.isGroundingQuota429(q, groundingBody))
    }

    // ---------- 2) the same camera command twice in a row runs once
    @Test fun repeatWithin4sIsSkipped() {
        assertTrue(DexPhoneControl.isRepeat("CAMERA|PHOTO|0", 10_000L, "CAMERA|PHOTO|0", 11_100L))
        assertFalse(DexPhoneControl.isRepeat("CAMERA|PHOTO|0", 10_000L, "CAMERA|PHOTO|0", 14_100L))
        assertFalse(DexPhoneControl.isRepeat("CAMERA|SELFIE|3", 10_000L, "CAMERA|PHOTO|0", 10_500L))
        assertFalse(DexPhoneControl.isRepeat(null, 0L, "CAMERA|PHOTO|0", 500L))
        assertTrue("CAMERA" in DexPhoneControl.ONCE_CMDS)
        assertFalse("CALL" in DexPhoneControl.ONCE_CMDS) // permission flow re-runs CALL — never swallowed
    }

    // ---------- 3) busy live camera → retried with growing delays
    @Test fun liveCameraRetryDelays() {
        assertEquals(600L, DexLiveCameraActivity.retryDelayMs(1))
        assertEquals(2_400L, DexLiveCameraActivity.retryDelayMs(4))
        assertEquals(2_400L, DexLiveCameraActivity.retryDelayMs(9))
        assertEquals(4, DexLiveCameraActivity.MAX_RETRIES)
    }

    // ---------- 4) a parked spoken answer is only said while fresh
    @Test fun parkedSpeechFreshness() {
        assertTrue(GeminiLiveClient.isFresh(1_000L, 1_000L + 59_000L))
        assertFalse(GeminiLiveClient.isFresh(1_000L, 1_000L + 61_000L))
        assertFalse(GeminiLiveClient.isFresh(5_000L, 1_000L))
    }

    @Test fun noActiveSessionNoSpeech() {
        assertFalse(GeminiLiveClient.sayInActiveSession("این صفحه تنظیمات است."))
    }

    // ---------- 5) «no unread messages» shows today's messages from the summary
    private val tg = "org.telegram.messenger"
    private fun m(title: String, text: String, ts: Long, pkg: String = tg) = DigestItem(pkg, "Telegram", title, text, ts, "$title$ts")

    @Test fun todaysMessagesFromDigest() {
        val day = 1_000_000L
        val items = listOf(
            m("علی", "دیروز", day - 5),
            m("مریم", "سلام کجایی؟", day + 10),
            m("مریم", "سلام کجایی؟", day + 20),
            m("رضا", "فردا میام", day + 30),
            m("Divar", "آگهی", day + 40, pkg = "ir.divar"),
            m("سارا", "", day + 50)
        )
        val out = DexMessaging.todaysFromDigest(items, setOf(tg), day)
        assertEquals(listOf("رضا", "مریم"), out.map { it.title })
    }

    @Test fun todaysMessagesMax5() {
        val items = (1..9).map { m("p$it", "t$it", 100L + it) }
        assertEquals(5, DexMessaging.todaysFromDigest(items, setOf(tg), 0L).size)
        assertEquals("p9", DexMessaging.todaysFromDigest(items, setOf(tg), 0L).first().title)
    }

    // ---- v14.3.6 UI audit ----
    @Test fun timerPayloadNeverMakesOneSecondTimers() {
        val T = com.purrsi.actions.PurrsiActionExecutor
        assertEquals(null, T.timerPayload("00:تایمر"))
        assertEquals(null, T.timerPayload("0"))
        assertEquals(300 to "چای", T.timerPayload("300:چای"))
        assertEquals(150 to "", T.timerPayload("02:30"))
        assertEquals(3600 to "", T.timerPayload("1:00:00"))
        assertEquals(120, T.timerPayload("۲ دقیقه")?.first)
        assertEquals(600, T.timerPayload("10 min")?.first)
        assertEquals(300 to "", T.timerPayload("00:5 دقیقه")?.let { it.first to it.second })
        assertEquals(600 to "", T.timerPayload("600:Purrsi Timer"))
        assertEquals(600 to "", T.timerPayload("600:Label"))
    }

    @Test fun latinDigits() {
        assertEquals("12:30", com.purrsi.ui.DexBidi.toLatinDigits("۱۲:۳۰"))
        assertEquals("45", com.purrsi.ui.DexBidi.toLatinDigits("٤٥"))
    }

    @Test fun skinHeaderShowsBuildVersion() {
        assertEquals("14.3", com.purrsi.ui.skin.dexShortVersion("14.3.6"))
        assertEquals("15", com.purrsi.ui.skin.dexShortVersion("15"))
        assertFalse(com.purrsi.ui.skin.dexShortVersion().contains("13.7"))
    }
}
