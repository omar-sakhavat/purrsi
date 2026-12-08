package com.purrsi.feature.chat

import android.content.Context
import com.purrsi.feature.notifs.DexNotifDigest
import java.util.Calendar

/**
 * v14.3.5 (Bixby «Things to ask» / Gemini suggestions) — the empty chat offers 4 buttons that fit the moment:
 * «علی چی گفت؟» right after Ali wrote, «کی منتظر جوابه؟» when someone asked you something, the daily brief in the
 * morning, tomorrow's plan in the evening, the live camera… Everything is computed on the phone.
 */
object DexSuggest {

    data class Input(val hour: Int, val lastSender: String?, val waiting: Int)

    /** (label, prompt) — pure (unit-tested). */
    fun suggestions(i: Input, isFa: Boolean, max: Int = 4): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        i.lastSender?.takeIf { it.isNotBlank() }?.let { who ->
            out += if (isFa) "💬 $who چی گفت؟" to "$who چی گفت؟" else "💬 What did $who say?" to "what did $who say"
        }
        if (i.waiting > 0) out += if (isFa) "↩️ کی منتظر جوابه؟" to "اعلان‌هام چی بود؟" else "↩️ Who's waiting for me?" to "what were my notifications?"
        when (i.hour) {
            in 5..11 -> out += if (isFa) "☀️ گزارش امروز" to "گزارش امروز" else "☀️ Daily brief" to "daily brief"
            in 18..23 -> out += if (isFa) "📅 برنامهٔ فردا" to "فردا چه برنامه‌ای دارم؟" else "📅 Tomorrow's plan" to "what's on my calendar tomorrow?"
            else -> Unit
        }
        out += if (isFa) "📷 با دوربین ببین" to "با دوربین ببین" else "📷 Live camera" to "live camera"
        val defaults = if (isFa) listOf(
            "🔋 وضعیت باتری" to "وضعیت باتری گوشی چطوره؟",
            "⏱ تایمر ۲۵ دقیقه" to "یک تایمر تمرکز ۲۵ دقیقه‌ای روشن کن",
            "🧠 از من چی یادته؟" to "چه چیزهایی از من یادت هست؟"
        ) else listOf(
            "🔋 Battery" to "What is my battery level?",
            "⏱ 25m focus" to "Start a 25 minute focus timer",
            "🧠 What do you remember?" to "what do you remember about me"
        )
        defaults.forEach { if (out.size < max) out += it }
        return out.distinctBy { it.second }.take(max)
    }

    fun forNow(c: Context, isFa: Boolean, now: Long = System.currentTimeMillis()): List<Pair<String, String>> {
        val items = runCatching { DexNotifDigest.recent(c, now) }.getOrDefault(emptyList())
        val last = items.filter { it.pkg in DexNotifDigest.MESSAGING && now - it.ts < 3 * 3_600_000L }
            .maxByOrNull { it.ts }?.let { DexNotifDigest.cleanSender(it.title) }
            ?.takeIf { it.length in 2..24 && !it.contains(':') }
        val waiting = runCatching { DexNotifDigest.waitingForReply(items).size }.getOrDefault(0)
        val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        return suggestions(Input(hour, last, waiting), isFa)
    }
}
