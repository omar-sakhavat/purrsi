package com.purrsi

import com.purrsi.feature.today.AdhanPrayers
import com.purrsi.feature.today.AdhanSettings
import com.purrsi.feature.today.DabQuote
import com.purrsi.feature.today.DexAdhan
import com.purrsi.feature.today.DexRamadan
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.feature.today.DexVoiceClips
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.feature.today.RamadanSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v13.11.1 — free-market toman (tgju) next to the official rate, and Purrsi's pre-recorded reminder voice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V13111FixesTest {

    private val ajax = """{"current":{"price_dollar_rl":{"p":"2,940,000","h":"2,988,000","l":"2,940,000","d":"9,500","dp":0.32,
        "t":"۱۱:۰۵:۲۷","ts":"2026-12-05 11:05:27"},"price_eur":{"p":"3,225,500"}}}"""
    private val table = """{"draw":null,"recordsTotal":4020,"data":[["2,940,000","2,940,000","2,940,500","2,940,500",
        "<span class=\"low\">9500</span>","<span>0.32%</span>","2026/12/03","1405/09/12"]]}"""

    @Test
    fun parsesTgjuFreeMarketToman() {
        assertEquals(294_000.0, DexRatesRepo.parseTgju(ajax)!!, 1e-9)
        assertEquals(294_050.0, DexRatesRepo.parseTgjuTable(table)!!, 1e-9)
        assertNull(DexRatesRepo.parseTgju("<html>blocked</html>"))
        assertNull(DexRatesRepo.parseTgju("""{"current":{"price_dollar_rl":{"p":"12"}}}""")) // absurd → rejected
    }

    @Test
    fun marketTomanDrivesConversionsOfficialKeptBeside() {
        val dab = mapOf("USD" to DabQuote(buy = 66.345, sell = 66.545))
        val er = mapOf("AFN" to 66.9, "IRT" to 191_588.5, "TRY" to 50.986)
        val r = DexRatesRepo.merge(dab, null, er, 1L, irtMarket = 294_000.0)!!
        assertEquals(294_000.0, r.convert(1.0, "USD", "IRT")!!, 1e-6)
        assertEquals(294_000.0 / 66.445, r.convert(1.0, "AFN", "IRT")!!, 1e-6)
        assertEquals(294_000.0, r.irtMarketPerUsd!!, 0.0)
        assertEquals(191_588.5, r.irtOfficialPerUsd!!, 0.0)
        assertTrue(DexRatesRepo.irtIsMarket(r))
        // tgju down → official rate is used and labelled as such
        val r2 = DexRatesRepo.merge(dab, null, er, 1L)!!
        assertEquals(191_588.5, r2.convert(1.0, "USD", "IRT")!!, 1e-6)
        assertFalse(DexRatesRepo.irtIsMarket(r2))
    }

    @Test
    fun persianNumbersAreSpelledForTts() {
        assertEquals("ده", DexVoiceClips.faWords(10))
        assertEquals("پانزده", DexVoiceClips.faWords(15))
        assertEquals("چهل و پنج", DexVoiceClips.faWords(45))
        assertEquals("شصت", DexVoiceClips.faWords(60))
        assertEquals("دوست من، ده دقیقه تا اذان ظهر مانده.", DexVoiceClips.ttsInput("دوست من، 10 دقیقه تا اذان ظهر مانده.", true))
        assertEquals("Hey friend, Asr is in 10 minutes.", DexVoiceClips.ttsInput("Hey friend, Asr is in 10 minutes.", false))
    }

    @Test
    fun wantedClipsFollowSettingsNextFirst() {
        val adhan = AdhanSettings(true, AdhanPrayers.toSet(), 10, onTime = true, voice = true, islandCountdown = true)
        val ramOff = RamadanSettings(auto = false, sehriLead = 30, iftarVoice = true)
        val all = DexVoiceClips.wantedTexts(adhan, ramOff, isFa = true, afghan = true)
        assertEquals(10, all.size) // 5 prayers × (heads-up + on time)
        assertTrue(all.contains("وقت نماز خفتن است، قبول باشه."))
        val next = DexAdhan.spokenText(PrayerSlot.ASR, true, 10, true, true)
        assertEquals(next, DexVoiceClips.wantedTexts(adhan, ramOff, true, true, first = next).first())
        // Ramadan adds sehri + iftar; voice off → only Ramadan lines
        val ramOn = RamadanSettings(auto = true, sehriLead = 30, iftarVoice = true)
        assertEquals(12, DexVoiceClips.wantedTexts(adhan, ramOn, true, true).size)
        val quiet = DexVoiceClips.wantedTexts(adhan.copy(voice = false), ramOn, true, true, first = next)
        assertEquals(listOf(DexRamadan.sehriText(30, true), DexRamadan.iftarText(true)), quiet)
        // keys depend on voice + sentence
        assertNotEquals(DexVoiceClips.key("Puck", next), DexVoiceClips.key("Kore", next))
        assertEquals(DexVoiceClips.key("Puck", next), DexVoiceClips.key("Puck", next))
    }

    @Test
    fun wavRoundTrip() {
        val pcm = ByteArray(4800) { (it % 251).toByte() }
        val w = DexVoiceClips.wav(pcm, 24_000)
        assertEquals(44 + pcm.size, w.size)
        val (back, rate) = DexVoiceClips.unwrap(w)
        assertEquals(24_000, rate)
        assertArrayEquals(pcm, back)
        assertEquals(24_000, DexVoiceClips.unwrap(pcm).second) // bare PCM → default rate
    }
}
