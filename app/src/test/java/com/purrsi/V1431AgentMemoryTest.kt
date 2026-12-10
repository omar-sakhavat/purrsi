package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.control.DexAgentFast
import com.purrsi.feature.control.DexAppMemory
import com.purrsi.feature.control.DexRoutines.RStep
import com.purrsi.live.DexWebSearch
import com.purrsi.data.DexSecretBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/** v14.3.1 — AppMemory (per-app elements + similar-goal paths) and model-free agent steps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1431AgentMemoryTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    @Before
    fun installDeterministicSecretKey() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
    }

    @After
    fun clearSecretKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    private val tg = "org.telegram.messenger"

    private val run = listOf(
        RStep("link", text = "tg://resolve?domain=someone&text=hello"),
        RStep("type", "Message", "edit", "$tg:id/chat_edit", tg, "secret text"),
        RStep("tap", "Send", "button", "$tg:id/send", tg, sens = true),
        RStep("back")
    )

    @Test
    fun pathNeverKeepsTypedTextOrLinkQuery() {
        val p = DexAppMemory.pathOf(run)
        assertFalse(p, p.contains("secret"))
        assertFalse(p, p.contains("someone"))
        assertTrue(p, p.contains("link tg://resolve"))
        assertTrue(p, p.contains("tap [button] 'Send'"))
    }

    @Test
    fun elementsMergeDedupesAndCaps() {
        val e = DexAppMemory.elementsOf(run, 1L)
        assertEquals(2, e.size)
        val again = DexAppMemory.merge(e, DexAppMemory.elementsOf(run, 2L))
        assertEquals(2, again.size)
        assertEquals(2L, again.first().at) // newest wins
        val many = (1..30).map { DexAppMemory.Elem(tg, "b$it", "button", "", "", it.toLong()) }
        assertEquals(14, DexAppMemory.merge(emptyList(), many).size)
    }

    @Test
    fun hintShowsKnownElementsAndSimilarGoals() {
        val els = DexAppMemory.elementsOf(run, 1L)
        val exps = listOf(DexAppMemory.Exp("send hello to Ali in Telegram", DexAppMemory.pathOf(run), tg, 1L))
        val h = DexAppMemory.hintFor(els, exps, tg, "send hi to Sara in Telegram")
        assertTrue(h, h.contains("'Send'"))
        assertTrue(h, h.contains("vid=send"))
        assertTrue(h, h.contains("SIMILAR GOALS"))
        assertEquals("", DexAppMemory.hintFor(els, exps, "com.android.chrome", "open youtube"))
        assertTrue(DexAppMemory.similarity("تلگرام رو باز کن", "تلگرام را باز کن") > 0.4)
    }

    @Test
    fun learnStoresAndClears() {
        DexAppMemory.clear(ctx)
        DexAppMemory.learn(ctx, "send hello to Ali in Telegram", run)
        assertEquals(2 to 1, DexAppMemory.count(ctx))
        assertTrue(DexAppMemory.hint(ctx, tg, "something else in telegram").contains("'Message'"))
        DexAppMemory.clear(ctx)
        assertEquals(0 to 0, DexAppMemory.count(ctx))
    }

    @Test
    fun simpleGoalsAreParsedStrictly() {
        assertEquals(DexAgentFast.SimplePlan("YouTube", null), DexAgentFast.parseSimpleGoal("open YouTube"))
        assertEquals(DexAgentFast.SimplePlan("Telegram", "Settings"), DexAgentFast.parseSimpleGoal("open the Telegram app and tap Settings"))
        assertEquals(DexAgentFast.SimplePlan("یوتیوب", null), DexAgentFast.parseSimpleGoal("یوتیوب رو باز کن"))
        assertEquals(DexAgentFast.SimplePlan("تلگرام", "تنظیمات"), DexAgentFast.parseSimpleGoal("تلگرام رو باز کن و تنظیمات رو بزن"))
        assertNull(DexAgentFast.parseSimpleGoal("open telegram and send hi to Ali"))
        assertNull(DexAgentFast.parseSimpleGoal("تلگرام رو باز کن و به علی سلام بفرست"))
        assertNull(DexAgentFast.parseSimpleGoal("تنظیمات وای فای رو باز کن"))
        assertNull(DexAgentFast.parseSimpleGoal("send hi to Ali"))
    }

    @Test
    fun openOnlySettingsGoal() {
        assertTrue(DexAgentFast.isOpenOnlySettingsGoal("open the Wi-Fi settings page"))
        assertFalse(DexAgentFast.isOpenOnlySettingsGoal("turn on Wi-Fi in settings"))
        assertFalse(DexAgentFast.isOpenOnlySettingsGoal("open YouTube"))
    }

    @Test
    fun uniqueMatchNeedsExactlyOne() {
        val l = listOf("Chats" to true, "Settings" to true, "Contacts 3" to true, "Settings" to false)
        assertEquals(1, DexAgentFast.uniqueMatch("settings", l))
        assertEquals(2, DexAgentFast.uniqueMatch("Contacts", l))
        assertEquals(-1, DexAgentFast.uniqueMatch("Calls", l))
        assertEquals(-1, DexAgentFast.uniqueMatch("Chats", l + ("Chats" to true)))
        assertEquals(4, DexAgentFast.uniqueMatch("Help", l + ("Help" to false)))
        assertEquals(-1, DexAgentFast.uniqueMatch("Help", l + ("Help" to false) + ("Help" to false)))
    }

    // ------------------------------------------------------------------ Tavily web search (item 1)

    @Test
    fun needsWebOnlyForFreshFacts() {
        assertTrue(DexWebSearch.needsWeb("آخرین اخبار هرات چیه؟"))
        assertTrue(DexWebSearch.needsWeb("قیمت طلا امروز چنده"))
        assertTrue(DexWebSearch.needsWeb("who won the match yesterday"))
        assertTrue(DexWebSearch.needsWeb("در اینترنت بگرد بهترین گوشی ۲۰۲۶"))
        assertFalse(DexWebSearch.needsWeb("ساعت چنده"))
        assertFalse(DexWebSearch.needsWeb("یک شعر کوتاه درباره هرات بگو"))
        assertFalse(DexWebSearch.needsWeb("هوا امروز چطوره"))
        assertFalse(DexWebSearch.needsWeb("summarize https://example.com/news"))
        assertFalse(DexWebSearch.needsWeb("hi"))
    }

    @Test
    fun queryAndParse() {
        assertEquals("بهترین گوشی ۲۰۲۶", DexWebSearch.queryOf("پرسی، در اینترنت بگرد بهترین گوشی ۲۰۲۶"))
        val body = """{"query":"q","answer":null,"results":[
            {"title":"Herat news","url":"https://www.example.com/a","content":"Some   text here","score":0.9},
            {"title":"bad","url":"ftp://x","content":"no"},
            {"title":"","url":"https://news.site.af/b","content":"two"}]}"""
        val r = DexWebSearch.parse(body)
        assertEquals(2, r.hits.size)
        assertEquals("example.com", r.hits[0].domain)
        assertEquals("Some text here", r.hits[0].snippet)
        val block = DexWebSearch.contextBlock(r, true)
        assertTrue(block, block.contains("[1] Herat news — example.com"))
        assertTrue(block, block.contains("Persian"))
        assertEquals("", DexWebSearch.contextBlock(DexWebSearch.Result(emptyList()), true))
        assertEquals("bad json", DexWebSearch.parse("<html>").error)
    }

    @Test
    fun keyIsStoredAndCounted() {
        DexWebSearch.setKey(ctx, "")
        assertFalse(DexWebSearch.hasKey(ctx))
        assertTrue(DexWebSearch.usageLine(ctx, true).contains("بدون کلید"))
        assertEquals("news", DexWebSearch.topicOf("آخرین اخبار هرات"))
        assertEquals("general", DexWebSearch.topicOf("قیمت طلا امروز"))
        assertEquals(0L, DexWebSearch.keylessPausedUntil(ctx))
        DexWebSearch.setKey(ctx, "  tvly-dev-abc 123 ")
        assertEquals("tvly-dev-abc123", DexWebSearch.key(ctx))
        assertTrue(DexWebSearch.usageLine(ctx, false).contains("of 1000"))
        assertEquals(7, DexWebSearch.monthKey(1_796_000_000_000L).length)
        DexWebSearch.setKey(ctx, "")
        assertFalse(DexWebSearch.hasKey(ctx))
    }
}
