package com.purrsi.live

import android.content.Context
import java.time.Instant
import java.time.ZoneId

/**
 * v14.3.0 — counts the requests this phone sends to each Gemini model today (the free quota is per project / model
 * and resets at midnight America/Los_Angeles; failed requests count too). It is an *estimate*: other apps or
 * devices on the same key are invisible — so a daily 429 from Google always wins and marks the model empty.
 */
object DexQuotaMeter {

    /** Free-tier requests / day observed for this key's tier (Dec 2026). Unknown models are counted but not limited. */
    val DAILY_LIMITS: List<Pair<String, Int>> = listOf(
        "gemini-3.5-flash-lite" to 500,
        "gemini-3.1-flash-lite" to 500,
        "gemini-3.8-flash-lite" to 500,
        "gemini-3.8-flash" to 20,
        "gemini-3.6-flash" to 20,
        "gemma-4" to 14_400
    )

    enum class Bucket { FAST, STRONG, GEMMA, OTHER }

    fun bucketOf(model: String): Bucket {
        val m = model.removePrefix("models/").lowercase()
        return when {
            m.startsWith("gemma-") -> Bucket.GEMMA
            m.contains("tts") || m.contains("live") || m.contains("audio") -> Bucket.OTHER
            m.contains("flash-lite") -> Bucket.FAST
            m.startsWith("gemini-3") && m.contains("flash") -> Bucket.STRONG
            else -> Bucket.OTHER
        }
    }

    fun limitFor(model: String): Int? {
        val m = model.removePrefix("models/").lowercase()
        return DAILY_LIMITS.firstOrNull { m == it.first || m.startsWith(it.first + "-") || (it.first == "gemma-4" && m.startsWith("gemma-4")) }?.second
    }

    /** Model id out of a `/v1beta/models/<id>:generateContent` path (null for other calls). */
    fun modelFromPath(path: String): String? =
        Regex("models/([A-Za-z0-9._-]+):").find(path)?.groupValues?.get(1)

    internal fun pacificDay(nowMs: Long = System.currentTimeMillis()): String =
        runCatching { Instant.ofEpochMilli(nowMs).atZone(ZoneId.of("America/Los_Angeles")).toLocalDate().toString() }.getOrDefault("")

    @Volatile private var app: Context? = null
    private val lock = Any()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("purr_quota_meter", Context.MODE_PRIVATE)

    /** Clears yesterday's numbers on the first touch of a new Pacific day. */
    private fun rolled(c: Context, nowMs: Long): android.content.SharedPreferences {
        val p = prefs(c)
        val day = pacificDay(nowMs)
        if (p.getString("day", "") != day) p.edit().clear().putString("day", day).apply()
        return p
    }

    /** One request reached Google for [model] (success or an answer from Google such as 429 / 400). */
    fun record(c: Context, model: String, nowMs: Long = System.currentTimeMillis()) {
        app = c.applicationContext
        val id = model.removePrefix("models/").trim().ifBlank { return }
        synchronized(lock) {
            val p = rolled(c, nowMs)
            p.edit().putInt("u_$id", p.getInt("u_$id", 0) + 1).apply()
        }
    }

    /** Google said the daily quota of [model] is used up (429 PerDay) — trust it over our count. */
    fun markExhausted(model: String, c: Context? = app, nowMs: Long = System.currentTimeMillis()) {
        val ctx = c ?: return
        val id = model.removePrefix("models/").trim().ifBlank { return }
        synchronized(lock) { rolled(ctx, nowMs).edit().putBoolean("x_$id", true).apply() }
    }

    fun used(c: Context, model: String, nowMs: Long = System.currentTimeMillis()): Int =
        rolled(c, nowMs).getInt("u_${model.removePrefix("models/")}", 0)

    /** Estimated requests left today for [model], or null when its limit is unknown. */
    fun remaining(c: Context, model: String, nowMs: Long = System.currentTimeMillis()): Int? {
        val lim = limitFor(model) ?: return null
        val p = rolled(c, nowMs)
        val id = model.removePrefix("models/")
        if (p.getBoolean("x_$id", false)) return 0
        return (lim - p.getInt("u_$id", 0)).coerceAtLeast(0)
    }

    data class Summary(val fastLeft: Int, val fastTotal: Int, val strongLeft: Int, val strongTotal: Int, val gemmaLeft: Int, val gemmaTotal: Int, val usedToday: Int)

    /** Totals over the models the chat chain really uses. */
    fun summary(c: Context, chain: List<String> = GeminiRegionCloakEngine.defaultMultimodalModelChain, nowMs: Long = System.currentTimeMillis()): Summary {
        var fl = 0; var ft = 0; var sl = 0; var st = 0; var gl = 0; var gt = 0
        chain.distinct().forEach { m ->
            val lim = limitFor(m) ?: return@forEach
            val left = remaining(c, m, nowMs) ?: return@forEach
            when (bucketOf(m)) {
                Bucket.FAST -> { fl += left; ft += lim }
                Bucket.STRONG -> { sl += left; st += lim }
                Bucket.GEMMA -> { gl += left; gt += lim }
                Bucket.OTHER -> {}
            }
        }
        val all = rolled(c, nowMs).all.entries.filter { it.key.startsWith("u_") }.sumOf { (it.value as? Int) ?: 0 }
        return Summary(fl, ft, sl, st, gl, gt, all)
    }

    /** The fast (Flash-Lite) budget is under 15 % — background jobs then leave it to the user's own requests. */
    fun isFastLow(c: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val s = summary(c, nowMs = nowMs)
        return s.fastTotal > 0 && s.fastLeft * 100 < s.fastTotal * 15
    }

    private fun faDigits(n: Int): String = faDigitsOf(n.toString())

    /** Persian digits for any string, so the reset clock (08:00) is rendered the same way as the counts. */
    private fun faDigitsOf(text: String): String =
        text.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

    /**
     * One line for the settings sheet / QA.
     *
     * 1.8.1: this was three long clauses in one paragraph. On a phone it broke mid-word ("صفر شدن دوباره:
     * ساعت ۰۸:۰۰" split over two lines with the number on its own line) — the single most reported
     * "text is cut / text is wrong" complaint in the settings screenshot. It is now short lines that fit:
     * a total, then the reset time on its own line.
     */
    fun line(c: Context, isFa: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        val s = summary(c, nowMs = nowMs)
        val reset = GeminiRegionCloakEngine.quotaResetLocalTime(nowMs)
        return if (isFa) {
            val total = s.fastLeft + s.strongLeft + s.gemmaLeft
            val cap = s.fastTotal + s.strongTotal + s.gemmaTotal
            "سهمیهٔ امروز: ${faDigits(total)} از ${faDigits(cap)} باقی مانده" +
                "\nصفر می‌شود ساعت ${faDigitsOf(reset)}"
        } else {
            val total = s.fastLeft + s.strongLeft + s.gemmaLeft
            val cap = s.fastTotal + s.strongTotal + s.gemmaTotal
            "Today's free quota: $total of $cap left" +
                "\nResets at $reset"
        }
    }

    /** Test hook. */
    internal fun reset(c: Context) { prefs(c).edit().clear().apply() }
}
