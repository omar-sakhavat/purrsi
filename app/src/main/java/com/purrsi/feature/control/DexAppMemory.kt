package com.purrsi.feature.control

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * v14.3.1 — «حافظهٔ هر برنامه» (Coati's AppMemory / AppAgentX experience reuse).
 * After a run that the phone itself verified, Purrsi keeps — per app package — the elements that really did something
 * (label, kind, view id and what the AI expected them to do) plus the short path of the whole run. Next time, for ANY
 * goal in that app, these are given to the AI as hints, so it does not have to explore again. Labels of chats /
 * messages are never stored: only elements Purrsi tapped or typed into, and typed text is replaced by «…».
 * Private app prefs only.
 */
object DexAppMemory {
    private const val PREFS = "purr_agent_appmem"
    private const val KEY_EL = "elements_v1"
    private const val KEY_EXP = "experience_v1"
    private const val MAX_EL_PER_APP = 14
    private const val MAX_EXP = 24

    data class Elem(val pkg: String, val label: String, val kind: String, val vid: String, val note: String, val at: Long)
    data class Exp(val goal: String, val path: String, val pkgs: String, val at: Long)

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    private fun words(s: String): Set<String> =
        com.purrsi.feature.offline.DexLocalBrain.normalize(s).split(' ').filter { it.length >= 2 }.toSet()

    /** Jaccard word overlap of two goals (0..1). */
    fun similarity(a: String, b: String): Double {
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / x.union(y).size
    }

    /** One readable line per recorded step ("tap [button] 'Send'", "type into [edit] 'Message'", "link tg://…"). */
    fun pathOf(steps: List<DexRoutines.RStep>): String = steps.joinToString(" → ") { s ->
        when (s.a) {
            "tap" -> "tap [${s.kind}] '${s.label.take(30)}'"
            "type" -> "type … into '${s.label.take(24)}'"
            "link" -> "link ${s.text.substringBefore('?').take(40)}"
            "open" -> "open app ${s.text.take(24)}"
            "scroll" -> "scroll ${s.text.ifBlank { "down" }}"
            else -> s.a
        }
    }

    /** Elements worth remembering from a verified run (taps on non-sensitive or sensitive buttons, typed boxes). */
    fun elementsOf(steps: List<DexRoutines.RStep>, now: Long): List<Elem> = steps.filter { (it.a == "tap" || it.a == "type") && it.pkg.isNotBlank() && it.label.isNotBlank() && it.label != "(no label)" }
        .map { Elem(it.pkg, it.label.take(40), it.kind.ifBlank { if (it.a == "type") "edit" else "button" }, it.vid.take(40), "", now) }

    /** Merge new elements in front, one per (pkg, vid or label), at most [MAX_EL_PER_APP] per app. */
    fun merge(old: List<Elem>, new: List<Elem>): List<Elem> {
        val out = ArrayList<Elem>()
        (new + old).forEach { e ->
            val k = e.pkg + "|" + (e.vid.ifBlank { e.label.lowercase() })
            if (out.none { o -> o.pkg + "|" + (o.vid.ifBlank { o.label.lowercase() }) == k } && out.count { it.pkg == e.pkg } < MAX_EL_PER_APP) out += e
        }
        return out
    }

    /** The hint block for the prompt (empty when nothing is known). */
    fun hintFor(elems: List<Elem>, exps: List<Exp>, pkg: String, goal: String, skipExactGoal: Boolean = true): String = buildString {
        val known = elems.filter { it.pkg == pkg }
        if (known.isNotEmpty()) {
            append("WHAT PURRSI LEARNED IN THIS APP BEFORE (elements that worked; match them by label / view id on the current screen):\n")
            known.take(10).forEach { e ->
                append("- [").append(e.kind).append("] '").append(e.label).append("'")
                if (e.vid.isNotBlank()) append(" vid=").append(e.vid.substringAfter(":id/"))
                if (e.note.isNotBlank()) append(" → ").append(e.note)
                append('\n')
            }
        }
        val similar = exps.asSequence()
            .filter { !(skipExactGoal && it.goal.equals(goal, true)) }
            .map { it to similarity(it.goal, goal) }
            .filter { it.second >= 0.34 }
            .sortedByDescending { it.second }
            .take(2).toList()
        if (similar.isNotEmpty()) {
            append("SIMILAR GOALS DONE BEFORE (reuse the path if it fits; the screen may differ):\n")
            similar.forEach { (e, _) -> append("- \"").append(e.goal.take(80)).append("\": ").append(e.path.take(220)).append('\n') }
        }
    }

    // ------------------------------------------------------------------ storage

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun elements(c: Context): List<Elem> = runCatching {
        val a = JSONArray(prefs(c).getString(KEY_EL, "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Elem(o.optString("p"), o.optString("l"), o.optString("k"), o.optString("v"), o.optString("n"), o.optLong("at")) } }
    }.getOrDefault(emptyList())

    fun experiences(c: Context): List<Exp> = runCatching {
        val a = JSONArray(prefs(c).getString(KEY_EXP, "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Exp(o.optString("g"), o.optString("w"), o.optString("p"), o.optLong("at")) } }
    }.getOrDefault(emptyList())

    /** Called only after the phone verified the run (VerifyLoop "ok"). */
    fun learn(c: Context, goal: String, steps: List<DexRoutines.RStep>) {
        if (steps.isEmpty()) return
        val now = System.currentTimeMillis()
        val els = merge(elements(c), elementsOf(steps, now))
        val exp = (listOf(Exp(DexRoutines.collapse(goal).take(120), pathOf(steps), steps.map { it.pkg }.filter { it.isNotBlank() }.distinct().joinToString(","), now)) +
            experiences(c).filterNot { it.goal.equals(DexRoutines.collapse(goal), true) }).take(MAX_EXP)
        val ea = JSONArray(); els.forEach { e -> ea.put(JSONObject().put("p", e.pkg).put("l", e.label).put("k", e.kind).put("v", e.vid).put("n", e.note).put("at", e.at)) }
        val xa = JSONArray(); exp.forEach { e -> xa.put(JSONObject().put("g", e.goal).put("w", e.path).put("p", e.pkgs).put("at", e.at)) }
        prefs(c).edit().putString(KEY_EL, ea.toString()).putString(KEY_EXP, xa.toString()).apply()
    }

    fun hint(c: Context, pkg: String, goal: String): String = runCatching { hintFor(elements(c), experiences(c), pkg, goal) }.getOrDefault("")

    fun count(c: Context) = elements(c).size to experiences(c).size
    fun clear(c: Context) = prefs(c).edit().clear().apply()
}

/**
 * v14.3.1 — steps the phone can do without asking the AI (Coati's fast executor idea):
 *  • a goal that only opens an Android settings page is finished as soon as that page is in front;
 *  • «open X (and tap / show Y)»: X is opened directly and Y is tapped when exactly one button carries that name.
 */
object DexAgentFast {
    /** v14.3.3: short app name for logs — "org.telegram.messenger.web" (Telegram's own APK build) is Telegram, not "web". */
    fun appTag(pkg: String): String = when {
        pkg.startsWith("org.telegram.messenger") -> "telegram"
        pkg.startsWith("com.whatsapp") -> "whatsapp"
        else -> pkg.substringAfterLast('.')
    }

    data class SimplePlan(val app: String?, val target: String?)

    private val ACTION_WORDS = listOf(
        "turn on", "turn off", "switch", "enable", "disable", "connect", "change", "set ", "select", "pick", "choose", "forget", "pair", "type", "send", "search",
        "روشن", "خاموش", "وصل", "قطع", "تغییر", "عوض", "بذار", "بگذار", "انتخاب", "فعال", "غیرفعال", "بنویس", "بفرست", "جستجو", "پیدا کن", "فراموش"
    )

    /** «تنظیمات وای‌فای رو باز کن» → true; «وای‌فای خانه رو وصل کن» → false (the AI must act on the page). */
    fun isOpenOnlySettingsGoal(goal: String): Boolean {
        if (DexAgent.settingsPageInGoal(goal) == null) return false
        val g = " " + com.purrsi.feature.offline.DexLocalBrain.normalize(goal) + " "
        return ACTION_WORDS.none { g.contains(it) }
    }

    private fun clean(s: String) = s.trim().trim('\'', '"', '«', '»', '“', '”', '.', '!', '،', ',').trim()

    /** Strict grammar only — anything else goes to the AI. */
    fun parseSimpleGoal(goal: String): SimplePlan? {
        val g = goal.trim().replace('\u200C', ' ').replace(Regex("\\s+"), " ").trimEnd('.', '!')
        Regex("(?i)^(?:please )?open (?:the )?(.+?)(?: app)?(?: and (?:tap|press|click|show|go to|open) (?:the |on )?(.+?)(?: tab| button| page| section| screen)?)?$").find(g)?.let { m ->
            val app = clean(m.groupValues[1]); val tgt = clean(m.groupValues[2])
            if (app.isBlank() || app.split(' ').size > 3 || app.contains(" and ")) return null
            if (tgt.isNotBlank() && tgt.split(' ').size > 4) return null
            return SimplePlan(app, tgt.ifBlank { null })
        }
        Regex("^(?:برنامه(?:ٔ|ی)? )?(.+?) (?:رو|را) باز کن(?: و (?:روی |بخش |تب |قسمت )?(.+?) (?:رو |را )?(?:بزن|باز کن|نشان بده|نشون بده))?$").find(g)?.let { m ->
            val app = clean(m.groupValues[1]); val tgt = clean(m.groupValues[2])
            if (app.isBlank() || app.split(' ').size > 3) return null
            if (app.contains("تنظیمات")) return null // settings pages have their own quick link
            if (tgt.isNotBlank() && tgt.split(' ').size > 4) return null
            return SimplePlan(app, tgt.ifBlank { null })
        }
        return null
    }

    private fun norm(s: String) = com.purrsi.feature.offline.DexLocalBrain.normalize(s).lowercase()

    /** Index of the ONE clickable element whose label is [target] (or [target] + a short suffix like a count); -1 otherwise. */
    fun uniqueMatch(target: String, labels: List<Pair<String, Boolean>>): Int {
        val t = norm(target)
        if (t.length < 2) return -1
        val exact = labels.withIndex().filter { (_, p) -> p.second && norm(p.first) == t }
        if (exact.size == 1) return exact[0].index
        if (exact.size > 1) return -1
        // v14.3.2: Telegram's menu rows are plain text inside a clickable row — one exact text label is enough
        val text = labels.withIndex().filter { (_, p) -> !p.second && norm(p.first) == t }
        if (text.size == 1) return text[0].index
        val near = labels.withIndex().filter { (_, p) -> p.second && norm(p.first).let { l -> l.startsWith("$t ") && l.length <= t.length + 4 } }
        return if (near.size == 1) near[0].index else -1
    }
}
