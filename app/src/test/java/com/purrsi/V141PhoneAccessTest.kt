package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.diag.DexQaAgent
import com.purrsi.diag.DexQaPhone
import com.purrsi.feature.control.DexControlIntents
import com.purrsi.feature.control.DexLockScreen
import com.purrsi.feature.control.DexPhoneControl
import com.purrsi.feature.control.PhoneGroup
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.FeatureCmd
import com.purrsi.feature.offline.LocalIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v14.1 — phone access: voice control, lock screen, settings control, calls / SMS / calendar / location. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V141PhoneAccessTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun phrasesAreUnderstoodOffline() {
        val cases = mapOf(
            "برگرد" to FeatureCmd("NAV", "BACK"),
            "برو صفحه اصلی" to FeatureCmd("NAV", "HOME"),
            "گوشی رو قفل کن" to FeatureCmd("NAV", "LOCK"),
            "اسکرین‌شات بگیر" to FeatureCmd("NAV", "SCREENSHOT"),
            "برنامه‌های اخیر" to FeatureCmd("NAV", "RECENTS"),
            "go back" to FeatureCmd("NAV", "BACK"),
            "take a screenshot" to FeatureCmd("NAV", "SCREENSHOT"),
            "روی ارسال بزن" to FeatureCmd("TAP", "ارسال"),
            "tap send" to FeatureCmd("TAP", "send"),
            "برو پایین" to FeatureCmd("SCROLL", "DOWN"),
            "برو بالا" to FeatureCmd("SCROLL", "UP"),
            "نور صفحه رو کم کن" to FeatureCmd("BRIGHTNESS", "DOWN"),
            "نور صفحه ۴۰ درصد" to FeatureCmd("BRIGHTNESS", "40"),
            "روشنایی خودکار" to FeatureCmd("BRIGHTNESS", "AUTO"),
            "چرخش خودکار رو خاموش کن" to FeatureCmd("ROTATION", "OFF"),
            "مزاحم نشوید رو روشن کن" to FeatureCmd("DND", "ON"),
            "مزاحم نشوید رو خاموش کن" to FeatureCmd("DND", "OFF"),
            "گوشی رو سایلنت کن" to FeatureCmd("RINGER", "SILENT"),
            "صدای زنگ رو زیاد کن" to FeatureCmd("RING_VOLUME", "UP"),
            "وای فای رو روشن کن" to FeatureCmd("PANEL", "WIFI"),
            "امروز چقدر با گوشی کار کردم" to FeatureCmd("USAGE", ""),
            "چقدر اینستاگرام استفاده کردم" to FeatureCmd("USAGE", "instagram"),
            "به علی زنگ بزن" to FeatureCmd("CALL", "علی"),
            "زنگ بزن به مامان" to FeatureCmd("CALL", "مامان"),
            "call mom" to FeatureCmd("CALL", "mom"),
            "به مادر پیامک بده که دیر میام" to FeatureCmd("SMS", "مادر|دیر میام"),
            "پیامک‌های جدید رو بخون" to FeatureCmd("READ_SMS", ""),
            "برنامه فردام چیه" to FeatureCmd("CALENDAR", "TOMORROW"),
            "من کجام؟" to FeatureCmd("WHERE", ""),
            "where am i" to FeatureCmd("WHERE", "")
        )
        cases.forEach { (phrase, want) -> assertEquals(phrase, want, DexControlIntents.parse(phrase)) }
        // every command has an executor + a group
        cases.values.forEach { assertTrue(it.cmd, it.cmd in DexPhoneControl.CMDS) }
        assertEquals(PhoneGroup.VOICE, DexPhoneControl.groupOf("TAP"))
        assertEquals(PhoneGroup.SETTINGS, DexPhoneControl.groupOf("DND"))
        assertEquals(PhoneGroup.COMM, DexPhoneControl.groupOf("SMS"))
    }

    @Test
    fun otherCommandsAreNotStolen() {
        listOf(
            "تایمر ۱۰ دقیقه", "صدا رو کم کن", "یادم بنداز ۱۰ دقیقه دیگه به علی زنگ بزنم", "ساعت چنده؟", "چراغ‌قوه رو روشن کن",
            "تلگرام رو باز کن", "شارژ باتری چقدر مانده", "یک شعر کوتاه درباره هرات بگو", "ring volume", "phone settings",
            "what time is it", "how is the weather", "ستاره بگیر", "صفحمو ببین"
        ).forEach { assertNull(it, DexControlIntents.parse(it)) }
        // the old v14.0 mapping still works and unknown feature cmds no longer fall into the star game
        assertEquals(LocalIntent.STAR_GAME, DexLocalBrain.classify("ستاره بگیر"))
        assertEquals(LocalIntent.SEE_SCREEN, DexLocalBrain.classify("صفحمو ببین"))
        assertEquals(LocalIntent.PHONE_CONTROL, DexLocalBrain.classify("برگرد"))
        assertEquals(LocalIntent.PHONE_CONTROL, DexLocalBrain.classify("به علی زنگ بزن"))
        assertEquals(LocalIntent.TIMER, DexLocalBrain.classify("تایمر ۱۰ دقیقه"))
    }

    @Test
    fun matchingButtonsAndContacts() {
        val labels = listOf("Settings", "ارسال", "Send message", "Cancel")
        assertEquals("ارسال", DexControlIntents.bestLabel("ارسال", labels))
        assertEquals("Send message", DexControlIntents.bestLabel("send", labels))
        assertEquals("Settings", DexControlIntents.bestLabel("setings", labels))
        assertNull(DexControlIntents.bestLabel("zzzz", labels))
        assertEquals("مادر جان", DexControlIntents.bestContact("مامان", listOf("Ali Reza", "مادر جان", "Office")))
        assertEquals("علی رضا", DexControlIntents.bestContact("علی", listOf("Office", "علی رضا")))
    }

    @Test
    fun brightnessSteps() {
        assertEquals(100, DexPhoneControl.brightnessTarget("MAX", 10))
        assertEquals(5, DexPhoneControl.brightnessTarget("MIN", 200))
        assertEquals(69, DexPhoneControl.brightnessTarget("UP", 127))   // 49% → 69%
        assertEquals(5, DexPhoneControl.brightnessTarget("DOWN", 20))
        assertEquals(40, DexPhoneControl.brightnessTarget("40", 0))
    }

    @Test
    fun lockScreenCardIsPublicOnly() {
        val now = 1_700_000_000_000L
        val card = DexLockScreen.compose(true, "تا اذان مغرب", now + 3_600_000L, "☀️ ۱۲° صاف", now + 7_200_000L, now, now + 3_601_500L)
        assertTrue(card.title.contains("مغرب"))
        assertTrue(card.text.contains("یادآور بعدی"))
        assertTrue(card.text.contains("☀️"))
        assertTrue("refresh ≤ 30 min", card.refreshAtMs <= now + 30 * 60_000L)
        val empty = DexLockScreen.compose(false, "Maghrib in", now + 60_000L, null, null, now, now + 61_500L)
        assertEquals("Purrsi is ready", empty.text)
        // the real card builds from prefs without crashing
        DexLockScreen.card(ctx)
    }

    @Test
    fun switchesAndLockedPhone() {
        assertTrue(DexPhoneControl.enabled(ctx, PhoneGroup.VOICE))
        assertFalse("lock-screen card is opt-in", DexPhoneControl.enabled(ctx, PhoneGroup.LOCK))
        DexPhoneControl.setEnabled(ctx, PhoneGroup.SETTINGS, false)
        assertTrue(DexPhoneControl.execute(ctx, "DND", "ON").contains("خاموش") || DexPhoneControl.execute(ctx, "DND", "ON").contains("off"))
        DexPhoneControl.setEnabled(ctx, PhoneGroup.SETTINGS, true)

        DexPhoneControl.lockedOverride = true
        assertTrue(DexPhoneControl.locked(ctx))
        val r = DexPhoneControl.execute(ctx, "READ_SMS", "")
        assertTrue(r, r.contains("🔒"))
        val mem = DexLocalBrain.offline(ctx, "چه چیزهایی از من یادت هست؟")
        assertTrue(mem.result.cleanReply, mem.result.cleanReply.contains("🔒"))
        val prompt = PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(ctx)
        assertTrue(prompt.contains("THE PHONE IS LOCKED"))
        DexPhoneControl.lockedOverride = false
        assertFalse(PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(ctx).contains("THE PHONE IS LOCKED"))
    }

    @Test
    fun aiKnowsTheNewTools() {
        val decl = PurrsiActionExecutor.buildLiveToolDeclarations().toString()
        listOf("phone_navigate", "tap_on_screen", "scroll_screen", "type_text", "read_screen_text", "phone_setting", "screen_time",
            "call_contact", "send_sms", "read_sms", "calendar_events", "where_am_i").forEach { assertTrue(it, decl.contains("\"$it\"")) }
        val p = PurrsiActionExecutor.CHAT_ACTION_PROMPT_SUFFIX
        listOf("[ACTION:NAV:BACK]", "[ACTION:TAP:", "[ACTION:BRIGHTNESS:", "[ACTION:DND:ON]", "[ACTION:CALL:", "[ACTION:SMS:", "[ACTION:WHERE]")
            .forEach { assertTrue(it, p.contains(it)) }
    }

    @Test
    fun manifestAndQa() {
        val f = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.isFile }
        val m = f.readText()
        listOf(
            "DexAccessibilityService", "BIND_ACCESSIBILITY_SERVICE", "@xml/dex_accessibility", "DexAssistActivity",
            "android.intent.action.ASSIST", "android:showWhenLocked=\"true\"", "DexPermissionActivity", "DexSmsReceiver",
            "DexLockScreenReceiver", "WRITE_SETTINGS", "ACCESS_NOTIFICATION_POLICY", "PACKAGE_USAGE_STATS", "CALL_PHONE",
            "SEND_SMS", "READ_SMS", "READ_CALENDAR", "ACCESS_FINE_LOCATION"
        ).forEach { assertTrue(it, m.contains(it)) }
        assertFalse("never asks to dismiss the keyguard", m.contains("DISABLE_KEYGUARD"))
        val xml = listOf(File("src/main/res/xml/dex_accessibility.xml"), File("app/src/main/res/xml/dex_accessibility.xml")).first { it.isFile }.readText()
        assertTrue(xml.contains("canTakeScreenshot=\"true\"") && xml.contains("canPerformGestures=\"true\""))

        assertTrue(DexQaAgent.HELP.contains("/dex phone "))
        val test = DexQaPhone.cmdPhoneTest(null)
        assertTrue(test.lines().size == DexQaPhone.PHRASES.size)
        val status = DexQaPhone.cmdPhone(ctx)
        assertTrue(status, status.contains("group VOICE") && status.contains("lock card"))
    }
}
