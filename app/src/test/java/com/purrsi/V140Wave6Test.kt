package com.purrsi

import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.offline.DexFeatureIntents
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.FeatureCmd
import com.purrsi.feature.offline.LocalIntent
import com.purrsi.feature.pet.GameStar
import com.purrsi.feature.pet.StarGameRules
import com.purrsi.feature.pet.StarGameState
import com.purrsi.feature.vision.DexCameraOcr
import com.purrsi.feature.vision.DexOcr
import com.purrsi.feature.vision.DexScreenSee
import com.purrsi.feature.voicenotes.DexVoiceNotes
import com.purrsi.feature.voicenotes.NoteStatus
import com.purrsi.feature.voicenotes.VoiceNote
import com.purrsi.ui.DexIslandModel
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import com.purrsi.ui.IslandMode
import com.purrsi.live.LiveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.random.Random

/** v14.0 (wave 6 + the pure part of wave 7) — OCR, look at my screen, voice notes, intents, island, star game. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V140Wave6Test {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun sha256(f: File): String =
        MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    // ------------------------------------------------------------------ vendored files (supply chain)

    @Test
    fun vendoredTesseractAar_isPinned() {
        val aar = File("libs/tesseract4android-4.9.0.aar")
        assertTrue("AAR missing at ${aar.absolutePath}", aar.exists())
        assertEquals("3c18939a2bfff41980825eb0f58cca92210157f839dec78361f7a8a7c2bbce67", sha256(aar))
    }

    @Test
    fun bundledPersianModel_isPinned() {
        val f = File("src/main/assets/tessdata/fas.traineddata")
        assertEquals(431_500L, f.length())
        assertEquals("db1c0a91208aff00d3cf1ed2c1d23f76419afd5f024688b4f71adc3f2ce4a505", sha256(f))
    }

    @Test
    fun precisePack_isAbout9MbAndHasMirrors() {
        assertEquals(3, DexOcr.PRECISE.size)
        assertTrue(DexOcr.PRECISE_BYTES in 8_500_000L..9_200_000L)
        DexOcr.PRECISE.forEach { f ->
            assertEquals(64, f.sha256.length)
            val urls = DexOcr.sources(f)
            assertEquals(2, urls.size)
            assertTrue(urls.all { it.startsWith("https://") && it.endsWith(f.name) })
        }
    }

    // ------------------------------------------------------------------ OCR helpers

    @Test
    fun ocrCleanup_unifiesLettersAndDropsJunk() {
        val raw = "  سلام   دنيا \n|\n.\nكتاب  خوب\n\n\n\nHello  world "
        val c = DexOcr.cleanup(raw)
        assertEquals("سلام دنیا\nکتاب خوب\nHello world", c)
    }

    @Test
    fun persianOrArabic_byLetters() {
        assertEquals("fa", DexOcr.persianOrArabic("این یک متن فارسی است که گ و چ دارد"))
        assertEquals("ar", DexOcr.persianOrArabic("هذه مدينة جميلة في الصباح إلى المساء"))
    }

    @Test
    fun chooseAuto_picksTheRightEngine() {
        assertEquals("none", DexOcr.chooseAuto(null, null))
        assertEquals("latin", DexOcr.chooseAuto("Pharmacy open 24 hours", "".to(0)))
        assertEquals("fa", DexOcr.chooseAuto("", "داروخانه شبانه روزی" to 80))
        // a Persian sign: ML Kit gives junk Latin, Tesseract is confident
        assertEquals("fa", DexOcr.chooseAuto("oJl,", "داروخانه شبانه روزی باز است" to 78))
        // an English sign: Tesseract-Persian gives junk, ML Kit is clean
        assertEquals("latin", DexOcr.chooseAuto("Welcome to Herat International Airport", "ﻻ ﻻ" to 20))
    }

    @Test
    fun scaledSize_neverUpscales() {
        assertEquals(1000 to 500, DexOcr.scaledSize(1000, 500, 2200))
        assertEquals(2200 to 1100, DexOcr.scaledSize(4400, 2200, 2200))
        assertEquals(1100 to 2200, DexOcr.scaledSize(2000, 4000, 2200))
    }

    @Test
    fun cameraHelpers() {
        assertEquals(1, DexCameraOcr.sampleSizeFor(2000, 1500, 2400))
        assertEquals(2, DexCameraOcr.sampleSizeFor(4000, 3000, 2000))
        assertEquals(4, DexCameraOcr.sampleSizeFor(8000, 6000, 2000))
        assertEquals(90, DexCameraOcr.exifDegrees(6))
        assertEquals(180, DexCameraOcr.exifDegrees(3))
        assertEquals(270, DexCameraOcr.exifDegrees(8))
        assertEquals(0, DexCameraOcr.exifDegrees(1))
        val p = DexCameraOcr.parseAi("TEXT:\nOPEN 24 HOURS\nTRANSLATION:\nشبانه‌روزی باز است")
        assertEquals("OPEN 24 HOURS" to "شبانه‌روزی باز است", p)
        assertNull(DexCameraOcr.parseAi("I can't read this picture."))
        assertTrue(DexCameraOcr.aiPrompt("Persian", true).contains("TRANSLATION:"))
    }

    // ------------------------------------------------------------------ look at my screen

    @Test
    fun screenSeePrompts() {
        val fa = DexScreenSee.prompt("این ارور یعنی چی؟", true)
        assertTrue(fa.contains("«این ارور یعنی چی؟»"))
        assertTrue(DexScreenSee.prompt("", true).contains("روی صفحه چه"))
        assertTrue(DexScreenSee.prompt("what is this?", false).contains("\"what is this?\""))
        assertTrue(DexScreenSee.ocrPrompt("Error 404", "", false).contains("Error 404"))
        val off = DexScreenSee.offlineAnswer("Connection failed", "اتصال ناموفق بود", true)
        assertTrue(off.contains("Connection failed") && off.contains("ترجمه: اتصال ناموفق بود"))
        assertTrue(DexScreenSee.offlineAnswer("  ", null, true).contains("پیدا نکردم"))
        assertTrue(DexScreenSee.offlineAnswer("x".repeat(900), null, false).endsWith("…"))
    }

    // ------------------------------------------------------------------ voice notes

    @Test
    fun wavHeader_isAValid16kMonoPcmHeader() {
        val h = DexVoiceNotes.wavHeader(32_000)
        assertEquals(44, h.size)
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(h, 0, 4))
        assertEquals(36 + 32_000, b.getInt(4))
        assertEquals("WAVE", String(h, 8, 4))
        assertEquals(1, b.getShort(22).toInt()) // mono
        assertEquals(16_000, b.getInt(24))
        assertEquals(32_000, b.getInt(28)) // byte rate
        assertEquals(16, b.getShort(34).toInt())
        assertEquals("data", String(h, 36, 4))
        assertEquals(32_000, b.getInt(40))
        assertEquals(1_000L, DexVoiceNotes.durationMsFor(32_000L))
    }

    @Test
    fun chunkRanges_coverEverythingOnSampleBoundaries() {
        assertTrue(DexVoiceNotes.chunkRanges(0).isEmpty())
        val total = 16_000 * 2 * 130 + 7 // 130 s (+ an odd tail)
        val r = DexVoiceNotes.chunkRanges(total)
        assertEquals(3, r.size)
        assertEquals(0, r.first().first)
        assertEquals(total - 1, r.last().last)
        r.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
        r.dropLast(1).forEach { assertEquals(0, (it.last - it.first + 1) % 2) }
        // each Whisper upload stays under the relay's 3 MB base64 limit
        r.forEach { assertTrue((it.last - it.first + 1 + 44) * 4 / 3 < 3_000_000) }
    }

    @Test
    fun firstSentence_isAShortSummary() {
        assertEquals("فردا ساعت ده جلسه با احمد دارم.", DexVoiceNotes.firstSentence("فردا ساعت ده جلسه با احمد دارم. بعدش باید بروم بانک."))
        val long = "این یک یادداشت خیلی طولانی است که هیچ نقطه‌ای ندارد و همین‌طور ادامه پیدا می‌کند تا از نود حرف بیشتر شود و باید کوتاه شود"
        val s = DexVoiceNotes.firstSentence(long)
        assertTrue(s.endsWith("…") && s.length <= 91)
        assertEquals("", DexVoiceNotes.firstSentence("   "))
    }

    @Test
    fun search_matchesAllWordsInTextOrSummary() {
        val a = VoiceNote(1, "a", 1, 1000, "خرید نان و شیر از بقالی", "خرید", "fa", NoteStatus.READY)
        val b = VoiceNote(2, "b", 2, 1000, "Call the bank tomorrow", "bank call", "en", NoteStatus.READY)
        val list = listOf(a, b)
        assertEquals(list, DexVoiceNotes.search(list, " "))
        assertEquals(listOf(a), DexVoiceNotes.search(list, "نان شير"))
        assertEquals(listOf(b), DexVoiceNotes.search(list, "BANK tomorrow"))
        assertTrue(DexVoiceNotes.search(list, "نان bank").isEmpty())
    }

    @Test
    fun noteJson_roundTrips() {
        val n = VoiceNote(42, "note_42.wav", 42, 5_300, "سلام", "سلام", "fa", NoteStatus.READY, "Vosk")
        assertEquals(n, DexVoiceNotes.fromJson(DexVoiceNotes.toJson(n)))
        assertNull(DexVoiceNotes.fromJson(org.json.JSONObject().put("x", 1)))
        assertTrue(DexVoiceNotes.summaryPrompt("متن", true).contains("متن"))
    }

    @Test
    fun voiceNotesStore_addAndDelete() {
        DexVoiceNotes.clearAll(ctx)
        DexVoiceNotes.addForTest(ctx, "خرید نان", "خرید نان", 3_000, 1_000L)
        DexVoiceNotes.addForTest(ctx, "Call mom", "Call mom", 2_000, 2_000L, "en")
        assertEquals(listOf(2_000L, 1_000L), DexVoiceNotes.notes.value.map { it.id })
        DexVoiceNotes.delete(ctx, 2_000L)
        assertEquals(1, DexVoiceNotes.notes.value.size)
        DexVoiceNotes.clearAll(ctx)
        assertTrue(DexVoiceNotes.notes.value.isEmpty())
    }

    // ------------------------------------------------------------------ phrases

    @Test
    fun featureIntents_understandPersianAndEnglish() {
        assertEquals(FeatureCmd("VOICE_NOTE", "START"), DexFeatureIntents.parse("یادداشت صوتی بگیر"))
        assertEquals(FeatureCmd("VOICE_NOTE", "START"), DexFeatureIntents.parse("یادداشت\u200Cصوتی ضبط کن"))
        assertEquals(FeatureCmd("VOICE_NOTE", "STOP"), DexFeatureIntents.parse("یادداشت صوتی رو تموم کن"))
        assertEquals(FeatureCmd("VOICE_NOTE", "CANCEL"), DexFeatureIntents.parse("یادداشت صوتی رو لغو کن"))
        assertEquals(FeatureCmd("VOICE_NOTE", "START"), DexFeatureIntents.parse("take a voice note"))
        assertNull(DexFeatureIntents.parse("یادداشت‌های صوتیم رو نشون بده"))
        assertEquals(FeatureCmd("SEE_SCREEN", ""), DexFeatureIntents.parse("صفحه‌ام رو ببین"))
        assertEquals(FeatureCmd("SEE_SCREEN", "بگو این ارور یعنی چی"), DexFeatureIntents.parse("پرسی صفحه‌ام را ببین و بگو این ارور یعنی چی؟"))
        assertEquals("SEE_SCREEN", DexFeatureIntents.parse("Look at my screen")?.cmd)
        assertEquals("SCAN_TEXT", DexFeatureIntents.parse("متن رو اسکن کن")?.cmd)
        assertEquals("SCAN_TEXT", DexFeatureIntents.parse("با دوربین ترجمه کن")?.cmd)
        assertEquals("STAR_GAME", DexFeatureIntents.parse("بیا بازی کنیم")?.cmd)
        assertEquals("STAR_GAME", DexFeatureIntents.parse("ستاره بگیر")?.cmd)
        // must not steal older commands
        assertNull(DexFeatureIntents.parse("یادداشت کن فردا نان بخرم"))
        assertNull(DexFeatureIntents.parse("تایمر ۱۰ دقیقه"))
        assertNull(DexFeatureIntents.parse("صفحه رو روشن نگه دار"))
    }

    @Test
    fun localBrain_classifiesTheNewIntents() {
        assertEquals(LocalIntent.VOICE_NOTE, DexLocalBrain.classify("یادداشت صوتی بگیر"))
        assertEquals(LocalIntent.SEE_SCREEN, DexLocalBrain.classify("صفحمو ببین"))
        assertEquals(LocalIntent.SCAN_TEXT, DexLocalBrain.classify("scan text"))
        assertEquals(LocalIntent.STAR_GAME, DexLocalBrain.classify("ستاره بگیر"))
        assertEquals(LocalIntent.TIMER, DexLocalBrain.classify("تایمر ۵ دقیقه"))
    }

    // ------------------------------------------------------------------ island

    @Test
    fun island_recordingAndGameModes() {
        fun primary(rec: Boolean = false, game: Boolean = false, event: Boolean = false, live: LiveState = LiveState.IDLE, expanded: Boolean = false) =
            DexIslandModel.primaryMode(
                expanded = expanded, hasEvent = event, liveState = live, isLoadingChat = false, focusRemainingSecs = 0,
                mediaPlaying = true, hasStatus = false, catInside = false, recordingActive = rec, gameActive = game
            )
        assertEquals(IslandMode.RECORDING, primary(rec = true))
        assertEquals(IslandMode.EVENT, primary(rec = true, event = true))
        assertEquals(IslandMode.GAME, primary(game = true, event = true, expanded = true))
        assertEquals(IslandMode.MEDIA, primary())
        assertTrue(IslandMode.RECORDING.isCompactActivity)
        assertFalse(IslandMode.GAME.isCompactActivity)
        assertEquals(IslandMode.RECORDING, DexIslandModel.secondaryMode(IslandMode.MEDIA, 0, true, recordingActive = true))
        assertNull(DexIslandModel.secondaryMode(IslandMode.GAME, 0, true, recordingActive = true))
        assertEquals(336f, DexIslandModel.sizeFor(IslandMode.GAME, false, false).widthDp, 0f)
        for (k in listOf(IslandEventKind.VOICE_NOTE, IslandEventKind.SCREEN, IslandEventKind.GAME_OVER)) {
            assertTrue(IslandEvent.durationMsFor(k) in 1_500L..8_000L)
        }
    }

    // ------------------------------------------------------------------ «ستاره بگیر» rules (wave 7)

    @Test
    fun starGame_rules() {
        assertEquals(1_700L, StarGameRules.lifeFor(0))
        assertEquals(850L, StarGameRules.lifeFor(60_000))
        assertEquals(1, StarGameRules.maxStarsFor(0))
        assertEquals(3, StarGameRules.maxStarsFor(25_000))
        val rng = Random(7)
        repeat(50) {
            val s = StarGameRules.spawn(rng, it, 0L, 0L, emptyList())
            assertTrue(s.x in StarGameRules.MIN_X..StarGameRules.MAX_X && s.y in 0.2f..0.8f)
        }
        val star = GameStar(1, 0.5f, 0.5f, 0L, 1_500L, golden = false)
        val gold = GameStar(2, 0.7f, 0.5f, 0L, 1_500L, golden = true)
        assertEquals(star, StarGameRules.hit(listOf(star, gold), 0.52f, 0.55f))
        assertNull(StarGameRules.hit(listOf(star, gold), 0.30f, 0.5f))

        var g = StarGameState(active = true, startedAt = 0L, endsAt = StarGameRules.ROUND_MS, stars = listOf(star, gold))
        g = StarGameRules.tap(g, 0.5f, 0.5f, 100L)
        assertEquals(1, g.score)
        g = StarGameRules.tap(g, 0.7f, 0.5f, 400L) // golden, combo 2
        assertEquals(4, g.score)
        assertEquals(2, g.combo)
        assertTrue(g.stars.isEmpty())
        g = StarGameRules.tap(g, 0.1f, 0.1f, 500L) // a miss resets the combo
        assertEquals(0, g.combo)
        g = StarGameRules.tick(g, 600L, Random(1))
        assertEquals(1, g.stars.size)
        // faded stars disappear, the round ends on time
        val faded = StarGameRules.tick(g.copy(stars = listOf(star.copy(bornAt = 0L))), 5_000L, Random(2))
        assertTrue(faded.stars.none { it.id == star.id })
        assertFalse(StarGameRules.isOver(g, 29_000L))
        assertTrue(StarGameRules.isOver(g, 30_000L))
        assertEquals(30, g.copy(now = 0L).secondsLeft)
    }

    @Test
    fun comboBonus_everyThirdQuickCatch() {
        val s = GameStar(1, 0.5f, 0.5f, 0L, 1_500L, golden = false)
        assertEquals(1, StarGameRules.points(s, 1))
        assertEquals(1, StarGameRules.points(s, 2))
        assertEquals(2, StarGameRules.points(s, 3))
        assertEquals(4, StarGameRules.points(s.copy(golden = true), 6))
    }
}
