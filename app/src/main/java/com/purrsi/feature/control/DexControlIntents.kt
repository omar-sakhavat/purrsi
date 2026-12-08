package com.purrsi.feature.control

import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.offline.FeatureCmd

/**
 * v14.1 — phone-control phrases the phone understands by itself (offline, no AI):
 *  «برگرد» / «برو صفحه اصلی» / «گوشی رو قفل کن» / «اسکرین‌شات بگیر» → NAV, «روی ارسال بزن» → TAP,
 *  «برو پایین» → SCROLL, «نور صفحه رو کم کن» → BRIGHTNESS, «مزاحم نشوید رو روشن کن» → DND,
 *  «گوشی رو سایلنت کن» → RINGER, «چرخش خودکار خاموش» → ROTATION, «امروز چقدر با گوشی کار کردم» → USAGE,
 *  «به علی زنگ بزن» → CALL, «به مادر پیامک بده که دیر میام» → SMS, «پیامک‌های جدید رو بخون» → READ_SMS,
 *  «برنامهٔ فردام چیه» → CALENDAR, «من کجام» → WHERE.
 * Pure (unit-tested).
 */
object DexControlIntents {

    private fun String.hasAny(vararg w: String) = w.any { contains(it) }

    private fun digitsLatin(s: String): String = buildString {
        s.forEach { ch ->
            append(
                when (ch) {
                    in '۰'..'۹' -> '0' + (ch - '۰')
                    in '٠'..'٩' -> '0' + (ch - '٠')
                    else -> ch
                }
            )
        }
    }

    private val on = arrayOf("روشن", "فعال", "بزن", "بذار", "on", "enable", "start")
    private val off = arrayOf("خاموش", "غیرفعال", "غیر فعال", "بردار", "قطع", "off", "disable", "stop")

    fun parse(raw: String): FeatureCmd? {
        val t = digitsLatin(DexLocalBrain.normalize(raw))
        if (t.isBlank()) return null
        val words = t.split(' ')

        // ---- v14.2: messengers, call control, gallery, calendar write, places, notifications, extras, agent
        DexMoreIntents.parse(t, raw)?.let { return it }

        // ---- calls / sms / calendar / location / usage (checked first: they carry names that could collide)
        callTarget(t)?.let { return FeatureCmd("CALL", it) }
        smsParts(t)?.let { (who, body) -> return FeatureCmd("SMS", "$who|$body") }
        if (t.hasAny("پیامک", "اس ام اس", "sms", "text messages", "my texts") &&
            t.hasAny("بخون", "بخوان", "جدید", "اخیر", "آخر", "read", "new", "latest")
        ) return FeatureCmd("READ_SMS")
        if (t.hasAny("برنامه امروزم", "برنامه امروز من", "برنامه فردام", "برنامه فردای من", "برنامه فردا چی", "تقویمم", "تقویم من", "قرارهای امروز",
                "قرارهای فردا", "قرار امروز", "قرار فردا", "my schedule", "my calendar", "on my calendar", "my meetings")
        ) return FeatureCmd("CALENDAR", if (t.hasAny("فردا", "tomorrow")) "TOMORROW" else "TODAY")
        if (t.hasAny("من کجام", "من کجا هستم", "الان کجام", "الان کجا هستم", "کجا هستم", "موقعیت من", "موقعیتم", "آدرس من کجاست",
                "where am i", "my location", "my current location")
        ) return FeatureCmd("WHERE")
        if (t.hasAny("چقدر با گوشی", "چقد با گوشی", "زمان استفاده", "مدت استفاده", "screen time", "how long did i use", "how much did i use",
                "چقدر اینستا", "چقدر تلگرام", "چقدر یوتیوب", "چقدر واتساپ", "چقدر تیک تاک") ||
            (t.hasAny("چقدر", "چقد", "how long") && t.hasAny("استفاده کردم", "وقت گذاشتم", "used my phone", "on my phone"))
        ) return FeatureCmd("USAGE", usageApp(t))

        // ---- settings
        if (t.hasAny("نور صفحه", "روشنایی", "brightness")) {
            val n = Regex("(\\d{1,3})").find(t)?.groupValues?.get(1)?.toIntOrNull()
            val p = when {
                t.hasAny("خودکار", "اتوماتیک", "auto") -> "AUTO"
                n != null -> n.coerceIn(0, 100).toString()
                t.hasAny("کامل", "حداکثر", "ماکزیمم", "max", "full") -> "MAX"
                t.hasAny("حداقل", "مینیمم", "min") -> "MIN"
                t.hasAny("کم", "پایین", "تاریک", "lower", "down", "dim", "less") -> "DOWN"
                t.hasAny("زیاد", "بیشتر", "بالا", "روشن تر", "higher", "up", "more", "bright") -> "UP"
                else -> null
            }
            if (p != null) return FeatureCmd("BRIGHTNESS", p)
        }
        if (t.hasAny("چرخش خودکار", "چرخش صفحه", "auto rotate", "autorotate", "rotation")) {
            if (t.hasAny(*off)) return FeatureCmd("ROTATION", "OFF")
            if (t.hasAny(*on)) return FeatureCmd("ROTATION", "ON")
        }
        if (t.hasAny("مزاحم نشوید", "مزاحم نشو", "do not disturb", "dnd")) {
            return FeatureCmd("DND", if (t.hasAny(*off)) "OFF" else "ON")
        }
        if (t.hasAny("سایلنت", "حالت بی صدا", "silent mode", "silence the phone", "mute the phone", "گوشی رو بی صدا", "گوشی را بی صدا")) {
            return FeatureCmd("RINGER", if (t.hasAny("دربیار", "در بیار", "خارج", "برگردون", "off", "unmute")) "NORMAL" else "SILENT")
        }
        if (t.hasAny("ویبره", "لرزش", "vibrate mode", "vibration mode")) return FeatureCmd("RINGER", if (t.hasAny(*off)) "NORMAL" else "VIBRATE")
        if (t.hasAny("زنگ گوشی رو روشن", "صدای زنگ رو روشن", "حالت عادی زنگ", "ring mode", "normal mode")) return FeatureCmd("RINGER", "NORMAL")
        if (t.hasAny("صدای زنگ", "صدای تماس", "ring volume", "ringer volume")) {
            if (t.hasAny("کم", "پایین", "down", "lower")) return FeatureCmd("RING_VOLUME", "DOWN")
            if (t.hasAny("زیاد", "بلند", "بالا", "up", "louder")) return FeatureCmd("RING_VOLUME", "UP")
        }
        val switchWord = t.hasAny(*on) || t.hasAny(*off) || t.hasAny("باز کن", "open", "وصل", "connect")
        if (switchWord && t.hasAny("وای فای", "وایفای", "wifi", "wi fi")) return FeatureCmd("PANEL", "WIFI")
        if (switchWord && t.hasAny("بلوتوث", "bluetooth")) return FeatureCmd("PANEL", "BLUETOOTH")
        if (switchWord && t.hasAny("دیتا", "اینترنت گوشی", "داده همراه", "mobile data")) return FeatureCmd("PANEL", "INTERNET")

        // ---- global navigation (accessibility)
        if (t.hasAny("اسکرین شات", "اسکرینشات", "عکس از صفحه", "از صفحه عکس", "screenshot", "screen shot")) return FeatureCmd("NAV", "SCREENSHOT")
        if (t.hasAny("قفل کن", "قفلش کن", "lock the phone", "lock my phone", "lock screen now") && !t.hasAny("باز کن")) return FeatureCmd("NAV", "LOCK")
        if (t.hasAny("برنامه های اخیر", "اپ های اخیر", "برنامه های باز", "اپ های باز", "recent apps", "recents")) return FeatureCmd("NAV", "RECENTS")
        if (t.hasAny("تنظیمات سریع", "quick settings")) return FeatureCmd("NAV", "QUICK_SETTINGS")
        if (t.hasAny("نوار اعلان", "اعلان ها رو باز", "اعلان ها را باز", "اعلانها رو باز", "open notifications", "notification shade", "pull down notifications"))
            return FeatureCmd("NAV", "NOTIFICATIONS")
        if (t.hasAny("منوی پاور", "منوی خاموش", "power menu")) return FeatureCmd("NAV", "POWER")
        if (t.hasAny("صفحه اصلی", "برو خونه", "برو خانه", "برگرد خونه", "go home", "home screen", "go to home")) return FeatureCmd("NAV", "HOME")
        if (words.size <= 4 && t.hasAny("برگرد", "برو عقب", "دکمه برگشت", "بزن برگشت", "go back", "press back", "back button")) return FeatureCmd("NAV", "BACK")
        if (words.size <= 5) {
            if (t.hasAny("اسکرول", "scroll", "برو پایین", "بیا پایین", "برو بالا", "بیا بالا")) {
                return FeatureCmd("SCROLL", if (t.hasAny("بالا", "up")) "UP" else "DOWN")
            }
        }
        tapTarget(t)?.let { return FeatureCmd("TAP", it) }
        typeText(raw.trim())?.let { return FeatureCmd("TYPE", it) }
        return null
    }

    // ------------------------------------------------------------------ pieces

    /** «به علی زنگ بزن» / «زنگ بزن به مامان» / «با رضا تماس بگیر» / «call mom». */
    fun callTarget(t: String): String? {
        Regex("^(?:پرسی )?به (.{1,30}?) (?:زنگ بزن|زنگ بزنی|زنگ بگیر|تماس بگیر)(?=\\s|$)").find(t)?.let { return it.groupValues[1].trim() }
        Regex("(?:زنگ بزن|تماس بگیر) (?:به|با) (.{1,30})$").find(t)?.let { return it.groupValues[1].trim() }
        Regex("^(?:پرسی )?با (.{1,30}?) تماس بگیر(?=\\s|$)").find(t)?.let { return it.groupValues[1].trim() }
        Regex("^(?:purrsi )?call (.{1,30})$").find(t)?.let { m ->
            val w = m.groupValues[1].trim()
            if (w !in setOf("me", "it", "back") && !w.contains("volume") && !w.contains("setting")) return w.removePrefix("to ").trim()
        }
        return null
    }

    /** «به مادر پیامک بده که دیر میام» / «پیامک بده به علی بگو …» / «text mom saying …» → (who, body). */
    fun smsParts(t: String): Pair<String, String>? {
        val verbs = "(?:پیامک|پیام|اس ام اس|اس‌ام‌اس)\\s*(?:بده|بزن|بفرست|بنویس)"
        Regex("^(?:پرسی )?به (.{1,30}?) $verbs(?: که| بگو| بنویس)?\\s*(.*)$").find(t)?.let {
            return it.groupValues[1].trim() to it.groupValues[2].trim()
        }
        Regex("^(?:پرسی )?$verbs به (.{1,30}?)(?: که| بگو| بنویس)\\s*(.*)$").find(t)?.let {
            return it.groupValues[1].trim() to it.groupValues[2].trim()
        }
        Regex("^(?:purrsi )?(?:text|sms|message) (.{1,30}?)(?: saying| that|:)\\s*(.*)$").find(t)?.let {
            return it.groupValues[1].trim() to it.groupValues[2].trim()
        }
        return null
    }

    private val usageApps = listOf(
        "اینستاگرام" to "instagram", "اینستا" to "instagram", "تلگرام" to "telegram", "یوتیوب" to "youtube", "واتساپ" to "whatsapp",
        "تیک تاک" to "tiktok", "کروم" to "chrome", "روبیکا" to "rubika", "ایتا" to "eitaa"
    )

    private fun usageApp(t: String): String {
        usageApps.firstOrNull { t.contains(it.first) }?.let { return it.second }
        listOf("instagram", "telegram", "youtube", "whatsapp", "tiktok", "chrome").firstOrNull { t.contains(it) }?.let { return it }
        return ""
    }

    /** «روی ارسال بزن» / «بزن روی تنظیمات» / «روی دکمه ok کلیک کن» / «tap send». */
    fun tapTarget(t: String): String? {
        Regex("^(?:پرسی )?روی (?:دکمه )?(.{1,30}?) (?:بزن|کلیک کن|ضربه بزن|تپ کن)$").find(t)?.let { return it.groupValues[1].trim() }
        Regex("^(?:پرسی )?(?:بزن|کلیک کن) روی (?:دکمه )?(.{1,30})$").find(t)?.let { return it.groupValues[1].trim() }
        Regex("^(?:purrsi )?(?:tap|click|press)(?: on)?(?: the)? (.{1,30}?)(?: button)?$").find(t)?.let { m ->
            val w = m.groupValues[1].trim()
            if (w !in setOf("back", "home")) return w
        }
        return null
    }

    /** «بنویس سلام خوبی» / «تایپ کن …» / «type hello» — only these explicit verbs at the start. */
    fun typeText(raw: String): String? {
        val m = Regex("^(?:پرسی[،, ]+)?(?:تایپ کن|اینو تایپ کن|این رو تایپ کن|type)[:،, ]+(.{1,500})$", RegexOption.IGNORE_CASE).find(raw.trim()) ?: return null
        return m.groupValues[1].trim().ifBlank { null }
    }

    // ------------------------------------------------------------------ matching

    private fun norm(s: String) = DexLocalBrain.normalize(s).replace(" ", "")

    /** Picks the on-screen label that best matches the spoken [query] (exact > starts-with > contains > fuzzy). */
    fun bestLabel(query: String, labels: List<String>): String? {
        val q = norm(query)
        if (q.isEmpty()) return null
        var best: String? = null
        var score = 0
        for (l in labels) {
            val n = norm(l)
            if (n.isEmpty()) continue
            val s = when {
                n == q -> 100
                n.startsWith(q) || q.startsWith(n) && n.length >= 3 -> 80 - (n.length - q.length).coerceIn(0, 30)
                n.contains(q) -> 60 - (n.length - q.length).coerceIn(0, 40) / 2
                else -> {
                    val d = levenshtein(n.take(40), q.take(40))
                    val sim = 100 - d * 100 / maxOf(n.length, q.length)
                    if (sim >= 70) sim - 30 else 0
                }
            }
            if (s > score) { score = s; best = l }
        }
        return if (score >= 30) best else null
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    /** Picks the contact whose name best matches what the user said (handles «مامان»/«مادر» etc.). */
    fun bestContact(spoken: String, names: List<String>): String? {
        val aliases = mapOf(
            "مامان" to listOf("مامان", "مادر", "mom", "mother", "مادرجان"),
            "مادر" to listOf("مادر", "مامان", "mom", "mother"),
            "بابا" to listOf("بابا", "پدر", "dad", "father"),
            "پدر" to listOf("پدر", "بابا", "dad", "father"),
            "mom" to listOf("mom", "mother", "مامان", "مادر"),
            "dad" to listOf("dad", "father", "بابا", "پدر")
        )
        val s = DexLocalBrain.normalize(spoken)
        val tries = aliases[s] ?: listOf(s)
        for (t in tries) bestLabel(t, names)?.let { return it }
        return null
    }
}
