package com.purrsi

import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexSecretBox
import com.purrsi.feature.control.DexControlIntents
import com.purrsi.feature.control.DexMedia
import com.purrsi.feature.control.DexPhoneControl
import com.purrsi.live.CloakCancelToken
import com.purrsi.live.DexSseAccumulator
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiRegionCloakEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec

/**
 * v14.3.4 — patterns from Siri / Bixby / Google: streaming chat (SSE), hedged requests over a REAL OkHttp stack
 * (fake Gemini server), "send this to …", and a confirm card for calls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1434PatternsTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private var server: MockWebServer? = null

    @Before fun installDeterministicSecretKey() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
    }

    @After fun stop() {
        runCatching { server?.shutdown() }
        DexSecretBox.keyProviderForTests = null
    }

    private fun chunk(text: String, last: Boolean = false, thought: Boolean = false): String {
        val part = JSONObject().put("text", text).apply { if (thought) put("thought", true) }
        val cand = JSONObject().put("content", JSONObject().put("role", "model").put("parts", org.json.JSONArray().put(part)))
        if (last) cand.put("finishReason", "STOP")
        val o = JSONObject().put("candidates", org.json.JSONArray().put(cand))
        if (last) o.put("usageMetadata", JSONObject().put("totalTokenCount", 42))
        return o.toString()
    }

    private fun reply(text: String) = chunk(text, last = true)

    // ------------------------------------------------------------------ SSE merge

    @Test fun sseChunksMergeIntoOneNormalReply() {
        val acc = DexSseAccumulator()
        val lines = listOf("data: " + chunk("thinking…", thought = true), "", "data: " + chunk("Hello "), "", ": keep-alive",
            "data: " + chunk("world"), "", "data: " + chunk("!", last = true), "")
        val grew = lines.map { acc.feed(it) }
        assertEquals(listOf(false, false, true, false, false, true, false, true, false), grew)
        assertEquals("Hello world!", acc.text())
        val body = JSONObject(acc.body())
        val cand = body.getJSONArray("candidates").getJSONObject(0)
        assertEquals("Hello world!", cand.getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text"))
        assertEquals("STOP", cand.getString("finishReason"))              // last-chunk metadata kept
        assertEquals(42, body.getJSONObject("usageMetadata").getInt("totalTokenCount"))
        assertEquals("Hello world!", GeminiChatClient.extractGeminiText(acc.body()))
    }

    @Test fun proxyThatIgnoredSseStillWorks() {
        val acc = DexSseAccumulator()
        ("[" + chunk("Sa") + ",\n" + chunk("lam", last = true) + "]").lines().forEach { acc.feed(it) }
        assertEquals("Salam", GeminiChatClient.extractGeminiText(acc.body()))
        val one = DexSseAccumulator()
        one.feed(reply("one object"))
        assertEquals("one object", GeminiChatClient.extractGeminiText(one.body()))
    }

    @Test fun previewHidesActionTagsEvenHalfArrived() {
        assertEquals("Timer set.", DexSseAccumulator.preview("Timer set. [ACTION:TIMER:300:Tea]"))
        assertEquals("Timer set.", DexSseAccumulator.preview("Timer set. [ACTION:TIM"))
        assertEquals("Timer set.", DexSseAccumulator.preview("Timer set. [AC"))
        assertEquals("Timer set.", DexSseAccumulator.preview("Timer set. ["))
        assertEquals("a [b] c", DexSseAccumulator.preview("a [b] c"))
    }

    // ------------------------------------------------------------------ real network stack against a fake Gemini

    private fun fakeGemini(handler: (RecordedRequest) -> MockResponse): String {
        val s = MockWebServer()
        s.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse = handler(request) }
        s.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        server = s
        PurrsiPreferences.setRelayBaseUrl(ctx, "http://127.0.0.1:${s.port}")
        PurrsiPreferences.setRegionCloakEnabled(ctx, true)
        return "http://127.0.0.1:${s.port}"
    }

    @Test fun streamingThroughTheRelayDeliversWordsEarly() {
        val paths = Collections.synchronizedList(mutableListOf<String>())
        fakeGemini { r ->
            paths += r.path.orEmpty()
            val sse = listOf(chunk("سلام "), chunk("سارا "), chunk("جان!", last = true)).joinToString("") { "data: $it\r\n\r\n" }
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(sse).throttleBody(120, 150, TimeUnit.MILLISECONDS)
        }
        val seen = Collections.synchronizedList(mutableListOf<String>())
        val r = GeminiRegionCloakEngine.executeGeminiPost(ctx, "/v1beta/models/gemini-3.8-flash-s1:streamGenerateContent?alt=sse",
            "testkey", "{}", null) { seen += it }
        val resp = r.getOrThrow()
        assertTrue(resp.isSuccessful)
        assertEquals("سلام سارا جان!", GeminiChatClient.extractGeminiText(resp.body))
        assertTrue("several partial updates: $seen", seen.size >= 2)
        assertEquals("سلام ", seen.first())
        assertTrue(paths.single().endsWith(":streamGenerateContent?alt=sse"))
    }

    @Test fun stuckModelOnRealHttpLosesToFlashLiteWithinSeconds() = runBlocking {
        val hits = Collections.synchronizedList(mutableListOf<String>())
        fakeGemini { r ->
            hits += r.path.orEmpty()
            if (r.path.orEmpty().contains("flash-lite")) MockResponse().setBody(reply("سریع"))
            else MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) // connected, never answers (the 3.8-flash hang)
        }
        val t0 = System.currentTimeMillis()
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(ctx, "testkey", "gemini-3.8-flash-n1", "{}",
            "gemini-3.5-flash-lite-n1", "{}", hedgeAfterMs = 1_000)
        val took = System.currentTimeMillis() - t0
        assertEquals("gemini-3.5-flash-lite-n1", h.model)
        assertEquals("سریع", GeminiChatClient.extractGeminiText(h.result.getOrThrow().body))
        assertTrue("answered in ${took}ms (was ~3 min on the phone)", took < 6_000)
        Thread.sleep(300)
        // the stuck call was cancelled → no failover to other nodes for it (only 1 request to the stuck model)
        assertEquals(1, hits.count { it.contains("gemini-3.8-flash-n1") })
        assertFalse(GeminiRegionCloakEngine.isModelHealthyNow("gemini-3.8-flash-n1"))
    }

    @Test fun streamingPrimaryThatStartedIsNotHedged() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val started = CompletableDeferred<Unit>()
        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(ctx, "k", "gemini-3.8-flash-s2", "p", "gemini-3.5-flash-lite-s2", "h",
            hedgeAfterMs = 300, primaryStarted = started
        ) { m, _, _ ->
            asked += m
            if (m == "gemini-3.8-flash-s2") { Thread.sleep(100); started.complete(Unit); Thread.sleep(700) }
            Result.success(com.purrsi.live.CloakHttpResponse(200, reply(m), true,
                com.purrsi.live.CloakNode("t", "T", "T", "x"), 1))
        }
        assertEquals("gemini-3.8-flash-s2", h.model)
        assertEquals(listOf("gemini-3.8-flash-s2"), asked.toList()) // words were already arriving → no extra request
    }

    @Test fun cancelTokenStopsBeforeAnyRequest() {
        val hits = Collections.synchronizedList(mutableListOf<String>())
        fakeGemini { r -> hits += r.path.orEmpty(); MockResponse().setBody(reply("x")) }
        val tk = CloakCancelToken().also { it.cancel() }
        val r = GeminiRegionCloakEngine.executeGeminiPost(ctx, "/v1beta/models/m:generateContent", "k", "{}", tk)
        assertEquals("CANCELLED", r.exceptionOrNull()?.message)
        assertTrue(hits.isEmpty())
    }

    @Test fun streamingIsOnByDefault() {
        assertTrue(GeminiChatClient.streamingAllowedNow())
    }

    // ------------------------------------------------------------------ Siri-style "send this to …"

    @Test fun sendThisParsesToShareText() {
        fun p(s: String) = DexControlIntents.parse(s)
        assertEquals("SHARE", p("اینو برای علی تو تلگرام بفرست")?.cmd)
        assertEquals("TEXT|telegram|علی", p("اینو برای علی تو تلگرام بفرست")?.payload)
        assertEquals("TEXT||خودم", p("این جوابو برای خودم بفرست")?.payload)
        assertEquals("TEXT|whatsapp|مامان", p("همین جواب رو برای مامان در واتساپ بفرست")?.payload)
        assertEquals("TEXT|whatsapp|ali", p("send this to Ali on WhatsApp")?.payload)
        // photos / screenshots / normal messages keep their own commands
        assertTrue(p("آخرین عکس رو برای علی تو تلگرام بفرست")!!.payload.startsWith("PHOTO|"))
        assertTrue(p("اسکرین شات آخر رو برای علی بفرست")!!.payload.startsWith("SCREENSHOT|"))
        assertEquals("REPLY", p("به علی در تلگرام بگو فردا میام")?.cmd)
    }

    @Test fun lastReplyIsRememberedForFifteenMinutes() {
        val t0 = 1_000_000L
        DexMedia.rememberReply("قیمت طلا امروز …", now = t0)
        assertEquals("قیمت طلا امروز …", DexMedia.lastReply(now = t0 + 60_000))
        assertNull(DexMedia.lastReply(now = t0 + 16 * 60_000))
        DexMedia.rememberReply(" ", now = t0)          // blanks never replace a real reply
        assertNotNull(DexMedia.lastReply(now = t0 + 1))
    }

    // ------------------------------------------------------------------ Bixby-style confirm moment

    @Test fun callsAreConfirmedExceptWhileDriving() {
        assertTrue(DexPhoneControl.callNeedsConfirm(driving = false))
        assertFalse(DexPhoneControl.callNeedsConfirm(driving = true))
    }
}
