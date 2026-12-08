package com.purrsi.feature.today

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * v13.10 — "Faith pack", all offline:
 *  • Lunar Hijri date (Umm al-Qura, built into Android) with a ±2-day moon-sighting adjustment,
 *  • occasions for Afghanistan / Iran (picked by the Today-card city) + a heads-up the evening before,
 *  • automatic Ramadan mode: sehri / iftar countdown on the island, sehri reminder, iftar du'a,
 *  • Qibla bearing from the city coordinates (no GPS / location permission).
 */

// ---------------------------------------------------------------- Hijri
object DexHijri {
    val monthsFa = arrayOf(
        "محرم", "صفر", "ربیع‌الاول", "ربیع‌الثانی", "جمادی‌الاول", "جمادی‌الثانی",
        "رجب", "شعبان", "رمضان", "شوال", "ذی‌القعده", "ذی‌الحجه"
    )
    val monthsEn = arrayOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Ula", "Jumada al-Akhirah",
        "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qa'dah", "Dhu al-Hijjah"
    )

    /** [y, m, d] of the lunar Hijri date for [date], shifted by the user's sighting [offset] (−2..+2 days). */
    fun of(date: LocalDate, offset: Int = 0): IntArray {
        val h = HijrahDate.from(date.plusDays(offset.coerceIn(-2, 2).toLong()))
        return intArrayOf(h.get(ChronoField.YEAR), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH))
    }

    fun format(h: IntArray, isFa: Boolean): String =
        if (isFa) "${faDigits(h[2])} ${monthsFa[h[1] - 1]} ${faDigits(h[0])}"
        else "${h[2]} ${monthsEn[h[1] - 1]} ${h[0]} AH"

    internal fun faDigits(n: Int): String = n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")
}

// ---------------------------------------------------------------- Occasions
enum class OccRegion { AF, IR, OTHER;
    companion object {
        fun of(city: DexCity): OccRegion = when (city.tz) {
            "Asia/Kabul" -> AF
            "Asia/Tehran" -> IR
            else -> OTHER
        }
    }
}

data class DexOccasion(val fa: String, val en: String, val emoji: String) {
    fun name(isFa: Boolean) = if (isFa) fa else en
}

object DexOccasions {
    private class Rule(val lunar: Boolean, val month: Int, val day: Int, val occ: DexOccasion, val regions: Set<OccRegion>)

    private val ALL = setOf(OccRegion.AF, OccRegion.IR, OccRegion.OTHER)
    private val AF = setOf(OccRegion.AF)
    private val IR = setOf(OccRegion.IR)
    private fun h(m: Int, d: Int, fa: String, en: String, e: String, r: Set<OccRegion>) = Rule(true, m, d, DexOccasion(fa, en, e), r)
    private fun s(m: Int, d: Int, fa: String, en: String, e: String, r: Set<OccRegion>) = Rule(false, m, d, DexOccasion(fa, en, e), r)

    private val rules: List<Rule> = listOf(
        // ---- lunar, shared
        h(1, 1, "سال نو هجری قمری", "Islamic New Year", "🌙", ALL),
        h(1, 10, "عاشورا", "Ashura", "🖤", ALL),
        h(9, 1, "آغاز ماه رمضان", "Ramadan begins", "🌙", ALL),
        h(10, 1, "عید سعید فطر", "Eid al-Fitr", "🎉", ALL),
        h(12, 9, "روز عرفه", "Day of Arafah", "🤲", ALL),
        h(12, 10, "عید سعید قربان", "Eid al-Adha", "🐑", ALL),
        // ---- lunar, Afghanistan
        h(3, 12, "میلاد پیامبر اکرم (ص)", "Mawlid an-Nabi", "🌹", AF + OccRegion.OTHER),
        h(7, 27, "شب معراج", "Isra and Mi'raj", "✨", AF + OccRegion.OTHER),
        h(8, 15, "شب برات", "Shab-e Barat", "✨", AF),
        h(9, 27, "شب قدر", "Laylat al-Qadr", "✨", AF + OccRegion.OTHER),
        h(10, 2, "عید فطر (روز دوم)", "Eid al-Fitr (day 2)", "🎉", AF),
        h(10, 3, "عید فطر (روز سوم)", "Eid al-Fitr (day 3)", "🎉", AF),
        h(12, 11, "عید قربان (روز دوم)", "Eid al-Adha (day 2)", "🐑", AF),
        h(12, 12, "عید قربان (روز سوم)", "Eid al-Adha (day 3)", "🐑", AF),
        // ---- lunar, Iran
        h(1, 9, "تاسوعا", "Tasua", "🖤", IR),
        h(2, 20, "اربعین حسینی", "Arbaeen", "🖤", IR),
        h(2, 28, "رحلت پیامبر (ص) و شهادت امام حسن (ع)", "Demise of the Prophet", "🖤", IR),
        h(3, 17, "میلاد پیامبر اکرم (ص) و امام صادق (ع)", "Mawlid an-Nabi", "🌹", IR),
        h(6, 3, "شهادت حضرت فاطمه (س)", "Martyrdom of Fatimah", "🖤", IR),
        h(7, 13, "ولادت امام علی (ع) · روز پدر", "Birth of Imam Ali · Father's Day", "🌹", IR),
        h(7, 27, "مبعث پیامبر (ص)", "Mab'ath", "✨", IR),
        h(8, 15, "نیمه شعبان", "Mid-Sha'ban", "✨", IR),
        h(9, 21, "شهادت امام علی (ع)", "Martyrdom of Imam Ali", "🖤", IR),
        h(10, 2, "عید فطر (روز دوم)", "Eid al-Fitr (day 2)", "🎉", IR),
        h(10, 25, "شهادت امام صادق (ع)", "Martyrdom of Imam Sadiq", "🖤", IR),
        h(12, 18, "عید غدیر خم", "Eid al-Ghadir", "🎉", IR),
        // ---- solar
        s(1, 1, "نوروز · سال نو", "Nowruz", "🌷", ALL),
        s(5, 28, "روز استقلال افغانستان", "Afghan Independence Day", "🇦🇫", AF),
        s(9, 30, "شب یلدا (شب چله)", "Yalda night", "🍉", AF + IR),
        s(1, 2, "تعطیلات نوروز", "Nowruz holiday", "🌷", IR),
        s(1, 3, "تعطیلات نوروز", "Nowruz holiday", "🌷", IR),
        s(1, 4, "تعطیلات نوروز", "Nowruz holiday", "🌷", IR),
        s(1, 12, "روز جمهوری اسلامی", "Islamic Republic Day", "🇮🇷", IR),
        s(1, 13, "سیزده‌بدر · روز طبیعت", "Sizdah Bedar · Nature Day", "🌳", IR),
        s(3, 14, "رحلت امام خمینی", "Demise of Imam Khomeini", "🖤", IR),
        s(3, 15, "قیام ۱۵ خرداد", "15 Khordad uprising", "🇮🇷", IR),
        s(11, 22, "پیروزی انقلاب اسلامی", "Revolution Day", "🇮🇷", IR),
        s(12, 29, "روز ملی شدن صنعت نفت", "Oil Nationalization Day", "🇮🇷", IR)
    )

    fun on(date: LocalDate, region: OccRegion, hijriOffset: Int = 0): List<DexOccasion> {
        val hj = DexHijri.of(date, hijriOffset)
        val sh = DexCalendar.toSolarHijri(date.year, date.monthValue, date.dayOfMonth)
        return rules.filter { r ->
            region in r.regions && if (r.lunar) (r.month == hj[1] && r.day == hj[2]) else (r.month == sh[1] && r.day == sh[2])
        }.map { it.occ }
    }

    /** First day strictly after [from] (within [days]) that has occasions. */
    fun next(from: LocalDate, region: OccRegion, hijriOffset: Int = 0, days: Int = 60): Pair<LocalDate, List<DexOccasion>>? {
        for (i in 1..days) {
            val d = from.plusDays(i.toLong())
            val o = on(d, region, hijriOffset)
            if (o.isNotEmpty()) return d to o
        }
        return null
    }
}

// ---------------------------------------------------------------- Qibla
object DexQibla {
    const val KAABA_LAT = 21.4225
    const val KAABA_LON = 39.8262

    /** Initial great-circle bearing from (lat, lon) to the Kaaba, degrees clockwise from true north. */
    fun bearing(lat: Double, lon: Double): Double {
        val f1 = Math.toRadians(lat)
        val f2 = Math.toRadians(KAABA_LAT)
        val dl = Math.toRadians(KAABA_LON - lon)
        val b = Math.toDegrees(atan2(sin(dl), cos(f1) * tan(f2) - sin(f1) * cos(dl)))
        return (b + 360.0) % 360.0
    }

    /** Signed smallest difference target − heading in (−180, 180]. */
    fun delta(target: Double, heading: Double): Double {
        var d = (target - heading) % 360.0
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }
}

// ---------------------------------------------------------------- Ramadan
data class RamadanSettings(val auto: Boolean, val sehriLead: Int, val iftarVoice: Boolean)
data class RamadanEvent(val kind: Kind, val atMs: Long) { enum class Kind { SEHRI, IFTAR } }

object DexRamadan {
    val SEHRI_OPTIONS = listOf(0, 15, 30, 45, 60)
    const val ISLAND_WINDOW_MIN = 60

    fun isRamadan(date: LocalDate, offset: Int = 0): Boolean = DexHijri.of(date, offset)[1] == 9
    fun dayOf(date: LocalDate, offset: Int = 0): Int = DexHijri.of(date, offset).let { if (it[1] == 9) it[2] else 0 }

    /** Days until the next 1 Ramadan (0 if today is in Ramadan), scanning up to [max] days. */
    fun daysUntil(from: LocalDate, offset: Int = 0, max: Int = 400): Int? {
        if (isRamadan(from, offset)) return 0
        for (i in 1..max) if (isRamadan(from.plusDays(i.toLong()), offset)) return i
        return null
    }

    fun nextEvent(city: DexCity, now: ZonedDateTime, s: RamadanSettings, offset: Int): RamadanEvent? {
        if (!s.auto) return null
        val zone = ZoneId.of(city.tz)
        val local = now.withZoneSameInstant(zone)
        val nowMs = local.toInstant().toEpochMilli()
        for (i in 0..2) {
            val date = local.toLocalDate().plusDays(i.toLong())
            if (!isRamadan(date, offset)) continue
            val day = DexPrayerTimes.compute(city, date)
            val base = date.atStartOfDay(zone)
            val out = ArrayList<RamadanEvent>(2)
            if (s.sehriLead > 0) day.minutes[PrayerSlot.FAJR]?.let { f ->
                val ms = base.plusMinutes((f - s.sehriLead).toLong()).toInstant().toEpochMilli()
                if (ms > nowMs + 2_000L) out += RamadanEvent(RamadanEvent.Kind.SEHRI, ms)
            }
            day.minutes[PrayerSlot.MAGHRIB]?.let { m ->
                val ms = base.plusMinutes(m.toLong()).toInstant().toEpochMilli()
                if (ms > nowMs + 2_000L) out += RamadanEvent(RamadanEvent.Kind.IFTAR, ms)
            }
            out.minByOrNull { it.atMs }?.let { return it }
        }
        return null
    }

    /** Island countdown to the end of sehri (Fajr) or to iftar (Maghrib) within the last hour. */
    fun computeCountdown(city: DexCity, now: ZonedDateTime, s: RamadanSettings, offset: Int, isFa: Boolean): DexPrayerCountdown? {
        if (!s.auto) return null
        val zone = ZoneId.of(city.tz)
        val local = now.withZoneSameInstant(zone)
        val date = local.toLocalDate()
        if (!isRamadan(date, offset)) return null
        val day = DexPrayerTimes.compute(city, date)
        val nowMs = local.toInstant().toEpochMilli()
        val base = date.atStartOfDay(zone)
        for ((slot, label) in listOf(
            PrayerSlot.FAJR to (if (isFa) "پایان سحری" else "Sehri ends"),
            PrayerSlot.MAGHRIB to (if (isFa) "افطار" else "Iftar")
        )) {
            val m = day.minutes[slot] ?: continue
            val left = base.plusMinutes(m.toLong()).toInstant().toEpochMilli() - nowMs
            if (left <= 0) continue
            val leftMin = ((left + 59_999L) / 60_000L).toInt()
            if (leftMin <= ISLAND_WINDOW_MIN) return DexPrayerCountdown(slot, leftMin, label)
        }
        return null
    }

    fun countdown(c: Context, now: ZonedDateTime = ZonedDateTime.now()): DexPrayerCountdown? =
        computeCountdown(
            DexDayPrefs.city(c), now, DexFaithPrefs.ramadan(c), DexFaithPrefs.hijriOffset(c),
            PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA
        )

    /** True when Ramadan mode owns the Maghrib moment (so the plain adhan reminder stays quiet). */
    fun ownsIftar(c: Context, date: LocalDate): Boolean =
        DexFaithPrefs.ramadan(c).auto && isRamadan(date, DexFaithPrefs.hijriOffset(c))

    fun sehriText(lead: Int, isFa: Boolean): String =
        if (isFa) "دوست من، ${lead} دقیقه تا پایان سحری مانده." else "Hey friend, sehri ends in $lead minutes."

    fun iftarText(isFa: Boolean): String =
        if (isFa) "وقت افطار است، روزه‌ات قبول باشه. اللّهُمَّ لَکَ صُمتُ وَ عَلی رِزقِکَ أفطَرتُ."
        else "It's iftar time, may your fast be accepted. Allahumma laka sumtu wa ala rizqika aftartu."
}

// ---------------------------------------------------------------- Prefs
object DexFaithPrefs {
    private const val FILE = "purr_faith"
    private const val K_OFFSET = "hijri_offset"
    private const val K_OCC_NOTIFY = "occ_notify"
    private const val K_RAM_AUTO = "ram_auto"
    private const val K_RAM_SEHRI = "ram_sehri"
    private const val K_RAM_VOICE = "ram_voice"

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun hijriOffset(c: Context): Int = p(c).getInt(K_OFFSET, 0).coerceIn(-2, 2)
    fun setHijriOffset(c: Context, v: Int) { p(c).edit().putInt(K_OFFSET, v.coerceIn(-2, 2)).apply(); DexFaithAlarms.schedule(c) }

    fun occasionNotify(c: Context): Boolean = p(c).getBoolean(K_OCC_NOTIFY, true)
    fun setOccasionNotify(c: Context, v: Boolean) { p(c).edit().putBoolean(K_OCC_NOTIFY, v).apply(); DexFaithAlarms.schedule(c) }

    fun ramadan(c: Context): RamadanSettings = p(c).let {
        RamadanSettings(
            auto = it.getBoolean(K_RAM_AUTO, true),
            sehriLead = it.getInt(K_RAM_SEHRI, 30).let { v -> if (v in DexRamadan.SEHRI_OPTIONS) v else 30 },
            iftarVoice = it.getBoolean(K_RAM_VOICE, true)
        )
    }
    fun saveRamadan(c: Context, s: RamadanSettings) {
        p(c).edit().putBoolean(K_RAM_AUTO, s.auto).putInt(K_RAM_SEHRI, s.sehriLead).putBoolean(K_RAM_VOICE, s.iftarVoice).apply()
        DexFaithAlarms.schedule(c)
    }
}

// ---------------------------------------------------------------- Alarms (Ramadan + occasion heads-up)
object DexFaithAlarms {
    const val ACTION_RAMADAN = "app.purrsi.RAMADAN_FIRE"
    const val ACTION_OCCASION = "app.purrsi.OCCASION_FIRE"
    const val EXTRA_KIND = "kind"
    const val EXTRA_AT = "at"
    const val EXTRA_DATE = "date"
    private const val REQ_RAMADAN = 47_320
    private const val REQ_OCCASION = 47_321
    const val NOTIF_RAMADAN = 47_312
    const val NOTIF_OCCASION = 47_313
    /** Heads-up the evening before an occasion, local time. */
    val EVE_TIME: LocalTime = LocalTime.of(20, 0)

    /** Pure: the next "evening before" heads-up after [now], with the occasion date. */
    fun nextOccasionHeadsUp(city: DexCity, now: ZonedDateTime, offset: Int): Pair<Long, LocalDate>? {
        val zone = ZoneId.of(city.tz)
        val local = now.withZoneSameInstant(zone)
        val region = OccRegion.of(city)
        val nowMs = local.toInstant().toEpochMilli()
        for (i in 0..60) {
            val d = local.toLocalDate().plusDays(i.toLong())
            if (DexOccasions.on(d, region, offset).isEmpty()) continue
            val at = d.minusDays(1).atTime(EVE_TIME).atZone(zone).toInstant().toEpochMilli()
            if (at > nowMs + 2_000L) return at to d
        }
        return null
    }

    private fun pi(c: Context, action: String, req: Int, fill: (Intent) -> Unit = {}): PendingIntent {
        val i = Intent(c, DexAdhanReceiver::class.java).setAction(action)
        fill(i)
        return PendingIntent.getBroadcast(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun arm(am: AlarmManager, atMs: Long, p: PendingIntent) {
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, p)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, p)
        }.onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, p) } }
    }

    fun schedule(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val city = DexDayPrefs.city(c)
        val offset = DexFaithPrefs.hijriOffset(c)
        val now = ZonedDateTime.now()

        runCatching { am.cancel(pi(c, ACTION_RAMADAN, REQ_RAMADAN)) }
        DexRamadan.nextEvent(city, now, DexFaithPrefs.ramadan(c), offset)?.let { ev ->
            arm(am, ev.atMs, pi(c, ACTION_RAMADAN, REQ_RAMADAN) { it.putExtra(EXTRA_KIND, ev.kind.name).putExtra(EXTRA_AT, ev.atMs) })
            DexDiagLog.record("FAITH", "ramadan ${ev.kind} at ${Instant.ofEpochMilli(ev.atMs)}")
        }

        runCatching { am.cancel(pi(c, ACTION_OCCASION, REQ_OCCASION)) }
        if (DexFaithPrefs.occasionNotify(c)) {
            nextOccasionHeadsUp(city, now, offset)?.let { (at, date) ->
                arm(am, at, pi(c, ACTION_OCCASION, REQ_OCCASION) { it.putExtra(EXTRA_DATE, date.toString()).putExtra(EXTRA_AT, at) })
                DexDiagLog.record("FAITH", "occasion heads-up for $date at ${Instant.ofEpochMilli(at)}")
            }
        }
        // v13.11: the Today widget shows the lunar date / Ramadan / occasions — keep it in sync
        runCatching { com.purrsi.widget.DexTodayWidgetProvider.refreshAll(c) }
        // v13.11.1: sehri / iftar lines in Purrsi's own voice, recorded ahead while online
        runCatching { DexVoiceClips.ensureAsync(c) }
    }

    /** Called from [DexAdhanReceiver] for our two actions. */
    fun handle(r: BroadcastReceiver, app: Context, intent: Intent) {
        val isFa = PurrsiPreferences.getUiLanguage(app) == UiLanguage.FA
        val at = intent.getLongExtra(EXTRA_AT, 0L)
        val late = System.currentTimeMillis() - at
        DexAdhan.ensureChannels(app, isFa)
        when (intent.action) {
            ACTION_OCCASION -> {
                val date = runCatching { LocalDate.parse(intent.getStringExtra(EXTRA_DATE)) }.getOrNull()
                if (date != null && late < 6 * 3_600_000L && DexFaithPrefs.occasionNotify(app)) {
                    val occ = DexOccasions.on(date, OccRegion.of(DexDayPrefs.city(app)), DexFaithPrefs.hijriOffset(app))
                    if (occ.isNotEmpty()) {
                        val names = occ.joinToString(if (isFa) "، " else " · ") { it.emoji + " " + it.name(isFa) }
                        val text = (if (isFa) "فردا: " else "Tomorrow: ") + names
                        DexAdhan.notify(app, if (isFa) "📅 مناسبت فردا" else "📅 Tomorrow", text, voiceChannel = false, id = NOTIF_OCCASION)
                        runCatching { PurrsiPreferences.pushReminderOverlayAlert(app, text) }
                    }
                }
                schedule(app)
            }
            ACTION_RAMADAN -> {
                val kind = runCatching { RamadanEvent.Kind.valueOf(intent.getStringExtra(EXTRA_KIND).orEmpty()) }.getOrNull()
                val s = DexFaithPrefs.ramadan(app)
                schedule(app)
                if (kind == null || !s.auto || late > 20 * 60_000L) return
                val text = if (kind == RamadanEvent.Kind.SEHRI) DexRamadan.sehriText(s.sehriLead, isFa) else DexRamadan.iftarText(isFa)
                val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val ringerOn = am?.ringerMode == AudioManager.RINGER_MODE_NORMAL
                val speak = s.iftarVoice && ringerOn
                DexAdhan.notify(
                    app, if (kind == RamadanEvent.Kind.SEHRI) (if (isFa) "🌙 سحری" else "🌙 Sehri") else (if (isFa) "🌙 افطار" else "🌙 Iftar"),
                    text, voiceChannel = speak || !ringerOn, id = NOTIF_RAMADAN
                )
                runCatching {
                    PurrsiPreferences.pushReminderOverlayAlert(app, text)
                    PurrsiPreferences.triggerPoseFromApp(app, PurrsiPose.IDEA)
                }
                if (speak) DexVoiceOut.speak(app, text, isFa, r.goAsync())
            }
        }
    }
}
