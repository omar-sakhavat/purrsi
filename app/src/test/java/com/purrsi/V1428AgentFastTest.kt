package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.diag.DexQaAgent
import com.purrsi.feature.control.DexAgent
import com.purrsi.feature.control.DexMedia
import com.purrsi.feature.control.DexMessaging
import com.purrsi.feature.control.DexRoutines
import com.purrsi.feature.control.DexWaLinks
import com.purrsi.live.GeminiChatClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v14.2.8 — fast agent lane, routine memory, direct share, WhatsApp jid, stale QA commands. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1428AgentFastTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun staleActingCommandsAreSkipped() {
        assertTrue(DexQaAgent.isStaleActing("agent clear the box", 3 * 60_000L))
        assertTrue(DexQaAgent.isStaleActing("phonedo home", 10 * 60_000L))
        assertTrue(DexQaAgent.isStaleActing("phonerun replytest", 2 * 60_000L + 1))
        assertFalse(DexQaAgent.isStaleActing("agent clear the box", 60_000L))
        assertFalse(DexQaAgent.isStaleActing("info", 30 * 60_000L))
        assertFalse(DexQaAgent.isStaleActing("selftest", 30 * 60_000L))
    }

    @Test
    fun agentThinkingLevelPerModel() {
        assertEquals("MINIMAL", GeminiChatClient.agentThinkingLevel("gemini-3.5-flash-lite"))
        assertEquals("MINIMAL", GeminiChatClient.agentThinkingLevel("models/gemini-3.1-flash-lite"))
        assertEquals("MINIMAL", GeminiChatClient.agentThinkingLevel("gemini-3.6-flash"))
        assertEquals("LOW", GeminiChatClient.agentThinkingLevel("gemini-3.8-flash"))
        assertEquals("LOW", GeminiChatClient.agentThinkingLevel("gemini-4-flash"))
        assertNull(GeminiChatClient.agentThinkingLevel("gemini-2.5-flash"))
        assertEquals("gemini-3.5-flash-lite", GeminiChatClient.AGENT_MODELS.first())
    }

    @Test
    fun agentGenerationConfigUsesSchema() {
        val cfg = GeminiChatClient.agentGenerationConfig("gemini-3.5-flash-lite", DexAgent.STEP_SCHEMA)
        assertEquals("application/json", cfg.getString("responseMimeType"))
        assertEquals("MINIMAL", cfg.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertEquals(1024, cfg.getInt("maxOutputTokens"))
        val schema = cfg.getJSONObject("responseSchema")
        assertEquals("OBJECT", schema.getString("type"))
        val enum = schema.getJSONObject("properties").getJSONObject("action").getJSONArray("enum")
        val actions = (0 until enum.length()).map { enum.getString(it) }
        assertTrue(actions.containsAll(listOf("tap", "type", "link", "done", "fail")))
        assertEquals("action", schema.getJSONArray("propertyOrdering").getString(0))
        assertEquals("action", schema.getJSONArray("required").getString(0))
        // gemini-2.x: no thinkingConfig at all
        assertFalse(GeminiChatClient.agentGenerationConfig("gemini-2.5-flash", DexAgent.STEP_SCHEMA).has("thinkingConfig"))
    }

    @Test
    fun schemaAnswerParses() {
        val s = DexAgent.parseStep(JSONObject().put("action", "tap").put("id", 4).put("sensitive", false).toString())
        assertNotNull(s); assertEquals("tap", s!!.action); assertEquals(4, s.id)
    }

    @Test
    fun routineTemplateFillsTheTypedText() {
        val steps = listOf(
            DexRoutines.RStep("link", text = "tg://openmessage?user_id={tg:me}"),
            DexRoutines.RStep("type", "Message", "edit", "", "org.telegram.messenger.web", "hello there"),
            DexRoutines.RStep("tap", "Send", "button", "", "org.telegram.messenger.web", sens = true)
        )
        val (tpl, st) = DexRoutines.templatize("In Telegram  write hello there to Saved Messages", steps)
        assertEquals("In Telegram write ${DexRoutines.SLOT} to Saved Messages", tpl)
        assertEquals(DexRoutines.SLOT, st[1].text)
        assertEquals("good night", DexRoutines.match(tpl, "in telegram write good night to saved messages"))
        assertNull(DexRoutines.match(tpl, "In WhatsApp write hi to Ali"))
        // no typed text → whole-goal match
        assertEquals("", DexRoutines.match("Open the Clock app", "open the clock  app"))
        assertNull(DexRoutines.match("Open the Clock app", "Open the Camera app"))
    }

    @Test
    fun routineMemoryRoundTrip() {
        DexRoutines.clear(ctx)
        val steps = listOf(DexRoutines.RStep("open", text = "Clock"), DexRoutines.RStep("tap", "Alarm", "button", "tab_alarm", "com.sec.android.app.clockpackage"))
        DexRoutines.save(ctx, "Open the Clock app and show the Alarm tab", steps, "Alarm tab is open")
        val hit = DexRoutines.find(ctx, "open the clock app and show the alarm tab")
        assertNotNull(hit)
        assertEquals(2, hit!!.first.steps.size)
        assertEquals("tab_alarm", hit.first.steps[1].vid)
        DexRoutines.used(ctx, hit.first.template)
        assertEquals(1, DexRoutines.all(ctx).first().uses)
        // two misses in a row → forgotten (it is learned again next time)
        DexRoutines.failed(ctx, hit.first.template)
        assertEquals(1, DexRoutines.count(ctx))
        DexRoutines.failed(ctx, hit.first.template)
        assertEquals(0, DexRoutines.count(ctx))
        DexRoutines.save(ctx, "x", emptyList(), "")
        assertEquals(0, DexRoutines.count(ctx))
    }

    @Test
    fun whatsappJidHelpers() {
        assertEquals("93700123456", DexWaLinks.numberOfJid("93700123456@s.whatsapp.net"))
        assertNull(DexWaLinks.numberOfJid("12036302@g.us"))
        assertNull(DexWaLinks.numberOfJid("abc@s.whatsapp.net"))
        assertEquals("989121234567@s.whatsapp.net", DexWaLinks.jidOf("989121234567"))
        // no WhatsApp contacts on the test device → falls back to the guessed number
        assertEquals("93700123456", DexWaLinks.numberOrGuess(ctx, "Ali", "0700 123 456"))
        assertEquals(DexMessaging.waNumber("+98 912 123 4567"), DexWaLinks.numberOrGuess(ctx, "Sara", "+98 912 123 4567"))
    }

    @Test
    fun telegramDirectShareShortcutId() {
        assertEquals("did3_123456789", DexMedia.tgShortcutId(123456789L))
        assertEquals("android.intent.extra.shortcut.ID", DexMedia.EXTRA_SHORTCUT_ID)
        // unknown person and nothing installed → no direct intent (the normal share sheet is used)
        assertNull(DexMedia.directShareIntent(ctx, "telegram", "Nobody", android.net.Uri.parse("content://x/1")))
        assertNull(DexMedia.directShareIntent(ctx, "whatsapp", "Nobody", android.net.Uri.parse("content://x/1")))
    }
}
