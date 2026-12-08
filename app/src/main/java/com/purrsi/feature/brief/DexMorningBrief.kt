package com.purrsi.feature.brief

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.purrsi.DexNotificationListenerService
import com.purrsi.MainActivity
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.feature.offline.DexClipPlayer
import com.purrsi.feature.offline.DexOfflinePhrases
import com.purrsi.feature.today.DexCalendar
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.feature.today.DexHijri
import com.purrsi.feature.today.DexOccasions
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexRamadan
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.feature.today.DexVoiceClips
import com.purrsi.feature.today.OccRegion
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.net.DexConnectivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class BriefSettings(val enabled: Boolean = true, val hour: Int = 6, val voice: Boolean = true)

/** What's shown (with times / digits) and what's spoken (times and numbers written for the voice). */
data class Brief(val text: String, val speech: String, val title: String)

data class BriefEvent(val id: Long, val title: String, val firstLine: String)

/** How a brief run ended (shown in the card). */
enum class BriefPlay { IDLE, PREPARING, PLAYING, TEXT_ONLY }

/**
 * v13.15 (wave 5) — the spoken morning brief.
 *
 * The first time the phone is unlocked after the chosen hour (default 06:00, until 6 h later), Purrsi puts the day
 * on the screen and says it in his own voice: greeting, solar + lunar date & occasion, weather, the remaining prayer
 * times, the dollar rate, reminders & open notes, and the night's notifications (counts + senders, from the phone).
 * Everything is composed on the phone. Online + a Gemini key → the brief is spoken with the free Gemini voice
 * (made that morning, one request). Offline → the text is shown and a ready-made clip says it's on the screen.
 */
object DexMorningBrief {
    private const val PREFS = "purr_morning_brief"
    private const val K_ON = "on"
    private const val K_HOUR = "hour"
    private const val K_VOICE = "voice"
    private const val K_LAST_DAY = "last_day"
    private const val K_LAST_TEXT = "last_text"
    private const val K_LAST_AT = "last_at"
    private const val K_DIGEST_FROM = "digest_from"
    private const val CHANNEL = "purr_morning_brief"
    private const val NOTIF_ID = 47_015
    const val ACTION_PLAY = "com.purrsi.BRIEF_PLAY"
    val HOURS = listOf(5, 6, 7, 8, 9, 10)
    const val WINDOW_HOURS = 6

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private var evId = 0L

    private val _events = MutableStateFlow<BriefEvent?>(null)
    val events: StateFlow<BriefEvent?> = _events
    private val _play = MutableStateFlow(BriefPlay.IDLE)
    val play: StateFlow<BriefPlay> = _play

    // ------------------------------------------------------------------ settings

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun settings(c: Context) = BriefSettings(
        p(c).getBoolean(K_ON, true),
        p(c).getInt(K_HOUR, 6).coerceIn(HOURS.first(), HOURS.last()),
        p(c).getBoolean(K_VOICE, true)
    )
    fun setEnabled(c: Context, on: Boolean) { p(c).edit().putBoolean(K_ON, on).apply() }
    fun setHour(c: Context, h: Int) { p(c).edit().putInt(K_HOUR, h.coerceIn(HOURS.first(), HOURS.last())).apply() }
    fun setVoice(c: Context, on: Boolean) { p(c).edit().putBoolean(K_VOICE, on).apply() }
    fun lastText(c: Context): String? = p(c).getString(K_LAST_TEXT, null)
    fun lastAt(c: Context): Long = p(c).getLong(K_LAST_AT, 0L)

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    /** Auto brief: on, not yet today, and within [hour, hour + 6). */
    fun shouldAutoRun(s: BriefSettings, hourNow: Int, today: Long, lastDay: Long): Boolean =
        s.enabled && lastDay != today && hourNow >= s.hour && hourNow < s.hour + WINDOW_HOURS

    private fun faD(s: String) = DexRatesRepo.faDigits(s)

    /** "16:45" → «۴ و ۴۵ دقیقهٔ عصر» (fa) / "4:45 PM" (en) — for the voice. */
    fun spokenTime(hm: String, isFa: Boolean): String {
        val h = hm.substringBefore(':').toIntOrNull() ?: return hm
        val m = hm.substringAfter(':').toIntOrNull() ?: 0
        if (!isFa) {
            val h12 = if (h % 12 == 0) 12 else h % 12
            return if (m == 0) "$h12 ${if (h < 12) "AM" else "PM"}" else "$h12:${"%02d".format(m)} ${if (h < 12) "AM" else "PM"}"
        }
        val part = when {
            h < 4 -> "بامداد"
            h < 12 -> "صبح"
            h < 14 -> "ظهر"
            h < 18 -> "عصر"
            else -> "شب"
        }
        val h12 = if (h % 12 == 0) 12 else h % 12
        return if (m == 0) "${faD(h12.toString())} $part" else "${faD(h12.toString())} و ${faD(m.toString())} دقیقهٔ $part"
    }

    fun greeting(hour: Int, isFa: Boolean): String = when {
        hour < 12 -> if (isFa) "صبح بخیر!" else "Good morning!"
        hour < 17 -> if (isFa) "روز بخیر!" else "Good afternoon!"
        else -> if (isFa) "عصر بخیر!" else "Good evening!"
    }

    // ------------------------------------------------------------------ compose (on the phone, offline)

    fun compose(c: Context, isFa: Boolean = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA, digestFromMs: Long? = null): Brief {
        val city = DexDayPrefs.city(c)
        val afghan = DexDayPrefs.isAfghanCalendar(c)
        val now = ZonedDateTime.now(ZoneId.of(city.tz))
        val date = now.toLocalDate()
        val nowMin = now.hour * 60 + now.minute
        val cal = Calendar.getInstance()
        val off = DexFaithPrefs.hijriOffset(c)
        val text = ArrayList<String>()
        val speech = ArrayList<String>()
        fun line(t: String, s: String = t) { text += t; speech += s }

        // 1) greeting + dates
        val weekday = DexCalendar.weekdays[cal.get(Calendar.DAY_OF_WEEK) - 1]
        val hijri = runCatching { DexHijri.format(DexHijri.of(date, off), isFa) }.getOrDefault("")
        if (isFa) {
            line("${greeting(now.hour, true)} امروز $weekday ${DexCalendar.fullDate(cal, afghan)} است" + (if (hijri.isNotBlank()) "، به قمری $hijri." else "."))
        } else {
            val wd = now.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
            line("${greeting(now.hour, false)} Today is $wd, ${date}" + (if (hijri.isNotBlank()) " ($hijri)." else "."))
        }
        runCatching {
            val occ = DexOccasions.on(date, OccRegion.of(city), off)
            if (occ.isNotEmpty()) {
                val names = occ.joinToString(if (isFa) "، " else ", ") { it.name(isFa) }
                line((if (isFa) "مناسبت امروز: " else "Today: ") + names + ".")
            }
        }

        // 2) prayer times still ahead today (+ Ramadan)
        runCatching {
            val day = DexPrayerTimes.compute(city, date)
            if (DexRamadan.isRamadan(date, off)) {
                val ift = day.hhmm(PrayerSlot.MAGHRIB)
                val d = DexRamadan.dayOf(date, off)
                line(
                    if (isFa) "روز ${faD(d.toString())} رمضان است؛ افطار ساعت ${faD(ift)}." else "It's day $d of Ramadan; iftar is at $ift.",
                    if (isFa) "روز ${faD(d.toString())} رمضان است؛ افطار ساعت ${spokenTime(ift, true)}." else "It's day $d of Ramadan; iftar is at ${spokenTime(ift, false)}."
                )
            }
            val ahead = PrayerSlot.entries.filter { it.isPrayer && (day.minutes[it] ?: -1) > nowMin }
            if (ahead.isNotEmpty()) {
                val t = ahead.joinToString(if (isFa) "، " else ", ") { "${it.label(isFa, afghan)} ${if (isFa) faD(day.hhmm(it)) else day.hhmm(it)}" }
                val s = ahead.joinToString(if (isFa) "، " else ", ") { "${it.label(isFa, afghan)} ${spokenTime(day.hhmm(it), isFa)}" }
                line(
                    (if (isFa) "وقت نمازهای امروز: " else "Prayer times today: ") + t + ".",
                    (if (isFa) "وقت نمازهای امروز: " else "Prayer times today: ") + s + "."
                )
            }
        }

        // 3) weather (last download; says how old it is)
        runCatching {
            val w = DexDayPrefs.cachedWeather(c, city) ?: return@runCatching
            val ageH = ((System.currentTimeMillis() - w.fetchedAtMs) / 3_600_000L).toInt()
            if (ageH > 30) return@runCatching
            val t = w.tempC.roundToInt()
            val range = if (w.maxC != null && w.minC != null) {
                if (isFa) "؛ بیشینه ${faD(w.maxC.roundToInt().toString())} و کمینه ${faD(w.minC.roundToInt().toString())} درجه"
                else "; high ${w.maxC.roundToInt()}°, low ${w.minC.roundToInt()}°"
            } else ""
            val age = if (ageH >= 3) (if (isFa) " (${faD(ageH.toString())} ساعت پیش)" else " ($ageH h ago)") else ""
            line(
                if (isFa) "هوای ${city.name(true)} ${faD(t.toString())} درجه و ${w.label(true)} است$range.$age"
                else "${city.name(false)}: $t°C, ${w.label(false)}$range.$age",
                if (isFa) "هوای ${city.name(true)} ${faD(t.toString())} درجه و ${w.label(true)} است$range."
                else "In ${city.name(false)} it's $t degrees and ${w.label(false)}$range."
            )
        }

        // 4) the dollar
        runCatching {
            val r = DexRatesRepo.cached(c) ?: return@runCatching
            if (System.currentTimeMillis() - r.fetchedAtMs > 3 * 24 * 3_600_000L) return@runCatching
            if (OccRegion.of(city) == OccRegion.IR) {
                val m = r.irtMarketPerUsd ?: r.convert(1.0, "USD", "IRT") ?: return@runCatching
                line(
                    if (isFa) "هر دلار در بازار آزاد ${DexRatesRepo.fmt(m, true)} تومان است." else "1 USD is ${DexRatesRepo.fmt(m, false)} toman on the free market.",
                    if (isFa) "هر دلار در بازار آزاد ${faD(m.roundToInt().toString())} تومان است." else "One dollar is ${m.roundToInt()} toman on the free market."
                )
            } else {
                val v = r.convert(1.0, "USD", "AFN") ?: return@runCatching
                line(
                    if (isFa) "هر دلار ${DexRatesRepo.fmt(v, true)} افغانی است." else "1 USD is ${DexRatesRepo.fmt(v, false)} AFN.",
                    if (isFa) "هر دلار حدود ${faD(v.roundToInt().toString())} افغانی است." else "One dollar is about ${v.roundToInt()} afghanis."
                )
            }
        }

        // 5) reminders + open notes
        runCatching {
            val endOfDay = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
            val rem = PurrsiPreferences.getSmartReminders(c).filter { !it.fired && it.triggerAtMs in System.currentTimeMillis()..endOfDay }
                .sortedBy { it.triggerAtMs }
            val notes = PurrsiPreferences.getQuickNotes(c).count { !it.done }
            if (rem.isNotEmpty()) {
                val names = rem.take(2).joinToString(if (isFa) "، " else ", ") { "«${it.title.take(40)}»" }
                line(if (isFa) "امروز ${faD(rem.size.toString())} یادآور داری: $names." else "You have ${rem.size} reminder(s) today: $names.")
            }
            if (notes > 0) line(if (isFa) "${faD(notes.toString())} یادداشت باز در میز کار داری." else "$notes open note(s) in your workspace.")
        }

        // 6) the night's notifications (counts + senders; text never leaves the phone here)
        runCatching {
            if (!DexNotificationListenerService.isNotificationAccessGranted(c) || !DexNotifDigest.isEnabled(c)) return@runCatching
            val from = digestFromMs ?: maxOf(System.currentTimeMillis() - 12 * 3_600_000L, p(c).getLong(K_DIGEST_FROM, 0L))
            val items = DexNotifDigest.since(c, from)
            val g = DexNotifDigest.groups(items)
            if (g.isEmpty()) line(if (isFa) "از دیشب اعلان تازه‌ای نیامده." else "No new notifications overnight.")
            else {
                line((if (isFa) "از دیشب: " else "Overnight: ") + DexNotifDigest.summarize(g, isFa, 3) + ".")
                // v14.3.5: people who asked you something come first
                DexNotifDigest.waitingLine(items, isFa).takeIf { it.isNotBlank() }?.let { line("$it.") }
            }
        }

        line(if (isFa) "روز خوبی داشته باشی!" else "Have a great day!")
        val title = if (isFa) "☀️ گزارش امروز پرسی" else "☀️ Purrsi's daily brief"
        return Brief(text.joinToString("\n"), speech.joinToString(" "), title)
    }

    // ------------------------------------------------------------------ running

    private fun todayFile(c: Context) = File(File(c.filesDir, "brief").apply { mkdirs() }, "today.wav")

    /** Unlock (overlay service) or the app opening: runs the automatic brief once per morning. */
    fun onUnlock(c: Context) {
        if (Build.FINGERPRINT == "robolectric") return // never during JVM tests
        val app = c.applicationContext
        val s = settings(app)
        val city = runCatching { DexDayPrefs.city(app) }.getOrNull() ?: return
        val now = ZonedDateTime.now(ZoneId.of(city.tz))
        val today = now.toLocalDate().toEpochDay()
        if (!shouldAutoRun(s, now.hour, today, p(app).getLong(K_LAST_DAY, -1L))) return
        p(app).edit().putLong(K_LAST_DAY, today).apply()
        run(app, auto = true)
    }

    /** «گزارش صبح» / the ▶ button: always speaks (unless a call is on). */
    fun runNow(c: Context) = run(c.applicationContext, auto = false)

    private fun audioAllowed(c: Context, auto: Boolean): Boolean = runCatching {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION) return false
        if (!auto) return true
        am.ringerMode == AudioManager.RINGER_MODE_NORMAL && !am.isMusicActive
    }.getOrDefault(!auto)

    private fun run(c: Context, auto: Boolean) {
        if (!running.compareAndSet(false, true)) return
        scope.launch {
            try {
                _play.value = BriefPlay.PREPARING
                val online = DexConnectivity.isOnline(c)
                if (online) refreshData(c)
                val isFa = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA
                val brief = compose(c, isFa)
                p(c).edit().putString(K_LAST_TEXT, brief.text).putLong(K_LAST_AT, System.currentTimeMillis())
                    .putLong(K_DIGEST_FROM, System.currentTimeMillis()).apply()
                postNotification(c, brief, isFa)
                _events.value = BriefEvent(++evId, brief.title, brief.text.substringBefore('\n'))
                DexDiagLog.record("BRIEF", "composed (${brief.text.length} chars, auto=$auto, online=$online)")
                val s = settings(c)
                if ((auto && !s.voice) || !audioAllowed(c, auto)) { _play.value = BriefPlay.TEXT_ONLY; return@launch }
                val f = todayFile(c)
                val made = if (online && DexVoiceClips.hasKey(c)) runCatching { DexVoiceClips.synthesizeTo(c, brief.speech, f) }.getOrNull() else null
                if (made != null) {
                    _play.value = BriefPlay.PLAYING
                    DexClipPlayer.playFile(made, 120_000L)
                    _play.value = BriefPlay.IDLE
                } else {
                    val ready = DexOfflinePhrases.BRIEF_READY.text(isFa)
                    if (DexClipPlayer.play(c, ready)) _play.value = BriefPlay.IDLE else _play.value = BriefPlay.TEXT_ONLY
                }
            } catch (t: Throwable) {
                DexDiagLog.record("BRIEF", "failed: ${t.javaClass.simpleName}")
                _play.value = BriefPlay.TEXT_ONLY
            } finally {
                running.set(false)
            }
        }
    }

    /** Fresh weather (if > 1 h old) and rates (if > 6 h old) before composing. Blocking, IO. */
    private fun refreshData(c: Context) {
        runCatching {
            val city = DexDayPrefs.city(c)
            val w = DexDayPrefs.cachedWeather(c, city)
            if (w == null || System.currentTimeMillis() - w.fetchedAtMs > 3_600_000L) DexDayPrefs.fetchWeather(c, city)
        }
        runCatching {
            val r = DexRatesRepo.cached(c)
            if (r == null || System.currentTimeMillis() - r.fetchedAtMs > 6 * 3_600_000L) DexRatesRepo.fetch(c)
        }
    }

    private fun postNotification(c: Context, b: Brief, isFa: Boolean) {
        runCatching {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, if (isFa) "گزارش صبحگاهی" else "Morning brief", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        setSound(null, null)
                        description = if (isFa) "گزارش روزانهٔ پرسی" else "Purrsi's daily brief"
                    }
                )
            }
            val open = PendingIntent.getActivity(
                c, NOTIF_ID,
                Intent(c, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("open_tab", 2); putExtra("open_sub_tab", 0)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val play = PendingIntent.getBroadcast(
                c, NOTIF_ID + 1,
                Intent(c, DexBriefReceiver::class.java).setAction(ACTION_PLAY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_today)
                .setContentTitle(b.title)
                .setContentText(b.text.substringBefore('\n'))
                .setStyle(NotificationCompat.BigTextStyle().bigText(b.text))
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_media_play, if (isFa) "🔊 پخش" else "🔊 Play", play)
                .build()
            nm.notify(NOTIF_ID, n)
        }
    }
}

/** The «🔊 پخش» button on the brief notification. */
class DexBriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == DexMorningBrief.ACTION_PLAY) DexMorningBrief.runNow(context)
    }
}
