package com.purrsi

import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.feature.offline.DexCloudAi
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.DexOfflinePacks
import com.purrsi.feature.offline.DexOfflinePhrases
import com.purrsi.feature.offline.DexOfflineStt
import com.purrsi.feature.offline.DexOfflineTranslate
import com.purrsi.feature.offline.DexPhoneStt
import com.purrsi.feature.offline.LocalIntent
import com.purrsi.feature.offline.OfflinePack
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.net.DexConnectivity
import com.purrsi.ui.dexAgeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v13.14 — offline + free: on-phone brain, offline packs, offline speech/translation helpers, Cloudflare backup. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1314OfflineTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun classifiesEverydayCommands() {
        assertEquals(LocalIntent.TIMER, DexLocalBrain.classify("تایمر ۱۰ دقیقه"))
        assertEquals(LocalIntent.TIMER, DexLocalBrain.classify("set a timer for 5 minutes"))
        assertEquals(LocalIntent.TIMER_CANCEL, DexLocalBrain.classify("تایمر رو لغو کن"))
        assertEquals(LocalIntent.NONE, DexLocalBrain.classify("تایمر تمرکز بذار"))
        assertEquals(LocalIntent.STOPWATCH, DexLocalBrain.classify("کرنومتر رو شروع کن"))
        assertEquals(LocalIntent.FLASHLIGHT, DexLocalBrain.classify("چراغ‌قوه رو روشن کن"))
        assertEquals(LocalIntent.TIME, DexLocalBrain.classify("ساعت چنده؟"))
        assertEquals(LocalIntent.TIME, DexLocalBrain.classify("What time is it"))
        assertEquals(LocalIntent.DATE, DexLocalBrain.classify("امروز چندم است؟"))
        assertEquals(LocalIntent.PRAYER, DexLocalBrain.classify("اذان مغرب کی است؟"))
        assertEquals(LocalIntent.PRAYER, DexLocalBrain.classify("افطار چه ساعتیه"))
        assertEquals(LocalIntent.PRAYER, DexLocalBrain.classify("when is the next prayer"))
        assertEquals(LocalIntent.QIBLA, DexLocalBrain.classify("قبله کدام طرف است"))
        assertEquals(LocalIntent.WEATHER, DexLocalBrain.classify("هوا چطوره؟"))
        assertEquals(LocalIntent.WEATHER, DexLocalBrain.classify("how is the weather"))
        assertEquals(LocalIntent.RATES, DexLocalBrain.classify("دلار چند است؟"))
        assertEquals(LocalIntent.RATES, DexLocalBrain.classify("قیمت تومان"))
        assertEquals(LocalIntent.BATTERY, DexLocalBrain.classify("شارژ باتری چقدر مانده"))
        assertEquals(LocalIntent.REMINDER, DexLocalBrain.classify("۲۰ دقیقه دیگه یادم بنداز آب بخورم"))
        assertEquals(LocalIntent.HELP, DexLocalBrain.classify("چه کارهایی بلدی؟"))
        // real conversation must go to the AI
        assertEquals(LocalIntent.NONE, DexLocalBrain.classify("یک شعر کوتاه درباره هرات بگو"))
        assertEquals(LocalIntent.NONE, DexLocalBrain.classify("سلام پرسی، حالت چطوره؟"))
        assertEquals(LocalIntent.NONE, DexLocalBrain.classify("نماز چیست"))
        assertEquals(LocalIntent.NONE, DexLocalBrain.classify(""))
    }

    @Test
    fun slotsAndCurrencies() {
        assertEquals(PrayerSlot.MAGHRIB, DexLocalBrain.prayerSlotIn("افطار کی است"))
        assertEquals(PrayerSlot.FAJR, DexLocalBrain.prayerSlotIn("وقت سحری"))
        assertEquals(PrayerSlot.DHUHR, DexLocalBrain.prayerSlotIn("اذان پیشین"))
        assertEquals(PrayerSlot.ISHA, DexLocalBrain.prayerSlotIn("نماز خفتن"))
        assertNull(DexLocalBrain.prayerSlotIn("اذان بعدی کی است"))
        assertEquals("EUR", DexLocalBrain.currencyIn("یورو چند است"))
        assertEquals("PKR", DexLocalBrain.currencyIn("کلدار چند"))
        assertEquals("IRT", DexLocalBrain.currencyIn("دلار به تومن"))
        assertEquals("USD", DexLocalBrain.currencyIn("دلار چند است"))
    }

    @Test
    fun offlineAnswersOnThePhone() {
        val time = DexLocalBrain.offline(ctx, "ساعت چنده؟")
        assertEquals(LocalIntent.TIME, time.intent)
        assertTrue(time.result.cleanReply.startsWith("ساعت "))
        val prayer = DexLocalBrain.offline(ctx, "اذان مغرب کی است؟")
        assertEquals(LocalIntent.PRAYER, prayer.intent)
        assertTrue(prayer.result.cleanReply, prayer.result.cleanReply.contains("مغرب"))
        val next = DexLocalBrain.offline(ctx, "اذان بعدی چه وقت است")
        assertTrue(next.result.cleanReply, next.result.cleanReply.contains("مانده"))
        val qibla = DexLocalBrain.offline(ctx, "قبله کجاست")
        assertTrue(qibla.result.cleanReply.contains("درجه"))
        val date = DexLocalBrain.offline(ctx, "امروز چندم است")
        assertTrue(date.result.cleanReply, date.result.cleanReply.startsWith("امروز"))
        // no cached weather in a fresh install → the friendly offline help (never silence)
        val help = DexLocalBrain.offline(ctx, "یک داستان بگو")
        assertEquals(LocalIntent.HELP, help.intent)
        assertTrue(help.result.cleanReply.contains("اینترنت"))
        assertEquals(DexOfflinePhrases.OFFLINE, help.clip)
        assertEquals(DexOfflinePhrases.NOT_HEARD, DexLocalBrain.offline(ctx, "").clip)
    }

    @Test
    fun quickAnswersRespectTheSwitch() {
        PurrsiPreferences.setLocalFirstEnabled(ctx, true)
        assertNotNull(DexLocalBrain.quick(ctx, "ساعت چنده"))
        assertNull(DexLocalBrain.quick(ctx, "یک شعر بگو"))
        // long sentences always go to the AI
        assertNull(DexLocalBrain.quick(ctx, "ساعت چنده و بعدش برام توضیح بده که چرا آسمان آبی است و چرا شب‌ها ستاره داریم"))
        PurrsiPreferences.setLocalFirstEnabled(ctx, false)
        assertNull(DexLocalBrain.quick(ctx, "ساعت چنده"))
        PurrsiPreferences.setLocalFirstEnabled(ctx, true)
    }

    @Test
    fun offlinePhrasesAreDistinct() {
        val fa = DexOfflinePhrases.all(true)
        val en = DexOfflinePhrases.all(false)
        assertEquals(fa.size, fa.toSet().size)
        assertEquals(en.size, en.toSet().size)
        assertTrue(fa.all { it.isNotBlank() && it.any { ch -> ch.code in 0x0600..0x06FF } })
    }

    @Test
    fun voskResultParsing() {
        assertEquals("سلام پرسی", DexOfflineStt.parseResult("{\"text\" : \"سلام  پرسی\"}"))
        assertEquals("یک کتاب", DexOfflineStt.parseResult("{\"text\":\"يك كتاب\"}"))
        assertEquals("", DexOfflineStt.parseResult("{\"text\":\"\"}"))
        assertEquals("", DexOfflineStt.parseResult("not json"))
        assertEquals("", DexOfflineStt.parseResult(null))
        assertEquals("fa", DexOfflineStt.chooseLang(setOf("fa", "en"), preferFa = true))
        assertEquals("en", DexOfflineStt.chooseLang(setOf("fa", "en"), preferFa = false))
        assertEquals("fa", DexOfflineStt.chooseLang(setOf("fa"), preferFa = false))
        assertEquals("en", DexOfflineStt.chooseLang(setOf("en"), preferFa = true))
        assertNull(DexOfflineStt.chooseLang(emptySet(), preferFa = true))
    }

    @Test
    fun packSourcesAndZipSafety() {
        val src = DexOfflinePacks.sources(OfflinePack.SPEECH_FA, "https://r.example.dev/secret/")
        assertEquals("https://r.example.dev/secret/packs/vosk-fa", src[0])
        assertEquals(OfflinePack.SPEECH_FA.url, src[1])
        assertEquals(listOf(OfflinePack.SPEECH_EN.url), DexOfflinePacks.sources(OfflinePack.SPEECH_EN, ""))
        assertEquals("am/final.mdl", DexOfflinePacks.entryTarget("vosk-model-small-fa-0.42/am/final.mdl"))
        assertEquals("conf/model.conf", DexOfflinePacks.entryTarget("/vosk-model-small-en-us-0.15/conf/model.conf"))
        assertNull(DexOfflinePacks.entryTarget("vosk-model-small-fa-0.42/"))
        assertNull(DexOfflinePacks.entryTarget("x/../../etc/passwd"))
        assertNull(DexOfflinePacks.entryTarget("README"))
        assertEquals(51, OfflinePack.SPEECH_FA.megabytes)
        assertEquals(OfflinePack.SPEECH_FA, OfflinePack.forLang("fa"))
        assertFalse(DexOfflinePacks.isInstalled(ctx, OfflinePack.SPEECH_FA))
    }

    @Test
    fun offlineTranslationHelpers() {
        assertEquals("fa", DexOfflineTranslate.guessSource("سلام، چطور هستی؟ کجا می‌روی"))
        assertEquals("ar", DexOfflineTranslate.guessSource("مرحبا، كيف حالك يا صديقي؟ هذه مدينة جميلة"))
        assertEquals("ur", DexOfflineTranslate.guessSource("آپ کیسے ہیں؟ میں ٹھیک ہوں"))
        assertEquals("ru", DexOfflineTranslate.guessSource("Привет, как дела?"))
        assertEquals("tr", DexOfflineTranslate.guessSource("Nasılsın? Teşekkür ederim"))
        assertEquals("en", DexOfflineTranslate.guessSource("Where is the pharmacy?"))
        assertEquals("zh", DexOfflineTranslate.guessSource("你好吗"))
        assertTrue(DexOfflineTranslate.canTranslate("en", "fa", setOf("fa")))
        assertTrue(DexOfflineTranslate.canTranslate("fa", "ar", setOf("fa", "ar")))
        assertFalse(DexOfflineTranslate.canTranslate("fa", "ar", setOf("fa")))
        assertFalse(DexOfflineTranslate.canTranslate("en", "ps", setOf("ps")))
        assertFalse(DexOfflineTranslate.canTranslate("fa", "fa", setOf("fa")))
        assertFalse(DexOfflineTranslate.supports("ps"))
    }

    @Test
    fun cloudBackupAndNetworkRules() {
        assertEquals("https://x.workers.dev/abc/ai/chat", DexCloudAi.endpoint("https://x.workers.dev/abc/", "chat"))
        assertEquals("https://x.workers.dev/abc/ai/stt", DexCloudAi.endpoint("https://x.workers.dev/abc", "/stt"))
        assertEquals("", DexCloudAi.endpoint("", "chat"))
        val prompt = DexCloudAi.compactSystemPrompt(ctx, allowPhoneControl = true)
        assertTrue(prompt.contains("[ACTION:TIMER"))
        assertTrue(prompt.length < 4_500)
        assertFalse(DexCloudAi.compactSystemPrompt(ctx, allowPhoneControl = false).contains("[ACTION:"))
        assertTrue(DexConnectivity.isUsable(true, true))
        assertFalse(DexConnectivity.isUsable(true, false))
        assertFalse(DexConnectivity.isUsable(false, true))
        assertFalse(DexPhoneStt.isFatal(SpeechRecognizer.ERROR_NO_MATCH))
        assertFalse(DexPhoneStt.isFatal(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertTrue(DexPhoneStt.isFatal(SpeechRecognizer.ERROR_NETWORK))
        assertTrue(DexPhoneStt.isFatal(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
    }

    @Test
    fun ageLabels() {
        val now = 1_800_000_000_000L
        assertNull(dexAgeLabel(now - 10 * 60_000L, now, true, online = true))
        assertEquals("🕘 به‌روزرسانی: ۱۰ دقیقه پیش، آفلاین", dexAgeLabel(now - 10 * 60_000L, now, true, online = false))
        assertEquals("🕘 به‌روزرسانی: ۳ ساعت پیش", dexAgeLabel(now - 3 * 3_600_000L, now, true, online = true))
        assertEquals("🕘 Updated 2 days ago · offline", dexAgeLabel(now - 50 * 3_600_000L, now, false, online = false))
        assertNull(dexAgeLabel(0L, now, true, online = false))
    }
}
