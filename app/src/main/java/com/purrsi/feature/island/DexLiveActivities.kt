package com.purrsi.feature.island

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.service.notification.StatusBarNotification
import com.purrsi.diag.DexDiagLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * v13.12 (wave 3) — island "live activities" read from other apps' notifications (needs notification access,
 * which Purrsi already asks for). Free, offline, no API:
 *  • Downloads / uploads with a progress bar (Chrome, Telegram, Play Store, the system download manager, …),
 *  • Google Maps turn-by-turn: the turn arrow (Maps' own icon), the instruction / distance and the ETA.
 */
data class DexDownload(
    val key: String,
    val app: String,
    val title: String,
    /** 0..100, or -1 when the app does not say (indeterminate). */
    val pct: Int,
    val updatedAt: Long
)

data class DexNav(
    /** Big line from Maps — usually the distance to the turn ("200 m") or the maneuver. */
    val primary: String,
    /** Second line — usually the street / instruction. */
    val secondary: String,
    /** Short ETA / time-left text (from the sub-text), may be empty. */
    val eta: String,
    /** Glyph guessed from the text, used when the arrow bitmap is missing. */
    val glyph: String,
    val arrow: Bitmap?,
    val open: PendingIntent?,
    val updatedAt: Long
)

data class DexLiveEvent(val id: Long, val title: String, val subtitle: String)

object DexLiveActivities {
    val NAV_PACKAGES = setOf("com.google.android.apps.maps", "com.google.android.apps.mapslite", "com.waze")
    private const val FILE = "purr_live_activities"
    private const val STALE_MS = 120_000L

    private val _downloads = MutableStateFlow<List<DexDownload>>(emptyList())
    val downloads: StateFlow<List<DexDownload>> = _downloads.asStateFlow()
    private val _nav = MutableStateFlow<DexNav?>(null)
    val nav: StateFlow<DexNav?> = _nav.asStateFlow()
    private val _events = MutableStateFlow<DexLiveEvent?>(null)
    val events: StateFlow<DexLiveEvent?> = _events.asStateFlow()
    private var navKey: String? = null
    private var eventId = 0L

    // ---------------------------------------------------------------- settings
    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun downloadsOn(c: Context) = p(c).getBoolean("downloads", true)
    fun navOn(c: Context) = p(c).getBoolean("nav", true)
    fun setDownloadsOn(c: Context, v: Boolean) { p(c).edit().putBoolean("downloads", v).apply(); if (!v) _downloads.value = emptyList() }
    fun setNavOn(c: Context, v: Boolean) { p(c).edit().putBoolean("nav", v).apply(); if (!v) { _nav.value = null; navKey = null } }

    // ---------------------------------------------------------------- pure helpers (unit-tested)

    /** Progress extras → 0..100, -1 for indeterminate, null when this is not a progress notification. */
    fun progressPct(progress: Int, max: Int, indeterminate: Boolean): Int? = when {
        max > 0 -> (progress.toLong() * 100 / max).toInt().coerceIn(0, 100)
        indeterminate -> -1
        else -> null
    }

    private val leftWords = listOf("left", "چپ", "links", "gauche", "izquierda", "sola", "kiri")
    private val rightWords = listOf("right", "راست", "rechts", "droite", "derecha", "sağa", "kanan")

    /** Arrow glyph from the guidance text (fallback when Maps gives no arrow bitmap). */
    fun glyphFor(text: String): String {
        val t = text.lowercase()
        fun has(ws: List<String>) = ws.any { t.contains(it) }
        return when {
            t.contains("u-turn") || t.contains("u turn") || t.contains("دور بزن") || t.contains("دوربرگردان") -> "↶"
            t.contains("roundabout") || t.contains("میدان") || t.contains("فلکه") -> "⟳"
            t.contains("arriv") || t.contains("destination") || t.contains("مقصد") || t.contains("رسیدید") -> "🏁"
            (t.contains("keep") || t.contains("slight") || t.contains("کمی") || t.contains("fork")) && has(leftWords) -> "↖"
            (t.contains("keep") || t.contains("slight") || t.contains("کمی") || t.contains("fork")) && has(rightWords) -> "↗"
            has(leftWords) -> "↰"
            has(rightWords) -> "↱"
            else -> "↑"
        }
    }

    private val clockRx = Regex("""([0-9۰-۹]{1,2}:[0-9۰-۹]{2}\s*(?:[AaPp]\.?[Mm]\.?|ق\.ظ|ب\.ظ)?)""")

    /** ETA from Maps' sub-text ("12 min · 4.3 km · 10:45 ETA") → "10:45", else the first chunk ("12 min"). */
    fun etaFrom(sub: String): String {
        if (sub.isBlank()) return ""
        clockRx.find(sub)?.let { return it.value.trim() }
        return sub.split('·', '•', '|', '،', ',').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(14)
    }

    fun parseNav(title: String, text: String, sub: String, big: String, now: Long, arrow: Bitmap?, open: PendingIntent?): DexNav? {
        val primary = title.trim().ifEmpty { text.trim() }
        if (primary.isEmpty()) return null
        val secondary = (if (title.isNotBlank()) text else big).trim().ifEmpty { big.trim() }.take(60)
        return DexNav(
            primary = primary.take(40), secondary = if (secondary == primary) "" else secondary,
            eta = etaFrom(sub), glyph = glyphFor("$title $text $big"), arrow = arrow, open = open, updatedAt = now
        )
    }

    /** Upsert / remove one download; returns the new list and whether that key just finished. */
    fun applyDownload(list: List<DexDownload>, d: DexDownload?, key: String, now: Long): Pair<List<DexDownload>, DexDownload?> {
        val prev = list.firstOrNull { it.key == key }
        val rest = list.filter { it.key != key && now - it.updatedAt < STALE_MS }
        if (d == null || d.pct >= 100) {
            val done = when {
                d != null && d.pct >= 100 -> d
                prev != null && prev.pct >= 95 -> prev
                else -> null
            }
            return rest to done
        }
        return (listOf(d) + rest).take(6) to null
    }

    // ---------------------------------------------------------------- listener hooks

    /** @return true when the notification was consumed as a live activity (caller may still process it). */
    fun onPosted(ctx: Context, sbn: StatusBarNotification, appLabel: () -> String): Boolean {
        val pkg = sbn.packageName ?: return false
        if (pkg == ctx.packageName || pkg == "com.android.systemui") return false
        val n = sbn.notification ?: return false
        val ex = n.extras ?: return false
        val key = sbn.key ?: "${pkg}_${sbn.id}"
        val now = System.currentTimeMillis()

        // ---- navigation
        if (pkg in NAV_PACKAGES && (n.category == Notification.CATEGORY_NAVIGATION || sbn.isOngoing)) {
            if (!navOn(ctx)) return true
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            val big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
            val parsed = parseNav(title, text, sub, big, now, largeIconBitmap(ctx, n), n.contentIntent)
            if (parsed != null) {
                navKey = key
                _nav.value = parsed
            }
            return true
        }

        // ---- downloads / uploads
        val pct = progressPct(
            ex.getInt(Notification.EXTRA_PROGRESS, 0), ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0),
            ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        )
        val tracked = _downloads.value.any { it.key == key }
        if (pct == null && !tracked) return false
        if (!downloadsOn(ctx)) return pct != null
        val isMedia = n.category == Notification.CATEGORY_TRANSPORT || ex.containsKey(Notification.EXTRA_MEDIA_SESSION)
        if (isMedia) return false
        val title = (ex.getCharSequence(Notification.EXTRA_TITLE) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        val d = if (pct == null) null else DexDownload(key, appLabel(), title.take(48), pct, now)
        val (list, done) = applyDownload(_downloads.value, d, key, now)
        _downloads.value = list
        done?.let { emitDone(it) }
        return pct != null
    }

    fun onRemoved(sbn: StatusBarNotification) {
        val key = sbn.key ?: return
        if (key == navKey) { navKey = null; _nav.value = null; return }
        if (_downloads.value.any { it.key == key }) {
            val (list, done) = applyDownload(_downloads.value, null, key, System.currentTimeMillis())
            _downloads.value = list
            done?.let { emitDone(it) }
        }
    }

    /** Drops downloads that stopped updating (apps that leave a frozen progress notification). */
    fun pruneStale(now: Long = System.currentTimeMillis()) {
        val l = _downloads.value
        val kept = l.filter { now - it.updatedAt < STALE_MS }
        if (kept.size != l.size) _downloads.value = kept
        val nv = _nav.value
        if (nv != null && now - nv.updatedAt > 10 * 60_000L) { _nav.value = null; navKey = null }
    }

    private fun emitDone(d: DexDownload) {
        DexDiagLog.record("LIVE", "download done ${d.app}")
        _events.value = DexLiveEvent(++eventId, d.title.ifBlank { d.app }, d.app)
    }

    private fun largeIconBitmap(ctx: Context, n: Notification): Bitmap? = runCatching {
        val icon = n.getLargeIcon() ?: return@runCatching null
        val dr = icon.loadDrawable(ctx) ?: return@runCatching null
        val w = dr.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(144) ?: 96
        val h = dr.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(144) ?: 96
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        dr.setBounds(0, 0, w, h)
        dr.draw(cv)
        bmp
    }.getOrNull()

    /** Test hook. */
    internal fun resetForTest() { _downloads.value = emptyList(); _nav.value = null; _events.value = null; navKey = null }
}
