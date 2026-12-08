package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.DexLocalCommands
import com.purrsi.feature.offline.LocalIntent
import com.purrsi.live.DexQuotaMeter
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiRegionCloakEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/** v14.3.0 — Gemma 4 backup, free-quota meter, alarms / reminders / notes / translations on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1430QuotaLocalTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val kabul = ZoneId.of("Asia/Kabul")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, 7, h, m, 0, 0, kabul)

    // ------------------------------------------------------------------ Gemma 4 + quota

    @Test
    fun gemmaIsTheBackupAfterFlashLite() {
        val chain = GeminiRegionCloakEngine.defaultMultimodalModelChain
        assertEquals("gemini-3.5-flash-lite", chain[0])
        assertEquals("gemini-3.1-flash-lite", chain[1])
        assertEquals("gemma-4-26b-a4b-it", chain[2])
        assertTrue(chain.indexOf("gemma-4-31b-it") < chain.indexOf("gemini-3.8-flash"))
        assertEquals("MINIMAL", GeminiRegionCloakEngine.defaultThinkingLevel("gemma-4-26b-a4b-it"))
        assertEquals("LOW", GeminiRegionCloakEngine.defaultThinkingLevel("gemini-3.5-flash-lite"))
        assertNull(GeminiRegionCloakEngine.defaultThinkingLevel("gemini-3.8-flash-tts"))
        assertEquals("MINIMAL", GeminiChatClient.agentThinkingLevel("gemma-4-26b-a4b-it"))
        assertEquals("Gemma 4 26B", GeminiRegionCloakEngine.shortModelLabel("gemma-4-26b-a4b-it"))
        assertEquals("3.5-flash-lite", GeminiRegionCloakEngine.shortModelLabel("gemini-3.5-flash-lite"))
        assertTrue(GeminiChatClient.AGENT_MODELS.indexOf("gemma-4-26b-a4b-it") in 1..3)
    }

    @Test
    fun backgroundJobsGoToGemmaWhenFastQuotaIsLow() {
        val chain = GeminiRegionCloakEngine.defaultMultimodalModelChain
        assertEquals(chain, GeminiChatClient.backgroundOrder(chain, fastLow = false))
        val low = GeminiChatClient.backgroundOrder(chain, fastLow = true)
        assertTrue(low[0].startsWith("gemma-4"))
        assertEquals(chain.toSet(), low.toSet())
    }

    @Test
    fun quotaMeterCountsPerPacificDay() {
        DexQuotaMeter.reset(ctx)
        val t = 1_796_000_000_000L
        assertEquals("gemini-3.5-flash-lite", DexQuotaMeter.modelFromPath("/v1beta/models/gemini-3.5-flash-lite:generateContent"))
        assertNull(DexQuotaMeter.modelFromPath("/v1beta/models?pageSize=100"))
        assertEquals(500, DexQuotaMeter.limitFor("gemini-3.5-flash-lite"))
        assertEquals(20, DexQuotaMeter.limitFor("gemini-3.8-flash"))
        assertEquals(14_400, DexQuotaMeter.limitFor("gemma-4-31b-it"))
        assertNull(DexQuotaMeter.limitFor("gemini-4-hydrogen"))
        repeat(3) { DexQuotaMeter.record(ctx, "gemini-3.5-flash-lite", t) }
        assertEquals(3, DexQuotaMeter.used(ctx, "gemini-3.5-flash-lite", t))
        assertEquals(497, DexQuotaMeter.remaining(ctx, "gemini-3.5-flash-lite", t))
        DexQuotaMeter.markExhausted("gemini-3.8-flash", ctx, t)
        assertEquals(0, DexQuotaMeter.remaining(ctx, "gemini-3.8-flash", t))
        val s = DexQuotaMeter.summary(ctx, nowMs = t)
        assertEquals(1000, s.fastTotal); assertEquals(997, s.fastLeft)
        assertEquals(40, s.strongTotal); assertEquals(20, s.strongLeft)
        assertEquals(28_800, s.gemmaTotal)
        assertFalse(DexQuotaMeter.isFastLow(ctx, t))
        repeat(500) { DexQuotaMeter.record(ctx, "gemini-3.1-flash-lite", t) }
        assertFalse(DexQuotaMeter.isFastLow(ctx, t)) // 497 of 1000 left
        repeat(360) { DexQuotaMeter.record(ctx, "gemini-3.5-flash-lite", t) } // 137 of 1000 left (< 15 %)
        assertTrue(DexQuotaMeter.isFastLow(ctx, t))
        assertTrue(DexQuotaMeter.line(ctx, true, t).contains("سهمیه"))
        // next Pacific day → fresh numbers
        val tomorrow = t + 24 * 3_600_000L
        assertEquals(0, DexQuotaMeter.used(ctx, "gemini-3.5-flash-lite", tomorrow))
        assertEquals(20, DexQuotaMeter.remaining(ctx, "gemini-3.8-flash", tomorrow))
        DexQuotaMeter.reset(ctx)
    }

    // ------------------------------------------------------------------ clock parsing

    @Test
    fun clockTimesInPersianAndEnglish() {
        fun h(s: String) = DexLocalCommands.parseClock(s)?.let { DexLocalCommands.hour24(it) to it.minute }
        assertEquals(7 to 0, h("ساعت ۷ صبح بیدارم کن"))
        assertEquals(6 to 30, h("ساعت شش و نیم بیدارم کن"))
        assertEquals(6 to 15, h("آلارم ۶ و ربع"))
        assertEquals(17 to 20, h("ساعت ۵ و ۲۰ دقیقه بعد از ظهر"))
        assertEquals(21 to 0, h("ساعت ۹ شب"))
        assertEquals(4 to 45, h("ساعت ۵ کم ربع"))
        assertEquals(7 to 30, h("ساعت ۰۷:۳۰"))
        assertEquals(13 to 0, h("ساعت ۱ ظهر"))
        assertEquals(6 to 30, h("wake me up at 6:30"))
        assertEquals(19 to 0, h("alarm 7 pm"))
        assertEquals(7 to 0, h("set an alarm at 7"))
        assertNull(h("آلارم بذار"))
        assertNull(h("یک ساعت دیگه"))
    }

    @Test
    fun alarms() {
        assertEquals(DexLocalCommands.AlarmSpec(7, 0), DexLocalCommands.parseAlarm("ساعت ۷ صبح بیدارم کن"))
        assertEquals(DexLocalCommands.AlarmSpec(5, 30), DexLocalCommands.parseAlarm("فردا ساعت پنج و نیم بیدارم کن"))
        assertEquals(DexLocalCommands.AlarmSpec(6, 45), DexLocalCommands.parseAlarm("wake me up at 6:45"))
        assertNull(DexLocalCommands.parseAlarm("آلارم ساعت ۷ رو خاموش کن"))
        assertNull(DexLocalCommands.parseAlarm("آلارم بعدی کیه"))
        assertNull(DexLocalCommands.parseAlarm("هر روز ساعت ۶ بیدارم کن"))
        assertNull(DexLocalCommands.parseAlarm("ساعت چنده"))
        assertEquals(LocalIntent.ALARM, DexLocalBrain.classify("ساعت ۷ صبح بیدارم کن"))
    }

    @Test
    fun remindersWithDaysAndClockTimes() {
        val r = DexLocalCommands.parseReminder("فردا ساعت ۵ یادم بنداز به مادرم زنگ بزنم", at(20))
        assertNotNull(r); r!!
        assertEquals(1, r.dayOffset); assertEquals(17, r.hour); assertEquals(0, r.minute)
        assertEquals(21 * 60, r.minutes)
        assertEquals("به مادرم زنگ بزنم", r.title)

        val r2 = DexLocalCommands.parseReminder("۲۰ دقیقه دیگه یادم بنداز آب بخورم", at(10))!!
        assertEquals(20, r2.minutes); assertEquals("آب بخورم", r2.title)

        val r3 = DexLocalCommands.parseReminder("یک ساعت و نیم دیگه یادم بنداز", at(10))!!
        assertEquals(90, r3.minutes)

        // «ساعت ۸» at 10:00 → 20:00 today
        val r4 = DexLocalCommands.parseReminder("ساعت ۸ یادم بنداز قرص بخورم", at(10))!!
        assertEquals(0, r4.dayOffset); assertEquals(20, r4.hour)
        assertEquals("قرص بخورم", r4.title)

        // «ساعت ۸ صبح» at 10:00 → tomorrow 08:00
        val r5 = DexLocalCommands.parseReminder("ساعت ۸ صبح یادم بنداز", at(10))!!
        assertEquals(1, r5.dayOffset); assertEquals(8, r5.hour)

        // just «فردا» → 09:00 tomorrow
        val r6 = DexLocalCommands.parseReminder("فردا یادم بنداز نان بخرم", at(22))!!
        assertEquals(1, r6.dayOffset); assertEquals(9, r6.hour); assertEquals("نان بخرم", r6.title)

        val r7 = DexLocalCommands.parseReminder("remind me tomorrow at 9 am to pay the rent", at(12))!!
        assertEquals(1, r7.dayOffset); assertEquals(9, r7.hour); assertEquals("pay the rent", r7.title)

        val r8 = DexLocalCommands.parseReminder("ساعت ۵ و ۲۰ دقیقه بعد از ظهر یادم بنداز", at(9))!!
        assertEquals(17, r8.hour); assertEquals(20, r8.minute)

        assertNull(DexLocalCommands.parseReminder("یادم بنداز", at(9)))
        assertNull(DexLocalCommands.parseReminder("هر روز ساعت ۸ یادم بنداز", at(9)))
        assertEquals(LocalIntent.REMINDER, DexLocalBrain.classify("فردا ساعت ۵ یادم بنداز به مادرم زنگ بزنم"))
        assertEquals(LocalIntent.REMINDER, DexLocalBrain.classify("۲۰ دقیقه دیگه یادم بنداز آب بخورم"))
    }

    @Test
    fun notes() {
        assertEquals("فردا نان بخرم", DexLocalCommands.parseNote("یادداشت کن فردا نان بخرم"))
        assertEquals("قبض برق", DexLocalCommands.parseNote("یادداشت کن که قبض برق"))
        assertEquals("call the bank", DexLocalCommands.parseNote("take a note: call the bank"))
        assertNull(DexLocalCommands.parseNote("یادداشت‌هام رو نشون بده"))
        assertEquals(LocalIntent.NOTE, DexLocalBrain.classify("یادداشت کن فردا نان بخرم"))
        assertEquals(LocalIntent.VOICE_NOTE, DexLocalBrain.classify("یادداشت صوتی بگیر"))
    }

    @Test
    fun translations() {
        assertEquals(DexLocalCommands.TranslateSpec("en", "سلام دوست من"), DexLocalCommands.parseTranslate("این متن را به انگلیسی ترجمه کن: سلام دوست من"))
        assertEquals(DexLocalCommands.TranslateSpec("en", "صبح بخیر"), DexLocalCommands.parseTranslate("صبح بخیر رو به انگلیسی ترجمه کن"))
        assertEquals(DexLocalCommands.TranslateSpec("tr", "تشکر"), DexLocalCommands.parseTranslate("تشکر به ترکی چی میشه؟"))
        assertEquals(DexLocalCommands.TranslateSpec("ar", "خوش آمدید"), DexLocalCommands.parseTranslate("به عربی ترجمه کن خوش آمدید"))
        assertEquals(DexLocalCommands.TranslateSpec("fa", "good night"), DexLocalCommands.parseTranslate("translate good night to Persian"))
        assertEquals(DexLocalCommands.TranslateSpec("de", "thank you"), DexLocalCommands.parseTranslate("how do you say thank you in German?"))
        assertNull(DexLocalCommands.parseTranslate("زیرنویس ویدیو رو به انگلیسی ترجمه کن"))
        assertNull(DexLocalCommands.parseTranslate("مترجم انگلیسی رو روشن کن"))
        assertNull(DexLocalCommands.parseTranslate("ترجمه کن"))
        assertEquals(LocalIntent.TRANSLATE, DexLocalBrain.classify("این متن را به انگلیسی ترجمه کن: سلام دوست من"))
    }

    @Test
    fun oldIntentsUnchanged() {
        assertEquals(LocalIntent.TIME, DexLocalBrain.classify("ساعت چنده؟"))
        assertEquals(LocalIntent.TIMER, DexLocalBrain.classify("تایمر ۱۰ دقیقه"))
        assertEquals(LocalIntent.NONE, DexLocalBrain.classify("یک شعر کوتاه درباره هرات بگو"))
        assertTrue(DexLocalBrain.explainForQa(ctx, "یادداشت کن فردا نان بخرم").startsWith("intent=NOTE"))
    }
}
