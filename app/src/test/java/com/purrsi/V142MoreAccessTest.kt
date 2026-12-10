package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.feature.control.DexAgent
import com.purrsi.feature.control.DexConfirm
import com.purrsi.feature.control.DexControlIntents
import com.purrsi.feature.control.DexLife
import com.purrsi.feature.control.DexMessaging
import com.purrsi.feature.control.DexPhoneControl
import com.purrsi.feature.control.DexTgLinks
import com.purrsi.feature.control.PhoneGroup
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
import java.time.LocalDate
import java.time.LocalTime

/** v14.2 — more phone access: messengers, calls, gallery / files, calendar / steps / places / status, multi-step agent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V142MoreAccessTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun newPhrasesAreUnderstoodOffline() {
        val cases = mapOf(
            "به علی در تلگرام بگو دارم میام" to "REPLY",
            "پیام های جدید واتساپ رو بخون" to "READ_MSGS",
            "جواب بده" to "CALL_CTRL",
            "تماس رو قطع کن" to "CALL_CTRL",
            "تماس های بی پاسخ" to "CALL_LOG",
            "شماره علی چنده" to "CONTACT_NUM",
            "فردا ساعت ۵ جلسه با رضا بذار" to "EVENT_ADD",
            "امروز چند قدم راه رفتم" to "STEPS",
            "وقتی رسیدم خونه یادم بنداز نون بخرم" to "GEO_REMIND",
            "اینجا رو خونه ذخیره کن" to "PLACE_SAVE",
            "آخرین عکسم رو ببین" to "LAST_PHOTO",
            "اسکرین شات آخر رو برای مریم بفرست" to "SHARE",
            "متن کپی شده رو ترجمه کن" to "CLIP",
            "اعلان ها رو پاک کن" to "NOTIF",
            "حالت رانندگی رو روشن کن" to "DRIVE",
            "باتری کی پر میشه" to "BATTERY",
            "چقدر جا دارم" to "STORAGE",
            "امروز چقدر اینترنت مصرف کردم" to "DATA",
            "زنگ بعدی کیه" to "ALARMS",
            "سلفی بگیر با تایمر ۳ ثانیه" to "CAMERA",
            "answer the call" to "CALL_CTRL",
            "read my new telegram messages" to "READ_MSGS",
            "how many steps today" to "STEPS"
        )
        cases.forEach { (p, cmd) ->
            val f = DexControlIntents.parse(p)
            assertEquals(p, cmd, f?.cmd)
            assertTrue("$cmd must be executable", cmd in DexPhoneControl.CMDS)
            assertEquals(p, LocalIntent.PHONE_CONTROL, DexLocalBrain.classify(p))
        }
        assertEquals("telegram|علی|دارم میام", DexControlIntents.parse("به علی در تلگرام بگو دارم میام")?.payload)
        assertEquals("SELFIE|3", DexControlIntents.parse("سلفی بگیر با تایمر ۳ ثانیه")?.payload)
        // the old local answers still win
        assertEquals(LocalIntent.BATTERY, DexLocalBrain.classify("شارژ باتری چقدر مانده"))
        assertEquals(LocalIntent.TIMER, DexLocalBrain.classify("تایمر ۱۰ دقیقه"))
        assertNull(DexControlIntents.parse("یک شعر کوتاه درباره هرات بگو"))
    }

    @Test
    fun everyNewCommandHasItsGroup() {
        assertEquals(PhoneGroup.MESSAGING, DexPhoneControl.groupOf("REPLY"))
        assertEquals(PhoneGroup.MESSAGING, DexPhoneControl.groupOf("DRIVE"))
        assertEquals(PhoneGroup.CALLS, DexPhoneControl.groupOf("CALL_CTRL"))
        assertEquals(PhoneGroup.CALLS, DexPhoneControl.groupOf("CONTACT_SAVE"))
        assertEquals(PhoneGroup.MEDIA, DexPhoneControl.groupOf("CAMERA"))
        assertEquals(PhoneGroup.MEDIA, DexPhoneControl.groupOf("CLIP"))
        assertEquals(PhoneGroup.LIFE, DexPhoneControl.groupOf("GEO_REMIND"))
        assertEquals(PhoneGroup.LIFE, DexPhoneControl.groupOf("BATTERY"))
        assertEquals(PhoneGroup.AGENT, DexPhoneControl.groupOf("AGENT"))
        // old groups unchanged
        assertEquals(PhoneGroup.COMM, DexPhoneControl.groupOf("SMS"))
        assertEquals(PhoneGroup.VOICE, DexPhoneControl.groupOf("TAP"))
        // private things are refused on the lock screen, call answering is not
        assertTrue("REPLY" in DexPhoneControl.PRIVATE_CMDS)
        assertTrue("READ_MSGS" in DexPhoneControl.PRIVATE_CMDS)
        assertTrue("AGENT" in DexPhoneControl.PRIVATE_CMDS)
        assertFalse("CALL_CTRL" in DexPhoneControl.PRIVATE_CMDS)
        PhoneGroup.entries.forEach { assertTrue(DexPhoneControl.groupName(ctx, it).isNotBlank()) }
    }

    @Test
    fun switchesAndLockScreen() {
        listOf(PhoneGroup.MESSAGING, PhoneGroup.CALLS, PhoneGroup.MEDIA, PhoneGroup.LIFE, PhoneGroup.AGENT).forEach {
            assertTrue("${it.name} is on by default", DexPhoneControl.enabled(ctx, it))
        }
        DexPhoneControl.setEnabled(ctx, PhoneGroup.LIFE, false)
        assertTrue(DexPhoneControl.execute(ctx, "STORAGE", "").contains("Settings") || DexPhoneControl.execute(ctx, "STORAGE", "").contains("تنظیمات"))
        DexPhoneControl.setEnabled(ctx, PhoneGroup.LIFE, true)
        assertTrue(DexPhoneControl.execute(ctx, "STORAGE", "").contains("GB") || DexPhoneControl.execute(ctx, "STORAGE", "").contains("گیگابایت"))
        try {
            DexPhoneControl.lockedOverride = true
            val r = DexPhoneControl.execute(ctx, "READ_MSGS", "")
            assertTrue(r, r.contains("قفل") || r.contains("locked"))
            val a = DexPhoneControl.execute(ctx, "AGENT", "open telegram")
            assertTrue(a, a.contains("قفل") || a.contains("locked"))
            // The next alarm is public; dismissing one remains blocked while locked.
            val nextAlarm = DexPhoneControl.execute(ctx, "ALARMS", "NEXT")
            assertFalse(nextAlarm, nextAlarm.contains("گوشی قفل است") || nextAlarm.contains("phone is locked"))
            val dismiss = DexPhoneControl.execute(ctx, "ALARMS", "DISMISS|07:30")
            assertTrue(dismiss, dismiss.contains("قفل") || dismiss.contains("locked"))
        } finally {
            DexPhoneControl.lockedOverride = null
        }
    }

    @Test
    fun agentHelpers() {
        val s = DexAgent.parseStep("Sure!\n```json\n{\"action\":\"tap\",\"id\":4,\"sensitive\":false,\"say\":\"باز کردن چت\"}\n```")
        assertNotNull(s)
        assertEquals("tap", s!!.action)
        assertEquals(4, s.id)
        assertEquals("type", DexAgent.parseStep("{\"action\":\"type\",\"id\":2,\"text\":\"سلام\"}")?.action)
        assertEquals("سلام", DexAgent.parseStep("{\"action\":\"type\",\"id\":2,\"text\":\"سلام\"}")?.text)
        assertNull(DexAgent.parseStep("I can't do that"))
        assertNull(DexAgent.parseStep("{\"action\":\"format_phone\"}"))
        // anything that sends / buys / deletes is confirmed first
        assertTrue(DexAgent.isSensitive("Send", false))
        assertTrue(DexAgent.isSensitive("ارسال", false))
        assertTrue(DexAgent.isSensitive("پرداخت نهایی", false))
        assertTrue(DexAgent.isSensitive("Delete chat", false))
        assertTrue(DexAgent.isSensitive("whatever", true))
        // An explicit model safety flag always wins; harmless labels are exempt only without that flag.
        assertTrue(DexAgent.isSensitive("search chat global", true))
        assertTrue(DexAgent.isSensitive("Saved Messages", true))
        assertFalse(DexAgent.isSensitive("search chat global", false))
        assertFalse(DexAgent.isSensitive("Saved Messages", false))
        assertTrue(DexAgent.isSensitive("Delete chat", false))
        assertTrue(DexAgent.isSensitive("Send", true))
        assertTrue(DexAgent.isSensitive("(no label)", true))
        assertEquals("tapxy", DexAgent.parseStep("{\"action\":\"tapxy\",\"x\":500,\"y\":930}")?.action)
        assertEquals(930, DexAgent.parseStep("{\"action\":\"tapxy\",\"x\":500,\"y\":930}")?.y)
        val pe = DexAgent.parseStep("{\"action\":\"tap\",\"id\":3,\"progress\":\"chat open; text left\",\"expect\":\"text box focused\"}")
        assertEquals("chat open; text left", pe?.progress)
        assertEquals("text box focused", pe?.expect)
        // a cut-off answer is still usable (v14.2.6)
        val cut = DexAgent.parseStep("{\"action\": \"type\", \"id\": 4, \"text\": \"QA test\", \"sensitive\": false, \"expect\": \"text in bo")
        assertEquals("type", cut?.action); assertEquals(4, cut?.id); assertEquals("QA test", cut?.text)
        assertNull(DexAgent.parseStep("{\"id\": 4"))
        assertTrue(DexAgent.prompt(false, "g", "p", "1. [button] Send", emptyList(), 2, "half done", "chat opens").contains("YOU EXPECTED: chat opens"))
        assertEquals("\"Search\"", com.purrsi.feature.control.DexUiMask.mask("Search"))
        assertEquals("‹9ch›", com.purrsi.feature.control.DexUiMask.mask("Ali Rezai"))
        assertFalse(DexAgent.isSensitive("Search", false))
        assertFalse(DexAgent.isSensitive("علی رضایی", false))
        val p = DexAgent.prompt(true, "goal", "org.telegram.messenger", "1. [button] Search", emptyList(), 1)
        assertTrue(p.contains("JSON") && p.contains("org.telegram.messenger") && p.contains("Persian"))
        assertFalse(DexAgent.running())
    }

    @Test
    fun lifeHelpers() {
        // steps: new day starts from the last counter; a reboot resets the base
        assertEquals(1000f to "d2", DexLife.stepBase("d1", 0f, 1000f, 1500f, "d2"))
        assertEquals(500f to "d2", DexLife.stepBase("d2", 500f, 900f, 1500f, "d2"))
        assertEquals(0f to "d2", DexLife.stepBase("d2", 500f, 900f, 20f, "d2"))
        assertEquals("home", DexLife.placeKey("خونه"))
        assertEquals("home", DexLife.placeKey("منزل"))
        assertEquals("work", DexLife.placeKey("سر کار"))
        assertEquals("work", DexLife.placeKey("the office"))
        assertEquals("باشگاه", DexLife.placeKey("باشگاه"))
        val today = LocalDate.of(2026, 12, 4)
        val w = DexLife.whenText(true, today.plusDays(1), LocalTime.of(17, 0), today)
        assertTrue(w, w.startsWith("فردا") && w.contains("۱۷:۰۰"))
        assertTrue(DexLife.whenText(false, today, null, today).contains("all day"))
        val st = DexLife.storageText(true, 23L * 1024 * 1024 * 1024, 128L * 1024 * 1024 * 1024)
        assertTrue(st, st.contains("۲۳٫۰") && st.contains("۱۲۸"))
        assertEquals("23.0 GB free of 128 GB (82% used)", DexLife.storageText(false, 23L * 1024 * 1024 * 1024, 128L * 1024 * 1024 * 1024))
        assertEquals("15 MB", DexLife.mb(false, 15L * 1024 * 1024))
    }

    @Test
    fun messagingHelpers() {
        assertEquals("93700123456", DexMessaging.waNumber("0700 123 456"))
        assertEquals("989121234567", DexMessaging.waNumber("09121234567"))
        assertEquals("447700900123", DexMessaging.waNumber("+44 7700 900123"))
        assertTrue(DexMessaging.packagesFor("telegram").contains("org.telegram.messenger"))
        DexMessaging.clearForTest()
        val r = DexMessaging.read(ctx, "")
        assertTrue(r.isNotBlank())
        assertFalse(DexMessaging.driving(ctx))
        DexMessaging.setDriving(ctx, true)
        assertTrue(DexMessaging.driving(ctx))
        DexMessaging.setDriving(ctx, false)
        assertFalse(DexMessaging.driving(ctx))
    }

    @Test
    fun confirmRunsOnlyAfterOk() {
        var ran = 0
        var cancelled = 0
        val t1 = DexConfirm.ask(ctx, 47999, "t", "b", "OK", onCancel = { cancelled++ }) { ran++ }
        assertTrue(DexConfirm.resolve(ctx, t1, false))
        assertEquals(0, ran); assertEquals(1, cancelled)
        assertFalse("already resolved", DexConfirm.resolve(ctx, t1, true))
        val t2 = DexConfirm.ask(ctx, 47998, "t", "b", "OK") { ran++ }
        assertTrue(DexConfirm.resolve(ctx, t2, true))
        assertEquals(1, ran)
    }

    @Test
    fun aiTagsAndLiveToolsAreDeclared() {
        val p = PurrsiActionExecutor.CHAT_ACTION_PROMPT_SUFFIX
        listOf("[ACTION:REPLY:", "[ACTION:READ_MSGS:", "[ACTION:CALL_CTRL:ANSWER]", "[ACTION:EVENT_ADD:", "[ACTION:GEO_REMIND:",
            "[ACTION:STEPS]", "[ACTION:LAST_PHOTO:", "[ACTION:SHARE:", "[ACTION:CLIP:", "[ACTION:CAMERA:", "[ACTION:AGENT:", "[ACTION:DRIVE:ON]"
        ).forEach { assertTrue(it, p.contains(it)) }
    }

    @Test
    fun agentLinksAreFilteredAndContactsResolvedLocally() {
        val st = DexAgent.parseStep("{\"action\":\"link\",\"text\":\"tg://resolve?domain=durov\"}")
        assertEquals("link", st?.action)
        assertEquals("tg://resolve?domain=durov", DexAgent.resolveLink(ctx, "tg://resolve?domain=durov"))
        assertEquals("https://m.youtube.com/results?search_query=cats", DexAgent.resolveLink(ctx, " https://m.youtube.com/results?search_query=cats "))
        assertNull(DexAgent.resolveLink(ctx, "intent://x#Intent;end"))
        assertNull(DexAgent.resolveLink(ctx, "javascript:alert(1)"))
        assertNull(DexAgent.resolveLink(ctx, "file:///sdcard/a.txt"))
        // unknown contact → refused, the placeholder never leaks into a real link
        assertNull(DexAgent.resolveLink(ctx, "https://wa.me/{phone:Nobody Here}?text=hi"))
        assertTrue(DexAgent.prompt(false, "g", "pkg", "screen", emptyList(), 1).contains("link"))
    }

    @Test
    fun telegramSavedMessagesAndMoreLinks() {
        // Saved Messages / myself is recognised in both languages; a real name is not
        assertTrue(DexTgLinks.isSelf("پیام‌های ذخیره‌شده"))
        assertTrue(DexTgLinks.isSelf("Saved Messages"))
        assertTrue(DexTgLinks.isSelf("خودم"))
        assertFalse(DexTgLinks.isSelf("علی"))
        assertTrue(DexTgLinks.mentionsSaved("Open Telegram, open Saved Messages, type QA test"))
        assertFalse(DexTgLinks.mentionsSaved("open telegram and message Ali"))
        assertEquals(DexTgLinks.openMessageUri(42L).toString(), "tg://openmessage?user_id=42")
        // voice phrases → REPLY to Saved Messages in Telegram
        assertEquals("telegram|پیام های ذخیره شده|سلام خوبی", DexControlIntents.parse("تو پیام‌های ذخیره‌شده تلگرام بنویس سلام خوبی")?.payload)
        assertEquals("telegram|saved messages|buy milk", DexControlIntents.parse("send buy milk to my telegram saved messages")?.payload)
        assertEquals("telegram|علی|دارم میام", DexControlIntents.parse("به علی در تلگرام بگو دارم میام")?.payload)
        // more link types; unknown contacts / pages are refused
        assertEquals("settings:wifi", DexAgent.resolveLink(ctx, "settings:wifi"))
        assertNull(DexAgent.resolveLink(ctx, "settings:launch_rockets"))
        assertNull(DexAgent.resolveLink(ctx, "tg://openmessage?user_id={tg:Nobody Here}"))
        assertNull(DexAgent.resolveLink(ctx, "tel:{phone:Nobody Here}"))
        assertEquals("tg://msg_url?url=hi", DexAgent.resolveLink(ctx, "tg://msg_url?url=hi"))
        assertEquals("whatsapp://send?text=hi", DexAgent.resolveLink(ctx, "whatsapp://send?text=hi"))
        val p = DexAgent.prompt(false, "g", "pkg", "screen", emptyList(), 1)
        assertTrue(p.contains("{tg:me}") && p.contains("settings:wifi") && p.contains("msg_url"))
    }
}
