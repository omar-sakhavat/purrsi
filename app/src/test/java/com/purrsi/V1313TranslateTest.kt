package com.purrsi

import com.purrsi.feature.translate.CaptionLine
import com.purrsi.feature.translate.DexTranslate
import com.purrsi.feature.translate.DexCaptions
import com.purrsi.live.CloakNode
import com.purrsi.live.DexAudioCodec
import com.purrsi.live.GeminiRegionCloakEngine
import com.purrsi.live.LiveState
import com.purrsi.ui.DexIslandModel
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import com.purrsi.ui.IslandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v13.13 (wave 4) — translator + live captions logic. Robolectric because caption parsing uses org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1313TranslateTest {

    @Test
    fun languageNamesInSpeech() {
        assertEquals("en", DexTranslate.langFromSpoken("مترجم انگلیسی رو روشن کن"))
        assertEquals("tr", DexTranslate.langFromSpoken("به ترکی چی میشه؟"))
        assertEquals("ar", DexTranslate.langFromSpoken("translate this to Arabic please"))
        assertEquals("ps", DexTranslate.langFromSpoken("پشتو"))
        assertEquals("ur", DexTranslate.langFromSpoken("اردو بلدی؟"))
        assertEquals("en", DexTranslate.langFromSpoken("انگلیسی\u200cاش رو بگو"))
        assertNull(DexTranslate.langFromSpoken("کنار دریا بودیم"))
        assertNull(DexTranslate.langFromSpoken(""))
    }

    @Test
    fun interpreterPartnerLanguage() {
        assertEquals("en", DexTranslate.interpreterCode("en", homeFa = true))
        assertEquals("en", DexTranslate.interpreterCode("fa", homeFa = true))
        assertEquals("de", DexTranslate.interpreterCode("German", homeFa = true))
        assertEquals("ps", DexTranslate.interpreterCode("ps", homeFa = true))
        assertEquals("en", DexTranslate.interpreterCode("xx", homeFa = true))
        assertEquals("fa", DexTranslate.interpreterCode("en", homeFa = false))
    }

    @Test
    fun translateTagPayload() {
        assertEquals("en" to "Hello: world", DexTranslate.parseTranslatePayload("en:Hello: world"))
        assertEquals("tr" to "Merhaba", DexTranslate.parseTranslatePayload(" TR : Merhaba "))
        assertEquals("" to "Hello", DexTranslate.parseTranslatePayload("Hello"))
        assertEquals("" to "Note: hi", DexTranslate.parseTranslatePayload("Note: hi"))
        assertNull(DexTranslate.parseTranslatePayload("tr:"))
        assertNull(DexTranslate.parseTranslatePayload("  "))
    }

    @Test
    fun captionCommands() {
        assertEquals("MIC", DexTranslate.parseCaptionCommand("زیرنویس زنده رو روشن کن"))
        assertEquals("MEDIA", DexTranslate.parseCaptionCommand("زیرنویس ویدیو رو روشن کن"))
        assertEquals("MEDIA", DexTranslate.parseCaptionCommand("برای این فیلم زیرنویس بذار"))
        assertEquals("OFF", DexTranslate.parseCaptionCommand("زیرنویس رو خاموش کن"))
        assertEquals("OFF", DexTranslate.parseCaptionCommand("turn captions off"))
        assertEquals("MIC", DexTranslate.parseCaptionCommand("start live captions"))
        assertNull(DexTranslate.parseCaptionCommand("سلام پرسی"))
    }

    @Test
    fun chunkingAndLevels() {
        assertFalse(DexTranslate.shouldCut(34, 0f, 100f))
        assertTrue(DexTranslate.shouldCut(35, 10f, 100f))
        assertFalse(DexTranslate.shouldCut(40, 5_000f, 100f))
        assertTrue(DexTranslate.shouldCut(70, 5_000f, 100f))
        assertTrue(DexTranslate.hasSpeech(List(4) { 1_000f } + List(30) { 20f }, 100f))
        assertFalse(DexTranslate.hasSpeech(List(3) { 1_000f } + List(30) { 20f }, 100f))
        val pcm = ByteArray(3_200)
        for (i in 0 until 1_600) { pcm[2 * i] = (1_000 and 0xFF).toByte(); pcm[2 * i + 1] = (1_000 shr 8).toByte() }
        assertEquals(1_000f, DexTranslate.rms(pcm, pcm.size), 0.5f)
        assertEquals(0f, DexTranslate.rms(ByteArray(0), 0), 0f)
        val wav = DexTranslate.buildWav(pcm)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        // noise floor falls fast, rises slowly
        assertTrue(DexTranslate.updateNoiseFloor(1_000f, 100f) < 800f)
        assertTrue(DexTranslate.updateNoiseFloor(100f, 5_000f) < 130f)
    }

    @Test
    fun captionLinesDeduplicateAndCap() {
        val a = CaptionLine(1, "Hello there.", "سلام", "en", 0)
        val b = CaptionLine(2, "hello there", "سلام", "en", 1)
        var l = DexTranslate.appendLine(emptyList(), a)
        l = DexTranslate.appendLine(l, b)
        assertEquals(1, l.size)
        l = DexTranslate.appendLine(l, CaptionLine(3, "", "", "", 2))
        assertEquals(1, l.size)
        repeat(12) { i -> l = DexTranslate.appendLine(l, CaptionLine(10L + i, "line $i", "", "en", i.toLong())) }
        assertEquals(8, l.size)
        assertEquals("line 11", l.last().original)
    }

    @Test
    fun parsesGeminiCaptionReplies() {
        val fenced = "```json\n{\"lang\":\"en\",\"text\":\"Where is the pharmacy?\",\"translation\":\"داروخانه کجاست؟\"}\n```"
        assertEquals(Triple("en", "Where is the pharmacy?", "داروخانه کجاست؟"), DexTranslate.parseCaptionReply(fenced, "fa"))
        // already in the target language → no translation line
        assertEquals(Triple("fa", "سلام", ""), DexTranslate.parseCaptionReply("{\"lang\":\"fa\",\"text\":\"سلام\",\"translation\":\"سلام\"}", "fa"))
        assertNull(DexTranslate.parseCaptionReply("{\"lang\":\"\",\"text\":\"\",\"translation\":\"\"}", "fa"))
        assertNull(DexTranslate.parseCaptionReply("[SILENCE]", "fa"))
        assertNull(DexTranslate.parseCaptionReply("{oops", "fa"))
        assertTrue(DexTranslate.captionPrompt("fa", "previous words").contains("Persian"))
    }

    @Test
    fun interpreterRequestsExpire() {
        DexTranslate.requestInterpreter("en")
        assertTrue(DexTranslate.hasPendingInterpreter())
        assertNull(DexTranslate.takePendingInterpreter(System.currentTimeMillis() + 25_000L))
        DexTranslate.requestInterpreter("tr")
        assertEquals("tr", DexTranslate.takePendingInterpreter())
        assertNull(DexTranslate.takePendingInterpreter())
    }

    @Test
    fun islandPriorityAndEvent() {
        fun primary(nav: Boolean, clock: Boolean, cc: Boolean) = DexIslandModel.primaryMode(
            expanded = false, hasEvent = false, liveState = LiveState.IDLE, isLoadingChat = false,
            focusRemainingSecs = 0, mediaPlaying = true, hasStatus = false, catInside = false,
            navActive = nav, clockActive = clock, captionsActive = cc
        )
        assertEquals(IslandMode.NAV, primary(nav = true, clock = true, cc = true))
        assertEquals(IslandMode.CAPTIONS, primary(nav = false, clock = true, cc = true))
        assertEquals(IslandMode.CLOCK, primary(nav = false, clock = true, cc = false))
        assertEquals(IslandMode.CAPTIONS, DexIslandModel.secondaryMode(IslandMode.NAV, 0, false, captionsActive = true))
        assertEquals(IslandMode.CLOCK, DexIslandModel.secondaryMode(IslandMode.CAPTIONS, 0, true, clockActive = true, captionsActive = true))
        assertTrue(IslandMode.CAPTIONS.isCompactActivity)
        val size = DexIslandModel.sizeFor(IslandMode.CAPTIONS, hasMedia = false, hasFocus = false)
        assertEquals(232f, size.widthDp, 0f)
        val d = IslandEvent.durationMsFor(IslandEventKind.TRANSLATED)
        assertTrue(d in 1_500L..8_000L)
    }

    @Test
    fun adtsHeaderIsValid() {
        assertEquals(8, DexAudioCodec.adtsFrequencyIndex(16_000))
        assertEquals(3, DexAudioCodec.adtsFrequencyIndex(48_000))
        assertNull(DexAudioCodec.adtsFrequencyIndex(17_000))
        val h = DexAudioCodec.adtsHeader(frameLen = 200, freqIdx = 8)
        assertEquals(7, h.size)
        assertEquals(0xFF, h[0].toInt() and 0xFF)
        assertEquals(0xF1, h[1].toInt() and 0xFF)
        // profile LC (01), freq 8 (1000), private 0, channel high bit 0 → 0101 0000
        assertEquals(0x60, h[2].toInt() and 0xFF)
        val len = ((h[3].toInt() and 0x03) shl 11) or ((h[4].toInt() and 0xFF) shl 3) or ((h[5].toInt() and 0xE0) ushr 5)
        assertEquals(207, len)
        assertEquals(1, (h[3].toInt() and 0xC0) ushr 6) // mono
        // never throws: AAC when an encoder exists, otherwise the WAV fallback
        val up = DexAudioCodec.forUpload(ByteArray(6_400)) { DexTranslate.buildWav(ByteArray(6_400)) }
        assertTrue(up.mimeType == "audio/wav" || up.mimeType == "audio/aac")
        assertTrue(up.bytes.isNotEmpty())
    }

    @Test
    fun nodesAreRankedByMeasuredLatency() {
        val e = GeminiRegionCloakEngine
        e.resetNodeStats()
        val nodes = listOf(CloakNode("a", "A", "A", "https://a"), CloakNode("b", "B", "B", "https://b"), CloakNode("c", "C", "C", "https://c"))
        assertEquals(listOf("a", "b", "c"), e.rankNodesByLatency(nodes, null).map { it.id })
        assertEquals(listOf("b", "a", "c"), e.rankNodesByLatency(nodes, "b").map { it.id })
        e.recordNodeLatency("c", 600, 2_000)
        e.recordNodeLatency("a", 3_900, 2_000)
        assertEquals(listOf("c", "b", "a"), e.rankNodesByLatency(nodes, null).map { it.id })
        // big audio uploads measure the uplink, not the node
        e.recordNodeLatency("a", 100, 300_000)
        assertEquals("a", e.rankNodesByLatency(nodes, null).last().id)
        // failures push a node back; one success clears them
        e.recordNodeFailure("c"); e.recordNodeFailure("c")
        assertEquals("c", e.rankNodesByLatency(nodes, null).last().id)
        e.recordNodeLatency("c", 600, 2_000)
        assertEquals("c", e.rankNodesByLatency(nodes, null).first().id)
        assertEquals(1_000.0, e.nextEwma(null, 1_000.0), 0.0)
        assertEquals(1_400.0, e.nextEwma(1_000.0, 2_000.0), 0.01)
        e.resetNodeStats()
    }

    @Test
    fun captionTargetIsSelectable() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("purr_translate", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val def = DexCaptions.target(ctx)
        assertTrue(def == "fa" || def == "en")
        DexCaptions.setTarget(ctx, "tr")
        assertEquals("tr", DexCaptions.target(ctx))
        DexCaptions.setTarget(ctx, "xx")
        assertEquals("tr", DexCaptions.target(ctx))
        assertTrue(DexTranslate.captionPrompt("tr", "").contains("Turkish"))
        ctx.getSharedPreferences("purr_translate", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }
}
