package com.purrsi.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.util.Calendar

/**
 * v1.8.0 — the island decides what it is *about* before it decides what to show.
 *
 * The 2026 research on live surfaces (iOS 26 Live Activities guidance, Flighty/Uber/FotMob/CARROT
 * island usage, and Android 16's progress-centric notifications) all points at the same precedence
 * model: the most *time-sensitive real thing* wins over decoration. The precedence implemented here,
 * highest first:
 *
 *   1. a running timer (the user is actively watching a countdown)
 *   2. a prayer time arriving within a few minutes (a deadline, not a decoration)
 *   3. a low battery while not charging (an action is required)
 *   4. media playback (a control surface)
 *   5. charging (ambient information)
 *   6. a focus session (progress, no urgency)
 *   7. nothing — the island collapses to its slimmest height
 *
 * The whole thing is a pure function of a small snapshot, so it is unit-tested rather than
 * eyeballed on a device, and it is re-evaluated on a 30 s tick rather than per frame.
 */
enum class IslandFocus(val fa: String, val en: String) {
    TIMER("تایمر", "Timer"),
    PRAYER("اذان", "Prayer"),
    BATTERY_LOW("باتری کم", "Low battery"),
    MEDIA("پخش", "Playing"),
    CHARGING("شارژ", "Charging"),
    FOCUS("تمرکز", "Focus"),
    IDLE("", "");

    fun label(isFa: Boolean) = if (isFa) fa else en
}

data class IslandMoment(
    val focus: IslandFocus = IslandFocus.IDLE,
    /** 0..1 where a progress ring makes sense, -1 otherwise. */
    val progress: Float = -1f,
    /** The single most useful number/text on the card, already formatted for the UI. */
    val headline: String = "",
    /** One short supporting line, never more than a few words. */
    val sub: String = ""
)

object DexIslandContext {

    /**
     * Pure precedence. Attention is deliberately limited to one card: an island that tries to show
     * two things shows neither.
     */
    fun decide(
        timerActive: Boolean,
        timerProgress: Float,
        minutesToPrayer: Int,
        batteryPct: Int,
        charging: Boolean,
        mediaPlaying: Boolean,
        mediaTitle: String,
        focusActive: Boolean,
        focusProgress: Float,
        isFa: Boolean
    ): IslandMoment {
        if (timerActive) {
            return IslandMoment(
                focus = IslandFocus.TIMER,
                progress = timerProgress.coerceIn(0f, 1f),
                headline = pct(timerProgress),
                sub = IslandFocus.TIMER.label(isFa)
            )
        }
        // a prayer inside the next 15 minutes is a deadline; before that it is just a clock
        if (minutesToPrayer in 0..15) {
            return IslandMoment(
                focus = IslandFocus.PRAYER,
                progress = 1f - (minutesToPrayer / 15f),
                headline = if (isFa) "$minutesToPrayer دقیقه" else "$minutesToPrayer min",
                sub = IslandFocus.PRAYER.label(isFa)
            )
        }
        if (batteryPct in 0..14 && !charging) {
            return IslandMoment(
                focus = IslandFocus.BATTERY_LOW,
                progress = batteryPct / 100f,
                headline = "$batteryPct٪",
                sub = IslandFocus.BATTERY_LOW.label(isFa)
            )
        }
        if (mediaPlaying) {
            return IslandMoment(
                focus = IslandFocus.MEDIA,
                progress = -1f,
                headline = mediaTitle.take(24),
                sub = IslandFocus.MEDIA.label(isFa)
            )
        }
        if (charging) {
            return IslandMoment(
                focus = IslandFocus.CHARGING,
                progress = batteryPct / 100f,
                headline = "$batteryPct٪",
                sub = IslandFocus.CHARGING.label(isFa)
            )
        }
        if (focusActive) {
            return IslandMoment(
                focus = IslandFocus.FOCUS,
                progress = focusProgress.coerceIn(0f, 1f),
                headline = pct(focusProgress),
                sub = IslandFocus.FOCUS.label(isFa)
            )
        }
        return IslandMoment()
    }

    private fun pct(p: Float): String = "${(p.coerceIn(0f, 1f) * 100).toInt()}٪"

    /** Battery + charging, read straight from the sticky broadcast (no listener to leak). */
    fun battery(c: Context): Pair<Int, Boolean> = runCatching {
        val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        pct to charging
    }.getOrDefault(-1 to false)

    /**
     * Minutes until the next prayer, using the existing astronomical engine (no new dependency).
     * Returns -1 when the city is unknown, so the island simply never shows a prayer card instead of
     * showing a wrong one.
     */
    fun minutesToPrayer(c: Context, nowMs: Long = System.currentTimeMillis()): Int = runCatching {
        val city = com.purrsi.feature.today.DexCities.defaultFor()
        val zone = java.time.ZoneId.of(city.tz)
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val day = com.purrsi.feature.today.DexPrayerTimes.compute(city, today)
        val slot = day.next(nowMin)
        if (slot == null) {
            // after Isha: the next event is tomorrow's Fajr
            val tomorrow = com.purrsi.feature.today.DexPrayerTimes.compute(city, today.plusDays(1))
            val fajr = tomorrow.minutes[com.purrsi.feature.today.PrayerSlot.FAJR] ?: return -1
            (1440 - nowMin) + fajr
        } else {
            val at = day.minutes[slot] ?: return -1
            (at - nowMin).coerceAtLeast(0)
        }
    }.getOrDefault(-1)
}
