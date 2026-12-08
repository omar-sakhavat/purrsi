package com.purrsi

import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.control.DexShareWhy
import com.purrsi.live.DexWebSearch
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.LocalIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v14.3.3 — voice web search tool, "why not direct" share reasons, logged failures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1433VoiceWebTest {

    private val ok = DexShareWhy.Facts(app = "telegram", isSelf = false, tgInstalled = true, tgXOnly = false, waInstalled = true,
        contactsPerm = true, tgSynced = true, tgHasPerson = true, waHasPerson = true)

    @Test fun toolDeclaredOnceWithQuery() {
        val d = DexWebSearch.toolDeclaration()
        assertEquals("look_up_web", d.getString("name"))
        assertEquals("query", d.getJSONObject("parameters").getJSONArray("required").getString(0))
        // the live tool list itself does not already contain it (added by the Live client) and keeps search_web
        val names = PurrsiActionExecutor.buildLiveToolDeclarations().getJSONObject(0).getJSONArray("functionDeclarations")
            .let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("name") } }
        assertFalse("look_up_web" in names)
        assertTrue("search_web" in names)
    }

    @Test fun toolResponseCarriesSnippetsAndSites() {
        val r = DexWebSearch.Result(listOf(
            DexWebSearch.Hit("Gold price today", "https://www.example.com/gold", "x".repeat(900)),
            DexWebSearch.Hit("Rates", "https://news.example.org/a", "short")
        ), ms = 900)
        val o = DexWebSearch.toolResponse(r, fa = true)
        val res = o.getJSONArray("results")
        assertEquals(2, res.length())
        assertEquals("example.com", res.getJSONObject(0).getString("site"))
        assertEquals(450, res.getJSONObject(0).getString("snippet").length)
        assertTrue(o.getString("instructions").contains("Persian"))
        assertTrue(DexWebSearch.statusLine(r, true).contains("example.com"))
    }

    @Test fun toolResponseOnFailureTellsModelToHedge() {
        assertTrue(DexWebSearch.toolResponse(null, false).getString("error").contains("paused"))
        val e = DexWebSearch.toolResponse(DexWebSearch.Result(emptyList(), error = "timeout"), false)
        assertTrue(e.getString("error").contains("timeout"))
        assertFalse(e.has("results"))
    }

    @Test fun invalidTavilyKeyIsActionableAndDoesNotSpendQuota() {
        val failed = DexWebSearch.Result(emptyList(), error = "invalid key")
        assertTrue(DexWebSearch.toolResponse(failed, false).getString("error").contains("replace it in Purrsi Settings"))
        assertTrue(DexWebSearch.statusLine(failed, true).contains("تنظیمات"))
        assertTrue(DexWebSearch.countsTowardMonthlyUsage(200))
        assertTrue(DexWebSearch.countsTowardMonthlyUsage(204))
        assertFalse(DexWebSearch.countsTowardMonthlyUsage(401))
        assertFalse(DexWebSearch.countsTowardMonthlyUsage(403))
        assertFalse(DexWebSearch.countsTowardMonthlyUsage(429))
        assertFalse(DexWebSearch.countsTowardMonthlyUsage(503))
    }

    @Test fun shareReasons() {
        assertNull(DexShareWhy.reason(ok, true))
        assertTrue(DexShareWhy.reason(ok.copy(contactsPerm = false), false)!!.contains("Contacts"))
        assertTrue(DexShareWhy.reason(ok.copy(tgInstalled = false, tgXOnly = true), false)!!.contains("Telegram X"))
        assertTrue(DexShareWhy.reason(ok.copy(tgInstalled = false), false)!!.contains("isn't installed"))
        assertTrue(DexShareWhy.reason(ok.copy(tgSynced = false), true)!!.contains("همگام"))
        assertTrue(DexShareWhy.reason(ok.copy(isSelf = true, tgHasPerson = false), false)!!.contains("own"))
        assertTrue(DexShareWhy.reason(ok.copy(tgHasPerson = false), false)!!.contains("synced contacts"))
        assertTrue(DexShareWhy.reason(ok.copy(app = "whatsapp", waInstalled = false), false)!!.contains("WhatsApp"))
        assertTrue(DexShareWhy.reason(ok.copy(app = "whatsapp", waHasPerson = false), false)!!.contains("number"))
        assertTrue(DexShareWhy.reason(ok.copy(app = "", tgHasPerson = false, waHasPerson = false), false)!!.contains("Telegram or WhatsApp"))
        assertNotNull(DexShareWhy.topPeerNote(true))
    }

    @Test fun slowCooldownEscalatesOnlyWhenRepeated() {
        val E = com.purrsi.live.GeminiRegionCloakEngine
        val t = 1_000_000_000L
        assertEquals(E.SLOW_MODEL_FIRST_COOLDOWN_MS, E.slowCooldownFor("esc-model", t))
        assertEquals(E.SLOW_MODEL_COOLDOWN_MS, E.slowCooldownFor("esc-model", t + 5 * 60_000L))
        // a timeout long after the last one counts as a first one again
        assertEquals(E.SLOW_MODEL_FIRST_COOLDOWN_MS, E.slowCooldownFor("esc-model", t + 60 * 60_000L))
    }

    @Test fun slowModelTimeoutSkipsModelNotNodes() {
        val E = com.purrsi.live.GeminiRegionCloakEngine
        val gen = "/v1beta/models/gemini-3.8-flash:generateContent"
        assertTrue(E.isSlowModelTimeout(java.net.SocketTimeoutException("timeout"), 42_000, gen))
        assertFalse(E.isSlowModelTimeout(java.net.SocketTimeoutException("connect timed out"), 42_000, gen))
        assertFalse(E.isSlowModelTimeout(java.net.SocketTimeoutException("timeout"), 5_000, gen))
        assertFalse(E.isSlowModelTimeout(java.io.IOException("reset"), 42_000, gen))
        assertFalse(E.isSlowModelTimeout(java.net.SocketTimeoutException("timeout"), 42_000, "/v1beta/models?pageSize=1"))
        // a long "slow" cooldown is not shortened by a later 45 s mark
        E.markModelTemporarilyUnavailable("test-model-x", E.SLOW_MODEL_COOLDOWN_MS)
        E.markModelTemporarilyUnavailable("test-model-x", 45_000L)
        assertTrue(E.cooldownRemainingMs("test-model-x") > 5 * 60_000L)
    }

    @Test fun appTagNamesTelegramWebBuild() {
        assertEquals("telegram", com.purrsi.feature.control.DexAgentFast.appTag("org.telegram.messenger.web"))
        assertEquals("whatsapp", com.purrsi.feature.control.DexAgentFast.appTag("com.whatsapp.w4b"))
        assertEquals("settings", com.purrsi.feature.control.DexAgentFast.appTag("com.android.settings"))
    }

    @Test fun longExactPhoneCommandStaysLocal() {
        val share = "آخرین عکس را در تلگرام برای پیام های ذخیره شده بفرست"
        assertEquals(LocalIntent.PHONE_CONTROL, DexLocalBrain.classify(share))
        assertEquals("SHARE", com.purrsi.feature.control.DexControlIntents.parse(share)?.cmd)
        assertEquals(20, DexLocalBrain.maxWordsFor(share, LocalIntent.PHONE_CONTROL))
        assertEquals(10, DexLocalBrain.maxWordsFor("یک شعر بلند درباره بهار و باران و کوه و دریا برایم بنویس لطفا", LocalIntent.NONE))
    }

    @Test fun failLogsClassAndShortMessageOnly() {
        DexDiagLog.fail("TEST", "thing", IllegalStateException("boom " + "y".repeat(300)))
        val last = DexDiagLog.snapshotEvents().last()
        assertTrue(last.contains("[TEST] thing failed: IllegalStateException: boom"))
        assertTrue(last.length < 200)
    }
}
