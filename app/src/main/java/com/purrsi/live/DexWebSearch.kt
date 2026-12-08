package com.purrsi.live

import android.content.Context
import com.purrsi.data.DexSecretBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * v14.3.1 — free web search with the user's own Tavily key (free plan: 1,000 searches a month, no card).
 * Google Search grounding is not on the free tier for Gemini 3+, so for questions about fresh things (news, prices,
 * results, "latest…") Purrsi searches Tavily first and gives the AI the short result snippets + sources.
 * The key is typed by the user in Settings and stored sealed (Android Keystore) in private prefs — never in the APK.
 * v14.3.2: without a key Tavily's keyless mode is used (header X-Tavily-Access-Mode: keyless, rate-limited, free) —
 * so web answers work right away; a 429 there pauses keyless searches for 30 minutes.
 * Only the question goes to Tavily (no chat history, no screen, no contacts).
 */
object DexWebSearch {
    private const val PREFS = "purr_web_search"
    private const val ENDPOINT = "https://api.tavily.com/search"
    const val MONTHLY_FREE = 1000

    data class Hit(val title: String, val url: String, val snippet: String) {
        val domain: String get() = url.substringAfter("://").substringBefore('/').removePrefix("www.")
    }
    data class Result(val hits: List<Hit>, val answer: String = "", val ms: Long = 0, val error: String? = null)

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    private val FRESH_FA = listOf(
        "اخبار", "خبر", "جدیدترین", "آخرین خبر", "امروز چه", "این هفته", "دیروز", "قیمت", "نرخ", "نتیجه بازی", "نتیجه مسابقه", "کی برد", "برنده",
        "انتخابات", "رئیس جمهور فعلی", "الان کیه", "تازه", "به تازگی", "اخیرا", "اخیراً", "در اینترنت بگرد", "سرچ کن", "جستجو کن", "گوگل کن", "تو وب",
        "منتشر شد", "عرضه شد", "ورژن جدید", "نسخه جدید", "۲۰۲۶", "2026", "۲۰۲۷", "2027"
    )
    private val FRESH_EN = listOf(
        "news", "latest", "today's", "this week", "yesterday", "price of", "stock price", "score", "who won", "winner", "election", "current ",
        "right now", "recently", "search the web", "search online", "google it", "look up", "released", "new version", "update on", "2026", "2027"
    )
    /** Things the phone answers by itself (time, weather, rates…) — never spend a search on them. */
    private val LOCAL_ONLY = listOf("ساعت چند", "هوا ", "آب و هوا", "weather", "what time", "تایمر", "timer", "یادم بنداز", "remind me", "زنگ بزن", "call ")

    /** Does this question need fresh web facts? Conservative: one search ≈ 1 of 1,000 monthly credits. */
    fun needsWeb(text: String): Boolean {
        val t = " " + text.lowercase().replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک') + " "
        if (t.isBlank() || t.length < 6) return false
        if (LOCAL_ONLY.any { t.contains(it) }) return false
        if (t.contains("http://") || t.contains("https://")) return false // Gemini url_context handles a pasted link
        return FRESH_FA.any { t.contains(it) } || FRESH_EN.any { t.contains(it) }
    }

    /** Short search query: the question without chatty filler, at most 300 chars. */
    fun queryOf(text: String): String = text.trim()
        .replace(Regex("^(پرسی|purrsi)[،, ]+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("(در اینترنت بگرد|سرچ کن|جستجو کن|گوگل کن|search the web for|search online for|google it|look up)", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+"), " ").trim().take(300)

    fun parse(body: String): Result = runCatching {
        val o = JSONObject(body)
        val arr = o.optJSONArray("results") ?: JSONArray()
        val hits = (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = r.optString("url"); if (!url.startsWith("http")) return@mapNotNull null
            Hit(r.optString("title").trim().take(140), url, r.optString("content").replace(Regex("\\s+"), " ").trim().take(600))
        }
        Result(hits, if (o.isNull("answer")) "" else o.optString("answer", "").trim().take(600))
    }.getOrElse { Result(emptyList(), error = "bad json") }

    /** The block appended to the system prompt. */
    fun contextBlock(r: Result, fa: Boolean): String = buildString {
        if (r.hits.isEmpty()) return ""
        append("\n\nFRESH WEB SEARCH RESULTS (Tavily, ").append(LocalDate.now()).append("). Use them for current facts; ")
        append("if they don't answer the question, say so. Mention the source site names briefly")
        append(if (fa) " (answer in Persian)" else "").append(":\n")
        r.hits.forEachIndexed { i, h -> append("[").append(i + 1).append("] ").append(h.title).append(" — ").append(h.domain).append("\n").append(h.snippet).append('\n') }
    }

    fun monthKey(nowMs: Long = System.currentTimeMillis()): String =
        runCatching { java.time.Instant.ofEpochMilli(nowMs).atZone(ZoneId.of("UTC")).toLocalDate().toString().take(7) }.getOrDefault("")

    // ------------------------------------------------------------------ key + usage

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun key(c: Context): String = runCatching { DexSecretBox.open(prefs(c).getString("k", "")) }.getOrDefault("").trim()
    fun hasKey(c: Context) = key(c).isNotBlank()
    fun setKey(c: Context, k: String) {
        val clean = k.trim().replace(Regex("\\s"), "")
        prefs(c).edit().apply { if (clean.isBlank()) remove("k") else putString("k", DexSecretBox.seal(clean)) }.apply()
    }

    fun usedThisMonth(c: Context): Int = prefs(c).let { p -> if (p.getString("m", "") == monthKey()) p.getInt("n", 0) else 0 }
    private fun count(c: Context) {
        val p = prefs(c); val m = monthKey()
        val n = if (p.getString("m", "") == m) p.getInt("n", 0) else 0
        p.edit().putString("m", m).putInt("n", n + 1).apply()
    }

    fun usageLine(c: Context, fa: Boolean): String {
        if (!hasKey(c)) return if (fa) "جستجوی وب (Tavily): بدون کلید — حالت رایگانِ محدود فعال است (با کلید: ۱۰۰۰ جستجو در ماه)"
            else "Web search (Tavily): no key — free rate-limited mode is on (with a key: 1,000 searches a month)"
        val u = usedThisMonth(c)
        return if (fa) "جستجوی وب (Tavily): این ماه ${faNum(u)} از ${faNum(MONTHLY_FREE)} جستجوی رایگان" else "Web search (Tavily): $u of $MONTHLY_FREE free searches this month"
    }

    /** Tavily rejects invalid/unauthorized requests without consuming a search credit. */
    internal fun countsTowardMonthlyUsage(httpCode: Int): Boolean = httpCode in 200..299

    private fun faNum(n: Int) = n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

    // ------------------------------------------------------------------ network

    private val NEWS_WORDS = listOf("اخبار", "خبر", "news", "headline")
    /** Tavily "news" topic for news questions (fresher sources), "general" otherwise. */
    fun topicOf(text: String): String = if (NEWS_WORDS.any { text.lowercase().contains(it) }) "news" else "general"

    fun keylessPausedUntil(c: Context): Long = prefs(c).getLong("kl_until", 0L)

    data class Augment(val block: String, val hits: List<Hit>, val error: String?)

    /**
     * The one entry point for chat: searches only when [needsWeb] says the question is about fresh facts.
     * Returns null when no search was needed; otherwise the prompt block (may be empty on error) + hits.
     */
    suspend fun augment(c: Context, userText: String, fa: Boolean): Augment? {
        if (!needsWeb(userText)) return null
        val r = search(c, userText) ?: return Augment("", emptyList(), "paused")
        return Augment(contextBlock(r, fa || userText.any { it.code in 0x0600..0x06FF }), r.hits, r.error)
    }

    // ------------------------------------------------------------------ v14.3.3: voice (Gemini Live) tool

    const val TOOL_NAME = "look_up_web"

    /** Function declaration for Gemini Live: the model calls it only for fresh facts; only the question is sent. */
    fun toolDeclaration(): JSONObject = JSONObject().apply {
        put("name", TOOL_NAME)
        put("description", "Look up FRESH facts on the internet and get short result snippets to answer from: today's news, " +
            "current prices/exchange rates, sports scores, recent events, new releases, anything after your training. " +
            "Do NOT use it for general knowledge, poems, jokes, maths or phone actions. Send only the user's question.")
        put("parameters", JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().put("query", JSONObject().put("type", "STRING")
                .put("description", "The question to search, in the user's language, without personal details")))
            put("required", JSONArray().put("query"))
        })
    }

    /** What goes back to the Live model as the function response. */
    fun toolResponse(r: Result?, fa: Boolean): JSONObject {
        val o = JSONObject()
        if (r == null) return o.put("error", "web search is paused right now; answer from what you know and say it may be out of date")
        if (r.hits.isEmpty()) {
            val error = if (r.error == "invalid key") {
                "the saved Tavily key was rejected; tell the user to replace it in Purrsi Settings. Do not claim fresh web results."
            } else {
                "no web results (" + (r.error ?: "empty") + "); answer from what you know and say it may be out of date"
            }
            return o.put("error", error)
        }
        val arr = JSONArray()
        r.hits.take(4).forEach { h -> arr.put(JSONObject().put("title", h.title).put("site", h.domain).put("snippet", h.snippet.take(450))) }
        return o.put("date", LocalDate.now().toString()).put("results", arr)
            .put("instructions", "Answer in ONE or two short spoken sentences" + (if (fa) " in Persian" else "") +
                " from these results and name the source site briefly. If they don't answer it, say so.")
    }

    /** Short status line for the island / HUD. */
    fun statusLine(r: Result?, fa: Boolean): String = when {
        r == null -> if (fa) "🔎 جستجوی وب فعلاً در دسترس نیست" else "🔎 Web search unavailable right now"
        r.error == "invalid key" -> if (fa) "🔎 کلید Tavily رد شد؛ در تنظیمات اصلاحش کنید" else "🔎 Tavily key rejected — update it in Settings"
        r.hits.isEmpty() -> if (fa) "🔎 نتیجه‌ای از وب نیامد" else "🔎 No web results"
        else -> "🔎 " + r.hits.map { it.domain }.distinct().take(3).joinToString(" · ")
    }

    @Volatile private var warmed = false

    /** One search (≈1 credit with a key; keyless mode is free but rate-limited). Null when no search can be made now. */
    suspend fun search(c: Context, question: String, maxResults: Int = 4, timeoutMs0: Long = 7_000): Result? {
        // the first request of the process pays DNS + TLS to api.tavily.com (seen: ~8 s on a cold mobile link)
        val timeoutMs = if (warmed) timeoutMs0 else maxOf(timeoutMs0, 11_000L)
        val k = key(c)
        if (k.isBlank() && System.currentTimeMillis() < keylessPausedUntil(c)) return null
        if (k.isNotBlank() && usedThisMonth(c) >= MONTHLY_FREE) return Result(emptyList(), error = "monthly limit")
        val q = queryOf(question); if (q.length < 3) return null
        val t0 = System.currentTimeMillis()
        val r = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val body = JSONObject().put("query", q).put("max_results", maxResults.coerceIn(1, 8)).put("search_depth", "basic")
                        .put("include_answer", false).put("topic", topicOf(q)).toString()
                    val rb = Request.Builder().url(ENDPOINT).header("Content-Type", "application/json")
                    if (k.isNotBlank()) rb.header("Authorization", "Bearer $k") else rb.header("X-Tavily-Access-Mode", "keyless")
                    val req = rb.post(body.toRequestBody("application/json".toMediaType())).build()
                    DexNetwork.clientForContext(c, isWebSocket = false).newCall(req).execute().use { resp ->
                        if (k.isNotBlank() && countsTowardMonthlyUsage(resp.code)) count(c)
                        if (k.isBlank() && resp.code == 429) prefs(c).edit().putLong("kl_until", System.currentTimeMillis() + 30 * 60_000L).apply()
                        val txt = resp.body?.string().orEmpty()
                        when {
                            resp.code == 401 || resp.code == 403 -> Result(emptyList(), error = "invalid key")
                            resp.code == 429 || resp.code == 432 || resp.code == 433 -> Result(emptyList(), error = "limit")
                            !resp.isSuccessful -> Result(emptyList(), error = "HTTP ${resp.code}")
                            else -> parse(txt)
                        }
                    }
                }.getOrElse { Result(emptyList(), error = it.javaClass.simpleName) }
            }
        } ?: Result(emptyList(), error = "timeout")
        val out = r.copy(ms = System.currentTimeMillis() - t0)
        if (out.error == null) warmed = true
        runCatching { com.purrsi.diag.DexDiagLog.record("WEB", "tavily(" + (if (k.isBlank()) "keyless" else "key") + ") ${out.hits.size} hits ${out.ms}ms" + (out.error?.let { " err=$it" } ?: "")) }
        return out
    }
}
