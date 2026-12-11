package com.purrsi.feature.control

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * v14.2.8 — «حافظهٔ کارها» (AppAgentX-style shortcuts). When the multi-step agent finishes a goal, the steps that
 * really changed the screen are kept on the phone. The next time the same goal comes (the typed text may differ when
 * it is part of the goal, e.g. «… type <X> …»), Purrsi replays them WITHOUT asking the AI — every element is looked up
 * again by its label first, and anything sensitive (send / call / pay …) is still confirmed. If the screen differs,
 * the replay stops and the AI continues from there. Stored only in the app's private prefs.
 */
object DexRoutines {
    private const val PREFS = "purr_agent_routines"
    private const val KEY = "routines_v1"
    private const val MAX = 30
    /** Stands for the goal's own text inside a template / a typed step. */
    const val SLOT = "\u0001"

    data class RStep(
        val a: String, val label: String = "", val kind: String = "", val vid: String = "", val pkg: String = "",
        val text: String = "", val sens: Boolean = false
    )

    data class Routine(val template: String, val steps: List<RStep>, val done: String, val uses: Int, val fails: Int, val at: Long)

    /** A screen element identity used for safe routine replay. */
    data class NodeKey(val label: String, val kind: String, val vid: String = "")

    /** Exact label + kind are mandatory; legacy targets without IDs must also be unique, never guessed. */
    fun findStepNodeIndex(step: RStep, nodes: List<NodeKey>): Int? {
        if (step.label.isBlank() || step.kind.isBlank()) return null
        val matches = nodes.withIndex().filter { (_, node) -> node.label == step.label && node.kind == step.kind }
        if (matches.isEmpty()) return null
        if (step.vid.isNotBlank()) return matches.singleOrNull { it.value.vid == step.vid }?.index
        // Legacy routines have no stable view ID. If two controls share a label and kind, choosing the first
        // can type into or tap the wrong control, so abandon replay and let the agent re-evaluate the screen.
        return matches.singleOrNull()?.index
    }

    fun collapse(s: String) = s.trim().replace(Regex("\\s+"), " ")

    /** Builds the template: the first typed text that appears in the goal becomes [SLOT] (in the goal and in the step). */
    fun templatize(goal: String, steps: List<RStep>): Pair<String, List<RStep>> {
        val g = collapse(goal)
        val typed = steps.firstOrNull { it.a == "type" && it.text.length >= 2 && g.contains(collapse(it.text)) }?.text?.let { collapse(it) }
            ?: return g to steps
        return g.replaceFirst(typed, SLOT) to steps.map { if (it.a == "type" && collapse(it.text) == typed) it.copy(text = SLOT) else it }
    }

    /** The goal's value for [SLOT] if [goal] fits [template] (null = no match; "" = matches, no slot). */
    fun match(template: String, goal: String): String? {
        val g = collapse(goal)
        if (!template.contains(SLOT)) return if (template.equals(g, ignoreCase = true)) "" else null
        val before = template.substringBefore(SLOT); val after = template.substringAfter(SLOT)
        val m = Regex("^" + Regex.escape(before) + "(.+?)" + Regex.escape(after) + "$", RegexOption.IGNORE_CASE).find(g) ?: return null
        return m.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }

    fun find(c: Context, goal: String): Pair<Routine, String>? =
        all(c).firstNotNullOfOrNull { r -> match(r.template, goal)?.let { r to it } }

    fun save(c: Context, goal: String, steps: List<RStep>, done: String) {
        if (steps.isEmpty() || steps.size > 14) return
        val (tpl, st) = templatize(goal, steps)
        val list = all(c).filterNot { it.template.equals(tpl, ignoreCase = true) }.toMutableList()
        list.add(0, Routine(tpl, st, done.take(160), 0, 0, System.currentTimeMillis()))
        write(c, list.take(MAX))
    }

    fun used(c: Context, template: String) = update(c, template) { it.copy(uses = it.uses + 1, fails = 0) }

    /** A replay that didn't fit the screen; after two misses in a row the routine is dropped (it is re-learned). */
    fun failed(c: Context, template: String) {
        val list = all(c).mapNotNull { r -> if (r.template != template) r else if (r.fails >= 1) null else r.copy(fails = r.fails + 1) }
        write(c, list)
    }

    fun count(c: Context) = all(c).size
    fun clear(c: Context) = prefs(c).edit().remove(KEY).apply()

    private fun update(c: Context, template: String, f: (Routine) -> Routine) = write(c, all(c).map { if (it.template == template) f(it) else it })

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(c: Context): List<Routine> = runCatching {
        val arr = JSONArray(prefs(c).getString(KEY, "[]"))
        (0 until arr.length()).map { i -> fromJson(arr.getJSONObject(i)) }
    }.getOrDefault(emptyList())

    private fun write(c: Context, list: List<Routine>) {
        val arr = JSONArray(); list.forEach { arr.put(toJson(it)) }
        prefs(c).edit().putString(KEY, arr.toString()).apply()
    }

    fun toJson(r: Routine): JSONObject = JSONObject().put("t", r.template).put("d", r.done).put("u", r.uses).put("f", r.fails).put("at", r.at)
        .put("s", JSONArray().also { a ->
            r.steps.forEach { s -> a.put(JSONObject().put("a", s.a).put("l", s.label).put("k", s.kind).put("v", s.vid).put("p", s.pkg).put("x", s.text).put("s", s.sens)) }
        })

    fun fromJson(o: JSONObject): Routine {
        val sa = o.optJSONArray("s") ?: JSONArray()
        val steps = (0 until sa.length()).map { i ->
            val s = sa.getJSONObject(i)
            RStep(s.optString("a"), s.optString("l"), s.optString("k"), s.optString("v"), s.optString("p"), s.optString("x"), s.optBoolean("s"))
        }
        return Routine(o.optString("t"), steps, o.optString("d"), o.optInt("u"), o.optInt("f"), o.optLong("at"))
    }
}
