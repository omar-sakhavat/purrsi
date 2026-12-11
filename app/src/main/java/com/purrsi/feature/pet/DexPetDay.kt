package com.purrsi.feature.pet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * v1.7.0 — «روزِ پرسی»: a small, honest diary of the day, built only from things the phone already
 * knows. Nothing is uploaded, nothing is inferred about the user's private life, and it never claims
 * to have done something it did not do.
 *
 * Why this exists: every pet app that survives long-term gives the pet a *life* you can look back on
 * (steps, naps, plays, the streak). It is also the cheapest "new feature" with real value, because the
 * data is already on the device: focus minutes, prayer reminders fired, timers, voice turns, pets.
 */
data class DayTick(val kind: Kind, val atMs: Long) {
    enum class Kind { WAKE, NAP, PLAY, PET, FOCUS, VOICE, PRAYER, TIMER, BRIEF }
}

data class PetDay(
    val dayKey: String,
    val ticks: List<DayTick>,
    val streakDays: Int,
    val petsToday: Int,
    val focusMinutesToday: Int,
    val voiceTurnsToday: Int
) {
    val isEmpty: Boolean get() = ticks.isEmpty()
}

object DexPetDay {
    private const val FILE = "purr_pet_day"
    private const val MAX_TICKS = 240

    private fun prefs(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun dayKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    private fun greetingHour(nowMs: Long): Int =
        Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)

    /** Record one thing that happened. Cheap, idempotent per minute for chatty kinds. */
    fun record(c: Context, kind: DayTick.Kind, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            val p = prefs(c)
            val today = dayKey(nowMs)
            if (p.getString("day", "") != today) {
                // a new day starts with a wake tick, so the diary never begins mid-sentence
                p.edit().putString("day", today).putString("ticks", "[]").apply()
                push(c, DayTick(DayTick.Kind.WAKE, nowMs))
            }
            push(c, DayTick(kind, nowMs))
            if (kind == DayTick.Kind.PET) p.edit().putInt("pets", p.getInt("pets", 0) + 1).apply()
        }
    }

    private fun push(c: Context, tick: DayTick) {
        val p = prefs(c)
        val arr = runCatching { JSONArray(p.getString("ticks", "[]")) }.getOrDefault(JSONArray())
        arr.put(JSONObject().put("k", tick.kind.name).put("t", tick.atMs))
        val trimmed = if (arr.length() > MAX_TICKS) {
            JSONArray().also { out -> for (i in arr.length() - MAX_TICKS until arr.length()) out.put(arr.get(i)) }
        } else arr
        p.edit().putString("ticks", trimmed.toString()).apply()
    }

    /** Today's diary, plus the streak and the three numbers the card shows. */
    fun today(c: Context, nowMs: Long = System.currentTimeMillis()): PetDay {
        val p = prefs(c)
        val today = dayKey(nowMs)
        val ticks = if (p.getString("day", "") == today) {
            runCatching {
                val arr = JSONArray(p.getString("ticks", "[]"))
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val kind = runCatching { DayTick.Kind.valueOf(o.optString("k")) }.getOrNull() ?: return@mapNotNull null
                    DayTick(kind, o.optLong("t"))
                }
            }.getOrDefault(emptyList())
        } else emptyList()
        return PetDay(
            dayKey = today,
            ticks = ticks,
            streakDays = streak(c, nowMs),
            petsToday = maxOf(ticks.count { it.kind == DayTick.Kind.PET }, if (p.getString("day", "") == today) p.getInt("pets", 0) else 0),
            focusMinutesToday = ticks.count { it.kind == DayTick.Kind.FOCUS } * 25,
            voiceTurnsToday = ticks.count { it.kind == DayTick.Kind.VOICE }
        )
    }

    /** Consecutive days with at least one tick. Stored as a list of day keys, capped at 400. */
    private fun streak(c: Context, nowMs: Long): Int {
        val p = prefs(c)
        val today = dayKey(nowMs)
        val days = runCatching { JSONArray(p.getString("days", "[]")) }.getOrDefault(JSONArray())
        val set = (0 until days.length()).mapNotNull { days.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
        if (set.add(today)) {
            val out = JSONArray().also { arr -> set.sorted().takeLast(400).forEach { arr.put(it) } }
            p.edit().putString("days", out.toString()).apply()
        }
        var n = 0
        var probe = nowMs
        while (n < 400) {
            if (!set.contains(dayKey(probe))) break
            n++
            probe -= 24 * 3_600_000L
        }
        return n
    }

    /**
     * One plain-language sentence about the day. Deliberately descriptive, never motivational filler:
     * it reads like something the pet noticed, which is what makes it feel alive.
     */
    fun summary(day: PetDay, isFa: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        if (day.isEmpty) {
            return if (isFa) "امروز تازه شروع شده؛ هنوز چیزی با هم نساختیم."
            else "Today just started — nothing to remember yet."
        }
        val parts = mutableListOf<String>()
        val focus = day.focusMinutesToday
        val voices = day.voiceTurnsToday
        val prayers = day.ticks.count { it.kind == DayTick.Kind.PRAYER }
        if (focus > 0) parts += if (isFa) "$focus دقیقه تمرکز" else "$focus min of focus"
        if (voices > 0) parts += if (isFa) "$voices گفت‌وگو" else "$voices conversations"
        if (prayers > 0) parts += if (isFa) "$prayers یادآور اذان" else "$prayers prayer reminders"
        if (day.petsToday > 0) parts += if (isFa) "${day.petsToday} بار نوازش" else "petted ${day.petsToday} times"
        if (parts.isEmpty()) {
            return if (isFa) "امروز فقط کنار هم بودیم." else "We just kept each other company today."
        }
        val body = parts.joinToString(if (isFa) "، " else ", ")
        val streak = if (day.streakDays > 1) {
            if (isFa) " · ${day.streakDays} روز پشت‌سرهم" else " · ${day.streakDays}-day streak"
        } else ""
        return if (isFa) "امروز: $body$streak" else "Today: $body$streak"
    }

    /** Greeting line that depends on the clock — the pet notices the time of day. */
    fun greeting(isFa: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        val h = greetingHour(nowMs)
        return if (isFa) {
            when (h) {
                in 4..10 -> "صبح‌ت بخیر! آماده‌ای شروع کنیم؟"
                in 11..15 -> "ظهرت بخیر؛ چیزی هست که کمکت کنم؟"
                in 16..19 -> "عصرت بخیر؛ روزت چطور بود؟"
                in 20..23 -> "شب‌ت بخیر؛ بیا یه چرت بزنیم"
                else -> "هنوز بیداری؟ من هم بیدارم"
            }
        } else {
            when (h) {
                in 4..10 -> "Good morning! Shall we start?"
                in 11..15 -> "Good afternoon — anything I can help with?"
                in 16..19 -> "Good evening. How was your day?"
                in 20..23 -> "Good night — let's rest a little"
                else -> "Still up? So am I."
            }
        }
    }
}
