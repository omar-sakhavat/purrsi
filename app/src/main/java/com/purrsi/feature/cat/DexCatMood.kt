package com.purrsi.feature.cat

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.annotation.DrawableRes
import com.purrsi.R
import java.util.Calendar

/**
 * Purrsi 1.1 — Purrsi's daily rhythm, shared by the home-screen cat, the live widget and the reactions:
 *  sleepy late at night, lively in the morning, bored when nobody played with him for hours,
 *  happy for a while after you pet / play with him, worried on low battery, cosy while charging.
 * Only local state (a few timestamps); nothing leaves the phone.
 */
object DexCatMood {

    enum class Mood(
        @DrawableRes val atlas: Int,
        val frame: Int,
        val fa: String,
        val en: String
    ) {
        SLEEPY(R.drawable.atlas_sleep, 8, "خوابم میاد… زززز", "So sleepy… zzz"),
        LIVELY(R.drawable.atlas_idea, 8, "صبح بخیر! پر انرژی‌ام ☀️", "Good morning! Full of energy ☀️"),
        HAPPY(R.drawable.atlas_thumbs_up, 6, "خیلی خوش گذشت 💜", "That was fun 💜"),
        PURRING(R.drawable.atlas_thumbs_up, 4, "خرررر… 💜", "Purrrr… 💜"),
        BORED(R.drawable.atlas_waiting, 4, "حوصله‌ام سر رفته… بازی کنیم؟", "I'm bored… play with me?"),
        LOW_BATTERY(R.drawable.atlas_sad, 6, "باتری کمه… شارژم کن 🔋", "Battery's low… charge me 🔋"),
        CHARGING(R.drawable.atlas_coffee, 4, "دارم انرژی می‌گیرم ⚡", "Recharging ⚡"),
        CALM(R.drawable.atlas_sit, 8, "همین‌جام، کنارت", "Right here with you");
    }

    private const val PREFS = "purr_cat_mood"
    private const val K_LAST_PLAY = "last_play"
    private const val K_LAST_SEEN = "last_seen"
    private const val K_PETS = "pets_total"
    private const val K_PETS_DAY = "pets_day"
    private const val K_PETS_TODAY = "pets_today"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Any interaction (app opened, chat, voice). */
    fun noteSeen(c: Context) { prefs(c).edit().putLong(K_LAST_SEEN, System.currentTimeMillis()).apply() }

    /** Petting / playing — Purrsi remembers it (happy for a while, counts today's pets). */
    fun notePlay(c: Context) {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        val day = dayKey(now)
        val today = if (p.getInt(K_PETS_DAY, 0) == day) p.getInt(K_PETS_TODAY, 0) + 1 else 1
        p.edit().putLong(K_LAST_PLAY, now).putLong(K_LAST_SEEN, now)
            .putInt(K_PETS, p.getInt(K_PETS, 0) + 1).putInt(K_PETS_DAY, day).putInt(K_PETS_TODAY, today).apply()
    }

    fun petsToday(c: Context): Int = prefs(c).let { if (it.getInt(K_PETS_DAY, 0) == dayKey(System.currentTimeMillis())) it.getInt(K_PETS_TODAY, 0) else 0 }
    fun petsTotal(c: Context): Int = prefs(c).getInt(K_PETS, 0)
    fun lastPlayMs(c: Context): Long = prefs(c).getLong(K_LAST_PLAY, 0L)

    data class Battery(val pct: Int, val charging: Boolean)

    fun battery(c: Context): Battery {
        val i: Intent? = runCatching { c.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        return Battery(pct, status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
    }

    /** Pure decision (unit-tested). */
    fun decide(hour: Int, battery: Battery, nowMs: Long, lastPlayMs: Long, lastSeenMs: Long): Mood {
        val sincePlay = nowMs - lastPlayMs
        val sinceSeen = nowMs - maxOf(lastSeenMs, lastPlayMs)
        return when {
            battery.pct <= 15 && !battery.charging -> Mood.LOW_BATTERY
            lastPlayMs > 0 && sincePlay in 0 until 10 * 60_000L -> Mood.HAPPY
            battery.charging -> Mood.CHARGING
            hour >= 23 || hour < 6 -> Mood.SLEEPY
            hour in 6..9 -> Mood.LIVELY
            sinceSeen > 6 * 3_600_000L -> Mood.BORED
            else -> Mood.CALM
        }
    }

    fun current(c: Context): Mood {
        val now = System.currentTimeMillis()
        val p = prefs(c)
        val seen = p.getLong(K_LAST_SEEN, 0L).takeIf { it > 0 } ?: now // fresh install isn't «bored»
        return decide(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), battery(c), now, p.getLong(K_LAST_PLAY, 0L), seen)
    }

    /** 0.6 (late night) … 1.15 (morning): scales how often / how fast the home cat moves around. */
    fun energy(hour: Int): Float = when (hour) {
        in 0..5 -> 0.6f
        in 6..10 -> 1.15f
        in 11..18 -> 1.0f
        in 19..22 -> 0.85f
        else -> 0.7f
    }

    private fun dayKey(ms: Long): Int = Calendar.getInstance().apply { timeInMillis = ms }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
}
