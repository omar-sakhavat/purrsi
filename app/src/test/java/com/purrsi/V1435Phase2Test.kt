package com.purrsi

import com.purrsi.feature.chat.DexSuggest
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.feature.notifs.DigestItem
import com.purrsi.live.GeminiLiveClient
import com.purrsi.ui.skin.DexSkinState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v14.3.5 phase 2 — spoken screen answers, «منتظر جواب» digest, suggestion chips, idle calm.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1435Phase2Test {

    private val tg = "org.telegram.messenger"
    private fun m(title: String, text: String, ts: Long, pkg: String = tg) = DigestItem(pkg, "Telegram", title, text, ts, "$title$ts")

    // ---------- 1) spoken summary of the screen answer

    @Test fun spokenSummaryKeepsShortAnswers() {
        assertEquals("این صفحهٔ تنظیمات وای‌فای است.", GeminiLiveClient.spokenSummary("**این** صفحهٔ تنظیمات وای‌فای است."))
    }

    @Test fun spokenSummaryCutsAtSentenceAndStripsBullets() {
        val long = "این صفحه یک مقاله خبری است.\n- نکتهٔ اول درباره اقتصاد\n- نکتهٔ دوم " + "کلمه ".repeat(80)
        val s = GeminiLiveClient.spokenSummary(long, 120)
        assertTrue(s.length <= 120)
        assertFalse(s.contains("-"))
        assertTrue(s, s.endsWith(".") || s.endsWith("…"))
    }

    @Test fun spokenSummaryWordBoundaryWhenNoSentenceEnd() {
        val s = GeminiLiveClient.spokenSummary("کلمه ".repeat(100), 50)
        assertTrue(s.endsWith("…"))
        assertFalse(s.contains("کلم…"))
    }

    // ---------- 2) who is waiting for an answer

    @Test fun questionsAreDetected() {
        assertTrue(DexNotifDigest.needsReply(m("علی", "فردا میای؟", 1)))
        assertTrue(DexNotifDigest.needsReply(m("Sara", "are you home", 1)))
        assertTrue(DexNotifDigest.needsReply(m("مریم", "کی میرسی", 1)))
        assertFalse(DexNotifDigest.needsReply(m("علی", "رسیدم خونه", 1)))
        assertFalse(DexNotifDigest.needsReply(m("گروه خانواده", "رضا: کی میای؟", 1)))          // group line
        assertFalse(DexNotifDigest.needsReply(m("YouTube", "ویدیو جدید؟", 1, "com.google.android.youtube"))) // not a person
    }

    @Test fun laterStatementClearsTheQuestion() {
        val items = listOf(
            m("علی", "فردا میای؟", 10), m("علی", "باشه خودم میام", 20),
            m("مریم (۲ پیام)", "شام چی بخریم؟", 30),
            m("رضا", "سلام", 40)
        )
        val w = DexNotifDigest.waitingForReply(items)
        assertEquals(listOf("مریم"), w.map { it.first })
        assertTrue(DexNotifDigest.waitingLine(items, true).startsWith("منتظر جواب: مریم"))
        assertEquals("", DexNotifDigest.waitingLine(listOf(m("رضا", "سلام", 1)), true))
    }

    @Test fun peopleBeforeGroupChatsInSenders() {
        val items = listOf(m("گروه کار", "رضا: جلسه ساعت ۵", 50), m("علی", "سلام", 10))
        assertEquals(listOf("علی", "گروه کار"), DexNotifDigest.groups(items)[0].senders)
    }

    // ---------- 3) suggestion chips

    @Test fun suggestionsFitTheMoment() {
        val s = DexSuggest.suggestions(DexSuggest.Input(hour = 8, lastSender = "علی", waiting = 1), true)
        assertEquals(4, s.size)
        assertEquals("علی چی گفت؟", s[0].second)
        assertTrue(s.any { it.second == "گزارش امروز" })
        assertTrue(s.any { it.second == "با دوربین ببین" })

        val quiet = DexSuggest.suggestions(DexSuggest.Input(hour = 14, lastSender = null, waiting = 0), true)
        assertEquals(4, quiet.size)
        assertTrue(quiet.any { it.second.contains("باتری") })
        assertEquals(quiet.size, quiet.map { it.second }.distinct().size)

        val evening = DexSuggest.suggestions(DexSuggest.Input(hour = 21, lastSender = null, waiting = 0), false)
        assertTrue(evening.any { it.first.contains("Tomorrow") })
    }

    // ---------- 4) idle calm

    @Test fun idleCalmRules() {
        assertFalse(DexSkinState.shouldCalm(10_000, busy = false))
        assertTrue(DexSkinState.shouldCalm(DexSkinState.CALM_AFTER_MS, busy = false))
        assertFalse(DexSkinState.shouldCalm(10 * 60_000, busy = true)) // voice / chat running → keep animating
        DexSkinState.userEffects = true
        DexSkinState.poke()
        assertTrue(DexSkinState.animatedEffects)
    }
}
