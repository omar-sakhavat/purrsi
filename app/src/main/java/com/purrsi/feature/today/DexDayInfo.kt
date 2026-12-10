package com.purrsi.feature.today

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * v13.8 — "Today" data that costs nothing and needs no key:
 *  • prayer times computed fully OFFLINE (praytimes.org astronomy: Karachi/Hanafi for Afghanistan & Pakistan,
 *    Tehran/Jafari for Iran),
 *  • Solar Hijri date with Afghan (حمل، ثور…) or Iranian (فروردین، اردیبهشت…) month names,
 *  • current weather from Open-Meteo (free, no API key, no account).
 */

enum class PrayerMethod(val fajrAngle: Double, val ishaAngle: Double, val maghribAngle: Double, val asrFactor: Int) {
    /** University of Islamic Sciences, Karachi + Hanafi Asr — the usual timetable in Afghanistan / Pakistan. */
    KARACHI_HANAFI(18.0, 18.0, 0.0, 2),
    /** Institute of Geophysics, Tehran (Jafari) — official in Iran. */
    TEHRAN_JAFARI(17.7, 14.0, 4.5, 1),
    /** Muslim World League + standard Asr. */
    MWL_STANDARD(18.0, 17.0, 0.0, 1)
}

data class DexCity(
    val id: String,
    val nameFa: String,
    val nameEn: String,
    val lat: Double,
    val lon: Double,
    val tz: String,
    val method: PrayerMethod
) {
    fun name(isFa: Boolean) = if (isFa) nameFa else nameEn
}

object DexCities {
    val all: List<DexCity> = listOf(
        DexCity("kabul", "کابل", "Kabul", 34.5553, 69.2075, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("herat", "هرات", "Herat", 34.3529, 62.2040, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("kandahar", "قندهار", "Kandahar", 31.6289, 65.7372, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("mazar", "مزار شریف", "Mazar-i-Sharif", 36.7090, 67.1109, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("jalalabad", "جلال‌آباد", "Jalalabad", 34.4415, 70.4361, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("kunduz", "کندز", "Kunduz", 36.7280, 68.8680, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("ghazni", "غزنی", "Ghazni", 33.5536, 68.4269, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("bamyan", "بامیان", "Bamyan", 34.8213, 67.8270, "Asia/Kabul", PrayerMethod.KARACHI_HANAFI),
        DexCity("tehran", "تهران", "Tehran", 35.6892, 51.3890, "Asia/Tehran", PrayerMethod.TEHRAN_JAFARI),
        DexCity("mashhad", "مشهد", "Mashhad", 36.2605, 59.6168, "Asia/Tehran", PrayerMethod.TEHRAN_JAFARI),
        DexCity("isfahan", "اصفهان", "Isfahan", 32.6546, 51.6680, "Asia/Tehran", PrayerMethod.TEHRAN_JAFARI),
        DexCity("shiraz", "شیراز", "Shiraz", 29.5918, 52.5837, "Asia/Tehran", PrayerMethod.TEHRAN_JAFARI),
        DexCity("tabriz", "تبریز", "Tabriz", 38.0800, 46.2919, "Asia/Tehran", PrayerMethod.TEHRAN_JAFARI),
        DexCity("dushanbe", "دوشنبه", "Dushanbe", 38.5598, 68.7870, "Asia/Dushanbe", PrayerMethod.MWL_STANDARD),
        DexCity("istanbul", "استانبول", "Istanbul", 41.0082, 28.9784, "Europe/Istanbul", PrayerMethod.MWL_STANDARD)
    )

    fun byId(id: String?): DexCity? = all.firstOrNull { it.id == id }

    /** No GPS needed: pick a sensible default from the phone's time zone. */
    fun defaultFor(tzId: String = TimeZone.getDefault().id): DexCity = when (tzId) {
        "Asia/Kabul" -> byId("kabul")!!
        "Asia/Tehran" -> byId("tehran")!!
        "Asia/Dushanbe" -> byId("dushanbe")!!
        "Europe/Istanbul" -> byId("istanbul")!!
        else -> byId("kabul")!!
    }
}

enum class PrayerSlot(val fa: String, val en: String, val isPrayer: Boolean) {
    FAJR("صبح", "Fajr", true),
    SUNRISE("طلوع", "Sunrise", false),
    DHUHR("ظهر", "Dhuhr", true),
    ASR("عصر", "Asr", true),
    MAGHRIB("مغرب", "Maghrib", true),
    ISHA("خفتن", "Isha", true);

    fun label(isFa: Boolean, afghan: Boolean): String = when {
        !isFa -> en
        this == ISHA && !afghan -> "عشا"
        else -> fa
    }
}

/** Minutes after local midnight (0..1439) for each slot. */
data class PrayerDay(val date: LocalDate, val minutes: Map<PrayerSlot, Int>) {
    fun hhmm(slot: PrayerSlot): String {
        val m = minutes[slot] ?: return "--:--"
        return "%02d:%02d".format((m / 60) % 24, m % 60)
    }

    /** The next slot (prayers and sunrise) after [nowMin], or null after Isha. */
    fun next(nowMin: Int): PrayerSlot? = PrayerSlot.entries.firstOrNull { (minutes[it] ?: -1) > nowMin }
}

object DexPrayerTimes {
    private fun d2r(d: Double) = Math.toRadians(d)
    private fun r2d(r: Double) = Math.toDegrees(r)
    private fun fix(a: Double, b: Double): Double {
        val x = a - b * floor(a / b)
        return if (x < 0) x + b else x
    }

    private fun julian(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    /** returns (declination°, equation of time in hours) */
    private fun sun(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fix(357.529 + 0.98560028 * d, 360.0)
        val q = fix(280.459 + 0.98564736 * d, 360.0)
        val l = fix(q + 1.915 * sin(d2r(g)) + 0.020 * sin(d2r(2 * g)), 360.0)
        val e = 23.439 - 0.00000036 * d
        val ra = r2d(atan2(cos(d2r(e)) * sin(d2r(l)), cos(d2r(l)))) / 15.0
        val eqt = q / 15.0 - fix(ra, 24.0)
        val decl = r2d(asin(sin(d2r(e)) * sin(d2r(l))))
        return decl to eqt
    }

    fun tzOffsetHours(tzId: String, date: LocalDate): Double {
        val tz = TimeZone.getTimeZone(tzId)
        val millis = date.atTime(12, 0).atZone(ZoneId.of(tzId)).toInstant().toEpochMilli()
        return tz.getOffset(millis) / 3_600_000.0
    }

    fun compute(city: DexCity, date: LocalDate, method: PrayerMethod = city.method): PrayerDay =
        compute(city.lat, city.lon, tzOffsetHours(city.tz, date), date, method)

    fun compute(lat: Double, lon: Double, tzHours: Double, date: LocalDate, method: PrayerMethod): PrayerDay {
        val jd = julian(date.year, date.monthValue, date.dayOfMonth) - lon / (15.0 * 24.0)

        fun midDay(t: Double): Double = fix(12.0 - sun(jd + t).second, 24.0)
        fun angleTime(angle: Double, t: Double, ccw: Boolean): Double {
            val decl = sun(jd + t).first
            val noon = midDay(t)
            val x = (-sin(d2r(angle)) - sin(d2r(decl)) * sin(d2r(lat))) / (cos(d2r(decl)) * cos(d2r(lat)))
            val tt = r2d(acos(x.coerceIn(-1.0, 1.0))) / 15.0
            return noon + if (ccw) -tt else tt
        }
        fun asrTime(factor: Int, t: Double): Double {
            val decl = sun(jd + t).first
            val angle = -r2d(atan(1.0 / (factor + tan(d2r(abs(lat - decl))))))
            return angleTime(angle, t, false)
        }

        val fajr = angleTime(method.fajrAngle, 5.0 / 24, true)
        val sunrise = angleTime(0.833, 6.0 / 24, true)
        val dhuhr = midDay(12.0 / 24)
        val asr = asrTime(method.asrFactor, 13.0 / 24)
        val sunset = angleTime(0.833, 18.0 / 24, false)
        val maghrib = if (method.maghribAngle > 0) angleTime(method.maghribAngle, 18.0 / 24, false) else sunset
        val isha = angleTime(method.ishaAngle, 18.0 / 24, false)

        val shift = tzHours - lon / 15.0
        fun m(h: Double): Int = (((h + shift) * 60.0).roundToInt() % 1440 + 1440) % 1440
        return PrayerDay(
            date,
            mapOf(
                PrayerSlot.FAJR to m(fajr),
                PrayerSlot.SUNRISE to m(sunrise),
                PrayerSlot.DHUHR to m(dhuhr),
                PrayerSlot.ASR to m(asr),
                PrayerSlot.MAGHRIB to m(maghrib),
                PrayerSlot.ISHA to m(isha)
            )
        )
    }
}

enum class CalendarStyle { AUTO, AFGHAN, IRANIAN }

object DexCalendar {
    val iranianMonths = arrayOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
    val afghanMonths = arrayOf("حمل", "ثور", "جوزا", "سرطان", "اسد", "سنبله", "میزان", "عقرب", "قوس", "جدی", "دلو", "حوت")
    val weekdays = arrayOf("یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه")
    // English UI: the same two calendars in Latin letters, so an English screen has no Persian text
    val iranianMonthsEn = arrayOf("Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar", "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand")
    val afghanMonthsEn = arrayOf("Hamal", "Sawr", "Jawza", "Saratan", "Asad", "Sunbula", "Mizan", "Aqrab", "Qaws", "Jadi", "Dalw", "Hut")

    fun isAfghan(style: CalendarStyle, tzId: String = TimeZone.getDefault().id): Boolean = when (style) {
        CalendarStyle.AFGHAN -> true
        CalendarStyle.IRANIAN -> false
        CalendarStyle.AUTO -> tzId == "Asia/Kabul"
    }

    /** Cached choice for context-less callers (home skin date line). Updated by [DexDayPrefs]. */
    @Volatile
    var preferAfghan: Boolean = isAfghan(CalendarStyle.AUTO)

    fun monthName(month1: Int, afghan: Boolean): String =
        (if (afghan) afghanMonths else iranianMonths)[(month1 - 1).coerceIn(0, 11)]

    /** Latin-script month name for the English UI. */
    fun monthNameEn(month1: Int, afghan: Boolean): String =
        (if (afghan) afghanMonthsEn else iranianMonthsEn)[(month1 - 1).coerceIn(0, 11)]

    /** Gregorian → Solar Hijri (jalaali algorithm). Returns [y, m, d]. */
    fun toSolarHijri(gy: Int, gm: Int, gd: Int): IntArray {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
        var jy = -1595 + 33 * (days / 12053)
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + days / 31 else 7 + (days - 186) / 30
        val jd = 1 + if (days < 186) days % 31 else (days - 186) % 30
        return intArrayOf(jy, jm, jd)
    }

    private fun faDigits(n: Int): String = n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

    /** e.g. "پنجشنبه · ۱۳ قوس" (Afghan) or "پنجشنبه · ۱۳ آذر" (Iranian). */
    fun shortLine(c: Calendar, afghan: Boolean, isFa: Boolean = true): String {
        val j = toSolarHijri(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        return if (isFa) "${weekdays[c.get(Calendar.DAY_OF_WEEK) - 1]} · ${faDigits(j[2])} ${monthName(j[1], afghan)}"
        else "${j[2]} ${monthNameEn(j[1], afghan)}"
    }

    /** e.g. "۱۳ قوس ۱۴۰۵", or "13 Qaws 1405" when [isFa] is false. */
    fun fullDate(c: Calendar, afghan: Boolean, isFa: Boolean = true): String {
        val j = toSolarHijri(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        return if (isFa) "${faDigits(j[2])} ${monthName(j[1], afghan)} ${faDigits(j[0])}"
        else "${j[2]} ${monthNameEn(j[1], afghan)} ${j[0]}"
    }
}

data class DexWeather(
    val tempC: Double,
    val code: Int,
    val isDay: Boolean,
    val maxC: Double?,
    val minC: Double?,
    val fetchedAtMs: Long
) {
    fun label(isFa: Boolean): String = DexWeatherCodes.label(code, isFa)
}

object DexWeatherCodes {
    fun label(code: Int, isFa: Boolean): String = when (code) {
        0 -> if (isFa) "صاف" else "Clear"
        1 -> if (isFa) "کمی ابری" else "Mostly clear"
        2 -> if (isFa) "نیمه‌ابری" else "Partly cloudy"
        3 -> if (isFa) "ابری" else "Overcast"
        45, 48 -> if (isFa) "مه" else "Fog"
        in 51..57 -> if (isFa) "نم‌نم باران" else "Drizzle"
        in 61..67 -> if (isFa) "باران" else "Rain"
        in 71..77 -> if (isFa) "برف" else "Snow"
        in 80..82 -> if (isFa) "رگبار" else "Showers"
        85, 86 -> if (isFa) "بارش برف" else "Snow showers"
        in 95..99 -> if (isFa) "رعدوبرق" else "Thunderstorm"
        else -> if (isFa) "نامشخص" else "Unknown"
    }
}

/** Preferences + Open-Meteo fetcher (kept in its own small prefs file). */
object DexDayPrefs {
    private const val FILE = "purr_day_info"
    private const val K_CITY = "city"
    private const val K_CAL = "calendar_style"
    private const val K_TR_LANG = "translator_lang"
    private const val K_WX_JSON = "wx_json"
    private const val K_WX_CITY = "wx_city"
    private const val K_WX_AT = "wx_at"
    private const val WX_TTL_MS = 30 * 60_000L

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun city(c: Context): DexCity = DexCities.byId(p(c).getString(K_CITY, null)) ?: DexCities.defaultFor()
    fun setCity(c: Context, id: String) { p(c).edit().putString(K_CITY, id).apply() }

    fun calendarStyle(c: Context): CalendarStyle =
        runCatching { CalendarStyle.valueOf(p(c).getString(K_CAL, CalendarStyle.AUTO.name)!!) }
            .getOrDefault(CalendarStyle.AUTO)
            .also { DexCalendar.preferAfghan = DexCalendar.isAfghan(it) }
    fun setCalendarStyle(c: Context, s: CalendarStyle) {
        p(c).edit().putString(K_CAL, s.name).apply()
        DexCalendar.preferAfghan = DexCalendar.isAfghan(s)
    }
    fun isAfghanCalendar(c: Context): Boolean = DexCalendar.isAfghan(calendarStyle(c))

    fun translatorLang(c: Context): String = p(c).getString(K_TR_LANG, "en") ?: "en"
    fun setTranslatorLang(c: Context, code: String) { p(c).edit().putString(K_TR_LANG, code).apply() }

    fun cachedWeather(c: Context, city: DexCity): DexWeather? {
        val pr = p(c)
        if (pr.getString(K_WX_CITY, null) != city.id) return null
        val json = pr.getString(K_WX_JSON, null) ?: return null
        return parseOpenMeteo(json, pr.getLong(K_WX_AT, 0L))
    }

    fun isFresh(w: DexWeather?, now: Long = System.currentTimeMillis()) = w != null && now - w.fetchedAtMs < WX_TTL_MS

    /** Blocking — call from Dispatchers.IO. Open-Meteo is free and needs no key. */
    fun fetchWeather(c: Context, city: DexCity): DexWeather? = runCatching {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}" +
                "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min" +
                "&timezone=auto&forecast_days=1"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "Purrsi")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val now = System.currentTimeMillis()
            val parsed = parseOpenMeteo(body, now) ?: return@runCatching null
            p(c).edit().putString(K_WX_JSON, body).putString(K_WX_CITY, city.id).putLong(K_WX_AT, now).apply()
            parsed
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    fun parseOpenMeteo(json: String, at: Long): DexWeather? = runCatching {
        val root = JSONObject(json)
        val cur = root.getJSONObject("current")
        val daily = root.optJSONObject("daily")
        DexWeather(
            tempC = cur.getDouble("temperature_2m"),
            code = cur.optInt("weather_code", -1),
            isDay = cur.optInt("is_day", 1) == 1,
            maxC = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.takeUnless { it.isNaN() },
            minC = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.takeUnless { it.isNaN() },
            fetchedAtMs = at
        )
    }.getOrNull()
}

/** Languages offered by the two-way voice interpreter (any language Gemini Flash speaks — all free tier). */
data class DexTranslatorLang(val code: String, val fa: String, val en: String, val englishName: String)

object DexTranslatorLangs {
    val all = listOf(
        DexTranslatorLang("en", "انگلیسی", "English", "English"),
        DexTranslatorLang("ps", "پشتو", "Pashto", "Pashto"),
        DexTranslatorLang("ar", "عربی", "Arabic", "Arabic"),
        DexTranslatorLang("tr", "ترکی", "Turkish", "Turkish"),
        DexTranslatorLang("ur", "اردو", "Urdu", "Urdu"),
        DexTranslatorLang("ru", "روسی", "Russian", "Russian"),
        DexTranslatorLang("de", "آلمانی", "German", "German"),
        DexTranslatorLang("fr", "فرانسوی", "French", "French"),
        DexTranslatorLang("zh", "چینی", "Chinese", "Mandarin Chinese"),
        DexTranslatorLang("hi", "هندی", "Hindi", "Hindi"),
        DexTranslatorLang("uz", "ازبکی", "Uzbek", "Uzbek"),
        DexTranslatorLang("es", "اسپانیایی", "Spanish", "Spanish"),
        DexTranslatorLang("fa", "فارسی", "Persian", "Persian (Dari/Farsi)")
    )

    fun byCode(code: String?): DexTranslatorLang = all.firstOrNull { it.code == code } ?: all.first()

    /**
     * System prompt for the two-way interpreter: speech in the user's language → [other]; speech in [other] → the
     * user's language. Pure translation, never answers.
     */
    fun interpreterPrompt(home: DexTranslatorLang, other: DexTranslatorLang): String = """
You are a professional real-time voice INTERPRETER between ${home.englishName} and ${other.englishName}.
RULES:
- If the speech is in ${home.englishName}, translate it into natural spoken ${other.englishName}.
- If the speech is in ${other.englishName} (or any other language), translate it into natural spoken ${home.englishName}.
- Output ONLY the translation itself: no quotes, no notes, no "Translation:", no markdown, no answering questions.
- Never reply to the content and never add opinions — you are invisible; just translate faithfully, keeping names and numbers.
- Keep the speaker's tone and person ("I" stays "I").
- If the audio contains no human words at all, output exactly [SILENCE].
""".trim()
}

/** One-line context for AI prompts (offline prayer times + cached free weather). */
object DexTodayContext {
    fun promptLine(c: Context): String {
        val city = DexDayPrefs.city(c)
        val afghan = DexDayPrefs.isAfghanCalendar(c)
        val now = java.time.ZonedDateTime.now(ZoneId.of(city.tz))
        val day = DexPrayerTimes.compute(city, now.toLocalDate())
        val cal = Calendar.getInstance()
        val sh = DexCalendar.toSolarHijri(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        return buildString {
            append("Today: Solar Hijri ${sh[2]} ${DexCalendar.monthName(sh[1], afghan)} ${sh[0]}")
            append(if (afghan) " (use Afghan month names)" else " (use Iranian month names)")
            append(". City=${city.nameEn}. Prayer times today: ")
            append(PrayerSlot.entries.joinToString(", ") { "${it.en} ${day.hhmm(it)}" })
            DexDayPrefs.cachedWeather(c, city)?.let { w ->
                append(". Weather now: ${w.tempC.roundToInt()}°C ${w.label(false)}")
                if (w.maxC != null && w.minC != null) append(" (high ${w.maxC.roundToInt()}°, low ${w.minC.roundToInt()}°)")
            }
            // v13.10: lunar date, occasions, Ramadan, Qibla (all offline)
            runCatching {
                val off = DexFaithPrefs.hijriOffset(c)
                val d = now.toLocalDate()
                val h = DexHijri.of(d, off)
                append(". Lunar Hijri: ${DexHijri.format(h, false)}")
                val region = OccRegion.of(city)
                DexOccasions.on(d, region, off).takeIf { it.isNotEmpty() }?.let { o -> append(". Today's occasion: ${o.joinToString { it.en }}") }
                DexOccasions.next(d, region, off, 45)?.let { (nd, o) ->
                    append(". Next occasion: ${o.joinToString { it.en }} in ${nd.toEpochDay() - d.toEpochDay()} days")
                }
                if (DexRamadan.isRamadan(d, off)) append(". It is Ramadan, day ${DexRamadan.dayOf(d, off)} (sehri ends at Fajr, iftar at Maghrib)")
                DexRatesRepo.cached(c)?.let { r ->
                    val parts = listOf("USD", "EUR", "PKR", "IRT", "AED", "TRY", "SAR").mapNotNull { code ->
                        r.convert(1.0, code, "AFN")?.let { "1 $code = ${DexRatesRepo.fmt(it, false)} AFN" }
                    }
                    val src = if (r.dab.isNotEmpty()) "Da Afghanistan Bank official mid" + (r.dabDate?.let { " $it" } ?: "") else "daily global rates"
                    append(". Exchange rates ($src; IRT = Iranian toman): ${parts.joinToString("; ")}")
                    r.irtMarketPerUsd?.let { append("; Iran free market (what people mean by toman): 1 USD = ${DexRatesRepo.fmt(it, false)} IRT") }
                    r.irtOfficialPerUsd?.let { append("; Iran official/havaleh rate: 1 USD = ${DexRatesRepo.fmt(it, false)} IRT") }
                    if (r.irtMarketPerUsd == null) r.convert(1.0, "USD", "IRT")?.let { append("; 1 USD = ${DexRatesRepo.fmt(it, false)} IRT") }
                }
                append(". Qibla from ${city.nameEn}: ${DexQibla.bearing(city.lat, city.lon).roundToInt()} degrees clockwise from true north (the Today card has a  Qibla compass)")
            }
            append(".")
        }
    }
}
