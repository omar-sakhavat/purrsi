package com.purrsi.feature.today

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.purrsi.MainActivity
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * v13.9 — Adhan (prayer-time) reminders. Fully offline: times come from [DexPrayerTimes] for the city chosen on
 * the Today card. Configurable per prayer, a configurable heads-up N minutes before, an on-time reminder, Purrsi
 * speaking it with the phone's own TTS (only when the ringer is on), and a countdown on the Dynamic Island.
 */
val AdhanPrayers = listOf(PrayerSlot.FAJR, PrayerSlot.DHUHR, PrayerSlot.ASR, PrayerSlot.MAGHRIB, PrayerSlot.ISHA)

data class AdhanSettings(
    val enabled: Boolean,
    val slots: Set<PrayerSlot>,
    /** 0 = no heads-up reminder. */
    val leadMinutes: Int,
    val onTime: Boolean,
    val voice: Boolean,
    val islandCountdown: Boolean
)

data class AdhanEvent(val slot: PrayerSlot, val atMs: Long, val prayerAtMs: Long, val isPre: Boolean)

data class DexPrayerCountdown(val slot: PrayerSlot, val minutesLeft: Int, val label: String)

object DexAdhan {
    val LEAD_OPTIONS = listOf(0, 5, 10, 15, 20, 30)
    const val ISLAND_WINDOW_MIN = 15

    private const val FILE = "purr_adhan"
    private const val K_ON = "enabled"
    private const val K_LEAD = "lead"
    private const val K_ONTIME = "on_time"
    private const val K_VOICE = "voice"
    private const val K_ISLAND = "island"
    private const val K_SLOT = "slot_"
    private const val REQ_CODE = 47_310
    private const val CH_VOICE = "purr_adhan_voice"
    private const val CH_SOUND = "purr_adhan_sound"
    private const val NOTIF_ID = 47_311
    const val ACTION_FIRE = "app.purrsi.ADHAN_FIRE"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_PRE = "pre"
    const val EXTRA_PRAYER_AT = "prayer_at"
    const val EXTRA_AT = "at"

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun settings(c: Context): AdhanSettings {
        val pr = p(c)
        return AdhanSettings(
            enabled = pr.getBoolean(K_ON, false),
            slots = AdhanPrayers.filter { pr.getBoolean(K_SLOT + it.name, true) }.toSet(),
            leadMinutes = pr.getInt(K_LEAD, 10).let { if (it in LEAD_OPTIONS) it else 10 },
            onTime = pr.getBoolean(K_ONTIME, true),
            voice = pr.getBoolean(K_VOICE, true),
            islandCountdown = pr.getBoolean(K_ISLAND, true)
        )
    }

    fun save(c: Context, s: AdhanSettings) {
        val ed = p(c).edit()
            .putBoolean(K_ON, s.enabled)
            .putInt(K_LEAD, s.leadMinutes)
            .putBoolean(K_ONTIME, s.onTime)
            .putBoolean(K_VOICE, s.voice)
            .putBoolean(K_ISLAND, s.islandCountdown)
        AdhanPrayers.forEach { ed.putBoolean(K_SLOT + it.name, it in s.slots) }
        ed.apply()
        schedule(c)
    }

    /** Pure: next reminder strictly after [now] (today or the next two days). */
    fun computeNextEvent(city: DexCity, now: ZonedDateTime, s: AdhanSettings): AdhanEvent? {
        if (!s.enabled || s.slots.isEmpty() || (s.leadMinutes <= 0 && !s.onTime)) return null
        val zone = ZoneId.of(city.tz)
        val nowLocal = now.withZoneSameInstant(zone)
        val nowMs = nowLocal.toInstant().toEpochMilli()
        val out = ArrayList<AdhanEvent>()
        for (dayOffset in 0..2) {
            val date = nowLocal.toLocalDate().plusDays(dayOffset.toLong())
            val day = DexPrayerTimes.compute(city, date)
            for (slot in AdhanPrayers) {
                if (slot !in s.slots) continue
                val min = day.minutes[slot] ?: continue
                val prayerMs = date.atStartOfDay(zone).plusMinutes(min.toLong()).toInstant().toEpochMilli()
                if (s.leadMinutes > 0) {
                    val preMs = prayerMs - s.leadMinutes * 60_000L
                    if (preMs > nowMs + 2_000L) out += AdhanEvent(slot, preMs, prayerMs, isPre = true)
                }
                if (s.onTime && prayerMs > nowMs + 2_000L) out += AdhanEvent(slot, prayerMs, prayerMs, isPre = false)
            }
            if (out.isNotEmpty()) break
        }
        return out.minByOrNull { it.atMs }
    }

    /** Island countdown: the next enabled prayer within [ISLAND_WINDOW_MIN] minutes, else null. */
    fun countdown(c: Context, now: ZonedDateTime = ZonedDateTime.now()): DexPrayerCountdown? {
        // v13.10: Ramadan sehri / iftar countdown wins ties (same Maghrib minute → "Iftar" label)
        val ram = runCatching { DexRamadan.countdown(c, now) }.getOrNull()
        val s = settings(c)
        val ad = if (!s.enabled || !s.islandCountdown) null
        else computeCountdown(DexDayPrefs.city(c), now, s, isFa(c), DexDayPrefs.isAfghanCalendar(c))
        return listOfNotNull(ram, ad).minByOrNull { it.minutesLeft }
    }

    fun computeCountdown(city: DexCity, now: ZonedDateTime, s: AdhanSettings, isFa: Boolean, afghan: Boolean): DexPrayerCountdown? {
        if (!s.enabled || !s.islandCountdown || s.slots.isEmpty()) return null
        val zone = ZoneId.of(city.tz)
        val local = now.withZoneSameInstant(zone)
        val nowMs = local.toInstant().toEpochMilli()
        for (dayOffset in 0..1) {
            val date = local.toLocalDate().plusDays(dayOffset.toLong())
            val day = DexPrayerTimes.compute(city, date)
            for (slot in AdhanPrayers) {
                if (slot !in s.slots) continue
                val min = day.minutes[slot] ?: continue
                val prayerMs = date.atStartOfDay(zone).plusMinutes(min.toLong()).toInstant().toEpochMilli()
                val left = prayerMs - nowMs
                if (left <= 0) continue
                val leftMin = ((left + 59_999L) / 60_000L).toInt()
                return if (leftMin <= ISLAND_WINDOW_MIN) {
                    DexPrayerCountdown(slot, leftMin, (if (isFa) "اذان " else "") + slot.label(isFa, afghan))
                } else null
            }
        }
        return null
    }

    private fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    private fun pendingIntent(c: Context, ev: AdhanEvent?): PendingIntent {
        val i = Intent(c, DexAdhanReceiver::class.java).setAction(ACTION_FIRE)
        if (ev != null) {
            i.putExtra(EXTRA_SLOT, ev.slot.name).putExtra(EXTRA_PRE, ev.isPre)
                .putExtra(EXTRA_PRAYER_AT, ev.prayerAtMs).putExtra(EXTRA_AT, ev.atMs)
        }
        return PendingIntent.getBroadcast(c, REQ_CODE, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** (Re)arms the single next alarm — idempotent; call after any change, boot, time-zone change or a firing. */
    fun schedule(c: Context): AdhanEvent? {
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        val ev = computeNextEvent(DexDayPrefs.city(c), ZonedDateTime.now(), settings(c))
        runCatching { am.cancel(pendingIntent(c, null)) }
        // v13.11.1: keep Purrsi's pre-recorded reminder clips in sync (next reminder first); no-op when ready / offline
        runCatching {
            DexVoiceClips.ensureAsync(
                c, ev?.let { spokenText(it.slot, it.isPre, settings(c).leadMinutes, isFa(c), DexDayPrefs.isAfghanCalendar(c)) }
            )
        }
        if (ev == null) {
            DexDiagLog.record("ADHAN", "no reminder scheduled")
            return null
        }
        val pi = pendingIntent(c, ev)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ev.atMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ev.atMs, pi)
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ev.atMs, pi) }
        }
        DexDiagLog.record("ADHAN", "next ${ev.slot} pre=${ev.isPre} at=${Instant.ofEpochMilli(ev.atMs)} exact=$exact")
        return ev
    }

    fun spokenText(slot: PrayerSlot, isPre: Boolean, lead: Int, isFa: Boolean, afghan: Boolean): String {
        val name = slot.label(isFa, afghan)
        return if (isFa) {
            if (isPre) "دوست من، $lead دقیقه تا اذان $name مانده." else "وقت نماز $name است، قبول باشه."
        } else {
            if (isPre) "Hey friend, $name is in $lead minutes." else "It's time for $name prayer, may it be accepted."
        }
    }

    internal fun ensureChannels(c: Context, isFa: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_VOICE, if (isFa) "یادآور اذان (صدای پرسی)" else "Adhan (Purrsi voice)", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SOUND, if (isFa) "یادآور اذان" else "Adhan reminders", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    internal fun notify(c: Context, title: String, text: String, voiceChannel: Boolean, id: Int = NOTIF_ID) {
        runCatching {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val open = PendingIntent.getActivity(
                c, REQ_CODE + 1,
                Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("open_tab", 2),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(c, if (voiceChannel) CH_VOICE else CH_SOUND)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            nm.notify(id, n)
        }.onFailure { DexDiagLog.record("ADHAN", "notify failed: ${it.javaClass.simpleName}") }
    }
}

class DexAdhanReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        if (intent == null) {
            DexAdhan.schedule(app)
            return
        }
        when (intent.action) {
            DexAdhan.ACTION_FIRE -> Unit
            DexFaithAlarms.ACTION_RAMADAN, DexFaithAlarms.ACTION_OCCASION -> {
                DexFaithAlarms.handle(this, app, intent)
                return
            }
            com.purrsi.feature.island.DexTimers.ACTION_DONE -> { // v13.12 island timer
                com.purrsi.feature.island.DexTimers.onDone(this, app)
                return
            }
            else -> {
                // boot, app update, time / time-zone change, exact-alarm permission change
                DexAdhan.schedule(app)
                runCatching { DexFaithAlarms.schedule(app) }
                runCatching { com.purrsi.feature.island.DexTimers.rearm(app) }
                return
            }
        }
        val slot = runCatching { PrayerSlot.valueOf(intent.getStringExtra(DexAdhan.EXTRA_SLOT).orEmpty()) }.getOrNull()
        val isPre = intent.getBooleanExtra(DexAdhan.EXTRA_PRE, false)
        val at = intent.getLongExtra(DexAdhan.EXTRA_AT, 0L)
        val s = DexAdhan.settings(app)
        val lateMs = System.currentTimeMillis() - at
        if (slot == null || !s.enabled || slot !in s.slots || lateMs > 20 * 60_000L) {
            DexDiagLog.record("ADHAN", "skip slot=$slot enabled=${s.enabled} lateMs=$lateMs")
            DexAdhan.schedule(app)
            return
        }
        if (slot == PrayerSlot.MAGHRIB && !isPre &&
            runCatching { DexRamadan.ownsIftar(app, ZonedDateTime.now(ZoneId.of(DexDayPrefs.city(app).tz)).toLocalDate()) }.getOrDefault(false)
        ) {
            // v13.10: Ramadan mode speaks the iftar line at this exact minute — don't double up.
            DexAdhan.schedule(app)
            return
        }
        val isFa = PurrsiPreferences.getUiLanguage(app) == UiLanguage.FA
        val afghan = DexDayPrefs.isAfghanCalendar(app)
        val text = DexAdhan.spokenText(slot, isPre, s.leadMinutes, isFa, afghan)
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerOn = am?.ringerMode == AudioManager.RINGER_MODE_NORMAL
        val speak = s.voice && ringerOn

        DexAdhan.ensureChannels(app, isFa)
        DexAdhan.notify(app, if (isFa) "🕌 یادآور اذان" else "🕌 Adhan", text, voiceChannel = speak || !ringerOn)
        runCatching {
            PurrsiPreferences.pushReminderOverlayAlert(app, text)
            PurrsiPreferences.triggerPoseFromApp(app, PurrsiPose.IDEA)
        }
        DexAdhan.schedule(app)

        if (!speak) return
        DexVoiceOut.speak(app, text, isFa, goAsync())
    }
}

/**
 * Voice for reminders (adhan, sehri, iftar). v13.11.1 order:
 *  1. Purrsi's own pre-recorded clip ([DexVoiceClips]) — offline, works even without a Persian TTS engine,
 *  2. if missing and online: synthesize it now with Gemini TTS (≤ 9 s), play it and keep it for next time,
 *  3. the phone's offline TTS (works for English; Persian only if a Persian engine is installed),
 *  4. the notification chime, so a reminder is never silent.
 */
internal object DexVoiceOut {
    private const val LIVE_SYNTH_WAIT_MS = 9_000L

    fun speak(c: Context, text: String, isFa: Boolean, pending: BroadcastReceiver.PendingResult) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var tts: TextToSpeech? = null
        var player: android.media.MediaPlayer? = null
        var finished = false
        fun finish(playFallbackSound: Boolean) {
            if (finished) return
            finished = true
            if (playFallbackSound) runCatching {
                RingtoneManager.getRingtone(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
            }
            runCatching { tts?.shutdown() }
            runCatching { player?.release() }
            runCatching { pending.finish() }
        }
        handler.postDelayed({ finish(false) }, 40_000L) // background broadcast budget is ~60 s

        fun speakWithPhoneTts() {
            if (finished) return
            tts = TextToSpeech(c) { status ->
                handler.post {
                    val t = tts
                    if (finished) return@post
                    if (status != TextToSpeech.SUCCESS || t == null) { finish(true); return@post }
                    val want = if (isFa) Locale.forLanguageTag("fa-IR") else Locale.US
                    val res = t.setLanguage(want)
                    if (res < TextToSpeech.LANG_AVAILABLE) {
                        DexDiagLog.record("VOICE", "TTS lang $want unavailable ($res) -> sound")
                        finish(true)
                        return@post
                    }
                    t.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { handler.post { finish(false) } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { handler.post { finish(true) } }
                    })
                    val ok = t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "purr_adhan") == TextToSpeech.SUCCESS
                    if (!ok) finish(true)
                }
            }
        }

        fun playClip(f: java.io.File): Boolean = runCatching {
            val mp = android.media.MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { handler.post { finish(false) } }
            mp.setOnErrorListener { _, _, _ ->
                handler.post { runCatching { mp.release() }; player = null; speakWithPhoneTts() }
                true
            }
            mp.prepare()
            mp.start()
            DexDiagLog.record("VOICE", "played Purrsi clip ${f.name}")
            true
        }.getOrElse {
            DexDiagLog.record("VOICE", "clip play failed: ${it.javaClass.simpleName}")
            runCatching { player?.release() }
            player = null
            false
        }

        val clip = runCatching { DexVoiceClips.fileFor(c, text) }.getOrNull()
        if (clip != null && clip.exists() && clip.length() > 1000) {
            if (playClip(clip)) return
        }
        if (!DexVoiceClips.hasKey(c)) { speakWithPhoneTts(); return }
        // Not recorded yet → try to make it right now (online), but never wait more than a few seconds.
        var decided = false
        handler.postDelayed({ if (!decided) { decided = true; speakWithPhoneTts() } }, LIVE_SYNTH_WAIT_MS)
        Thread({
            val f = runCatching { DexVoiceClips.synthesize(c, text) }.getOrNull()
            handler.post {
                if (decided) return@post // too slow — the clip is still saved for next time
                decided = true
                if (f == null || !playClip(f)) speakWithPhoneTts()
            }
        }, "purr-voice-now").apply { isDaemon = true }.start()
    }
}
