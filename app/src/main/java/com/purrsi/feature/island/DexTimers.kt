package com.purrsi.feature.island

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import com.purrsi.MainActivity
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.today.DexAdhanReceiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import kotlin.math.max

/**
 * v13.12 (wave 3) — countdown timer + stopwatch that live on the Dynamic Island.
 *
 * Fully offline. The timer end is an exact alarm (handled by [DexAdhanReceiver], which already re-arms after boot),
 * so it rings even when the app was killed. Island: tap = pause / resume, long-press = stop / reset.
 * State is persisted and mirrored through a process-wide [StateFlow] (same pattern as the tasbih counter).
 */
data class TimerState(
    val totalMs: Long = 0L,
    val endAtMs: Long = 0L,
    /** ≥ 0 while paused (time that was left), -1 while running. */
    val pausedLeftMs: Long = -1L,
    val label: String = ""
) {
    val active: Boolean get() = totalMs > 0L
    val paused: Boolean get() = active && pausedLeftMs >= 0L
    fun leftMs(now: Long): Long = when {
        !active -> 0L
        paused -> pausedLeftMs
        else -> max(0L, endAtMs - now)
    }
    fun progress(now: Long): Float = if (!active) 0f else (1f - leftMs(now).toFloat() / totalMs).coerceIn(0f, 1f)
}

data class StopwatchState(
    val startAtMs: Long = 0L,
    val accMs: Long = 0L,
    val running: Boolean = false,
    /** Lap split times (elapsed at the moment of the lap), oldest first. */
    val laps: List<Long> = emptyList()
) {
    val active: Boolean get() = running || accMs > 0L
    fun elapsed(now: Long): Long = accMs + if (running) max(0L, now - startAtMs) else 0L
}

data class ClockState(val timer: TimerState = TimerState(), val stopwatch: StopwatchState = StopwatchState()) {
    /** Something to show on the island. */
    val active: Boolean get() = timer.active || stopwatch.active
    /** The island shows the timer when one is set, otherwise the stopwatch. */
    val showsTimer: Boolean get() = timer.active
}

object DexTimers {
    const val ACTION_DONE = "app.purrsi.TIMER_DONE"
    private const val REQ = 47_340
    private const val NOTIF_ID = 47_341
    private const val CH_VOICE = "purr_timer_voice"
    private const val CH_SOUND = "purr_timer_sound"
    private const val FILE = "purr_timers"
    const val MAX_MS = 24 * 3_600_000L
    val PRESETS_MIN = listOf(1, 3, 5, 10, 15, 20, 30, 45, 60)

    private val _state = MutableStateFlow(ClockState())
    val state: StateFlow<ClockState> = _state.asStateFlow()
    @Volatile private var loaded = false

    // ---------------------------------------------------------------- pure steps (unit-tested)
    fun startTimer(ms: Long, label: String, now: Long): TimerState {
        val d = ms.coerceIn(1_000L, MAX_MS)
        return TimerState(totalMs = d, endAtMs = now + d, pausedLeftMs = -1L, label = label.trim().take(40))
    }
    fun pause(t: TimerState, now: Long): TimerState = if (!t.active || t.paused) t else t.copy(pausedLeftMs = t.leftMs(now))
    fun resume(t: TimerState, now: Long): TimerState = if (!t.paused) t else t.copy(endAtMs = now + t.pausedLeftMs, pausedLeftMs = -1L)
    fun addTime(t: TimerState, ms: Long, now: Long): TimerState = when {
        !t.active -> t
        t.paused -> t.copy(totalMs = t.totalMs + ms, pausedLeftMs = t.pausedLeftMs + ms)
        else -> t.copy(totalMs = t.totalMs + ms, endAtMs = max(t.endAtMs, now) + ms)
    }

    fun swStart(s: StopwatchState, now: Long) = if (s.running) s else s.copy(startAtMs = now, running = true)
    fun swPause(s: StopwatchState, now: Long) = if (!s.running) s else s.copy(accMs = s.elapsed(now), running = false)
    fun swLap(s: StopwatchState, now: Long) = if (!s.active) s else s.copy(laps = (s.laps + s.elapsed(now)).takeLast(50))

    /** "m:ss" or "h:mm:ss" — no leading zero (a Persian "۰" up front reads like a dot). ASCII digits. */
    fun clock(ms: Long, withTenths: Boolean = false): String {
        val total = ms / 1000L
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        val base = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        return if (withTenths) base + "." + ((ms % 1000) / 100) else base
    }

    /** Parses "10", "10:30", "1:00:00", Persian digits too → milliseconds (plain number = minutes). */
    fun parseDuration(s: String): Long? {
        val norm = s.trim().map { if (it in '۰'..'۹') '0' + (it - '۰') else if (it in '٠'..'٩') '0' + (it - '٠') else it }
            .joinToString("").replace('٫', '.')
        if (norm.isEmpty()) return null
        val parts = norm.split(':')
        val ms = when (parts.size) {
            1 -> norm.toDoubleOrNull()?.let { (it * 60_000).toLong() }
            2 -> { val m = parts[0].toLongOrNull(); val sec = parts[1].toLongOrNull(); if (m == null || sec == null) null else (m * 60 + sec) * 1000 }
            3 -> {
                val h = parts[0].toLongOrNull(); val m = parts[1].toLongOrNull(); val sec = parts[2].toLongOrNull()
                if (h == null || m == null || sec == null) null else (h * 3600 + m * 60 + sec) * 1000
            }
            else -> null
        } ?: return null
        return if (ms in 1_000L..MAX_MS) ms else null
    }

    private val faNum = mapOf(
        "یک" to 1.0, "یه" to 1.0, "دو" to 2.0, "سه" to 3.0, "چهار" to 4.0, "پنج" to 5.0, "شش" to 6.0, "شیش" to 6.0,
        "هفت" to 7.0, "هشت" to 8.0, "نه" to 9.0, "ده" to 10.0, "یازده" to 11.0, "دوازده" to 12.0, "سیزده" to 13.0,
        "چهارده" to 14.0, "پانزده" to 15.0, "پونزده" to 15.0, "شانزده" to 16.0, "هفده" to 17.0, "هجده" to 18.0,
        "نوزده" to 19.0, "بیست" to 20.0, "سی" to 30.0, "چهل" to 40.0, "پنجاه" to 50.0, "شصت" to 60.0, "نود" to 90.0,
        "صد" to 100.0, "نیم" to 0.5, "one" to 1.0, "two" to 2.0, "three" to 3.0, "five" to 5.0, "ten" to 10.0,
        "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "sixty" to 60.0, "half" to 0.5
    )

    /**
     * Spoken duration → ms: "تایمر ۱۰ دقیقه", "بیست و پنج دقیقه", "یک ساعت و نیم", "۹۰ ثانیه", "timer for 5 minutes",
     * "set a timer for an hour". A bare number means minutes. null when no duration is found.
     */
    fun parseSpoken(text: String): Long? {
        val norm = text.lowercase()
            .map { if (it in '۰'..'۹') '0' + (it - '۰') else if (it in '٠'..'٩') '0' + (it - '٠') else it }
            .joinToString("")
            .replace('\u200C', ' ')
            .replace(Regex("([0-9])([^0-9.\\s])"), "$1 $2")
        val tokens = norm.split(Regex("[\\s،,.!?؟]+")).filter { it.isNotBlank() }
        var totalSec = 0.0
        var cur = 0.0
        var any = false
        var lastUnit = 60.0
        for ((i, t) in tokens.withIndex()) {
            val n = t.toDoubleOrNull() ?: faNum[t]
            if (n != null) { cur += n; any = true; continue }
            val u = when {
                t.startsWith("ثانیه") || t.startsWith("sec") -> 1.0
                t.startsWith("دقیقه") || t.startsWith("دیقه") || t.startsWith("min") -> 60.0
                t.startsWith("ساعت") || t.startsWith("hour") -> 3600.0
                t.startsWith("ربع") || t.startsWith("quarter") -> 900.0
                else -> null
            } ?: continue
            when {
                u == 900.0 -> { totalSec += (if (cur > 0) cur else 1.0) * 900.0; cur = 0.0; any = true }
                cur > 0 -> { totalSec += cur * u; lastUnit = u; cur = 0.0 }
                tokens.getOrNull(i - 1) in setOf("a", "an") -> { totalSec += u; lastUnit = u; any = true }
            }
        }
        if (cur > 0) {
            totalSec += when {
                totalSec <= 0 -> cur * 60.0
                cur == 0.5 -> lastUnit * 0.5                      // "... و نیم" = and a half
                else -> cur * (if (lastUnit >= 3600.0) 60.0 else 1.0) // "1 hour 30" → 30 min
            }
        }
        if (!any || totalSec <= 0) return null
        val ms = (totalSec * 1000).toLong()
        return if (ms in 1_000L..MAX_MS) ms else null
    }

    fun doneText(isFa: Boolean): String =
        if (isFa) "دوست من، وقت تمام شد! تایمرت به پایان رسید." else "Hey friend, time's up! Your timer is done."

    // ---------------------------------------------------------------- persistence
    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun readStored(c: Context): ClockState {
        val pr = p(c)
        val t = TimerState(pr.getLong("t_total", 0L), pr.getLong("t_end", 0L), pr.getLong("t_paused", -1L), pr.getString("t_label", "").orEmpty())
        val laps = runCatching {
            JSONArray(pr.getString("s_laps", "[]")).let { a -> (0 until a.length()).map { a.getLong(it) } }
        }.getOrDefault(emptyList())
        val s = StopwatchState(pr.getLong("s_start", 0L), pr.getLong("s_acc", 0L), pr.getBoolean("s_run", false), laps)
        return ClockState(t, s)
    }

    fun ensureLoaded(c: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val st = readStored(c)
            // a timer that ended long ago is finished (its alarm already rang) — don't show "00:00" forever
            val t = st.timer
            val now = System.currentTimeMillis()
            val tt = if (t.active && !t.paused && t.endAtMs < now - 30 * 60_000L) TimerState() else t
            _state.value = st.copy(timer = tt)
            loaded = true
        }
    }

    private fun commit(c: Context, n: ClockState) {
        _state.value = n
        val t = n.timer; val s = n.stopwatch
        p(c).edit()
            .putLong("t_total", t.totalMs).putLong("t_end", t.endAtMs).putLong("t_paused", t.pausedLeftMs).putString("t_label", t.label)
            .putLong("s_start", s.startAtMs).putLong("s_acc", s.accMs).putBoolean("s_run", s.running)
            .putString("s_laps", JSONArray(s.laps).toString())
            .apply()
        arm(c, t)
    }

    private fun cur(c: Context): ClockState { ensureLoaded(c); return _state.value }

    // ---------------------------------------------------------------- actions (UI, island, voice)
    fun start(c: Context, ms: Long, label: String = "") {
        val now = System.currentTimeMillis()
        commit(c, cur(c).copy(timer = startTimer(ms, label, now)))
        DexDiagLog.record("TIMER", "start ${ms / 1000}s '$label'")
    }
    fun toggleTimer(c: Context) {
        val now = System.currentTimeMillis(); val s = cur(c)
        commit(c, s.copy(timer = if (s.timer.paused) resume(s.timer, now) else pause(s.timer, now)))
    }
    fun cancelTimer(c: Context) { commit(c, cur(c).copy(timer = TimerState())) }
    fun addMinute(c: Context) { val s = cur(c); commit(c, s.copy(timer = addTime(s.timer, 60_000L, System.currentTimeMillis()))) }

    fun toggleStopwatch(c: Context) {
        val now = System.currentTimeMillis(); val s = cur(c)
        commit(c, s.copy(stopwatch = if (s.stopwatch.running) swPause(s.stopwatch, now) else swStart(s.stopwatch, now)))
    }
    fun lap(c: Context) { val s = cur(c); commit(c, s.copy(stopwatch = swLap(s.stopwatch, System.currentTimeMillis()))) }
    fun resetStopwatch(c: Context) { commit(c, cur(c).copy(stopwatch = StopwatchState())) }

    /** Island tap: pause / resume whatever the island shows. */
    fun islandTap(c: Context) { if (cur(c).showsTimer) toggleTimer(c) else toggleStopwatch(c) }
    /** Island long-press: stop the timer, or reset the stopwatch. */
    fun islandLongPress(c: Context) { if (cur(c).showsTimer) cancelTimer(c) else resetStopwatch(c) }

    // ---------------------------------------------------------------- alarm
    private fun pi(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, REQ, Intent(c, DexAdhanReceiver::class.java).setAction(ACTION_DONE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun arm(c: Context, t: TimerState) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(pi(c)) }
        if (!t.active || t.paused) return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.endAtMs, pi(c))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.endAtMs, pi(c))
        }
    }

    /** After boot / app update: re-arm a running timer (or ring right away if it ended meanwhile). */
    fun rearm(c: Context) {
        val app = c.applicationContext
        val pr = p(app)
        val t = TimerState(pr.getLong("t_total", 0L), pr.getLong("t_end", 0L), pr.getLong("t_paused", -1L), pr.getString("t_label", "").orEmpty())
        if (t.active && !t.paused) arm(app, t)
    }

    /** Called by [DexAdhanReceiver] for [ACTION_DONE]. */
    fun onDone(r: BroadcastReceiver, c: Context) {
        val app = c.applicationContext
        val stored = readStored(app)
        synchronized(this) { _state.value = stored; loaded = true }
        val t = stored.timer
        val now = System.currentTimeMillis()
        if (!t.active || t.paused || t.endAtMs > now + 5_000L) { arm(app, t); return } // stale / moved alarm
        commit(app, stored.copy(timer = TimerState()))
        if (now - t.endAtMs > 30 * 60_000L) return // far too late to ring (phone was off)
        val isFa = PurrsiPreferences.getUiLanguage(app) == UiLanguage.FA
        val text = doneText(isFa)
        val title = if (isFa) "⏰ تایمر تمام شد" + (if (t.label.isNotBlank()) "، ${t.label}" else "")
        else "⏰ Timer done" + (if (t.label.isNotBlank()) " · ${t.label}" else "")
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerOn = am?.ringerMode == AudioManager.RINGER_MODE_NORMAL
        notify(app, title, text, voice = ringerOn, isFa = isFa)
        vibrate(app)
        runCatching {
            PurrsiPreferences.pushReminderOverlayAlert(app, title)
            PurrsiPreferences.triggerPoseFromApp(app, PurrsiPose.IDEA)
        }
        DexDiagLog.record("TIMER", "done (ringer=$ringerOn)")
        if (ringerOn) com.purrsi.feature.today.DexVoiceOut.speak(app, text, isFa, r.goAsync())
    }

    private fun vibrate(c: Context) = runCatching {
        val v = c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return@runCatching
        val pattern = longArrayOf(0, 380, 160, 380, 160, 600)
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1)) else legacyVibrate(v, pattern)
    }

    @Suppress("DEPRECATION")
    private fun legacyVibrate(v: Vibrator, pattern: LongArray) = v.vibrate(pattern, -1)

    private fun notify(c: Context, title: String, text: String, voice: Boolean, isFa: Boolean) = runCatching {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return@runCatching
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CH_VOICE, if (isFa) "تایمر (صدای پرسی)" else "Timer (Purrsi voice)", NotificationManager.IMPORTANCE_HIGH)
                    .apply { setSound(null, null) }
            )
            nm.createNotificationChannel(NotificationChannel(CH_SOUND, if (isFa) "تایمر" else "Timer", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(
            c, REQ + 2,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("open_tab", 2),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIF_ID,
            NotificationCompat.Builder(c, if (voice) CH_VOICE else CH_SOUND)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title).setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true).setContentIntent(open)
                .build()
        )
    }
}
