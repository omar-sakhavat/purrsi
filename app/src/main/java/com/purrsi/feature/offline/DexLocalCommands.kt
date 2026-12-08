package com.purrsi.feature.offline

import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * v14.3.0 — on-phone understanding of four everyday commands that used to need the AI (and its quota):
 *  • alarm      «ساعت ۷ صبح بیدارم کن», «آلارم ۶ و نیم», "wake me up at 6:30"
 *  • reminder   «فردا ساعت ۵ یادم بنداز به مادرم زنگ بزنم», «۲۰ دقیقه دیگه یادم بنداز», "remind me tomorrow at 9 to pay rent"
 *  • note       «یادداشت کن فردا نان بخرم», "take a note: call the bank"
 *  • translate  «این متن را به انگلیسی ترجمه کن: سلام», «صبح بخیر به ترکی چی میشه», "translate good night to Persian"
 * Pure Kotlin (unit-tested); nothing here runs an action.
 */
object DexLocalCommands {

    // ------------------------------------------------------------------ text helpers

    fun asciiDigits(s: String): String = buildString(s.length) {
        for (ch in s) append(
            when (ch) {
                in '۰'..'۹' -> '0' + (ch - '۰')
                in '٠'..'٩' -> '0' + (ch - '٠')
                else -> ch
            }
        )
    }

    /** Lower-case, Persian letters unified, half-spaces → spaces, digits ASCII; punctuation kept. */
    fun prep(raw: String): String = asciiDigits(raw.lowercase())
        .replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک').replace('ۀ', 'ه')
        .replace(Regex("\\s+"), " ").trim()

    private val WORD_NUM = mapOf(
        "یک" to 1, "یه" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5, "شش" to 6, "شیش" to 6, "هفت" to 7,
        "هشت" to 8, "نه" to 9, "ده" to 10, "یازده" to 11, "دوازده" to 12, "پانزده" to 15, "پونزده" to 15,
        "بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50,
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30
    )
    private const val NUM = "(\\d{1,3}|یازده|دوازده|پانزده|پونزده|بیست|سی|چهل|پنجاه|یک|یه|دو|سه|چهار|پنج|شش|شیش|هفت|هشت|نه|ده|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty)"

    fun num(tok: String?): Int? {
        val t = tok?.trim() ?: return null
        return t.toIntOrNull() ?: WORD_NUM[t]
    }

    private fun String.hasAny(vararg w: String) = w.any { contains(it) }

    // ------------------------------------------------------------------ time of day

    enum class Part { NONE, AM, NOON, PM, NIGHT }
    data class Clock(val hour: Int, val minute: Int, val part: Part)

    fun dayPart(t: String): Part = when {
        t.hasAny("بعد از ظهر", "بعدازظهر", "بعد ازظهر", "عصر", "afternoon", "evening", " pm", "p.m") -> Part.PM
        Regex("\\d\\s?pm\\b").containsMatchIn(t) -> Part.PM
        t.hasAny("نیمه شب", "midnight", "امشب", "شب", "tonight", "night") -> Part.NIGHT
        t.hasAny("ظهر", "noon") -> Part.NOON
        t.hasAny("صبح", "بامداد", "morning", " am", "a.m") -> Part.AM
        Regex("\\d\\s?am\\b").containsMatchIn(t) -> Part.AM
        else -> Part.NONE
    }

    private fun minuteWord(s: String?): Int? = when (s?.trim()) {
        null, "" -> null
        "نیم" -> 30
        "ربع" -> 15
        "بیست و پنج" -> 25
        "سی و پنج" -> 35
        "چهل و پنج" -> 45
        "پنجاه و پنج" -> 55
        else -> num(s.trim())
    }

    /** First clock time named in [raw] (12 / 24 h as said; the day part separately). */
    fun parseClock(raw: String): Clock? {
        val t = prep(raw)
        val part = dayPart(t)
        fun ok(h: Int?, m: Int?): Clock? = if (h != null && m != null && h in 0..23 && m in 0..59) Clock(h, m, part) else null
        // 7:30 · 07.30 · ساعت ۷:۳۰
        Regex("(?<![\\d])(\\d{1,2})\\s?[:٫]\\s?(\\d{2})(?![\\d])").find(t)?.let { m ->
            return ok(m.groupValues[1].toIntOrNull(), m.groupValues[2].toIntOrNull())
        }
        // «ساعت ۵ کم ربع» / «یک ربع به ۵» → 4:45
        Regex("ساعت $NUM کم ربع|$NUM کم ربع|یک ربع به $NUM|ربع به $NUM").find(t)?.let { m ->
            val h = m.groupValues.drop(1).firstNotNullOfOrNull { num(it.ifBlank { null }) } ?: return@let
            return ok(if (h == 0) 23 else h - 1, 45)
        }
        // «ساعت ۷», «ساعت ۷ و نیم», «ساعت هفت و ربع», «ساعت ۶ و ۲۰ دقیقه»
        Regex("ساعت $NUM(?: و (نیم|ربع|بیست و پنج|سی و پنج|چهل و پنج|پنجاه و پنج|$NUM)(?: دقیقه)?)?").find(t)?.let { m ->
            val h = num(m.groupValues[1]) ?: return@let
            val mm = minuteWord(m.groupValues[2].ifBlank { null }) ?: 0
            return ok(h, mm)
        }
        // "at 7", "at 7 pm", "7 am", "6pm", "at six thirty"
        Regex("(?:\\bat |^)$NUM(?: (thirty|fifteen|forty five|\\d{2}))?\\s?(am|pm|a\\.m|p\\.m|o'clock)?\\b").find(t)?.let { m ->
            val h = num(m.groupValues[1]) ?: return@let
            val atWord = m.value.trim().startsWith("at ")
            if (!atWord && m.groupValues[3].isBlank()) return@let
            val mm = when (m.groupValues[2]) { "thirty" -> 30; "fifteen" -> 15; "forty five" -> 45; "" -> 0; else -> m.groupValues[2].toIntOrNull() ?: 0 }
            return ok(h, mm)
        }
        Regex("(?<![\\d])$NUM\\s?(am|pm)\\b").find(t)?.let { m -> return ok(num(m.groupValues[1]), 0) }
        // «۶ و نیم صبح» / «هفت و ربع» (no «ساعت»)
        Regex("(?<![\\d])$NUM و (نیم|ربع)").find(t)?.let { m -> return ok(num(m.groupValues[1]), minuteWord(m.groupValues[2])) }
        // «۷ صبح», «۵ عصر», «۹ شب»
        Regex("(?<![\\d])$NUM (صبح|ظهر|عصر|شب|بعد از ظهر|بعدازظهر)").find(t)?.let { m -> return ok(num(m.groupValues[1]), 0) }
        return null
    }

    /** 24-hour hour for what was said. NONE keeps the number (callers decide am / pm). */
    fun hour24(c: Clock): Int = when (c.part) {
        Part.AM -> if (c.hour == 12) 0 else c.hour
        Part.NOON -> if (c.hour in 1..5) c.hour + 12 else c.hour
        Part.PM -> if (c.hour in 1..11) c.hour + 12 else c.hour
        Part.NIGHT -> when (c.hour) { in 6..11 -> c.hour + 12; 12 -> 0; else -> c.hour }
        Part.NONE -> c.hour
    }

    /** 0 today, 1 tomorrow, 2 the day after; null when no day is named. */
    fun dayOffset(raw: String): Int? {
        val t = prep(raw)
        return when {
            t.hasAny("پس فردا", "پسفردا", "پس‌فردا", "day after tomorrow") -> 2
            t.hasAny("فردا", "tomorrow") -> 1
            t.hasAny("امروز", "امشب", "today", "tonight") -> 0
            else -> null
        }
    }

    /** «۲۰ دقیقه دیگه», «نیم ساعت دیگر», «یک ساعت و نیم بعد», "in 15 minutes", "in 2 hours". */
    fun relativeMinutes(raw: String): Int? {
        val t = prep(raw)
        if (t.hasAny("نیم ساعت")) return 30
        if (Regex("(یک |یه )?ربع ساعت").containsMatchIn(t)) return 15
        Regex("$NUM ساعت و نیم").find(t)?.let { m -> num(m.groupValues[1])?.let { return it * 60 + 30 } }
        Regex("$NUM\\s?(دقیقه|min|mins|minute|minutes)").find(t)?.let { m -> num(m.groupValues[1])?.let { return it } }
        Regex("$NUM\\s?(ساعت|hour|hours)\\s?(دیگه|دیگر|بعد|later|from now)").find(t)?.let { m -> num(m.groupValues[1])?.let { return it * 60 } }
        Regex("\\bin $NUM\\s?(hour|hours)\\b").find(t)?.let { m -> num(m.groupValues[1])?.let { return it * 60 } }
        return null
    }

    // ------------------------------------------------------------------ alarm

    private val ALARM_WORDS = listOf("بیدارم کن", "بیدار کن", "بیدارم کنید", "آلارم", "الارم", "زنگ ساعت", "ساعت زنگ دار", "هشدار ساعت",
        "wake me", "alarm")
    private val NEGATE = listOf("خاموش", "حذف", "لغو", "پاک", "کنسل", "بردار", "cancel", "delete", "remove", "turn off", "disable", "stop")
    private val REPEAT = listOf("هر روز", "هر شب", "هر صبح", "هر هفته", "روزانه", "every", "daily", "weekdays")

    data class AlarmSpec(val hour: Int, val minute: Int)

    fun parseAlarm(raw: String): AlarmSpec? {
        val t = prep(raw)
        if (ALARM_WORDS.none { t.contains(it) }) return null
        if (NEGATE.any { t.contains(it) } || REPEAT.any { t.contains(it) }) return null
        if (t.hasAny("آلارم ها", "آلارمها", "alarms", "بعدی", "next alarm")) return null
        val c = parseClock(raw) ?: return null
        return AlarmSpec(hour24(c), c.minute)
    }

    // ------------------------------------------------------------------ reminder

    private val REMIND_WORDS = listOf("یادم بنداز", "یادم بینداز", "یادم بیانداز", "یادم بندازی", "یادآوری کن", "یاد آوری کن",
        "یادآور بذار", "یادآور بگذار", "یادآور تنظیم کن", "یادآوری بذار", "remind me", "set a reminder", "reminder to")

    data class ReminderSpec(val minutes: Int, val title: String, val dayOffset: Int, val hour: Int, val minute: Int)

    fun isReminder(raw: String): Boolean = prep(raw).let { t -> REMIND_WORDS.any { t.contains(it) } }

    /** Null when it is not a reminder or the time can't be worked out safely (the AI then decides). */
    fun parseReminder(raw: String, now: ZonedDateTime): ReminderSpec? {
        val t = prep(raw)
        if (REMIND_WORDS.none { t.contains(it) }) return null
        if (REPEAT.any { t.contains(it) }) return null
        val title = reminderTitle(raw)
        relativeMinutes(raw)?.let { mins ->
            val explicitRel = Regex("(دقیقه|ساعت) ?(دیگه|دیگر|بعد(?! ?از))|\\bin \\d|later|from now").containsMatchIn(t)
            if (parseClock(raw) == null || explicitRel) {
                val m = mins.coerceIn(1, 7 * 24 * 60)
                val at = now.plusMinutes(m.toLong())
                return ReminderSpec(m, title, ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate()).toInt(), at.hour, at.minute)
            }
        }
        val offset = dayOffset(raw)
        val clock = parseClock(raw)
        if (offset == null && clock == null) return null
        val day = now.toLocalDate().plusDays((offset ?: 0).toLong())
        var target: ZonedDateTime = if (clock == null) {
            day.atTime(9, 0).atZone(now.zone)
        } else {
            var h = hour24(clock)
            if (clock.part == Part.NONE && clock.hour in 1..6) h = clock.hour + 12 // «ساعت ۵» for a reminder ≈ 17:00
            day.atTime(h, clock.minute).atZone(now.zone)
        }
        if (offset == null && clock != null && !target.isAfter(now)) {
            target = if (clock.part == Part.NONE && clock.hour in 7..11 && day.atTime(clock.hour + 12, clock.minute).atZone(now.zone).isAfter(now)) {
                day.atTime(clock.hour + 12, clock.minute).atZone(now.zone)
            } else target.plusDays(1)
        }
        if (!target.isAfter(now)) return null
        val mins = Math.ceil(ChronoUnit.SECONDS.between(now, target) / 60.0).toInt()
        if (mins !in 1..7 * 24 * 60) return null
        return ReminderSpec(mins, title, ChronoUnit.DAYS.between(now.toLocalDate(), target.toLocalDate()).toInt(), target.hour, target.minute)
    }

    /** What to remind about, without the trigger and time words. */
    fun reminderTitle(raw: String): String {
        var s = " " + asciiDigits(raw).replace('\u200C', ' ').replace(Regex("\\s+"), " ").trim() + " "
        val cut = listOf(
            "(?i)remind me( to| that| about)?", "(?i)set a reminder( to| for)?", "(?i)reminder to",
            "یادم بیانداز", "یادم بینداز", "یادم بندازی", "یادم بنداز", "یاد ?آوری کن", "یادآوری بذار", "یادآور (بذار|بگذار|تنظیم کن)",
            "(?i)(the )?day after tomorrow", "(?i)tomorrow", "(?i)today", "(?i)tonight",
            "پس ?فردا", "فردا", "امروز", "امشب",
            "ساعت $NUM کم ربع", "ساعت $NUM(?: و (?:نیم|ربع|بیست و پنج|چهل و پنج|$NUM)(?: دقیقه)?)?",
            "\\d{1,2}\\s?[:٫]\\s?\\d{2}", "(?i)\\bat $NUM(?:\\s?(?:am|pm))?", "(?i)\\b$NUM\\s?(?:am|pm)\\b",
            "(?i)\\bin $NUM\\s?(?:minutes?|mins?|hours?)\\b", "$NUM\\s?(?:دقیقه|ساعت)(?: و نیم)? ?(?:دیگه|دیگر|بعد)?", "نیم ساعت (?:دیگه|دیگر|بعد)",
            "بعد از ظهر", "بعدازظهر", "صبح", "ظهر", "عصر", "شب", "(?i)\\b(in the )?(morning|afternoon|evening)\\b"
        )
        cut.forEach { s = s.replace(Regex("(?<=\\s)(?:$it)(?=\\s)"), " ") }
        s = s.replace(Regex("\\s+"), " ").trim().trim('،', ',', ':', '.', '؛', '!', '؟', '?', '-', ' ')
        s = s.replace(Regex("^(که|تا|to|that|about)\\s+"), "").replace(Regex("\\s+(که|to)$"), "").trim()
        return s
    }

    // ------------------------------------------------------------------ note

    /** The note's text, or null. */
    fun parseNote(raw: String): String? {
        val r = raw.replace('\u200C', ' ').replace(Regex("\\s+"), " ").trim()
        val m = Regex("(?i)^(?:لطفا |لطفاً |پرسی )?(?:یه |یک )?(?:یادداشت (?:کن|بنویس|بگیر|بردار)|یادداشت ?:|note ?:|take a note|make a note|add a note|write a note|note down|note that)(?:\\s*[:،,]?\\s*)(?:که |that )?(.+)$")
            .find(r) ?: return null
        val text = m.groupValues[1].trim().trim('«', '»', '"', ' ')
        return text.takeIf { it.length >= 2 }
    }

    // ------------------------------------------------------------------ translate

    private val LANGS: List<Pair<String, List<String>>> = listOf(
        "en" to listOf("انگلیسی", "english"),
        "fa" to listOf("فارسی", "دری", "persian", "farsi", "dari"),
        "ar" to listOf("عربی", "arabic"),
        "tr" to listOf("ترکی استانبولی", "ترکی", "turkish"),
        "ur" to listOf("اردو", "urdu"),
        "ps" to listOf("پشتو", "pashto"),
        "ru" to listOf("روسی", "russian"),
        "de" to listOf("آلمانی", "german"),
        "fr" to listOf("فرانسوی", "فرانسه", "french"),
        "es" to listOf("اسپانیایی", "اسپانیولی", "spanish"),
        "hi" to listOf("هندی", "hindi"),
        "zh" to listOf("چینی", "chinese")
    )
    private val LANG_ALT = LANGS.flatMap { it.second }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private fun langCode(word: String): String? = LANGS.firstOrNull { (_, names) -> names.any { it.equals(word, true) } }?.first

    data class TranslateSpec(val target: String, val text: String)

    fun parseTranslate(raw: String): TranslateSpec? {
        val r = raw.replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک').replace(Regex("\\s+"), " ").trim()
        val l = r.lowercase()
        if (!(l.contains("ترجمه") || l.contains("translate") || l.contains("چی میشه") || l.contains("چی می شه") ||
                l.contains("چه میشود") || l.contains("چه می شود") || l.contains("how do you say") || l.contains("how to say"))) return null
        if (l.contains("زیرنویس") || l.contains("caption") || l.contains("subtitle") || l.contains("مترجم") || l.contains("interpreter")) return null
        // English shapes
        Regex("(?i)^translate (?:this |the )?(?:text |sentence )?(?:to|into) ($LANG_ALT)\\s*[:،,-]?\\s*(.+)$").find(r)?.let { m ->
            return spec(m.groupValues[1], m.groupValues[2])
        }
        Regex("(?i)^translate (.+?) (?:to|into) ($LANG_ALT)\\s*[.!?]?$").find(r)?.let { m -> return spec(m.groupValues[2], m.groupValues[1]) }
        Regex("(?i)^how (?:do (?:you|i) say|to say) (.+?) in ($LANG_ALT)\\s*[.!?]?$").find(r)?.let { m -> return spec(m.groupValues[2], m.groupValues[1]) }
        // Persian with a colon: «این متن را به انگلیسی ترجمه کن: سلام»
        val colon = r.indexOfFirst { it == ':' || it == '：' }
        if (colon in 1 until r.length - 1) {
            val head = r.substring(0, colon)
            Regex("به ($LANG_ALT)").find(head.lowercase())?.let { m -> return spec(m.groupValues[1], r.substring(colon + 1)) }
        }
        // «سلام دوست من رو به انگلیسی ترجمه کن»
        Regex("^(.+?) (?:رو|را) به ($LANG_ALT) ترجمه (?:کن|کنید|بکن)\\s*[.!؟?]?$").find(r)?.let { m -> return spec(m.groupValues[2], m.groupValues[1]) }
        // «به انگلیسی ترجمه کن سلام دوست من» / «ترجمه کن به انگلیسی سلام»
        Regex("^(?:لطفا |لطفاً )?به ($LANG_ALT) ترجمه (?:کن|کنید|بکن)\\s*[:،,]?\\s*(.+)$").find(r)?.let { m -> return spec(m.groupValues[1], m.groupValues[2]) }
        Regex("^(?:لطفا |لطفاً )?ترجمه (?:کن|کنید|بکن) به ($LANG_ALT)\\s*[:،,]?\\s*(.+)$").find(r)?.let { m -> return spec(m.groupValues[1], m.groupValues[2]) }
        // «صبح بخیر به ترکی چی میشه» / «به ترکی چی میشه صبح بخیر»
        Regex("^(.+?) به ($LANG_ALT) (?:چی میشه|چی می شه|چه میشود|چه می شود)\\s*[؟?]?$").find(r)?.let { m -> return spec(m.groupValues[2], m.groupValues[1]) }
        Regex("^به ($LANG_ALT) (?:چی میشه|چی می شه|چه میشود|چه می شود)\\s*[:،,]?\\s*(.+)$").find(r)?.let { m -> return spec(m.groupValues[1], m.groupValues[2]) }
        return null
    }

    private fun spec(langWord: String, text0: String): TranslateSpec? {
        val code = langCode(langWord.trim()) ?: return null
        val text = text0.trim().trim('«', '»', '"', '“', '”', ' ', '؟', '?')
            .replace(Regex("^(?:این (?:متن|جمله|کلمه)(?: رو| را)?|this (?:text|sentence|word)?)\\s*"), "").trim()
        if (text.length < 2) return null
        return TranslateSpec(code, text)
    }
}
