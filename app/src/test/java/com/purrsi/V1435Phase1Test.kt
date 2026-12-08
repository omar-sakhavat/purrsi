package com.purrsi

import com.purrsi.feature.control.DexControlIntents
import com.purrsi.feature.control.DexScreenContext
import com.purrsi.feature.control.DexScreenContext.Kind
import com.purrsi.feature.control.DexScreenContext.Source
import com.purrsi.feature.memory.DexMemory
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.feature.notifs.DigestItem
import com.purrsi.feature.offline.DexFeatureIntents
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.LocalIntent
import com.purrsi.live.DexLiveCameraActivity
import com.purrsi.live.DexLiveVision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v14.3.5 — phase 1 of the assistant-gap upgrades: «این» = the screen, messages as personal context,
 * the live camera, cleaner memory, local photo / screenshot sharing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1435Phase1Test {

    // ------------------------------------------------------------------ 1) «این» = the screen

    @Test fun screenAsk_persian() {
        assertEquals(DexScreenContext.Ask(Kind.SUMMARIZE, false), DexScreenContext.parse("اینو خلاصه کن"))
        assertEquals(DexScreenContext.Ask(Kind.SUMMARIZE, true), DexScreenContext.parse("این صفحه رو خلاصه کن"))
        assertEquals(DexScreenContext.Ask(Kind.SUMMARIZE, true), DexScreenContext.parse("پرسی این مقاله رو خلاصه کن لطفا"))
        assertEquals(Kind.TRANSLATE, DexScreenContext.parse("اینو به انگلیسی ترجمه کن")?.kind)
        assertEquals(Kind.EXPLAIN, DexScreenContext.parse("این چیه؟")?.kind)
        assertEquals(DexScreenContext.Ask(Kind.EXPLAIN, true), DexScreenContext.parse("این صفحه چی میگه"))
        assertEquals(Kind.REMEMBER, DexScreenContext.parse("یادت باشه اینو")?.kind)
        assertEquals(Kind.REMEMBER, DexScreenContext.parse("اینو یادت باشه")?.kind)
        assertEquals(Kind.REMEMBER, DexScreenContext.parse("اینو ذخیره کن")?.kind)
    }

    @Test fun screenAsk_english() {
        assertEquals(DexScreenContext.Ask(Kind.SUMMARIZE, true), DexScreenContext.parse("summarize this page"))
        assertEquals(Kind.TRANSLATE, DexScreenContext.parse("translate this")?.kind)
        assertEquals(Kind.REMEMBER, DexScreenContext.parse("remember this")?.kind)
        assertEquals(DexScreenContext.Ask(Kind.EXPLAIN, true), DexScreenContext.parse("what does this page say"))
    }

    @Test fun screenAsk_notForSentencesWithTheirOwnText() {
        assertNull(DexScreenContext.parse("سلام رو ترجمه کن"))
        assertNull(DexScreenContext.parse("یادت باشه این هفته جلسه دارم"))
        assertNull(DexScreenContext.parse("یادت باشه تولد مادرم ۱۲ حمل است"))
        assertNull(DexScreenContext.parse("این رو برای علی بفرست")) // sending → shareText
        assertNull(DexScreenContext.parse("این هفته چه خبره"))
        assertNull(DexScreenContext.parse("این جمله رو به انگلیسی ترجمه کن: سلام"))
        assertNull(DexScreenContext.parse("ساعت چنده"))
    }

    @Test fun screenAsk_textTasksSkipTheScreenshot() {
        assertTrue(DexScreenContext.isTextTask("اینو خلاصه کن"))
        assertTrue(DexScreenContext.isTextTask("این صفحه چی میگه"))
        assertFalse(DexScreenContext.isTextTask("این چیه")) // could be a photo → the screenshot flow
        assertFalse(DexScreenContext.isTextTask("اینو یادت باشه"))
    }

    @Test fun screenOrLastReply() {
        // explicit «این صفحه» → always the screen
        assertEquals(Source.SCREEN, DexScreenContext.pick(true, true, 100, 500))
        // called over the app after the last reply → the screen
        assertEquals(Source.SCREEN, DexScreenContext.pick(false, true, 600, 500))
        // Purrsi answered after being called → «اینو» is that answer
        assertEquals(Source.REPLY, DexScreenContext.pick(false, true, 100, 500))
        assertEquals(Source.SCREEN, DexScreenContext.pick(false, true, 0, null))
        assertEquals(Source.REPLY, DexScreenContext.pick(true, false, 0, 500))
        assertEquals(Source.NONE, DexScreenContext.pick(false, false, 0, null))
    }

    @Test fun screenNote() {
        val n = DexScreenContext.noteFrom("Chrome", "Title\n\nFirst line\n" + "x".repeat(400))
        assertTrue(n.startsWith("📄 Chrome: Title · First line"))
        assertTrue(n.length <= 270)
        assertTrue(n.endsWith("…"))
    }

    @Test fun screenThis_classifiesBeforeMemoryAndTranslate() {
        assertEquals(LocalIntent.SCREEN_THIS, DexLocalBrain.classify("یادت باشه اینو"))
        assertEquals(LocalIntent.SCREEN_THIS, DexLocalBrain.classify("اینو به انگلیسی ترجمه کن"))
        assertEquals(LocalIntent.MEMORY_ADD, DexLocalBrain.classify("یادت باشه تولد مادرم ۱۲ حمل است"))
        assertEquals(LocalIntent.TRANSLATE, DexLocalBrain.classify("این متن را به انگلیسی ترجمه کن: سلام دوست من"))
    }

    @Test fun sendThisPage_marksTheScreen() {
        assertEquals("TEXT|telegram|علی|SCREEN", DexControlIntents.parse("این صفحه رو برای علی تو تلگرام بفرست")?.payload)
        assertEquals("TEXT|telegram|علی", DexControlIntents.parse("اینو برای علی تو تلگرام بفرست")?.payload)
    }

    // ------------------------------------------------------------------ 2) messages as personal context

    @Test fun personQuery() {
        assertEquals("علی", DexNotifDigest.personQuery("علی چی گفت؟")?.name)
        assertEquals("مریم", DexNotifDigest.personQuery("آخرین پیام مریم چی بود؟")?.name)
        assertEquals("علی", DexNotifDigest.personQuery("پیام علی رو بخون")?.name)
        assertEquals("مریم", DexNotifDigest.personQuery("از مریم پیامی دارم؟")?.name)
        assertEquals("مامان", DexNotifDigest.personQuery("مامان چی نوشت")?.name)
        assertEquals("ali", DexNotifDigest.personQuery("what did Ali say")?.name)
        assertEquals("sara", DexNotifDigest.personQuery("last message from Sara")?.name)
        val who = DexNotifDigest.personQuery("امروز کی پیام داده؟")
        assertNotNull(who); assertNull(who!!.name)
        assertNull(DexNotifDigest.personQuery("who messaged me today")!!.name)
        // not a person: apps, sending, the general summary
        assertNull(DexNotifDigest.personQuery("پیام های تلگرام رو بخون"))
        assertNull(DexNotifDigest.personQuery("آخرین پیام تلگرام"))
        assertNull(DexNotifDigest.personQuery("به علی بگو سلام"))
        assertNull(DexNotifDigest.personQuery("اعلان هام چی بود"))
        assertNull(DexNotifDigest.personQuery("پیام های جدید رو بخون"))
    }

    @Test fun personQuery_classify() {
        assertEquals(LocalIntent.NOTIFS_PERSON, DexLocalBrain.classify("علی چی گفت؟"))
        assertEquals(LocalIntent.NOTIFS_PERSON, DexLocalBrain.classify("امروز کی پیام داده؟"))
        assertEquals(LocalIntent.NOTIFS, DexLocalBrain.classify("اعلان‌هام چی بود؟"))
    }

    private val now = 1_800_000_000_000L
    private fun item(pkg: String, title: String, text: String, minsAgo: Long) =
        DigestItem(pkg, if (pkg.contains("telegram")) "Telegram" else "WhatsApp", title, text, now - minsAgo * 60_000L, "k$minsAgo")

    @Test fun personAnswer() {
        val items = listOf(
            item("org.telegram.messenger", "علی", "سلام، فردا میای؟", 50),
            item("org.telegram.messenger", "علی (2 پیام)", "ساعت ۵ خوبه", 10),
            item("com.whatsapp", "مریم", "رسیدم", 5),
            item("org.telegram.messenger", "گروه خانواده", "علی: عکس‌ها رو فرستادم", 3)
        )
        val ali = DexNotifDigest.personAnswerFor(items, DexNotifDigest.PersonAsk("علی"), true, now, now - 24 * 3_600_000L)
        assertTrue(ali, ali.contains("۳ پیام"))
        assertTrue(ali, ali.contains("ساعت ۵ خوبه"))
        assertTrue(ali, ali.contains("عکس‌ها رو فرستادم")) // «علی: …» inside a group
        val maryam = DexNotifDigest.personAnswerFor(items, DexNotifDigest.PersonAsk("مریم"), true, now, 0)
        assertTrue(maryam, maryam.startsWith("آخرین پیام مریم") && maryam.contains("۵ دقیقه پیش"))
        val none = DexNotifDigest.personAnswerFor(items, DexNotifDigest.PersonAsk("رضا"), true, now, 0)
        assertTrue(none.contains("ندیدم"))
        val who = DexNotifDigest.personAnswerFor(items, DexNotifDigest.PersonAsk(null), false, now, now - 60 * 60_000L)
        assertTrue(who, who.startsWith("3 people messaged you today"))
    }

    // ------------------------------------------------------------------ 3) live camera

    @Test fun liveCamera() {
        assertEquals("LIVE_CAMERA", DexFeatureIntents.parse("با دوربین ببین")?.cmd)
        assertEquals("LIVE_CAMERA", DexFeatureIntents.parse("ببین دستم چیه")?.cmd)
        assertEquals("LIVE_CAMERA", DexFeatureIntents.parse("what am I holding")?.cmd)
        assertEquals(LocalIntent.LIVE_CAMERA, DexLocalBrain.classify("با دوربین ببین"))
        assertTrue(DexFeatureIntents.parse("دوربین رو باز کن")?.cmd != "LIVE_CAMERA") // the camera app
        assertEquals("x", DexLiveVision.frameFor(true, "x", 1_000, 3_000))
        assertNull(DexLiveVision.frameFor(true, "x", 1_000, 9_000)) // too old
        assertNull(DexLiveVision.frameFor(false, "x", 1_000, 1_500)) // camera closed
        assertEquals(1280 to 720, DexLiveCameraActivity.pickSize(listOf(1920 to 1080, 1280 to 720, 640 to 480, 1280 to 960)))
        assertEquals(640 to 480, DexLiveCameraActivity.pickSize(listOf(1920 to 1080, 640 to 480)))
        assertEquals(360 to 640, DexLiveCameraActivity.scaled(1080, 1920, 640))
    }

    // ------------------------------------------------------------------ 4) cleaner memory

    @Test fun junkFacts() {
        listOf("hello Purrsi", "سلام پرسی", "user greeted Purrsi", "کاربر سلام کرد", "ممنون", "The user is tired today", "What is the weather?")
            .forEach { assertTrue(it, DexMemory.isJunkFact(it)) }
        listOf("تولد مادرش ۱۲ حمل است", "likes good coffee", "My name is Sara", "اسمش سارا است")
            .forEach { assertFalse(it, DexMemory.isJunkFact(it)) }
    }

    // ------------------------------------------------------------------ 5) local photo / screenshot share

    @Test fun shareStaysLocal() {
        fun p(s: String) = DexControlIntents.parse(s)
        assertEquals("SCREENSHOT||علی", p("اسکرین شات رو برای علی بفرست")?.payload)
        assertEquals("PHOTO|telegram|مریم", p("عکسو برای مریم تو تلگرام بفرست")?.payload)
        assertEquals("PHOTO||علی", p("عکسی که گرفتم رو برای علی بفرست")?.payload)
        assertEquals("PHOTO||مامان", p("تازه ترین عکس رو برای مامان بفرست")?.payload)
        assertEquals("SCREENSHOT||ali", p("send the screenshot to ali")?.payload)
        assertTrue(p("یه عکس از گربه برای علی بفرست")?.cmd != "SHARE")
    }
}
