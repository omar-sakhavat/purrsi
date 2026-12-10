package com.purrsi

import androidx.test.core.app.ApplicationProvider
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexSecretBox
import com.purrsi.feature.brief.BriefSettings
import com.purrsi.feature.brief.DexMorningBrief
import com.purrsi.feature.memory.DexMemory
import com.purrsi.feature.memory.MemCat
import com.purrsi.feature.memory.MemItem
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.feature.notifs.DigestItem
import com.purrsi.feature.offline.DexCloudAi
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.DexOfflinePhrases
import com.purrsi.feature.offline.LocalIntent
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/** v13.15 (wave 5) — long-term memory, notification summary, spoken morning brief. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1315Wave5Test {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun reset() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
        DexMemory.clear(ctx)
        DexMemory.setAutoSave(ctx, true)
        DexNotifDigest.setEnabled(ctx, true)
        DexNotifDigest.clear(ctx, wipe = true)
        PurrsiPreferences.setLocalFirstEnabled(ctx, true)
    }

    @After
    fun clearTestKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    // ------------------------------------------------------------------ memory

    @Test
    fun personalMemoryIsEncryptedAndLegacyPlaintextMigrates() {
        val prefs = PurrsiPreferences.getPrefs(ctx)
        val fact = "Mother's birthday is 12 Hamal"
        val legacy = DexMemory.encode(listOf(MemItem(1L, MemCat.DATES, fact, 2L)))
        prefs.edit().putString(PurrsiPreferences.KEY_MEMORIES_JSON, legacy).commit()

        assertEquals(listOf(fact), DexMemory.all(ctx).map { it.text })
        val stored = prefs.getString(PurrsiPreferences.KEY_MEMORIES_JSON, "") ?: ""
        assertTrue(DexSecretBox.isSealed(stored))
        assertFalse(stored.contains(fact))
    }

    @Test
    fun memoryKeystoreFailureDoesNotKeepPlaintextOrClaimToSave() {
        DexSecretBox.keyProviderForTests = { throw IllegalStateException("simulated Keystore outage") }
        val prefs = PurrsiPreferences.getPrefs(ctx)
        val legacy = DexMemory.encode(listOf(MemItem(1L, MemCat.NAME, "private name", 2L)))
        prefs.edit().putString(PurrsiPreferences.KEY_MEMORIES_JSON, legacy).commit()

        assertTrue(DexMemory.all(ctx).isEmpty())
        assertFalse(prefs.contains(PurrsiPreferences.KEY_MEMORIES_JSON))
        assertNull(DexMemory.add(ctx, "another private fact", notify = false))
        assertFalse(prefs.contains(PurrsiPreferences.KEY_MEMORIES_JSON))
    }

    @Test
    fun guessesCategories() {
        assertEquals(MemCat.NAME, DexMemory.guessCat("اسم من عمر است"))
        assertEquals(MemCat.NAME, DexMemory.guessCat("My name is Omar"))
        assertEquals(MemCat.DATES, DexMemory.guessCat("تولد مادرم ۱۲ حمل است"))
        assertEquals(MemCat.FAMILY, DexMemory.guessCat("مادرم معلم است"))
        assertEquals(MemCat.LIKES, DexMemory.guessCat("من عاشق برنامه‌نویسی اندروید هستم"))
        assertEquals(MemCat.LIKES, DexMemory.guessCat("I love green tea"))
        assertEquals(MemCat.WORK, DexMemory.guessCat("I work as a developer"))
        assertEquals(MemCat.PLACES, DexMemory.guessCat("در هرات زندگی می‌کنم"))
        assertEquals(MemCat.OTHER, DexMemory.guessCat("ماشینم سفید است"))
    }

    @Test
    fun parsesPayloadWithCategory() {
        assertEquals(MemCat.DATES to "تولد مادرش ۱۲ حمل است", DexMemory.parsePayload("dates|تولد مادرش ۱۲ حمل است"))
        assertEquals(MemCat.FAMILY to "Has two sons", DexMemory.parsePayload("family | Has two sons"))
        assertEquals(null to "Likes tea | coffee", DexMemory.parsePayload("Likes tea | coffee"))
        assertEquals(null to "plain fact", DexMemory.parsePayload("plain fact"))
    }

    @Test
    fun rememberAndForgetPhrases() {
        assertEquals("تولد مادرم ۱۲ حمل است", DexMemory.rememberFact("یادت بمونه که تولد مادرم ۱۲ حمل است"))
        assertEquals("my wife's name is Sara", DexMemory.rememberFact("remember that my wife's name is Sara"))
        assertNull(DexMemory.rememberFact("remember to buy milk"))
        assertNull(DexMemory.rememberFact("یادم بنداز نان بخرم"))
        assertEquals("اسم دوستم", DexMemory.forgetQuery("اسم دوستم رو فراموش کن"))
        assertEquals("", DexMemory.forgetQuery("فراموش کن"))
        assertTrue(DexMemory.forgetQuery("forget my wife's name")!!.startsWith("my wife"))
        assertNull(DexMemory.forgetQuery("سلام پرسی"))
    }

    @Test
    fun storeMigratesOldStringsAndKeepsOrder() {
        val old = "[\"User lives in Herat\",\"Prefers Dari replies\"]"
        val items = DexMemory.parseStore(old)
        assertEquals(listOf("User lives in Herat", "Prefers Dari replies"), items.map { it.text })
        assertEquals(MemCat.PLACES, items[0].cat)
        val round = DexMemory.parseStore(DexMemory.encode(items))
        assertEquals(items.map { it.text to it.cat }, round.map { it.text to it.cat })
    }

    @Test
    fun addDedupesUpgradesAndTrims() {
        val a = DexMemory.add(ctx, "تولد مادرم در حمل است", MemCat.DATES, notify = false)
        assertNotNull(a)
        DexMemory.add(ctx, "تولد مادرم در حمل است", notify = false) // duplicate
        assertEquals(1, DexMemory.all(ctx).size)
        DexMemory.add(ctx, "تولد مادرم در حمل است، روز ۱۲", MemCat.DATES, notify = false) // more detail replaces
        assertEquals(listOf("تولد مادرم در حمل است، روز ۱۲"), DexMemory.all(ctx).map { it.text })

        val many = (1..210).map { MemItem(it.toLong(), if (it == 1) MemCat.NAME else MemCat.OTHER, "fact $it", it.toLong()) }
        val trimmed = DexMemory.trimTo(many)
        assertEquals(DexMemory.MAX, trimmed.size)
        assertTrue(trimmed.any { it.cat == MemCat.NAME })
        assertFalse(trimmed.any { it.text == "fact 2" })
    }

    @Test
    fun aiTagSavesWithCategoryAndPopsIslandEvent() {
        val before = DexMemory.events.value?.id ?: 0L
        val r = PurrsiActionExecutor.parseAndExecuteFromChat(ctx, "چه خوب! [ACTION:REMEMBER:family|پسرش احمد ۸ ساله است]")
        assertEquals("چه خوب!", r.cleanReply)
        val m = DexMemory.all(ctx).single()
        assertEquals(MemCat.FAMILY, m.cat)
        assertEquals("پسرش احمد ۸ ساله است", m.text)
        val ev = DexMemory.events.value
        assertNotNull(ev)
        assertTrue(ev!!.id > before)
        assertEquals(m.id, ev.memId)
        assertTrue(DexMemory.undo(ctx, ev.memId))
        assertTrue(DexMemory.all(ctx).isEmpty())
        assertEquals(5_500L, IslandEvent.durationMsFor(IslandEventKind.MEMORY))
    }

    @Test
    fun forgetMatchesBestFact() {
        DexMemory.add(ctx, "اسم دوستم کریم است", notify = false)
        DexMemory.add(ctx, "تولد مادرم ۱۲ حمل است", notify = false)
        val hits = DexMemory.forget(ctx, "اسم دوستم")
        assertEquals(listOf("اسم دوستم کریم است"), hits.map { it.text })
        assertEquals(1, DexMemory.all(ctx).size)
        assertTrue(DexMemory.forget(ctx, "ماشین قرمز").isEmpty())
    }

    @Test
    fun promptBlockGroupsAndRanksByMessage() {
        DexMemory.add(ctx, "اسم کاربر عمر است", MemCat.NAME, notify = false)
        DexMemory.add(ctx, "عاشق چای سبز است", MemCat.LIKES, notify = false)
        DexMemory.add(ctx, "در شرکت نرم‌افزاری کار می‌کند", MemCat.WORK, notify = false)
        val all = DexMemory.promptBlock(ctx)
        assertTrue(all.startsWith("Long-Term Memories about the user:"))
        assertTrue(all.contains("name: اسم کاربر عمر است"))
        assertTrue(all.contains("likes: عاشق چای سبز است"))
        val tight = DexMemory.promptBlock(ctx, "یک چای خوب پیشنهاد بده", budget = 45)
        assertTrue(tight.contains("عمر"))
        assertTrue(tight.contains("چای"))
        assertFalse(tight.contains("شرکت"))
        assertTrue(tight.contains("more saved on the phone"))
        val sys = PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(ctx)
        assertTrue(sys.contains("ON YOUR OWN"))
        DexMemory.setAutoSave(ctx, false)
        assertFalse(PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(ctx).contains("ON YOUR OWN"))
        assertTrue(DexCloudAi.compactSystemPrompt(ctx, true, "چای").contains("چای سبز"))
    }

    @Test
    fun localBrainHandlesMemoryCommands() {
        assertEquals(LocalIntent.MEMORY_ADD, DexLocalBrain.classify("یادت بمونه که تولد مادرم ۱۲ حمل است"))
        assertEquals(LocalIntent.MEMORY_FORGET, DexLocalBrain.classify("تولد مادرم رو فراموش کن"))
        assertEquals(LocalIntent.MEMORY_LIST, DexLocalBrain.classify("چه چیزهایی از من یادت هست؟"))
        assertEquals(LocalIntent.MEMORY_LIST, DexLocalBrain.classify("what do you remember about me"))

        val add = DexLocalBrain.quick(ctx, "یادت بمونه که تولد مادرم ۱۲ حمل است و همیشه برایش گل می‌خرم و کیک درست می‌کنیم")
        assertNotNull(add)
        assertEquals(DexOfflinePhrases.MEMORY_SAVED, add!!.clip)
        assertEquals(MemCat.DATES, DexMemory.all(ctx).single().cat)

        val list = DexLocalBrain.offline(ctx, "چه چیزهایی از من یادت هست؟")
        assertTrue(list.result.cleanReply.contains("تولد مادرم"))

        val forget = DexLocalBrain.quick(ctx, "تولد مادرم رو فراموش کن")
        assertEquals(DexOfflinePhrases.MEMORY_FORGOT, forget!!.clip)
        assertTrue(DexMemory.all(ctx).isEmpty())
        val all = DexLocalBrain.quick(ctx, "همه چیز رو فراموش کن")
        assertTrue(all!!.result.cleanReply.contains("کارت"))
    }

    // ------------------------------------------------------------------ notifications

    private fun item(pkg: String, app: String, title: String, ts: Long) = DigestItem(pkg, app, title, "متن", ts, "$pkg$ts")

    @Test
    fun groupsAndSummarizes() {
        val items = listOf(
            item("org.telegram.messenger", "تلگرام", "علی", 1),
            item("org.telegram.messenger", "تلگرام", "مریم (۲ پیام)", 2),
            item("org.telegram.messenger", "تلگرام", "علی", 3),
            item("com.google.android.youtube", "یوتیوب", "ویدیو تازه", 4),
            item("com.whatsapp", "واتساپ", "احمد", 5)
        )
        val g = DexNotifDigest.groups(items)
        assertEquals("org.telegram.messenger", g[0].pkg)
        assertEquals(3, g[0].count)
        assertEquals(listOf("علی", "مریم"), g[0].senders)
        assertEquals("com.google.android.youtube", g.last().pkg) // non-messaging last
        assertEquals("۳ پیام تلگرام از علی و مریم", DexNotifDigest.groupLine(g[0], true))
        assertEquals("۳ پیام تلگرام از علی و مریم، ۱ پیام واتساپ از احمد و ۱ اعلان یوتیوب", DexNotifDigest.summarize(g, true))
        assertEquals("3 تلگرام messages from علی and مریم", DexNotifDigest.groupLine(g[0], false))
        assertTrue(DexNotifDigest.summarize(g, true, maxGroups = 1).endsWith("۲ اعلان دیگر"))
        assertEquals("", DexNotifDigest.summarize(emptyList(), true))
    }

    @Test
    fun recognizesNotificationQuestions() {
        assertTrue(DexNotifDigest.isLocalQuestion("اعلان‌هام چی بود؟"))
        assertTrue(DexNotifDigest.isLocalQuestion("what did I miss"))
        assertTrue(DexNotifDigest.wantsSmartSummary("اعلان‌هام رو خلاصه کن"))
        assertTrue(DexNotifDigest.wantsSmartSummary("summarize my notifications"))
        assertFalse(DexNotifDigest.isLocalQuestion("اعلان‌هام رو خلاصه کن"))
        assertFalse(DexNotifDigest.isLocalQuestion("به علی پیام بده"))
        assertFalse(DexNotifDigest.isLocalQuestion("سلام پرسی"))
        assertEquals(LocalIntent.NOTIFS, DexLocalBrain.classify("اعلان‌هام چی بود؟"))
        assertEquals(LocalIntent.NOTIFS_SMART, DexLocalBrain.classify("اعلان‌هام رو خلاصه کن"))
        assertNull("smart summary goes to the AI", DexLocalBrain.quick(ctx, "اعلان‌هام رو خلاصه کن"))
    }

    @Test
    fun recordDedupesMutesAndAttachesOnlyOnRequest() {
        val now = System.currentTimeMillis() - 10_000L
        DexNotifDigest.record(ctx, "org.telegram.messenger", "Telegram", "Ali", "Salam", "k1", now)
        DexNotifDigest.record(ctx, "org.telegram.messenger", "Telegram", "Ali", "Salam", "k1", now + 1000) // same update
        DexNotifDigest.record(ctx, "org.telegram.messenger", "Telegram", "Ali", "Chetori?", "k1", now + 2000)
        DexNotifDigest.record(ctx, "com.google.android.youtube", "YouTube", "New video", "x", "k2", now + 3000)
        assertEquals(3, DexNotifDigest.all(ctx).size)
        DexNotifDigest.mute(ctx, "com.google.android.youtube")
        assertEquals(2, DexNotifDigest.all(ctx).size)
        DexNotifDigest.record(ctx, "com.google.android.youtube", "YouTube", "Another", "y", "k3", now + 4000)
        assertEquals(2, DexNotifDigest.all(ctx).size)
        DexNotifDigest.unmute(ctx, "com.google.android.youtube")

        // text reaches the AI only for an explicit smart-summary request
        assertFalse(DexCloudAi.compactSystemPrompt(ctx, true, "سلام").contains("Chetori"))
        assertTrue(DexCloudAi.compactSystemPrompt(ctx, true, "اعلان‌هام رو خلاصه کن").contains("Chetori"))
        PurrsiPreferences.pushIncomingNotification(ctx, "Telegram", "Ali", "SECRET-TEXT")
        val recentRaw = PurrsiPreferences.getPrefs(ctx).getString(PurrsiPreferences.KEY_RECENT_NOTIFS_JSON, "") ?: ""
        val alertRaw = PurrsiPreferences.getPrefs(ctx).getString(PurrsiPreferences.KEY_LATEST_NOTIF_ALERT, "") ?: ""
        assertTrue(DexSecretBox.isSealed(recentRaw))
        assertTrue(DexSecretBox.isSealed(alertRaw))
        assertFalse(recentRaw.contains("SECRET-TEXT"))
        assertFalse(alertRaw.contains("SECRET-TEXT"))
        val sys = PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(ctx)
        assertFalse(sys.contains("SECRET-TEXT"))
        assertTrue(sys.contains("Telegram"))

        DexNotifDigest.clear(ctx)
        assertTrue(DexNotifDigest.recent(ctx).isEmpty())
        assertEquals(2, DexNotifDigest.since(ctx, 0).size) // still there for the next brief
    }

    @Test
    fun notificationPreviewsAreEncryptedAndLegacyStoreMigrates() {
        val prefs = ctx.getSharedPreferences("purr_notif_digest", android.content.Context.MODE_PRIVATE)
        val privateText = "private OTP 123456"
        val legacy = org.json.JSONArray().put(
            org.json.JSONObject().put("p", "com.example.app").put("a", "Example")
                .put("t", "Code").put("x", privateText).put("ts", 1L).put("k", "notification-key")
        ).toString()
        prefs.edit().putString("items", legacy).commit()

        assertEquals(privateText, DexNotifDigest.all(ctx).single().text)
        val stored = prefs.getString("items", "") ?: ""
        assertTrue(DexSecretBox.isSealed(stored))
        assertFalse(stored.contains(privateText))
    }

    @Test
    fun notificationStoreFailsClosedWhenKeystoreIsUnavailable() {
        DexSecretBox.keyProviderForTests = { throw IllegalStateException("simulated Keystore outage") }
        val prefs = ctx.getSharedPreferences("purr_notif_digest", android.content.Context.MODE_PRIVATE)
        val legacy = org.json.JSONArray().put(
            org.json.JSONObject().put("p", "com.example.app").put("a", "Example")
                .put("t", "Private").put("x", "private notification text").put("ts", 1L).put("k", "k")
        ).toString()
        prefs.edit().putString("items", legacy).commit()

        assertTrue(DexNotifDigest.all(ctx).isEmpty())
        assertFalse(prefs.contains("items"))
    }

    // ------------------------------------------------------------------ morning brief

    @Test
    fun recentNotificationCacheMigratesLegacyPlaintext() {
        val prefs = PurrsiPreferences.getPrefs(ctx)
        val secret = "private notification body"
        val legacy = org.json.JSONArray().put(
            org.json.JSONObject().put("app", "Telegram").put("title", "Ali")
                .put("text", secret).put("ts", 10L).put("key", "legacy-key")
        ).toString()
        prefs.edit()
            .putString(PurrsiPreferences.KEY_RECENT_NOTIFS_JSON, legacy)
            .putString(PurrsiPreferences.KEY_LATEST_NOTIF_ALERT, "Telegram: $secret")
            .commit()

        assertEquals(secret, PurrsiPreferences.getRecentNotifications(ctx).single().text)
        val storedItems = prefs.getString(PurrsiPreferences.KEY_RECENT_NOTIFS_JSON, "") ?: ""
        val storedAlert = prefs.getString(PurrsiPreferences.KEY_LATEST_NOTIF_ALERT, "") ?: ""
        assertTrue(DexSecretBox.isSealed(storedItems))
        assertTrue(DexSecretBox.isSealed(storedAlert))
        assertFalse(storedItems.contains(secret))
        assertFalse(storedAlert.contains(secret))
    }

    @Test
    fun autoRunWindow() {
        val s = BriefSettings(enabled = true, hour = 6, voice = true)
        assertFalse(DexMorningBrief.shouldAutoRun(s, 5, 100, 99))
        assertTrue(DexMorningBrief.shouldAutoRun(s, 6, 100, 99))
        assertTrue(DexMorningBrief.shouldAutoRun(s, 11, 100, 99))
        assertFalse(DexMorningBrief.shouldAutoRun(s, 12, 100, 99))
        assertFalse(DexMorningBrief.shouldAutoRun(s, 7, 100, 100)) // already today
        assertFalse(DexMorningBrief.shouldAutoRun(s.copy(enabled = false), 7, 100, 99))
    }

    @Test
    fun spokenTimes() {
        assertEquals("۴ و ۴۵ دقیقهٔ عصر", DexMorningBrief.spokenTime("16:45", true))
        assertEquals("۱۲ ظهر", DexMorningBrief.spokenTime("12:00", true))
        assertEquals("۵ و ۷ دقیقهٔ صبح", DexMorningBrief.spokenTime("05:07", true))
        assertEquals("۷ و ۱۰ دقیقهٔ شب", DexMorningBrief.spokenTime("19:10", true))
        assertEquals("4:45 PM", DexMorningBrief.spokenTime("16:45", false))
        assertEquals("6 AM", DexMorningBrief.spokenTime("06:00", false))
    }

    @Test
    fun composesBriefOnThePhone() {
        PurrsiPreferences.addQuickNote(ctx, "خرید نان")
        val fa = DexMorningBrief.compose(ctx, true)
        assertTrue(fa.text.contains("امروز"))
        assertTrue(fa.text.contains("روز خوبی داشته باشی"))
        assertTrue(fa.text.contains("یادداشت باز"))
        assertFalse("speech has no clock digits", Regex("[0-9۰-۹]{1,2}:[0-9۰-۹]{2}").containsMatchIn(fa.speech))
        val en = DexMorningBrief.compose(ctx, false)
        assertTrue(en.text.contains("Have a great day"))
        assertTrue(DexLocalBrain.classify("گزارش صبح رو بگو") == LocalIntent.BRIEF)
        val r = DexLocalBrain.offline(ctx, "گزارش امروز")
        assertEquals(DexOfflinePhrases.BRIEF_READY, r.clip)
        assertTrue(r.result.cleanReply.contains("روز خوبی"))
    }

    @Test
    fun newOfflinePhrasesAreDistinct() {
        val fa = DexOfflinePhrases.all(true)
        assertEquals(13, fa.size)
        assertEquals(fa.size, fa.toSet().size)
    }
}
