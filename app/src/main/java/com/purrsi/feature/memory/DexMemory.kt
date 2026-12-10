package com.purrsi.feature.memory

import android.content.Context
import com.purrsi.data.PurrsiPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** v13.15 — what a remembered fact is about (shown as groups in the Memory card). */
enum class MemCat(val id: String, val fa: String, val en: String) {
    NAME("name", "اسم و معرفی", "Name & intro"),
    FAMILY("family", "خانواده و دوستان", "Family & friends"),
    DATES("dates", "تاریخ‌های مهم", "Important dates"),
    LIKES("likes", "علاقه‌ها", "Likes"),
    WORK("work", "کار و درس", "Work & study"),
    PLACES("places", "جاها", "Places"),
    OTHER("other", "دیگر", "Other");

    fun label(isFa: Boolean) = if (isFa) fa else en

    companion object {
        fun byId(id: String?): MemCat? {
            val k = id?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.id == k || it.name.lowercase() == k || it.fa == k }
        }
    }
}

data class MemItem(val id: Long, val cat: MemCat, val text: String, val ts: Long)

/** Pushed to the island: «یادم ماند ✓ … برای لغو بزن». */
data class MemEvent(val id: Long, val memId: Long, val text: String)

/**
 * v13.15 (wave 5) — Purrsi's long-term memory.
 *
 * Facts live only on the phone (SharedPreferences, same key as the old v8 vault so export / import keep working),
 * up to [MAX] items, each with a category. Old plain-string lists are read as-is and categorized on the fly.
 * The AI saves facts by itself with `[ACTION:REMEMBER:category|fact]` (no extra request, it rides on the normal
 * reply); every save pops «یادم ماند ✓» on the island and a tap undoes it.
 */
object DexMemory {
    const val MAX = 200
    private const val K_AUTO = "purr_mem_auto"
    private val idGen = AtomicLong(System.currentTimeMillis())
    private val evCounter = AtomicLong(0)

    private val _events = MutableStateFlow<MemEvent?>(null)
    val events: StateFlow<MemEvent?> = _events

    /** Bumped on every change so Compose cards can refresh. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    fun normalize(raw: String): String = raw.lowercase()
        .replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک').replace('ة', 'ه')
        .replace(Regex("[؟?!.،,:;«»\"'()\\[\\]{}]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private val faSuffixes = setOf("م", "ت", "ش", "ام", "ات", "اش", "مان", "تان", "شان", "ها", "های", "ی", "یم", "ه", "ای", "هایم", "هایش", "و", "رو", "را")

    private fun tokenMatches(tok: String, kw: String): Boolean {
        if (tok == kw) return true
        if (!tok.startsWith(kw)) return false
        val rest = tok.substring(kw.length)
        return rest in faSuffixes || rest == "s" || rest == "'s"
    }

    private fun hasKw(norm: String, tokens: List<String>, kws: List<String>): Boolean = kws.any { kw ->
        if (kw.contains(' ')) norm.contains(kw) else tokens.any { tokenMatches(it, kw) }
    }

    private val kwName = listOf("اسم", "نامم", "نام من", "صدام کن", "صدایم کن", "my name", "name is", "call me", "named")
    private val kwDates = listOf(
        "تولد", "سالگرد", "سالروز", "birthday", "anniversary", "تاریخ",
        "حمل", "ثور", "جوزا", "سرطان", "اسد", "سنبله", "میزان", "عقرب", "قوس", "جدی", "دلو", "حوت",
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"
    )
    private val kwFamily = listOf(
        "مادر", "پدر", "مامان", "بابا", "خواهر", "برادر", "همسر", "خانم", "شوهر", "زن", "پسر", "دختر", "بچه", "فرزند",
        "خانواده", "پدربزرگ", "مادربزرگ", "عمو", "خاله", "دایی", "عمه", "کاکا", "دوست", "رفیق", "نامزد",
        "mother", "father", "mom", "dad", "wife", "husband", "son", "daughter", "brother", "sister", "family", "kid", "kids",
        "friend", "grandma", "grandpa", "uncle", "aunt", "fiance", "fiancee"
    )
    private val kwLikes = listOf(
        "دوست دارم", "دوست داره", "دوست دارد", "دوست ندارم", "علاقه", "عاشق", "متنفر", "بدم میاد", "بدم می آید", "ترجیح",
        "غذای مورد", "رنگ مورد", "مورد علاقه", "طرفدار", "حساسیت", "آلرژی", "گیاهخوار",
        "like", "likes", "love", "loves", "hate", "hates", "favorite", "favourite", "prefer", "prefers", "fan", "allergic", "vegetarian"
    )
    private val kwWork = listOf(
        "کار", "شغل", "کارمند", "شرکت", "دفتر", "دانشگاه", "درس", "رشته", "مهندس", "معلم", "استاد", "دانشجو", "مدرسه",
        "برنامه نویس", "برنامه‌نویس", "دکان", "مغازه", "کسب", "پروژه", "امتحان", "کنکور",
        "job", "work", "works", "office", "study", "studies", "student", "engineer", "developer", "teacher", "company", "university", "school", "exam"
    )
    private val kwPlaces = listOf(
        "زندگی می", "ساکن", "اهل", "شهر", "محله", "خانه", "خونه", "آدرس", "هرات", "کابل", "مزار", "قندهار", "تهران", "مشهد",
        "lives in", "live in", "from", "city", "home", "address", "neighborhood"
    )

    /** Best-effort category when the AI didn't give one. */
    fun guessCat(text: String): MemCat {
        val n = normalize(text)
        val t = n.split(' ').filter { it.isNotBlank() }
        return when {
            hasKw(n, t, kwName) -> MemCat.NAME
            hasKw(n, t, kwDates) && Regex("[0-9۰-۹]").containsMatchIn(n) -> MemCat.DATES
            hasKw(n, t, listOf("تولد", "سالگرد", "birthday", "anniversary")) -> MemCat.DATES
            hasKw(n, t, kwFamily) -> MemCat.FAMILY
            hasKw(n, t, kwLikes) -> MemCat.LIKES
            hasKw(n, t, kwWork) -> MemCat.WORK
            hasKw(n, t, kwPlaces) -> MemCat.PLACES
            else -> MemCat.OTHER
        }
    }

    /** `[ACTION:REMEMBER:family|Mother's birthday is 12 Hamal]` → (FAMILY, text). A bare fact → (null, fact). */
    fun parsePayload(payload: String): Pair<MemCat?, String> {
        val p = payload.trim()
        val sep = p.indexOfFirst { it == '|' || it == '｜' }
        if (sep in 1..20) {
            val cat = MemCat.byId(p.substring(0, sep))
            if (cat != null) return cat to p.substring(sep + 1).trim()
        }
        return null to p
    }

    private fun tokensOf(s: String): Set<String> =
        normalize(s).split(' ').filter { it.length >= 2 && it !in stopWords }.toSet()

    private val stopWords = setOf(
        "که", "را", "رو", "از", "به", "با", "در", "و", "یا", "این", "آن", "است", "هست", "من", "تو", "او", "هم", "می", "برای",
        "کاربر", "the", "a", "an", "is", "are", "to", "of", "and", "my", "me", "i", "user", "that", "it", "in", "on"
    )

    /** Ranks [items] for a prompt: name first, then matches with [query], then newest. */
    fun rank(items: List<MemItem>, query: String?): List<MemItem> {
        val q = query?.let { tokensOf(it) }.orEmpty()
        return items.sortedWith(
            compareByDescending<MemItem> { it.cat == MemCat.NAME }
                .thenByDescending { if (q.isEmpty()) 0 else tokensOf(it.text).count { t -> t in q } }
                .thenByDescending { it.ts }
        )
    }

    /** Facts that best match a «forget …» request (empty when nothing matches well enough). */
    fun matchForForget(items: List<MemItem>, query: String): List<MemItem> {
        val q = tokensOf(query)
        if (q.isEmpty()) return emptyList()
        val scored = items.map { it to tokensOf(it.text).count { t -> t in q || q.any { qq -> qq.length >= 3 && t.startsWith(qq) } } }
            .filter { it.second > 0 }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        if (best.toFloat() / q.size < 0.5f && best < 2) return emptyList()
        return scored.filter { it.second == best }.map { it.first }.take(3)
    }

    /** «فلانی را فراموش کن» → «فلانی». Null when it isn't a forget request. */
    fun forgetQuery(raw: String): String? {
        val n = normalize(raw)
        val fa = Regex("^(?:لطفا |پرسی )?(?:اینو |این رو |این را |اینکه |این که )?(.*?)(?: رو| را)? ?(?:از یادت ببر|از حافظه ات پاک کن|از حافظه پاک کن|فراموش کن|فراموشش کن)$").find(n)
        if (fa != null) return fa.groupValues[1].removePrefix("که ").trim()
        val en = Regex("^(?:please |purrsi )?forget (?:that |about )?(.*)$").find(n)
        if (en != null) return en.groupValues[1].trim()
        return null
    }

    /** «یادت بمونه که …» → the fact, or null. */
    fun rememberFact(raw: String): String? {
        if (raw.trim().lowercase().startsWith("remember to ")) return null // a reminder, not a fact
        val m = Regex(
            "^(?:پرسی[،, ]*)?(?:یادت بمونه|یادت باشه|یادت بماند|به خاطر بسپار|به یاد داشته باش|بخاطر بسپار|remember that|remember:|remember)\\s*(?:که\\s*)?[:،,]?\\s*(.+)$",
            RegexOption.IGNORE_CASE
        ).find(raw.trim().replace('\u200C', ' '))
        return m?.groupValues?.get(1)?.trim()?.trimEnd('.', '!', '؟', '?')?.takeIf { it.length >= 2 }
    }

    // ------------------------------------------------------------------ storage

    private fun prefs(c: Context) = PurrsiPreferences.getPrefs(c)

    /** Reads both the v13.15 object format and the old list of plain strings. */
    fun parseStore(raw: String?, now: Long = System.currentTimeMillis()): List<MemItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<MemItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                if (o != null) {
                    val t = o.optString("t", "").trim()
                    if (t.isBlank()) continue
                    out += MemItem(
                        id = o.optLong("id", now - arr.length() + i),
                        cat = MemCat.byId(o.optString("c")) ?: guessCat(t),
                        text = t,
                        ts = o.optLong("ts", now - (arr.length() - i) * 1000L)
                    )
                } else {
                    val t = arr.optString(i, "").trim()
                    if (t.isNotBlank()) out += MemItem(now - arr.length() + i, guessCat(t), t, now - (arr.length() - i) * 1000L)
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun encode(items: List<MemItem>): String {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("c", it.cat.id).put("t", it.text).put("ts", it.ts)) }
        return arr.toString()
    }

    /**
     * Personal facts can include family, location, health preferences and dates. Store them encrypted with
     * Android Keystore AES-GCM. Migrate the old plaintext JSON format the first time it is read.
     */
    private fun readStored(c: Context): String {
        val p = prefs(c)
        val stored = p.getString(PurrsiPreferences.KEY_MEMORIES_JSON, "") ?: ""
        if (stored.isBlank()) return ""
        if (com.purrsi.data.DexSecretBox.isSealed(stored)) {
            return com.purrsi.data.DexSecretBox.open(stored)
        }
        val sealed = com.purrsi.data.DexSecretBox.seal(stored)
        if (com.purrsi.data.DexSecretBox.isSealed(sealed)) {
            p.edit().putString(PurrsiPreferences.KEY_MEMORIES_JSON, sealed).apply()
            return stored
        }
        // Never leave legacy personal facts in plaintext when the Keystore cannot protect them.
        p.edit().remove(PurrsiPreferences.KEY_MEMORIES_JSON).apply()
        return ""
    }

    @Synchronized
    fun all(c: Context): List<MemItem> = parseStore(readStored(c))

    @Synchronized
    private fun save(c: Context, items: List<MemItem>): Boolean {
        val sealed = com.purrsi.data.DexSecretBox.seal(encode(items))
        if (!com.purrsi.data.DexSecretBox.isSealed(sealed)) return false
        prefs(c).edit().putString(PurrsiPreferences.KEY_MEMORIES_JSON, sealed).apply()
        _version.value = _version.value + 1
        return true
    }

    /** Keeps at most [MAX]: drops the oldest "other" facts first, then the oldest of anything but the name. */
    fun trimTo(items: List<MemItem>, max: Int = MAX): List<MemItem> {
        if (items.size <= max) return items
        val out = items.toMutableList()
        while (out.size > max) {
            val victim = out.filter { it.cat == MemCat.OTHER }.minByOrNull { it.ts }
                ?: out.filter { it.cat != MemCat.NAME }.minByOrNull { it.ts }
                ?: out.minByOrNull { it.ts }!!
            out.remove(victim)
        }
        return out
    }

    /**
     * Saves a fact. Duplicates are ignored; a longer / newer version of the same fact replaces the old one.
     * [notify] pops «یادم ماند ✓» on the island. Returns the stored item (null when blank).
     */
    @Synchronized
    fun add(c: Context, text: String, cat: MemCat? = null, notify: Boolean = true): MemItem? {
        val clean = text.trim().replace(Regex("\\s+"), " ").take(240)
        if (clean.length < 2) return null
        val items = all(c).toMutableList()
        val n = normalize(clean)
        items.firstOrNull { normalize(it.text) == n }?.let { return it }
        val category = cat ?: guessCat(clean)
        val now = System.currentTimeMillis()
        // same fact, more detail ("mom's birthday is in Hamal" → "mom's birthday is 12 Hamal")
        items.removeAll { old -> old.cat == category && normalize(old.text).let { o -> o.length >= 6 && n.contains(o) } }
        val item = MemItem(idGen.incrementAndGet().coerceAtLeast(now), category, clean, now)
        items += item
        if (!save(c, trimTo(items))) return null
        if (notify) _events.value = MemEvent(evCounter.incrementAndGet(), item.id, clean)
        return item
    }

    /** `[ACTION:REMEMBER:…]` from the AI. Null when nothing was saved (blank or [isJunkFact]). */
    fun addFromPayload(c: Context, payload: String): MemItem? {
        val (cat, text) = parsePayload(payload)
        if (isJunkFact(text)) {
            com.purrsi.diag.DexDiagLog.record("MEMORY", "skipped small talk (${text.length}ch)")
            return null
        }
        return add(c, text, cat)
    }

    private val greetWords = setOf(
        "سلام", "درود", "سلامتی", "علیک", "خداحافظ", "خدانگهدار", "بای", "ممنون", "مرسی", "تشکر", "متشکرم", "سپاس", "باشه", "اوکی", "خوبم",
        "چطوری", "خوبی", "حالت", "چطوره", "صبح", "ظهر", "عصر", "شب", "بخیر", "به", "خیر", "عزیز", "جان", "جون", "پرسی", "پرسیم", "هی", "آهای",
        "hi", "hello", "hey", "hiya", "yo", "salam", "bye", "goodbye", "thanks", "thank", "you", "thx", "ok", "okay", "good", "morning", "night",
        "evening", "afternoon", "how", "are", "purrsi", "there", "dear", "buddy", "fine", "great", "cool", "nice", "lol", "haha", "!", "to", "said", "says"
    )
    private val smallTalkRx = Regex(
        "(greeted|said hello|said hi|says hello|says hi|small talk|is chatting|started (?:a|the) (?:chat|conversation)|asked (?:me|purrsi|how)|" +
            "سلام کرد|سلام داد|احوالپرسی|احوال پرسی|خداحافظی کرد|تشکر کرد|گپ زد|با پرسی حرف|از پرسی پرسید|سوال کرد|سؤال کرد|پرسید که)"
    )
    private val moodRx = Regex("(خسته|خوشحال|ناراحت|عصبانی|بی حوصله|حوصله|گرسنه|tired|happy|sad|angry|bored|hungry|sleepy)")
    private val nowRx = Regex("(امروز|الان|الآن|فعلا|فعلاً|امشب|today|right now|now|tonight|at the moment|currently)")

    /**
     * v14.3.5 — "hello Purrsi", «کاربر سلام کرد», "the user is tired right now", questions… are not lasting facts about the user
     * (Bixby / Gemini only keep real facts). Pure (unit-tested).
     */
    fun isJunkFact(text: String): Boolean {
        val n = normalize(text).replace(Regex("[!؟?.,،:;«»\"'()]"), " ").replace(Regex("\\s+"), " ").trim()
        if (n.length < 3) return true
        val words = n.split(' ').filter { it.isNotBlank() }
        val meaningful = words.filterNot { it in greetWords || it in setOf("the", "user", "کاربر", "a", "is", "که", "و", "my", "me", "من", "با") }
        if (meaningful.isEmpty()) return true
        if (smallTalkRx.containsMatchIn(n)) return true
        if (moodRx.containsMatchIn(n) && nowRx.containsMatchIn(n)) return true
        if (text.trim().endsWith("?") || text.trim().endsWith("؟")) return true
        return false
    }

    @Synchronized
    fun remove(c: Context, id: Long): Boolean {
        val items = all(c)
        val left = items.filterNot { it.id == id }
        if (left.size == items.size) return false
        if (!save(c, left)) return false
        return true
    }

    @Synchronized
    fun removeText(c: Context, text: String) {
        save(c, all(c).filterNot { it.text == text })
    }

    @Synchronized
    fun update(c: Context, id: Long, text: String, cat: MemCat) {
        val clean = text.trim().take(240)
        if (clean.isBlank()) { remove(c, id); return }
        save(c, all(c).map { if (it.id == id) it.copy(text = clean, cat = cat) else it })
    }

    @Synchronized
    fun clear(c: Context) {
        prefs(c).edit().remove(PurrsiPreferences.KEY_MEMORIES_JSON).apply()
        _version.value = _version.value + 1
    }

    /** Island tap on «یادم ماند ✓». */
    fun undo(c: Context, memId: Long): Boolean = remove(c, memId)

    /** «فلان را فراموش کن» → removed facts (may be empty). */
    fun forget(c: Context, query: String): List<MemItem> {
        val hits = matchForForget(all(c), query)
        hits.forEach { remove(c, it.id) }
        return hits
    }

    fun isAutoSave(c: Context): Boolean = prefs(c).getBoolean(K_AUTO, true)
    fun setAutoSave(c: Context, on: Boolean) { prefs(c).edit().putBoolean(K_AUTO, on).apply() }

    // ------------------------------------------------------------------ prompts & answers

    /**
     * The memory block for the AI system prompt, grouped by topic. With [query] the facts that match the user's
     * message come first; the whole block stays under [budget] characters.
     */
    fun promptBlock(c: Context, query: String? = null, budget: Int = 3_500): String {
        val items = all(c)
        if (items.isEmpty()) return ""
        val picked = ArrayList<MemItem>()
        var used = 0
        for (it in rank(items, query)) {
            if (used + it.text.length + 3 > budget) break
            picked += it; used += it.text.length + 3
        }
        val grouped = MemCat.entries.mapNotNull { cat ->
            picked.filter { it.cat == cat }.takeIf { it.isNotEmpty() }?.let { "${cat.id}: " + it.joinToString(" | ") { m -> m.text } }
        }
        return "Long-Term Memories about the user: " + grouped.joinToString(" ; ") +
            (if (picked.size < items.size) " (+${items.size - picked.size} more saved on the phone)" else "")
    }

    /** Instruction line for the AI (depends on the auto-save switch). */
    fun instruction(c: Context): String = if (isAutoSave(c)) {
        "- Long-Term Memory: ON YOUR OWN (without being asked) save any LASTING personal fact the user shares about themselves or people close to them — name, family members & friends, birthdays/anniversaries, likes/dislikes, foods, allergies, where they live/work, job/studies, important plans. Not moods, one-off tasks or things already in memory. NEVER save greetings or small talk (hello Purrsi, thanks, how are you), questions the user asked you, or anything about this conversation itself. Add it next to your normal reply: [ACTION:REMEMBER:category|short fact in the user's language] with category = name, family, dates, likes, work, places or other (e.g. [ACTION:REMEMBER:dates|تولد مادرش ۱۲ حمل است]). Also when the user says \"یادت بمونه / remember\"."
    } else {
        "- Long-Term Memory: only when the user explicitly says \"یادت بمونه / remember …\": [ACTION:REMEMBER:category|short fact] with category = name, family, dates, likes, work, places or other."
    }

    /** «چه چیزهایی از من یادت هست؟» — answered on the phone. */
    fun listAnswer(c: Context, isFa: Boolean, max: Int = 18): String {
        val items = all(c)
        if (items.isEmpty()) return if (isFa) "هنوز چیزی از تو در حافظه‌ام ندارم. هر وقت خواستی بگو «یادت بمونه که …»."
        else "I don't have anything saved about you yet. Just say \"remember that …\"."
        val sb = StringBuilder(if (isFa) "این‌ها را از تو یادم است:" else "Here's what I remember about you:")
        var shown = 0
        for (cat in MemCat.entries) {
            val list = items.filter { it.cat == cat }.sortedByDescending { it.ts }
            if (list.isEmpty() || shown >= max) continue
            val take = list.take(max - shown)
            shown += take.size
            sb.append("\n").append(cat.label(isFa)).append(": ")
            sb.append(take.joinToString(if (isFa) "، " else "; ") { it.text })
        }
        if (items.size > shown) {
            val more = items.size - shown
            sb.append("\n").append(if (isFa) "و ${com.purrsi.ui.DexBidi.toPersianDigits(more.toString())} مورد دیگر در کارت «حافظه»." else "…and $more more in the Memory card.")
        }
        return sb.toString()
    }
}
