package com.purrsi.feature.clipboard

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.8.0 — a searchable screenshot library, on the device only.
 *
 * The idea is borrowed from Pixel Screenshots, which quietly became one of the most useful things on
 * a Pixel: take a screenshot, weeks later ask "where did I save that code?" and get it back. There is
 * no equivalent in Persian at all. Purrsi already has OCR (DexCameraOcr / DexOcr), so this is the
 * index, the retention policy and the ranking — no new dependency and no upload.
 *
 * What is deliberately *not* here: reading the shared "Screenshots" folder in the background. The
 * library only holds what the user explicitly adds (via the share sheet or the in-app button), which
 * keeps the feature honest and reviewable.
 */
data class ShotText(
    val id: String,
    val at: Long,
    val app: String,
    val text: String,
    val imageRef: String,
    val pinned: Boolean = false
)

object DexShotLibrary {
    private const val FILE = "purr_shot_library"
    private const val MAX_ENTRIES = 400
    const val RETENTION_DAYS_DEFAULT = 90

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun retentionDays(c: Context): Int = p(c).getInt("retentionDays", RETENTION_DAYS_DEFAULT)
    fun setRetentionDays(c: Context, days: Int) = p(c).edit().putInt("retentionDays", days.coerceIn(7, 365)).apply()

    fun all(c: Context, nowMs: Long = System.currentTimeMillis()): List<ShotText> {
        purge(c, nowMs)
        val raw = runCatching { JSONArray(p(c).getString("items", "[]") ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until raw.length()).mapNotNull { i ->
            val o = raw.optJSONObject(i) ?: return@mapNotNull null
            ShotText(
                id = o.optString("id"),
                at = o.optLong("at"),
                app = o.optString("app"),
                text = o.optString("text"),
                imageRef = o.optString("img"),
                pinned = o.optBoolean("pin")
            )
        }.sortedByDescending { it.at }
    }

    /** Store one screenshot with its OCR text. Text is capped so a 4 MB clipboard dump cannot bloat prefs. */
    fun add(c: Context, app: String, text: String, imageRef: String, nowMs: Long = System.currentTimeMillis()): ShotText? {
        val body = text.trim().take(8_000)
        if (body.length < 3) return null
        val entry = ShotText(
            id = "s" + nowMs.toString(36) + Math.abs(body.hashCode() % 1000),
            at = nowMs,
            app = app,
            text = body,
            imageRef = imageRef
        )
        val list = all(c, nowMs).toMutableList()
        list.add(0, entry)
        write(c, list.take(MAX_ENTRIES), nowMs)
        return entry
    }

    fun addFromUri(c: Context, uri: Uri, app: String, text: String, nowMs: Long = System.currentTimeMillis()): ShotText? =
        add(c, app, text, uri.toString(), nowMs)

    fun pin(c: Context, id: String, pinned: Boolean, nowMs: Long = System.currentTimeMillis()) {
        write(c, all(c, nowMs).map { if (it.id == id) it.copy(pinned = pinned) else it }, nowMs)
    }

    fun remove(c: Context, id: String, nowMs: Long = System.currentTimeMillis()) {
        write(c, all(c, nowMs).filterNot { it.id == id }, nowMs)
    }

    fun clear(c: Context) = p(c).edit().remove("items").apply()

    /** Deletes anything past the retention window, except pinned entries. Cheap, runs on every read. */
    fun purge(c: Context, nowMs: Long = System.currentTimeMillis()) {
        val cutoff = nowMs - retentionDays(c) * 86_400_000L
        val list = allRaw(c)
        val kept = list.filter { it.pinned || it.at >= cutoff }
        if (kept.size != list.size) write(c, kept, nowMs, purge = false)
    }

    private fun allRaw(c: Context): List<ShotText> {
        val raw = runCatching { JSONArray(p(c).getString("items", "[]") ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until raw.length()).mapNotNull { i ->
            val o = raw.optJSONObject(i) ?: return@mapNotNull null
            ShotText(
                id = o.optString("id"), at = o.optLong("at"), app = o.optString("app"),
                text = o.optString("text"), imageRef = o.optString("img"), pinned = o.optBoolean("pin")
            )
        }
    }

    private fun write(c: Context, list: List<ShotText>, nowMs: Long, purge: Boolean = true) {
        val arr = JSONArray()
        list.sortedByDescending { it.at }.take(MAX_ENTRIES).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id).put("at", e.at).put("app", e.app)
                    .put("text", e.text).put("img", e.imageRef).put("pin", e.pinned)
            )
        }
        p(c).edit().putString("items", arr.toString()).apply()
        if (purge) Unit
    }

    /**
     * Ranked search. Every token must appear somewhere (AND semantics), the exact phrase beats a
     * scattered match, and newer entries beat older ones at equal relevance. No fuzzy matching: with
     * Persian digits and half-spaces a fuzzy score mostly produces wrong answers confidently.
     */
    fun search(c: Context, query: String, nowMs: Long = System.currentTimeMillis(), limit: Int = 20): List<ShotText> {
        val q = normalize(query)
        if (q.isBlank()) return all(c, nowMs).take(limit)
        val tokens = q.split(' ').filter { it.isNotBlank() }
        return all(c, nowMs).mapNotNull { e ->
            val hay = normalize(e.text + " " + e.app)
            if (!tokens.all { hay.contains(it) }) return@mapNotNull null
            var score = tokens.sumOf { hay.split(it).size - 1 } * 10
            if (hay.contains(q)) score += 60
            if (normalize(e.app) == q) score += 40
            if (e.pinned) score += 25
            // recency: up to 30 points for something from today, 0 for 30 days old
            val ageDays = ((nowMs - e.at) / 86_400_000L).toInt().coerceAtLeast(0)
            score += (30 - ageDays).coerceAtLeast(0)
            e to score
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    /** Persian-aware normalisation: unify Arabic/Persian letter forms, digits and half-space. */
    fun normalize(input: String): String {
        var s = input.lowercase(Locale.ROOT)
        s = s.replace('\u064A', '\u06CC') // arabic yeh -> farsi yeh
        s = s.replace('\u0643', '\u06A9') // arabic kaf -> farsi kaf
        s = s.replace('\u200C', ' ')      // ZWNJ (half-space) -> space
        s = s.replace('\u0640', ' ')      // tatweel
        val fa = "۰۱۲۳۴۵۶۷۸۹"
        val ar = "٠١٢٣٤٥٦٧٨٩"
        for (i in 0..9) {
            s = s.replace(fa[i], ('0' + i))
            s = s.replace(ar[i], ('0' + i))
        }
        s = s.replace(Regex("[\\u064B-\\u065F\\u0670]"), "") // harakat
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** Snippet around the first hit, so a 4000-character screenshot shows the relevant line. */
    fun snippet(entry: ShotText, query: String, radius: Int = 60): String {
        val q = normalize(query).split(' ').firstOrNull { it.isNotBlank() } ?: ""
        val flat = entry.text.replace(Regex("\\s+"), " ").trim()
        if (q.isBlank()) return flat.take(radius * 2)
        val idx = normalize(flat).indexOf(q)
        if (idx < 0) return flat.take(radius * 2)
        val start = (idx - radius).coerceAtLeast(0)
        val end = (idx + q.length + radius).coerceAtMost(flat.length)
        return (if (start > 0) "…" else "") + flat.substring(start, end) + (if (end < flat.length) "…" else "")
    }
}
