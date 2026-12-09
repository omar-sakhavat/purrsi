package com.purrsi.feature.offline

import android.content.Context
import com.purrsi.actions.ActionParseResult
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.feature.brief.DexMorningBrief
import com.purrsi.feature.island.DexTimers
import com.purrsi.feature.memory.DexMemory
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.feature.today.DexCalendar
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.feature.today.DexHijri
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexQibla
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.feature.translate.DexTranslate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar
import kotlin.math.roundToInt

/** v13.14 — fixed sentences Purrsi can say offline in his own (pre-recorded Gemini) voice. */
object DexOfflinePhrases {
    data class Phrase(val fa: String, val en: String) {
        fun text(isFa: Boolean) = if (isFa) fa else en
    }

    val DONE = Phrase("انجام شد.", "Done.")
    val FLASH_ON = Phrase("چراغ‌قوه روشن شد.", "Flashlight on.")
    val FLASH_OFF = Phrase("چراغ‌قوه خاموش شد.", "Flashlight off.")
    val TIMER = Phrase("باشه، تایمر روی جزیره شروع شد.", "Okay, your timer is running on the island.")
    val TIMER_CANCEL = Phrase("تایمر لغو شد.", "Timer cancelled.")
    val STOPWATCH = Phrase("باشه، کرنومتر روی جزیره است.", "Okay, the stopwatch is on the island.")
    val REMINDER = Phrase("باشه، یادآور تنظیم شد.", "Okay, the reminder is set.")
    val ON_SCREEN = Phrase("جوابت را روی صفحه نوشتم.", "I've put the answer on the screen.")
    val OFFLINE = Phrase(
        "الان اینترنت نیست؛ بدون اینترنت کارهای ساده مثل تایمر، ساعت، وقت اذان و چراغ‌قوه را انجام می‌دهم.",
        "There's no internet right now. Offline I can still do simple things like timers, the time, prayer times and the flashlight."
    )
    val NOT_HEARD = Phrase("متوجه نشدم؛ لطفاً دوباره بگو.", "Sorry, I didn't catch that. Please say it again.")

    // v13.15 (wave 5)
    val MEMORY_SAVED = Phrase("باشه، یادم ماند.", "Got it, I'll remember that.")
    val MEMORY_FORGOT = Phrase("باشه، فراموشش کردم.", "Okay, I've forgotten it.")
    val BRIEF_READY = Phrase("گزارش امروزت آماده است؛ روی صفحه گذاشتمش.", "Your daily brief is ready; I've put it on the screen.")

    val ALL = listOf(
        DONE, FLASH_ON, FLASH_OFF, TIMER, TIMER_CANCEL, STOPWATCH, REMINDER, ON_SCREEN, OFFLINE, NOT_HEARD,
        MEMORY_SAVED, MEMORY_FORGOT, BRIEF_READY
    )
    fun all(isFa: Boolean): List<String> = ALL.map { it.text(isFa) }
}

enum class LocalIntent {
    TIME, DATE, BATTERY, PRAYER, WEATHER, RATES, QIBLA,
    TIMER, TIMER_CANCEL, STOPWATCH, FLASHLIGHT, REMINDER, VOLUME, MEDIA, CAPTIONS, HELP,
    /** v13.15 (wave 5) */
    MEMORY_ADD, MEMORY_FORGET, MEMORY_LIST, NOTIFS, NOTIFS_SMART, BRIEF,
    /** v14.0 (waves 6 + 7) — see [DexFeatureIntents] */
    VOICE_NOTE, SEE_SCREEN, SCAN_TEXT, STAR_GAME,
    /** v14.1 — phone access (accessibility, settings, calls / SMS / calendar / location); see DexControlIntents */
    PHONE_CONTROL,
    /** v14.3.0 — clock alarm, note, text translation on the phone (REMINDER now also understands «فردا ساعت ۵») */
    ALARM, NOTE, TRANSLATE,
    /** v14.3.5 — «اینو خلاصه کن / یادت باشه…» about the app on screen; «علی چی گفت؟» from the notification store */
    SCREEN_THIS, NOTIFS_PERSON, LIVE_CAMERA,
    NONE
}

/** What the phone answered, plus which pre-recorded sentence (if any) should be spoken for it. */
data class LocalReply(val result: ActionParseResult, val intent: LocalIntent, val clip: DexOfflinePhrases.Phrase?)

/**
 * v13.14 — Purrsi's on-phone brain.
 *  • [quick]: strict, high-confidence commands answered instantly with zero Gemini quota (local-first).
 *  • [offline]: everything Purrsi can still do with no internet (always answers something).
 * Information (time, date, prayer, Qibla) is computed on the phone; weather / rates come from the last download.
 */
object DexLocalBrain {

    // ------------------------------------------------------------------ pure classification (unit-tested)

    fun normalize(raw: String): String = raw.lowercase()
        .replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک')
        .replace(Regex("[؟?!.،,:;«»\"]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun String.hasAny(vararg w: String) = w.any { contains(it) }
    private val digits = Regex("[0-9۰-۹]")

    fun classify(raw: String): LocalIntent {
        val t = normalize(raw)
        if (t.isBlank()) return LocalIntent.NONE
        // v14.3.5: «این» = the screen («یادت باشه اینو» must not become the memory fact «اینو»)
        if (com.purrsi.feature.control.DexScreenContext.parse(raw) != null) return LocalIntent.SCREEN_THIS
        // v13.15: memory, notification summary, morning brief
        if (DexMemory.rememberFact(raw) != null) return LocalIntent.MEMORY_ADD
        if (DexMemory.forgetQuery(raw) != null) return LocalIntent.MEMORY_FORGET
        if (t.hasAny("چه چیزهایی از من", "چه چیزایی از من", "چی از من یادت", "از من چی یادت", "از من چی میدونی", "از من چی می دونی",
                "درباره من چی میدونی", "درباره من چی می دونی", "چه چیزی از من یادت", "حافظه ات چی", "what do you remember about me",
                "what do you know about me", "what do you remember")
        ) return LocalIntent.MEMORY_LIST
        if (DexNotifDigest.wantsSmartSummary(raw)) return LocalIntent.NOTIFS_SMART
        if (DexNotifDigest.personQuery(raw) != null) return LocalIntent.NOTIFS_PERSON
        if (DexNotifDigest.isLocalQuestion(raw)) return LocalIntent.NOTIFS
        if (t.hasAny("گزارش صبح", "گزارش امروز", "گزارش روز", "گزارش صبحگاهی", "morning brief", "daily brief")) return LocalIntent.BRIEF
        // v14.0: voice notes, look at my screen, camera text, the star game
        DexFeatureIntents.parse(raw)?.let { fc ->
            return when (fc.cmd) {
                "VOICE_NOTE" -> LocalIntent.VOICE_NOTE
                "SEE_SCREEN" -> LocalIntent.SEE_SCREEN
                "SCAN_TEXT" -> LocalIntent.SCAN_TEXT
                "STAR_GAME" -> LocalIntent.STAR_GAME
                "LIVE_CAMERA" -> LocalIntent.LIVE_CAMERA
                else -> LocalIntent.NONE
            }
        }
        // v14.3.0: reminders / alarms / notes / translations before phone control («یادم بنداز به مادرم زنگ بزنم» is a reminder)
        // «وقتی رسیدم خونه یادم بنداز…» is a place reminder (GEO_REMIND) — not a clock one
        if (DexLocalCommands.isReminder(raw) && com.purrsi.feature.control.DexControlIntents.parse(raw)?.cmd != "GEO_REMIND") return LocalIntent.REMINDER
        if (DexLocalCommands.parseAlarm(raw) != null) return LocalIntent.ALARM
        if (DexLocalCommands.parseNote(raw) != null) return LocalIntent.NOTE
        if (DexLocalCommands.parseTranslate(raw) != null) return LocalIntent.TRANSLATE
        // v14.1: back / home / lock / screenshot / tap / scroll, brightness / DND / silent, call / SMS / calendar / where am I
        if (com.purrsi.feature.control.DexControlIntents.parse(raw) != null) return LocalIntent.PHONE_CONTROL
        val focus = t.hasAny("تمرکز", "پومودورو", "focus", "pomodoro")
        if (!focus && t.hasAny("تایمر", "timer")) {
            if (t.hasAny("لغو", "کنسل", "خاموش", "قطع", "متوقف", "cancel", "stop")) return LocalIntent.TIMER_CANCEL
            if (DexTimers.parseSpoken(raw) != null) return LocalIntent.TIMER
        }
        if (!focus && t.hasAny("کرنومتر", "کورنومتر", "stopwatch")) return LocalIntent.STOPWATCH
        if (t.hasAny("چراغ قوه", "چراغقوه", "flashlight", "torch")) return LocalIntent.FLASHLIGHT
        if (t.hasAny("یادم بنداز", "یادم بینداز", "یادآوری کن", "remind me") && digits.containsMatchIn(t) &&
            t.hasAny("دقیقه", "min")
        ) return LocalIntent.REMINDER
        DexTranslate.parseCaptionCommand(raw)?.let { return LocalIntent.CAPTIONS }

        val prayerWord = t.hasAny("اذان", "نماز", "شرعی", "افطار", "سحری", "سحر ", "prayer", "adhan", "azan", "iftar", "sehri", "suhoor") ||
            t.endsWith("سحر")
        val question = t.hasAny("کی ", "کی", "چه وقت", "چه ساعتی", "ساعت", "چند", "وقت", "مانده", "مونده", "when", "time", "what")
        if (prayerWord && question) return LocalIntent.PRAYER
        if (t.hasAny("قبله", "qibla", "qiblah")) return LocalIntent.QIBLA
        if (t.hasAny("ساعت چند", "ساعت چنده", "چه ساعتی است", "چه ساعتیه", "what time", "what's the time", "time is it")) return LocalIntent.TIME
        if (t.hasAny("تاریخ امروز", "امروز چندم", "امروز چه روزی", "امروز چند شنبه", "امروز چندشنبه", "چه تاریخی", "تاریخ چنده",
                "what's the date", "what date", "what day is it", "today's date")
        ) return LocalIntent.DATE
        if (t.hasAny("باتری", "شارژ گوشی", "شارژم", "battery") && t.hasAny("چند", "چقدر", "چقد", "درصد", "مانده", "مونده", "how much", "level", "percent") &&
            !t.hasAny("سیم", "کارت", "بسته")
        ) return LocalIntent.BATTERY
        if (Regex("(^|\\s)(آب و هوا|هوا|هوای|weather|دما|دمای)(\\s|$)").containsMatchIn(t) &&
            t.hasAny("چطور", "چند", "how", "what", "سرد", "گرم", "باران", "بارون", "درجه")
        ) return LocalIntent.WEATHER
        if (t.hasAny("دلار", "یورو", "کلدار", "تومان", "تومن", "درهم", "لیر", "ریال", "نرخ ارز", "قیمت ارز", "dollar", "euro", "exchange rate", "usd") &&
            t.hasAny("چند", "قیمت", "نرخ", "چقدر", "how much", "rate", "price")
        ) return LocalIntent.RATES
        if ((t.hasAny("صدا رو", "صدا را", "صدای گوشی", "volume")) && t.hasAny("زیاد", "بلند", "کم", "قطع", "بی صدا", "up", "down", "mute")) return LocalIntent.VOLUME
        if (t.hasAny("آهنگ بعدی", "موزیک بعدی", "next song", "next track", "skip track", "آهنگ رو نگه دار", "pause music", "play music", "پخش موزیک")) return LocalIntent.MEDIA
        if (t.hasAny("چه کارهایی", "چه کاری بلدی", "چیکار میتونی", "چی کار می تونی", "what can you do")) return LocalIntent.HELP
        return LocalIntent.NONE
    }

    /** Which named prayer the user asked about, if any. */
    fun prayerSlotIn(raw: String): PrayerSlot? {
        val t = normalize(raw)
        return when {
            t.hasAny("افطار", "مغرب", "شام", "iftar", "maghrib") -> PrayerSlot.MAGHRIB
            t.hasAny("سحری", "سحر", "صبح", "فجر", "sehri", "suhoor", "fajr") -> PrayerSlot.FAJR
            t.hasAny("طلوع", "sunrise") -> PrayerSlot.SUNRISE
            t.hasAny("ظهر", "پیشین", "dhuhr", "zuhr") -> PrayerSlot.DHUHR
            t.hasAny("عصر", "دیگر", "asr") -> PrayerSlot.ASR
            t.hasAny("خفتن", "عشا", "isha") -> PrayerSlot.ISHA
            else -> null
        }
    }

    fun currencyIn(raw: String): String {
        val t = normalize(raw)
        return when {
            t.hasAny("یورو", "euro") -> "EUR"
            t.hasAny("کلدار", "روپیه", "pkr", "rupee") -> "PKR"
            t.hasAny("تومان", "تومن", "toman") -> "IRT"
            t.hasAny("درهم", "aed", "dirham") -> "AED"
            t.hasAny("لیر", "lira") -> "TRY"
            t.hasAny("ریال سعودی", "riyal", "sar") -> "SAR"
            else -> "USD"
        }
    }

    // ------------------------------------------------------------------ answers

    private fun isFa(c: Context, raw: String) =
        raw.any { it.code in 0x0600..0x06FF } || PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    private fun fa(s: String) = DexRatesRepo.faDigits(s)

    private fun ageNote(fetchedAt: Long, isFa: Boolean): String {
        val h = ((System.currentTimeMillis() - fetchedAt) / 3_600_000L).toInt()
        return when {
            h < 2 -> ""
            h < 48 -> if (isFa) " (آخرین به‌روزرسانی ${fa(h.toString())} ساعت پیش)" else " (last updated $h h ago)"
            else -> if (isFa) " (آخرین به‌روزرسانی ${fa((h / 24).toString())} روز پیش)" else " (last updated ${h / 24} days ago)"
        }
    }

    private fun info(text: String, badge: String?, intent: LocalIntent) =
        LocalReply(ActionParseResult(text, badge), intent, DexOfflinePhrases.ON_SCREEN)

    /** Answers that need no action executor; null when the data isn't there (or is too old for [maxAgeMs]). */
    private fun answerInfo(c: Context, raw: String, intent: LocalIntent, maxAgeMs: Long): LocalReply? {
        val isFa = isFa(c, raw)
        val city = DexDayPrefs.city(c)
        val afghan = DexDayPrefs.isAfghanCalendar(c)
        val now = ZonedDateTime.now(ZoneId.of(city.tz))
        return when (intent) {
            LocalIntent.TIME -> {
                val hm = "%02d:%02d".format(now.hour, now.minute)
                info(if (isFa) "ساعت ${fa(hm)} است." else "It's $hm.", if (isFa) "ساعت ${fa(hm)}" else "Clock $hm", intent)
            }
            LocalIntent.DATE -> {
                val cal = Calendar.getInstance()
                val sh = DexCalendar.toSolarHijri(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
                val hijri = DexHijri.format(DexHijri.of(now.toLocalDate(), DexFaithPrefs.hijriOffset(c)), isFa)
                val text = if (isFa) {
                    "امروز ${DexCalendar.shortLine(cal, afghan).replace(" · ", "، ")} ${fa(sh[0].toString())} است؛ به قمری $hijri."
                } else {
                    "Today is ${now.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}, ${now.toLocalDate()} ($hijri)."
                }
                info(text, null, intent)
            }
            LocalIntent.BATTERY -> {
                val b = PurrsiActionExecutor.getBatteryPercent(c)
                info(if (isFa) "شارژ باتری ${fa(b.toString())} درصد است." else "Battery is at $b%.", if (isFa) "باتری ${fa(b.toString())}٪" else "Battery $b%", intent)
            }
            LocalIntent.PRAYER -> {
                val nowMin = now.hour * 60 + now.minute
                val today = DexPrayerTimes.compute(city, now.toLocalDate())
                val asked = prayerSlotIn(raw)
                val cityName = city.name(isFa)
                if (asked != null) {
                    val day = if ((today.minutes[asked] ?: 0) < nowMin && asked == PrayerSlot.FAJR) DexPrayerTimes.compute(city, now.toLocalDate().plusDays(1)) else today
                    val label = asked.label(isFa, afghan)
                    val hm = day.hhmm(asked)
                    val text = if (isFa) {
                        if (asked == PrayerSlot.SUNRISE) "طلوع آفتاب در $cityName ساعت ${fa(hm)} است." else "اذان $label در $cityName ساعت ${fa(hm)} است."
                    } else "$label in $cityName is at $hm."
                    info(text, if (isFa) "$label ${fa(hm)}" else "$label $hm", intent)
                } else {
                    var slot = PrayerSlot.entries.firstOrNull { it.isPrayer && (today.minutes[it] ?: -1) > nowMin }
                    var day = today
                    var addDay = 0
                    if (slot == null) {
                        day = DexPrayerTimes.compute(city, now.toLocalDate().plusDays(1)); slot = PrayerSlot.FAJR; addDay = 1
                    }
                    val at = (day.minutes[slot] ?: 0) + addDay * 1440
                    val left = at - nowMin
                    val label = slot.label(isFa, afghan)
                    val hm = day.hhmm(slot)
                    val leftTxt = if (left >= 60) {
                        if (isFa) "${fa((left / 60).toString())} ساعت و ${fa((left % 60).toString())} دقیقه" else "${left / 60} h ${left % 60} min"
                    } else if (isFa) "${fa(left.toString())} دقیقه" else "$left min"
                    val text = if (isFa) "اذان بعدی، $label، ساعت ${fa(hm)} است؛ $leftTxt مانده." else "Next is $label at $hm, in $leftTxt."
                    info(text, if (isFa) "$label ${fa(hm)}" else "$label $hm", intent)
                }
            }
            LocalIntent.QIBLA -> {
                val deg = DexQibla.bearing(city.lat, city.lon).roundToInt()
                info(
                    if (isFa) "قبله از ${city.name(true)} حدود ${fa(deg.toString())} درجه از شمال، در جهت عقربه‌های ساعت است. قطب‌نمای قبله در کارت «امروز» است."
                    else "From ${city.name(false)} the Qibla is about $deg° clockwise from north. The Today card has a Qibla compass.",
                    null, intent
                )
            }
            LocalIntent.WEATHER -> {
                val w = DexDayPrefs.cachedWeather(c, city) ?: return null
                if (System.currentTimeMillis() - w.fetchedAtMs > maxAgeMs) return null
                val t = w.tempC.roundToInt()
                val range = if (w.maxC != null && w.minC != null) {
                    if (isFa) "؛ بیشینه ${fa(w.maxC.roundToInt().toString())} و کمینه ${fa(w.minC.roundToInt().toString())} درجه"
                    else "; high ${w.maxC.roundToInt()}°, low ${w.minC.roundToInt()}°"
                } else ""
                val text = if (isFa) "هوای ${city.name(true)} حدود ${fa(t.toString())} درجه و ${w.label(true)} است$range.${ageNote(w.fetchedAtMs, true)}"
                else "${city.name(false)}: about $t°C, ${w.label(false)}$range.${ageNote(w.fetchedAtMs, false)}"
                info(text, "$t° ${w.label(isFa)}", intent)
            }
            LocalIntent.RATES -> {
                val r = DexRatesRepo.cached(c) ?: return null
                if (System.currentTimeMillis() - r.fetchedAtMs > maxAgeMs) return null
                val code = currencyIn(raw)
                val note = ageNote(r.fetchedAtMs, isFa)
                val text = if (code == "IRT") {
                    val m = r.irtMarketPerUsd ?: r.convert(1.0, "USD", "IRT") ?: return null
                    if (isFa) "هر دلار در بازار آزاد ایران حدود ${DexRatesRepo.fmt(m, true)} تومان است.$note"
                    else "1 USD is about ${DexRatesRepo.fmt(m, false)} toman on Iran's free market.$note"
                } else {
                    val v = r.convert(1.0, code, "AFN") ?: return null
                    val cur = DexRatesRepo.byCode(code)
                    if (isFa) "هر ${cur.fa} حدود ${DexRatesRepo.fmt(v, true)} افغانی است.$note"
                    else "1 $code is about ${DexRatesRepo.fmt(v, false)} AFN.$note"
                }
                info(text, null, intent)
            }
            else -> null
        }
    }

    /** v13.15: memory / notifications / brief — all answered from data on the phone. */
    private fun answerWave5(c: Context, raw: String, intent: LocalIntent): LocalReply? {
        val isFa = isFa(c, raw)
        return when (intent) {
            LocalIntent.MEMORY_ADD -> {
                val fact = DexMemory.rememberFact(raw) ?: return null
                DexMemory.add(c, fact) ?: return null
                LocalReply(
                    ActionParseResult(if (isFa) "باشه، یادم ماند: «$fact»" else "Got it, I'll remember: \"$fact\"", if (isFa) "حافظه" else "Memory"),
                    intent, DexOfflinePhrases.MEMORY_SAVED
                )
            }
            LocalIntent.MEMORY_FORGET -> {
                val q = DexMemory.forgetQuery(raw).orEmpty()
                val nq = normalize(q)
                val text = when {
                    nq.isBlank() -> if (isFa) "چه چیزی را فراموش کنم؟ مثلاً بگو «اسم دوستم را فراموش کن»." else "What should I forget? e.g. \"forget my friend's name\"."
                    nq in setOf("همه", "همه چیز", "همه چیزو", "همه چیز رو", "همشو", "everything", "all") ->
                        if (isFa) "برای پاک کردن همهٔ حافظه، از دکمهٔ «پاک کردن همه» در کارت «حافظه» در تب «امروز» استفاده کن." else "To erase all memories, use \"Clear all\" in the Memory card on the Today tab."
                    else -> {
                        val hits = DexMemory.forget(c, q)
                        if (hits.isEmpty()) (if (isFa) "چیزی با این مضمون در حافظه‌ام پیدا نکردم." else "I couldn't find that in my memory.")
                        else (if (isFa) "باشه، فراموش کردم: " else "Okay, forgotten: ") + hits.joinToString(if (isFa) "، " else "; ") { "«${it.text}»" }
                    }
                }
                val forgot = text.startsWith("باشه") || text.startsWith("Okay")
                LocalReply(ActionParseResult(text, if (isFa) "حافظه" else "Memory"), intent, if (forgot) DexOfflinePhrases.MEMORY_FORGOT else DexOfflinePhrases.ON_SCREEN)
            }
            LocalIntent.MEMORY_LIST -> info(DexMemory.listAnswer(c, isFa), if (isFa) "حافظه" else "Memory", intent)
            LocalIntent.NOTIFS, LocalIntent.NOTIFS_SMART -> info(DexNotifDigest.localAnswer(c, isFa), if (isFa) "اعلان‌ها" else "Notifications", intent)
            LocalIntent.NOTIFS_PERSON -> info(DexNotifDigest.personAnswer(c, raw, isFa), if (isFa) "پیام‌ها" else "Messages", intent)
            LocalIntent.BRIEF -> LocalReply(
                ActionParseResult(DexMorningBrief.compose(c, isFa).text, if (isFa) "گزارش امروز" else "Daily brief"),
                intent, DexOfflinePhrases.BRIEF_READY
            )
            else -> null
        }
    }

    /** v14.1: while the phone is locked, personal answers wait until it is unlocked. */
    private val PRIVATE_WHEN_LOCKED = setOf(
        LocalIntent.MEMORY_ADD, LocalIntent.MEMORY_FORGET, LocalIntent.MEMORY_LIST, LocalIntent.NOTIFS, LocalIntent.NOTIFS_SMART,
        LocalIntent.NOTIFS_PERSON, LocalIntent.SCREEN_THIS,
        LocalIntent.BRIEF, LocalIntent.VOICE_NOTE, LocalIntent.SEE_SCREEN, LocalIntent.SCAN_TEXT
    )

    private fun lockedReply(c: Context, raw: String, intent: LocalIntent): LocalReply? {
        if (intent !in PRIVATE_WHEN_LOCKED || !com.purrsi.feature.control.DexPhoneControl.locked(c)) return null
        val fa = isFa(c, raw)
        return LocalReply(
            ActionParseResult(if (fa) "گوشی قفل است؛ برای این کار اول گوشی را باز کنید." else "The phone is locked — unlock it first for that."),
            intent, DexOfflinePhrases.DONE
        )
    }

    private fun clipFor(intent: LocalIntent, reply: String): DexOfflinePhrases.Phrase = when (intent) {
        LocalIntent.TIMER -> DexOfflinePhrases.TIMER
        LocalIntent.TIMER_CANCEL -> DexOfflinePhrases.TIMER_CANCEL
        LocalIntent.STOPWATCH -> DexOfflinePhrases.STOPWATCH
        LocalIntent.REMINDER -> DexOfflinePhrases.REMINDER
        LocalIntent.FLASHLIGHT ->
            if (reply.contains("خاموش") || reply.contains("off", ignoreCase = true)) DexOfflinePhrases.FLASH_OFF else DexOfflinePhrases.FLASH_ON
        else -> DexOfflinePhrases.DONE
    }

    private fun safePayload(s: String) = s.replace(']', ')').replace('[', '(').replace("\n", " ").trim().take(160)

    private fun hm(h: Int, m: Int, isFa: Boolean): String = "%02d:%02d".format(h, m).let { if (isFa) fa(it) else it }

    private fun dayWord(offset: Int, isFa: Boolean): String = when (offset) {
        0 -> if (isFa) "امروز" else "today"
        1 -> if (isFa) "فردا" else "tomorrow"
        2 -> if (isFa) "پس‌فردا" else "the day after tomorrow"
        else -> if (isFa) "${fa(offset.toString())} روز دیگر" else "in $offset days"
    }

    /** v14.3.0: alarm / reminder / note understood on the phone; null → the AI decides. */
    private fun answerCommand(c: Context, raw: String, intent: LocalIntent, fx: ((String) -> Unit)?): LocalReply? {
        val isFa = isFa(c, raw)
        return when (intent) {
            LocalIntent.ALARM -> {
                val a = DexLocalCommands.parseAlarm(raw) ?: return null
                val text = if (isFa) "باشه، آلارم ساعت ${hm(a.hour, a.minute, true)} را در برنامهٔ ساعت گذاشتم." else "Okay, I've set an alarm for ${hm(a.hour, a.minute, false)} in the Clock app."
                val r = PurrsiActionExecutor.parseAndExecuteFromChat(c, "$text [ACTION:ALARM:${a.hour}:${a.minute}:Purrsi]", fx)
                LocalReply(r, intent, DexOfflinePhrases.DONE)
            }
            LocalIntent.REMINDER -> {
                val r0 = DexLocalCommands.parseReminder(raw, ZonedDateTime.now()) ?: return null
                val title = r0.title.ifBlank { if (isFa) "یادآور پرسی" else "Purrsi reminder" }
                val whenTxt = if (r0.minutes <= 120 && r0.dayOffset == 0) {
                    if (isFa) "${fa(r0.minutes.toString())} دقیقهٔ دیگر" else "in ${r0.minutes} min"
                } else {
                    if (isFa) "${dayWord(r0.dayOffset, true)} ساعت ${hm(r0.hour, r0.minute, true)}" else "${dayWord(r0.dayOffset, false)} at ${hm(r0.hour, r0.minute, false)}"
                }
                val text = if (isFa) "باشه، یادآور «$title» برای $whenTxt تنظیم شد." else "Okay, I'll remind you \"$title\" $whenTxt."
                val r = PurrsiActionExecutor.parseAndExecuteFromChat(c, "$text [ACTION:REMINDER:${r0.minutes}:${safePayload(title)}]", fx)
                LocalReply(r, intent, DexOfflinePhrases.REMINDER)
            }
            LocalIntent.NOTE -> {
                val note = DexLocalCommands.parseNote(raw) ?: return null
                val text = if (isFa) "در یادداشت‌ها نوشتم: «$note»" else "Noted: \"$note\""
                val r = PurrsiActionExecutor.parseAndExecuteFromChat(c, "$text [ACTION:NOTE:${safePayload(note)}]", fx)
                LocalReply(r, intent, DexOfflinePhrases.DONE)
            }
            else -> null
        }
    }

    /**
     * v14.3.0: «… را به انگلیسی ترجمه کن» with the offline translator (no quota, works without internet) when its
     * language packs are on the phone. Online without the packs → null (the AI translates, usually better).
     */
    suspend fun translateLocal(c: Context, raw: String, online: Boolean): LocalReply? {
        if (!PurrsiPreferences.isLocalFirstEnabled(c) && online) return null
        if (classify(raw) != LocalIntent.TRANSLATE) return null
        val spec = DexLocalCommands.parseTranslate(raw) ?: return null
        val isFa = isFa(c, raw)
        val src = DexOfflineTranslate.guessSource(spec.text)
        if (src == spec.target) return null
        val ready = DexOfflineTranslate.canTranslate(src, spec.target, DexOfflineTranslate.downloaded.value)
        if (!ready) {
            if (online) return null
            val lang = DexTranslate.langName(spec.target, isFa)
            val msg = if (isFa) "برای ترجمهٔ بدون اینترنت به $lang، اول بستهٔ این زبان را از کارت «آفلاین» دانلود کنید."
            else "To translate to $lang without internet, first download that language pack in the Offline card."
            return LocalReply(ActionParseResult(msg, if (isFa) "آفلاین" else "Offline"), LocalIntent.TRANSLATE, DexOfflinePhrases.ON_SCREEN)
        }
        val out = DexOfflineTranslate.translate(spec.text, spec.target, src).getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { DexTranslate.announce(c, spec.target, out) }
        val badge = "" + DexTranslate.langName(spec.target, isFa) + ": " + out.take(60)
        val note = if (isFa) "\n\n(ترجمهٔ روی گوشی)" else "\n\n(on-device translation)"
        return LocalReply(ActionParseResult(out + note, badge), LocalIntent.TRANSLATE, DexOfflinePhrases.ON_SCREEN)
    }

    /** QA: what the phone understands — nothing is executed. */
    fun explainForQa(c: Context, raw: String): String {
        val intent = classify(raw)
        val now = ZonedDateTime.now()
        val detail = when (intent) {
            LocalIntent.ALARM -> DexLocalCommands.parseAlarm(raw)?.let { "alarm ${"%02d:%02d".format(it.hour, it.minute)}" }
            LocalIntent.REMINDER -> DexLocalCommands.parseReminder(raw, now)?.let { "reminder in ${it.minutes} min (day+${it.dayOffset} ${"%02d:%02d".format(it.hour, it.minute)}) title='${it.title}'" }
                ?: "reminder words but time unclear → AI"
            LocalIntent.NOTE -> "note='${DexLocalCommands.parseNote(raw)}'"
            LocalIntent.TRANSLATE -> DexLocalCommands.parseTranslate(raw)?.let {
                val src = DexOfflineTranslate.guessSource(it.text)
                "translate $src→${it.target} text='${it.text}' offlineReady=${DexOfflineTranslate.canTranslate(src, it.target, DexOfflineTranslate.downloaded.value)}"
            }
            else -> null
        }
        return "intent=$intent" + (detail?.let { "\n$it" } ?: "")
    }

    /**
     * v14.3.5 — «اینو خلاصه کن / ترجمه کن / توضیح بده / یادت باشه» while another app is on screen. Null → the AI
     * (e.g. in Purrsi's own chat, where «این» is the previous message and the chat history covers it).
     */
    private fun answerScreen(c: Context, raw: String): LocalReply? {
        val sc = com.purrsi.feature.control.DexScreenContext
        val ask = sc.parse(raw) ?: return null
        val isFa = isFa(c, raw)
        val scr = sc.screen(c)
        val replyAt = com.purrsi.feature.control.DexMedia.lastReplyAt()
        val src = sc.pick(ask.explicit, scr != null, sc.invokedAt(), replyAt)
        if (ask.kind == com.purrsi.feature.control.DexScreenContext.Kind.REMEMBER) {
            val (note, what) = when (src) {
                com.purrsi.feature.control.DexScreenContext.Source.SCREEN -> {
                    val app = sc.appLabel(c, scr!!.first)
                    sc.noteFrom(app, scr.second) to (if (isFa) "متن «$app»" else "the $app text")
                }
                com.purrsi.feature.control.DexScreenContext.Source.REPLY ->
                    (com.purrsi.feature.control.DexMedia.lastReply().orEmpty().take(280)) to (if (isFa) "جواب قبلی‌ام" else "my last reply")
                else -> return null
            }
            PurrsiPreferences.addQuickNote(c, note) ?: return null
            return LocalReply(
                ActionParseResult(if (isFa) "یادداشت: $what در یادداشت‌ها ذخیره شد." else "Note: Saved $what to Notes.", if (isFa) "یادداشت" else "Note"),
                LocalIntent.SCREEN_THIS, DexOfflinePhrases.DONE
            )
        }
        val helperOff = com.purrsi.feature.control.DexAccessibilityService.get() == null ||
            !com.purrsi.feature.control.DexPhoneControl.enabled(c, com.purrsi.feature.control.PhoneGroup.VOICE)
        val useScreen = src == com.purrsi.feature.control.DexScreenContext.Source.SCREEN ||
            (src == com.purrsi.feature.control.DexScreenContext.Source.NONE && ask.explicit && helperOff)
        if (!useScreen) return null
        com.purrsi.feature.vision.DexScreenSee.start(c, raw)
        val app = scr?.let { sc.appLabel(c, it.first) }
        val text = when {
            app != null && isFa -> "صفحه: دارم «$app» را می‌خوانم؛ جواب روی جزیره و در اعلان می‌آید."
            app != null -> "Screen: Reading $app — the answer will show on the island and in a notification."
            isFa -> "صفحه: دارم به صفحه نگاه می‌کنم؛ جواب روی جزیره می‌آید."
            else -> "Screen: Looking at your screen — the answer will show on the island."
        }
        return LocalReply(ActionParseResult(text, if (isFa) "صفحه‌ام را ببین" else "Look at my screen"), LocalIntent.SCREEN_THIS, DexOfflinePhrases.ON_SCREEN)
    }

    private fun act(c: Context, raw: String, intent: LocalIntent, fx: ((String) -> Unit)?): LocalReply? {
        val r = PurrsiActionExecutor.tryOfflineSmartOperator(c, raw, fx) ?: return null
        return LocalReply(r, intent, clipFor(intent, r.cleanReply))
    }

    /**
     * Local-first: answer simple, unambiguous commands on the phone (instant, no quota). Null → ask the AI.
     * Must run on the main thread (actions touch the overlay).
     */
    fun quick(c: Context, raw: String, fx: ((String) -> Unit)? = null, allowActions: Boolean = true): LocalReply? {
        if (!PurrsiPreferences.isLocalFirstEnabled(c)) return null
        val intent = classify(raw)
        lockedReply(c, raw, intent)?.let { return it }
        if (intent == LocalIntent.MEMORY_ADD) return answerWave5(c, raw, intent) // any length
        // v14.3.0: reminders / alarms / notes can be long sentences; TRANSLATE is handled by [translateLocal]
        if (intent == LocalIntent.REMINDER || intent == LocalIntent.ALARM || intent == LocalIntent.NOTE) {
            return if (allowActions) answerCommand(c, raw, intent, fx) else null
        }
        if (intent == LocalIntent.TRANSLATE) return null
        if (normalize(raw).split(' ').size > maxWordsFor(raw, intent)) return null
        return when (intent) {
            LocalIntent.NONE, LocalIntent.HELP, LocalIntent.CAPTIONS, LocalIntent.NOTIFS_SMART -> null // smart summary → AI
            LocalIntent.MEMORY_FORGET, LocalIntent.MEMORY_LIST, LocalIntent.NOTIFS, LocalIntent.NOTIFS_PERSON, LocalIntent.BRIEF ->
                answerWave5(c, raw, intent)
            LocalIntent.SCREEN_THIS -> answerScreen(c, raw)
            LocalIntent.TIME, LocalIntent.DATE, LocalIntent.BATTERY, LocalIntent.PRAYER, LocalIntent.QIBLA ->
                answerInfo(c, raw, intent, Long.MAX_VALUE)
            LocalIntent.WEATHER -> answerInfo(c, raw, intent, 2 * 3_600_000L)
            LocalIntent.RATES -> answerInfo(c, raw, intent, 12 * 3_600_000L)
            else -> if (allowActions) act(c, raw, intent, fx) else null
        }
    }

    /**
     * v14.3.3: a phone command the on-phone parser understood exactly (e.g. «آخرین عکس را در تلگرام برای پیام های ذخیره شده بفرست»
     * — 11 words) stays local up to 20 words instead of going to the AI (which turned it into a slower agent run).
     * Free-form agent goals and everything else keep the old 10-word limit.
     */
    fun maxWordsFor(raw: String, intent: LocalIntent): Int {
        if (intent != LocalIntent.PHONE_CONTROL) return 10
        val cmd = runCatching { com.purrsi.feature.control.DexControlIntents.parse(raw)?.cmd }.getOrNull()
        return if (cmd != null && cmd != "AGENT") 20 else 10
    }

    /** Anything the phone can do without internet, or null. Must run on the main thread. */
    fun offlineOrNull(c: Context, raw: String, fx: ((String) -> Unit)? = null, allowActions: Boolean = true): LocalReply? {
        if (raw.isBlank()) return null
        val intent = classify(raw)
        lockedReply(c, raw, intent)?.let { return it }
        val direct = when (intent) {
            LocalIntent.NONE, LocalIntent.HELP, LocalIntent.CAPTIONS, LocalIntent.TRANSLATE -> null
            LocalIntent.REMINDER, LocalIntent.ALARM, LocalIntent.NOTE ->
                if (allowActions) answerCommand(c, raw, intent, fx) ?: act(c, raw, intent, fx) else null
            LocalIntent.MEMORY_ADD, LocalIntent.MEMORY_FORGET, LocalIntent.MEMORY_LIST, LocalIntent.NOTIFS,
            LocalIntent.NOTIFS_SMART, LocalIntent.NOTIFS_PERSON, LocalIntent.BRIEF -> answerWave5(c, raw, intent)
            LocalIntent.SCREEN_THIS -> answerScreen(c, raw)
            LocalIntent.TIME, LocalIntent.DATE, LocalIntent.BATTERY, LocalIntent.PRAYER, LocalIntent.QIBLA,
            LocalIntent.WEATHER, LocalIntent.RATES -> answerInfo(c, raw, intent, Long.MAX_VALUE)
            else -> if (allowActions) act(c, raw, intent, fx) else null
        }
        if (direct != null) return direct
        if (!allowActions) return null
        // the broader (fuzzier) phone operator: routines, notes, reminders, apps, animations…
        return PurrsiActionExecutor.tryOfflineSmartOperator(c, raw, fx)?.let { LocalReply(it, LocalIntent.NONE, DexOfflinePhrases.DONE) }
    }

    fun offlineHelp(c: Context, raw: String): LocalReply {
        val isFa = isFa(c, raw)
        if (raw.isBlank()) return LocalReply(ActionParseResult(DexOfflinePhrases.NOT_HEARD.text(isFa)), LocalIntent.NONE, DexOfflinePhrases.NOT_HEARD)
        val help = if (isFa) {
            DexOfflinePhrases.OFFLINE.fa + " مثلاً بگو: «تایمر ۱۰ دقیقه»، «ساعت چنده؟»، «اذان مغرب کی است؟»، «چراغ‌قوه رو روشن کن» یا «تلگرام رو باز کن»."
        } else {
            DexOfflinePhrases.OFFLINE.en + " Try: \"timer 10 minutes\", \"what time is it\", \"when is Maghrib\", \"flashlight on\" or \"open Telegram\"."
        }
        return LocalReply(ActionParseResult(help, if (isFa) "آفلاین" else "Offline"), LocalIntent.HELP, DexOfflinePhrases.OFFLINE)
    }

    /** No internet (or no AI at all): always returns an answer. Must run on the main thread. */
    fun offline(c: Context, raw: String, fx: ((String) -> Unit)? = null, allowActions: Boolean = true): LocalReply =
        offlineOrNull(c, raw, fx, allowActions) ?: offlineHelp(c, raw)
}
