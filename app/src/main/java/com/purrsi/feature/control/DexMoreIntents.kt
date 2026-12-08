package com.purrsi.feature.control

import com.purrsi.feature.offline.FeatureCmd
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * v14.2 — «دسترسی‌های بیشتر»: the new phrases the phone understands by itself (offline, no AI). Pure, unit-tested.
 * [t] is already normalized (DexLocalBrain.normalize) with Latin digits; [now] only matters for dates / «تا شب».
 *
 *  messengers  «به علی در تلگرام بنویس دارم میام» → REPLY(telegram|علی|دارم میام), «پیام‌های تلگرام رو بخون» → READ_MSGS
 *  calls       «جواب بده» / «رد کن» / «قطع کن» → CALL_CTRL, «کی بهم زنگ زد؟» → CALL_LOG, «شمارهٔ علی چنده؟» → CONTACT_NUM,
 *              «این شماره رو به اسم رضا ذخیره کن» → CONTACT_SAVE
 *  gallery     «آخرین عکسم رو ببین» → LAST_PHOTO, «عکس‌های دیروز» → PHOTOS, «اسکرین‌شات آخر رو بفرست برای علی» → SHARE
 *  calendar    «فردا ساعت ۵ جلسه بذار» → EVENT_ADD(title|yyyy-MM-dd|HH:mm|minutes)
 *  sensors     «امروز چند قدم راه رفتم؟» → STEPS, «وقتی رسیدم خونه یادم بنداز نان بخرم» → GEO_REMIND, «اینجا رو خونه ذخیره کن» → PLACE_SAVE
 *  extras      NOTIF (clear / mute / unmute), DRIVE, BATTERY, STORAGE, DATA, CLIP, DOWNLOADS, ALARMS, CAMERA
 *  agent       «برو تو تنظیمات و حالت هواپیما رو روشن کن» → AGENT(the whole sentence)
 */
object DexMoreIntents {

    private fun String.hasAny(vararg w: String) = w.any { contains(it) }

    // ------------------------------------------------------------------ messenger apps

    /** key → spoken names (normalized). */
    val APPS: List<Pair<String, List<String>>> = listOf(
        "telegram" to listOf("تلگرام", "telegram"),
        "whatsapp" to listOf("واتساپ", "واتس اپ", "واتسآپ", "whatsapp"),
        "instagram" to listOf("اینستاگرام", "اینستا", "دایرکت", "instagram"),
        "rubika" to listOf("روبیکا", "rubika"),
        "eitaa" to listOf("ایتا", "eitaa"),
        "bale" to listOf("bale"),
        "signal" to listOf("سیگنال", "signal"),
        "messenger" to listOf("مسنجر", "messenger"),
        "imo" to listOf("ایمو", "imo"),
        "soroush" to listOf("سروش", "soroush")
    )

    /** Packages for each messenger key (also used by the executor). */
    val APP_PACKAGES: Map<String, List<String>> = mapOf(
        "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta", "org.thunderdog.challegram", "org.telegram.plus", "ir.ilmili.telegraph"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "rubika" to listOf("ir.resaneh1.iptv"),
        "eitaa" to listOf("ir.eitaa.messenger"),
        "bale" to listOf("ir.nasim"),
        "signal" to listOf("org.thoughtcrime.securesms"),
        "messenger" to listOf("com.facebook.orca"),
        "imo" to listOf("com.imo.android.imoim"),
        "soroush" to listOf("mobi.mmdt.ottplus")
    )

    private val appAlt: String = APPS.flatMap { it.second }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + "|بله"

    /** The messenger key named in [t] ("" when none). «بله» only counts after «در / تو». */
    fun appIn(t: String): String {
        if (Regex("(?:^| )(?:در|تو|توی) بله(?: |$)").containsMatchIn(t)) return "bale"
        for ((k, names) in APPS) if (names.any { Regex("(?:^| )${Regex.escape(it)}(?:م)?(?: |$)").containsMatchIn(t) }) return k
        return ""
    }

    private fun appKey(spoken: String): String = if (spoken == "بله") "bale" else APPS.firstOrNull { spoken in it.second }?.first.orEmpty()

    // ------------------------------------------------------------------ entry

    fun parse(t: String, raw: String, now: LocalDateTime = LocalDateTime.now()): FeatureCmd? {
        if (t.isBlank()) return null
        shareText(t)?.let { return it }
        reply(t)?.let { return it }
        callCtrl(t)?.let { return FeatureCmd("CALL_CTRL", it) }
        geo(t)?.let { return it }
        placeSave(t)?.let { return FeatureCmd("PLACE_SAVE", it) }
        if (t.hasAny("یادآورهای مکانی", "یادآور های مکانی", "یادآور مکانی", "یادآورهای مکان", "location reminders", "location reminder")) {
            return FeatureCmd("GEO", if (t.hasAny("پاک", "حذف", "لغو", "کنسل", "clear", "delete", "remove", "cancel")) "CLEAR" else "LIST")
        }
        share(t)?.let { return it }
        contactSave(t)?.let { return FeatureCmd("CONTACT_SAVE", it) }
        callLog(t)?.let { return FeatureCmd("CALL_LOG", it) }
        contactNumber(t)?.let { return FeatureCmd("CONTACT_NUM", it) }
        readMsgs(t)?.let { return FeatureCmd("READ_MSGS", it) }
        lastPhoto(t)?.let { return FeatureCmd("LAST_PHOTO", raw.trim().take(200)) }
        photos(t)?.let { return FeatureCmd("PHOTOS", it) }
        eventAdd(t, now)?.let { return FeatureCmd("EVENT_ADD", it) }
        notif(t, now)?.let { return FeatureCmd("NOTIF", it) }
        drive(t)?.let { return FeatureCmd("DRIVE", it) }
        if (t.hasAny("چند قدم", "قدم راه رفتم", "قدم رفتم", "تعداد قدم", "قدم هام", "قدمهام", "گام شمار", "گامشمار", "گام هام",
                "پیاده روی کردم", "how many steps", "step count", "my steps", "steps today", "steps did i")
        ) return FeatureCmd("STEPS")
        if (t.hasAny("وضعیت باتری", "سلامت باتری", "دمای باتری", "باتری کی پر", "کی پر میشه", "کی پر می شه", "کی شارژ میشه", "تا پر شدن",
                "battery status", "battery health", "battery temperature", "when will the battery", "until full", "time to full", "battery be full")
        ) return FeatureCmd("BATTERY")
        if (t.hasAny("حافظه گوشی", "فضای خالی", "فضای گوشی", "حافظه خالی", "حافظه داخلی", "حافظه ی گوشی", "storage", "free space", "phone memory") &&
            t.hasAny("چقدر", "چقد", "چند", "خالی", "پر ", "پره", "how much", "left", "free", "status", "وضعیت")
        ) return FeatureCmd("STORAGE")
        if (t.hasAny("چقدر جا دارم", "چقد جا دارم", "چقدر جا مونده", "چقدر جا مانده", "جای خالی گوشی", "گوشی چقدر جا داره", "گوشیم چقدر جا داره",
                "how much space", "space left on", "space do i have")
        ) return FeatureCmd("STORAGE")
        if (t.hasAny("مصرف اینترنت", "اینترنت مصرف", "حجم مصرفی", "مصرف دیتا", "دیتا مصرف", "مصرف داده", "data usage", "data did i use",
                "mobile data used", "how much data")
        ) return FeatureCmd("DATA")
        clip(t)?.let { return FeatureCmd("CLIP", it) }
        downloads(t)?.let { return FeatureCmd("DOWNLOADS", it) }
        alarms(t)?.let { return FeatureCmd("ALARMS", it) }
        camera(t)?.let { return FeatureCmd("CAMERA", it) }
        if (agent(t)) return FeatureCmd("AGENT", raw.trim().take(300))
        return null
    }

    // ------------------------------------------------------------------ messengers

    private const val SAY = "(?:بگو|بنویس|پیام بده|پیام بفرست|پیام بزن|پیام بنویس|جواب بده|بفرست)"

    /** «به علی در تلگرام بنویس …», «تو واتساپ به مامان بگو …», «جواب علی رو بده بگو …», "tell Ali on Telegram …". */
    fun reply(t: String): FeatureCmd? {
        fun mk(app: String, who: String, body: String): FeatureCmd? {
            val w = who.trim().removeSuffix(" رو").removeSuffix(" را").trim()
            if (w.isBlank() || w.split(' ').size > 4) return null
            return FeatureCmd("REPLY", "$app|$w|${body.trim().removePrefix("که ").trim()}")
        }
        // v14.2.7 — «تو پیام‌های ذخیره‌شدهٔ تلگرام بنویس …» / "save … to my Telegram saved messages"
        Regex("^(?:پرسی )?(?:(?:در|تو|توی|داخل|به|برای) )?(?:پیام های ذخیره شده|پیامهای ذخیره شده|پیام ذخیره شده|سیو مسیج)(?: ?ی| ام| م)?(?: (?:در |تو |توی )?(?:تلگرام|تلگرامم))? $SAY(?: که)?(?: (.*))?$").find(t)?.let {
            return mk("telegram", "پیام های ذخیره شده", it.groupValues[1])
        }
        Regex("^(?:purrsi )?(?:send|write|post|save|put) (.+?) (?:to|in|into) (?:my )?(?:telegram )?saved messages(?: on telegram| in telegram)?$").find(t)?.let {
            return mk("telegram", "saved messages", it.groupValues[1])
        }
        Regex("^(?:پرسی )?(?:در|تو|توی|داخل) ($appAlt) (?:به|برای) (.{1,30}?) $SAY(?: که)?(?: (.*))?$").find(t)?.let {
            return mk(appKey(it.groupValues[1]), it.groupValues[2], it.groupValues[3])
        }
        Regex("^(?:پرسی )?(?:به|برای) (.{1,30}?) (?:در|تو|توی) ($appAlt) $SAY(?: که)?(?: (.*))?$").find(t)?.let {
            return mk(appKey(it.groupValues[2]), it.groupValues[1], it.groupValues[3])
        }
        Regex("^(?:پرسی )?جواب (.{1,30}?) (?:رو|را) (?:(?:در|تو|توی) ($appAlt) )?بده(?: بگو| که| بنویس)? (.+)$").find(t)?.let {
            return mk(appKey(it.groupValues[2]), it.groupValues[1], it.groupValues[3])
        }
        Regex("^(?:purrsi )?(?:reply to|tell|message|text) (.{1,30}?) (?:on|in|via) ($appAlt)(?: saying| that|:)? (.+)$").find(t)?.let {
            return mk(appKey(it.groupValues[2]), it.groupValues[1], it.groupValues[3])
        }
        Regex("^(?:purrsi )?send (.{1,30}?) an? ($appAlt) message(?: saying| that|:)? (.+)$").find(t)?.let {
            return mk(appKey(it.groupValues[2]), it.groupValues[1], it.groupValues[3])
        }
        Regex("^(?:purrsi )?reply to (.{1,30}?)(?: saying| that|:) (.+)$").find(t)?.let { return mk("", it.groupValues[1], it.groupValues[2]) }
        return null
    }

    /** «پیام‌های تلگرام رو بخون», «تو واتساپ چه پیامی دارم؟», "read my WhatsApp messages". */
    fun readMsgs(t: String): String? {
        if (t.contains("پیامک") || t.contains("sms")) return null
        val app = appIn(t)
        val msgWord = t.hasAny("پیام", "message", "chat", "چت")
        val readWord = t.hasAny("بخون", "بخوان", "چی", "چه", "جدید", "نخونده", "نخوانده", "کی پیام", "read", "new", "unread", "any", "what")
        if (app.isNotEmpty() && msgWord && readWord) return app
        if (t.hasAny("پیام رسان ها", "پیامرسان ها", "پیام رسانها", "messenger apps", "my chats") && readWord) return ""
        return null
    }

    // ------------------------------------------------------------------ calls & contacts

    fun callCtrl(t: String): String? {
        if (Regex("^(?:پرسی )?(?:(?:تماس|گوشی|تلفن)(?: رو| را)? )?جواب(?:ش)? بده$").matches(t) ||
            Regex("^(?:purrsi )?(?:answer|pick up|accept)(?: the| it| this)?(?: call| phone)?$").matches(t)
        ) return "ANSWER"
        if (Regex("^(?:پرسی )?(?:(?:این )?(?:تماس|گوشی)(?: رو| را)? )?(?:رد کن|ردش کن)$").matches(t) ||
            Regex("^(?:purrsi )?(?:decline|reject)(?: the| this| it)?(?: call)?$").matches(t)
        ) return "REJECT"
        if (Regex("^(?:پرسی )?(?:(?:تماس|گوشی|تلفن)(?: رو| را)? قطع کن|قطعش کن)$").matches(t) ||
            Regex("^(?:purrsi )?(?:hang up|end the call|end call|end this call)$").matches(t)
        ) return "END"
        return null
    }

    fun callLog(t: String): String? {
        if (!t.hasAny("کی بهم زنگ زد", "کی به من زنگ زد", "کی زنگ زده", "کی زنگ زد", "کیا زنگ زدن", "تماس های بی پاسخ", "تماس بی پاسخ",
                "تماس های از دست رفته", "تماس از دست رفته", "میسکال", "missed call", "who called", "recent calls", "call log", "call history",
                "تماس های اخیر", "آخرین تماس", "تماس های امروز")
        ) return null
        return if (t.hasAny("بی پاسخ", "از دست رفته", "میسکال", "missed", "جواب ندادم")) "MISSED" else "RECENT"
    }

    fun contactNumber(t: String): String? {
        Regex("^(?:پرسی )?شماره(?: ی)?(?: تلفن| موبایل| تماس| گوشی)?(?: ی)? (.{1,25}?) (?:چنده|چند است|چند هست|چیه|چی هست|چی بود|رو بگو|را بگو|رو بده|رو بخون|رو پیدا کن|را پیدا کن)$")
            .find(t)?.let { return it.groupValues[1].trim().takeIf { w -> w !in setOf("من", "این", "اون") } }
        Regex("^(?:purrsi )?(?:what s|what's|whats|what is|tell me|find|give me) (.{1,25}?)(?:'s|s)? (?:phone |mobile |cell )?number$").find(t)
            ?.let { return it.groupValues[1].trim().removeSuffix("'").takeIf { w -> w !in setOf("my", "this", "the") } }
        return null
    }

    /** → "name|number" (either may be empty: no number = the last unknown caller). */
    fun contactSave(t: String): String? {
        val saveWord = t.hasAny("ذخیره کن", "ذخیره ش کن", "سیو کن", "ثبت کن", "save", "add contact", "add a contact", "new contact", "مخاطب جدید")
        val numberWord = t.hasAny("شماره", "مخاطب", "number", "contact")
        if (!saveWord || !numberWord) return null
        val number = Regex("(\\+?\\d[\\d ]{5,16}\\d)").find(t)?.groupValues?.get(1)?.replace(" ", "").orEmpty()
        val name = Regex("(?:به اسم|به نام|با اسم|با نام|بعنوان|به عنوان) (.{1,30}?)(?: ذخیره| سیو| ثبت|$)").find(t)?.groupValues?.get(1)
            ?: Regex("(?:as|named|called) (.{1,30}?)(?: please)?$").find(t)?.groupValues?.get(1)
        return "${name?.trim()?.replace(Regex("\\d"), "")?.trim().orEmpty()}|$number"
    }

    // ------------------------------------------------------------------ gallery

    private val sendWords = arrayOf("بفرست", "ارسال کن", "شیر کن", "share", "send")

    /** → "SCREENSHOT|app|who" or "PHOTO|app|who". */
    fun share(t: String): FeatureCmd? {
        if (!t.hasAny(*sendWords)) return null
        val shot = t.hasAny("اسکرین شات", "اسکرینشات", "اسکرین", "screenshot", "screen shot")
        val photo = t.hasAny("عکس", "photo", "picture", "pic")
        if (!shot && !photo) return null
        if (!isLatestMedia(t, shot)) return null
        val who = Regex("(?:برای|به) (.{1,25}?)(?: (?:در|تو|توی) (?:$appAlt))?(?: بفرست| ارسال کن| شیر کن|$)").find(t)?.groupValues?.get(1)
            ?.takeIf { it !in setOf("من", "خودم") && !it.contains("آخر") }
            ?: Regex("(?:send|share)(?: my| the)?(?: last| latest| newest)? (?:screenshot|photo|picture|pic) (?:to|with) (.{1,25}?)(?: on| via| in|$)").find(t)?.groupValues?.get(1)
            ?: ""
        return FeatureCmd("SHARE", "${if (shot) "SCREENSHOT" else "PHOTO"}|${appIn(t)}|${who.trim()}")
    }

    /**
     * v14.3.5 — which photo? «آخرین / همین / این عکس» as before, plus «عکسو / اسکرین‌شات رو / عکسی که (الان) گرفتم /
     * تازه‌ترین عکس», "the screenshot", "the photo I just took". A screenshot with no other words is the last one
     * («اسکرین‌شات رو برای علی بفرست»); a plain «یه عکس از گربه بفرست» is not (that's a search → the agent / AI).
     */
    fun isLatestMedia(t: String, shot: Boolean): Boolean {
        if (t.hasAny("آخر", "آخرین", "اخرین", "last", "latest", "recent", "newest", "همین", "این", "تازه ترین", "جدیدترین", "جدید ترین")) return true
        if (t.hasAny("که گرفتم", "که الان گرفتم", "که الان گرفتم", "که همین الان", "که تازه گرفتم", "just took", "i took", "just taken")) return true
        if (Regex("(?:عکسو|عکس رو|عکس را|اسکرین شاتو|اسکرینشاتو|اسکرین شات رو|اسکرین شات را|اسکرینشات رو|اسکرینشات را|اسکرینو|اسکرین رو)(?: |$)").containsMatchIn(t)) return true
        if (Regex("(?:^| )(?:the|my) (?:screenshot|photo|picture|pic)(?: |$)").containsMatchIn(t)) return true
        if (shot && !t.hasAny("بگیر", "take", "از ", "of ", "های", "ها ", "screenshots")) return true
        return false
    }

    // v14.3.4 (Siri-style "send this to …"): «اینو / این جوابو / همینو برای علی بفرست», "send this to Ali on Telegram"
    private val faThis = Regex("(?:^| )(?:اینو|همینو|اینها رو|این جواب(?:و| رو| را)?|همین جواب(?:و| رو| را)?|جوابتو|جوابت رو|جواب(?:و| رو| را)|" +
        "این پاسخ(?:و| رو| را)?|پاسخ(?:و| رو| را)|این متن(?:و| رو| را)?|این حرفو|این حرف رو|" +
        "(?:این|همین) (?:صفحه|مقاله|پست|خبر|نوشته)(?:و| رو| را)?|متن (?:این )?صفحه(?: رو| را)?)(?: |$)")
    private val enThis = Regex("(?:^| )(?:send|share|forward) (?:this|that|it|your (?:answer|reply)|the (?:answer|reply)|this (?:answer|reply|text|page|screen|article))(?: to| with|$)")
    private val screenThis = Regex("(?:(?:این|همین) (?:صفحه|مقاله|پست|خبر|نوشته)|متن (?:این )?صفحه|this (?:page|screen|article))")

    /** → "TEXT|app|who": share Purrsi's last reply. */
    fun shareText(t: String): FeatureCmd? {
        if (!t.hasAny(*sendWords, "forward", "فوروارد")) return null
        if (t.hasAny("اسکرین شات", "اسکرینشات", "screenshot", "screen shot", "عکس", "photo", "picture", "pic", "فایل", "file", "ویدیو", "video")) return null
        if (!faThis.containsMatchIn(t) && !enThis.containsMatchIn(t)) return null
        val who = Regex("(?:برای|به) (.{1,25}?)(?: (?:در|تو|توی) (?:$appAlt))?(?: بفرست| ارسال کن| شیر کن| فوروارد کن|$)").find(t)?.groupValues?.get(1)
            ?.takeIf { it !in setOf("من", "خودم") }
            ?: Regex("(?:to|with) (.{1,25}?)(?: on| via| in|$)").find(t)?.groupValues?.get(1)
            ?: ""
        val w = who.trim().removeSuffix(" رو").removeSuffix(" را").trim()
        val self = t.hasAny("برای خودم", "به خودم", "پیام های ذخیره", "پیامهای ذخیره", "saved messages", "to myself", "to me")
        val scr = if (screenThis.containsMatchIn(t)) "|SCREEN" else ""
        return FeatureCmd("SHARE", "TEXT|${appIn(t)}|${if (self && w.isBlank()) "خودم" else w}$scr")
    }

    fun lastPhoto(t: String): Boolean? {
        if (t.hasAny(*sendWords) || t.hasAny("اسکرین شات", "screenshot")) return null
        if (!t.hasAny("آخرین عکس", "عکس آخر", "آخرین تصویر", "last photo", "last picture", "latest photo", "latest picture", "last pic")) return null
        return if (t.hasAny("ببین", "نگاه", "توضیح", "چیه", "چی هست", "چیه", "بگو", "نشون", "describe", "look", "what", "show", "tell")) true else null
    }

    fun photos(t: String): String? {
        if (!t.hasAny("عکس های", "عکسهای", "عکس هایی", "چند تا عکس", "چند عکس", "عکسای", "photos", "pictures")) return null
        return when {
            t.hasAny("دیروز", "yesterday") -> "YESTERDAY"
            t.hasAny("این هفته", "هفته", "this week", "week") -> "WEEK"
            t.hasAny("امروز", "today", "گرفتم", "taken", "took") -> "TODAY"
            else -> null
        }
    }

    // ------------------------------------------------------------------ calendar (write)

    private val faDays = listOf(
        "سه شنبه" to DayOfWeek.TUESDAY, "چهارشنبه" to DayOfWeek.WEDNESDAY, "چهار شنبه" to DayOfWeek.WEDNESDAY,
        "پنجشنبه" to DayOfWeek.THURSDAY, "پنج شنبه" to DayOfWeek.THURSDAY, "یکشنبه" to DayOfWeek.SUNDAY, "یک شنبه" to DayOfWeek.SUNDAY,
        "دوشنبه" to DayOfWeek.MONDAY, "دو شنبه" to DayOfWeek.MONDAY, "جمعه" to DayOfWeek.FRIDAY, "شنبه" to DayOfWeek.SATURDAY
    )
    private val enDays = DayOfWeek.entries.map { it.name.lowercase() to it }

    /** → "title|yyyy-MM-dd|HH:mm (or empty = all day)|minutes". */
    fun eventAdd(t: String, now: LocalDateTime): String? {
        if (t.hasAny("یادم بنداز", "یادم بینداز", "remind me", "زنگ بذار", "زنگ بزار", "آلارم", "alarm", "تایمر", "timer")) return null
        val addVerb = "(?:اضافه کن|بذار|بزار|ثبت کن|بنویس|تنظیم کن|بساز)"
        val cal = t.hasAny("تقویم", "calendar") && (Regex(addVerb).containsMatchIn(t) || t.hasAny("add", "put", "save", "schedule", "create"))
        val fa = Regex("(?:جلسه|قرار|رویداد|ملاقات|وقت دکتر|نوبت دکتر|نوبت|کلاس|مهمونی|مهمانی|تولد)(?: .{0,30})? $addVerb").containsMatchIn(t)
        val en = Regex("(?:add|schedule|create|set up|book)(?: a| an| my)? (?:meeting|event|appointment|class|party)").containsMatchIn(t)
        if (!cal && !fa && !en) return null
        val date = dateIn(t, now)
        val time = timeIn(t)
        val minutes = Regex("(?:به مدت|مدت) (\\d{1,3}) (ساعت|دقیقه)").find(t)?.let { m -> m.groupValues[1].toInt() * if (m.groupValues[2] == "ساعت") 60 else 1 }
            ?: Regex("(\\d{1,2}) ساعته").find(t)?.let { it.groupValues[1].toInt() * 60 }
            ?: Regex("for (\\d{1,3}) (hours?|minutes?|mins?)").find(t)?.let { m -> m.groupValues[1].toInt() * if (m.groupValues[2].startsWith("hour")) 60 else 1 }
            ?: if (t.hasAny("نیم ساعت", "half an hour")) 30 else 60
        var day = date ?: now.toLocalDate()
        if (date == null && time != null && time.isBefore(now.toLocalTime())) day = day.plusDays(1)
        return "${eventTitle(t)}|${day.format(DateTimeFormatter.ISO_LOCAL_DATE)}|${time?.format(DateTimeFormatter.ofPattern("HH:mm")).orEmpty()}|${minutes.coerceIn(5, 24 * 60)}"
    }

    fun dateIn(t: String, now: LocalDateTime): java.time.LocalDate? {
        val d = now.toLocalDate()
        if (t.hasAny("پس فردا", "پسفردا", "day after tomorrow")) return d.plusDays(2)
        if (t.hasAny("فردا", "tomorrow")) return d.plusDays(1)
        if (t.hasAny("امروز", "امشب", "today", "tonight")) return d
        for ((w, dow) in faDays) if (Regex("(?:^| )$w(?: |$)").containsMatchIn(t)) return d.with(TemporalAdjusters.next(dow))
        for ((w, dow) in enDays) if (Regex("(?:^| )$w(?: |$)").containsMatchIn(t)) return d.with(TemporalAdjusters.next(dow))
        return null
    }

    /** «ساعت ۵» (→ 17:00), «ساعت ۱۰ صبح», «ساعت ۸ و نیم شب», «ساعت 17 30», "at 5 pm", "at 10:30". */
    fun timeIn(t: String): LocalTime? {
        val m = Regex("ساعت (\\d{1,2})(?: (\\d{2})(?!\\d)| و (نیم|ربع))?").find(t)
            ?: Regex("(?:at |@)(\\d{1,2})(?: ?(\\d{2}))?").find(t)
            ?: Regex("(\\d{1,2})(?: ?(\\d{2}))? ?(?:am|pm)").find(t)
            ?: return null
        var h = m.groupValues[1].toIntOrNull() ?: return null
        val mm = when (m.groupValues.getOrNull(3)) {
            "نیم" -> 30
            "ربع" -> 15
            else -> m.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        }
        if (h > 23 || mm > 59) return null
        val pm = t.hasAny("بعد از ظهر", "بعدازظهر", "عصر", " شب", "pm", "evening", "tonight", "امشب")
        val noon = t.hasAny("ظهر") && !t.hasAny("بعد از ظهر", "بعدازظهر")
        val am = t.hasAny("صبح", " am", "morning")
        when {
            pm && h in 1..11 -> h += 12
            noon && h in 1..4 -> h += 12
            am -> if (h == 12) h = 0
            h in 1..6 -> h += 12 // «ساعت ۵» on its own almost always means 17:00
        }
        return LocalTime.of(h % 24, mm)
    }

    private val titleNoise = listOf(
        "پرسی", "پس فردا", "پسفردا", "فردا", "امروز", "امشب", "به تقویم", "تو تقویم", "در تقویم", "توی تقویم", "تقویمم", "تقویم",
        "اضافه کن", "بذار", "بزار", "ثبت کن", "بنویس", "تنظیم کن", "بساز", "یه ", "یک ", " رو", " را", "برام", "برای من", "بعد از ظهر", "بعدازظهر",
        "صبح", "عصر", " شب", "ظهر", "to my calendar", "in my calendar", "on my calendar", "my calendar", "calendar", "add", "schedule", "create",
        "set up", "book", "put", "please", "tomorrow", "today", "tonight", "day after"
    )

    fun eventTitle(t: String): String {
        var s = " $t "
        s = s.replace(Regex("ساعت \\d{1,2}(?: \\d{2})?(?: و (?:نیم|ربع))?"), " ")
            .replace(Regex("(?:به مدت|مدت) \\d{1,3} (?:ساعت|دقیقه)"), " ").replace(Regex("\\d{1,2} ساعته"), " ")
            .replace(Regex("(?:at |@)\\d{1,2}(?: ?\\d{2})?(?: ?(?:am|pm))?"), " ").replace(Regex("\\d{1,2}(?: ?\\d{2})? ?(?:am|pm)"), " ")
            .replace(Regex("for \\d{1,3} (?:hours?|minutes?|mins?)"), " ")
        for ((w, _) in faDays) s = s.replace(" $w ", " ")
        for ((w, _) in enDays) s = s.replace(Regex(" (?:next |on )?$w "), " ")
        for (n in titleNoise) s = s.replace(n, " ")
        s = s.replace(Regex("^\\s*(?:a|an|the|on|at|for)\\s+"), " ").replace(Regex("\\s+(?:a|an|the|on|at|for)\\s*$"), " ")
        return s.replace(Regex("\\s+"), " ").trim().ifBlank { if (t.any { it in '\u0600'..'\u06FF' }) "جلسه" else "Event" }.take(80)
    }

    // ------------------------------------------------------------------ places

    /** → "place|ARRIVE|text" / "place|LEAVE|text". */
    fun geo(t: String): FeatureCmd? {
        val remind = "(?:یادم بنداز|یادم بینداز|بهم یادآوری کن|یادآوری کن|یادم بیار|بهم بگو)"
        Regex("^(?:پرسی )?(?:وقتی|هر وقت|هروقت|موقعی) (?:که )?از (.{1,20}?) (?:رفتم بیرون|بیرون رفتم|خارج شدم|اومدم بیرون|بیرون اومدم|رفتم) $remind(?: که)? (.+)$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[1].trim()}|LEAVE|${it.groupValues[2].trim()}")
        }
        Regex("^(?:پرسی )?(?:وقتی|هر وقت|هروقت|موقعی) (?:که )?(?:رسیدم|برسم|رسیدیم) (?:به |تو |توی )?(.{1,20}?) $remind(?: که)? (.+)$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[1].trim()}|ARRIVE|${it.groupValues[2].trim()}")
        }
        Regex("^(?:پرسی )?(?:وقتی|هر وقت|هروقت|موقعی) (?:که )?(?:به |تو |توی )?(.{1,20}?) (?:رسیدم|برسم|رفتم|اومدم|رسیدیم) $remind(?: که)? (.+)$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[1].trim()}|ARRIVE|${it.groupValues[2].trim()}")
        }
        Regex("^(?:purrsi )?when i (?:get|arrive|reach|am|'m) (?:to |at |back )?(.{1,20}?)(?:,)? remind me (?:to |that |about )?(.+)$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[1].trim()}|ARRIVE|${it.groupValues[2].trim()}")
        }
        Regex("^(?:purrsi )?when i leave (.{1,20}?)(?:,)? remind me (?:to |that |about )?(.+)$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[1].trim()}|LEAVE|${it.groupValues[2].trim()}")
        }
        Regex("^(?:purrsi )?remind me (?:to |that |about )?(.+?) when i leave (.{1,20})$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[2].trim()}|LEAVE|${it.groupValues[1].trim()}")
        }
        Regex("^(?:purrsi )?remind me (?:to |that |about )?(.+?) when i (?:get|arrive|reach) (?:to |at |back )?(.{1,20})$").find(t)?.let {
            return FeatureCmd("GEO_REMIND", "${it.groupValues[2].trim()}|ARRIVE|${it.groupValues[1].trim()}")
        }
        return null
    }

    fun placeSave(t: String): String? {
        Regex("^(?:پرسی )?(?:اینجا|این جا|این مکان|مکان فعلی|جایی که هستم)(?: رو| را)?(?: به اسم| به عنوان| بعنوان| به نام)? (.{1,20}?) (?:ذخیره کن|ثبت کن|سیو کن|یادت باشه|نگه دار)$").find(t)
            ?.let { return it.groupValues[1].trim() }
        if (Regex("^(?:پرسی )?اینجا (?:خونمه|خونه منه|خانه من است|خونه ی منه)$").matches(t)) return "خونه"
        if (Regex("^(?:پرسی )?اینجا (?:محل کارمه|سر کارمه|محل کار منه|اداره منه)$").matches(t)) return "کار"
        Regex("^(?:purrsi )?(?:save|remember|mark) (?:this place|this location|here|my location|where i am)(?: as)? (.{1,20})$").find(t)?.let { return it.groupValues[1].trim().removePrefix("my ") }
        Regex("^(?:purrsi )?this is my (home|work|office|school|gym)$").find(t)?.let { return it.groupValues[1] }
        return null
    }

    // ------------------------------------------------------------------ notifications & driving

    /** → "CLEAR|app" / "MUTE|app|minutes" / "UNMUTE|app". app = messenger key, a spoken app name or "" (= all). */
    fun notif(t: String, now: LocalDateTime): String? {
        if (!t.hasAny("اعلان", "نوتیف", "notification")) return null
        val app = appIn(t).ifEmpty { otherApp(t) }
        if (t.hasAny("صدادار کن", "از سکوت دربیار", "از حالت ساکت", "unmute", "un mute")) return "UNMUTE|$app"
        if (t.hasAny("ساکت کن", "بی صدا کن", "میوت کن", "خفه کن", "mute", "silence", "snooze")) return "MUTE|$app|${muteMinutes(t, now)}"
        if (t.hasAny("پاک کن", "پاکشون کن", "پاک شون کن", "حذف کن", "بردار", "clear", "dismiss", "remove", "delete")) return "CLEAR|$app"
        return null
    }

    private val otherApps = listOf(
        "یوتیوب" to "youtube", "youtube" to "youtube", "جیمیل" to "gmail", "gmail" to "gmail", "دیوار" to "divar", "دیوال" to "diwal",
        "اسنپ" to "snapp", "توییتر" to "twitter", "twitter" to "twitter", "تیک تاک" to "tiktok", "tiktok" to "tiktok", "فیسبوک" to "facebook",
        "facebook" to "facebook", "کروم" to "chrome", "chrome" to "chrome"
    )

    private fun otherApp(t: String): String = otherApps.firstOrNull { t.contains(it.first) }?.second.orEmpty()

    fun muteMinutes(t: String, now: LocalDateTime): Int {
        fun until(h: Int, nextDay: Boolean): Int {
            var target = now.toLocalDate().atTime(h, 0)
            if (nextDay || !target.isAfter(now)) target = target.plusDays(1)
            return java.time.Duration.between(now, target).toMinutes().toInt()
        }
        Regex("(\\d{1,3}) (ساعت|دقیقه)").find(t)?.let { m -> return (m.groupValues[1].toInt() * if (m.groupValues[2] == "ساعت") 60 else 1).coerceIn(5, 24 * 60) }
        Regex("(\\d{1,3}) (hours?|minutes?|mins?)").find(t)?.let { m -> return (m.groupValues[1].toInt() * if (m.groupValues[2].startsWith("hour")) 60 else 1).coerceIn(5, 24 * 60) }
        return when {
            t.hasAny("تا صبح", "until morning", "till morning", "until tomorrow") -> until(7, now.hour >= 7)
            t.hasAny("تا شب", "until tonight", "till tonight", "until evening") -> until(21, false)
            t.hasAny("تا ظهر", "until noon") -> until(12, false)
            t.hasAny("نیم ساعت", "half an hour") -> 30
            t.hasAny("دو ساعت", "two hours") -> 120
            else -> 60
        }
    }

    fun drive(t: String): String? {
        val off = t.hasAny("خاموش", "تموم", "تمام", "غیرفعال", "off", "stop", "end", "done", "finished")
        if (t.hasAny("حالت رانندگی", "مود رانندگی", "driving mode", "drive mode", "car mode")) return if (off) "OFF" else "ON"
        if (t.hasAny("دارم رانندگی میکنم", "دارم رانندگی می کنم", "پشت فرمونم", "پشت فرمانم", "i'm driving", "i am driving", "im driving")) return "ON"
        if (t.hasAny("رانندگیم تموم شد", "رانندگی تموم شد", "done driving", "stopped driving")) return "OFF"
        return null
    }

    // ------------------------------------------------------------------ clipboard, downloads, alarms, camera

    fun clip(t: String): String? {
        if (!t.hasAny("کپی کردم", "کپی شده", "کپی کرده ام", "کلیپ بورد", "کلیپبورد", "clipboard", "i copied", "copied text", "what i copied")) return null
        return when {
            t.hasAny("ترجمه", "translate") -> "TRANSLATE"
            t.hasAny("خلاصه", "summar") -> "SUMMARIZE"
            t.hasAny("بخون", "بخوان", "read") -> "READ"
            else -> "EXPLAIN"
        }
    }

    fun downloads(t: String): String? {
        if (!t.hasAny("دانلود", "download")) return null
        if (t.hasAny("آخرین", "آخر", "last", "latest") && t.hasAny("باز کن", "بازش کن", "نشون", "نشان", "open", "show")) return "LAST"
        if (t.hasAny("دانلودهام", "دانلود هام", "دانلودهای من", "پوشه دانلود", "فایل های دانلود", "my downloads", "downloads folder", "download folder")) return "OPEN"
        return null
    }

    /** → "NEXT" / "SHOW" / "DISMISS|HH:mm". */
    fun alarms(t: String): String? {
        if (!t.hasAny("زنگ", "آلارم", "alarm")) return null
        if (t.hasAny("تماس", "زنگ بزن", "زنگ زد", "صدای زنگ", "زنگ گوشی", "call")) return null
        val off = t.hasAny("خاموش کن", "کنسل کن", "لغو کن", "پاک کن", "حذف کن", "بردار", "turn off", "cancel", "delete", "remove", "dismiss", "disable")
        if (off) {
            val time = timeIn(if (t.contains("ساعت")) t else t.replace(Regex("(?:زنگ|آلارم|alarm) (\\d)"), "ساعت $1"))
                ?: Regex("(\\d{1,2})(?: (\\d{2}))?").find(t)?.let { m ->
                    val h = m.groupValues[1].toInt(); val mm = m.groupValues[2].toIntOrNull() ?: 0
                    if (h in 0..23 && mm in 0..59) LocalTime.of(h, mm) else null
                }
            // «زنگ ساعت ۶» means the morning alarm unless it says «شب / عصر»
            val fixed = time?.let { tm -> if (!t.hasAny(" شب", "عصر", "بعد از ظهر", "pm") && tm.hour in 13..18 && !t.contains(" 1")) tm.minusHours(12) else tm }
            return fixed?.let { "DISMISS|" + it.format(DateTimeFormatter.ofPattern("HH:mm")) }
        }
        if (t.hasAny("زنگ بعدی", "زنگ های فردا", "زنگ فردا", "آلارم بعدی", "آلارم فردا", "ساعت چند زنگ", "next alarm", "alarm tomorrow", "alarms tomorrow", "my alarm") &&
            t.hasAny("چیه", "کیه", "چنده", "کی", "چند", "چی", "what", "when", "is")
        ) return "NEXT"
        if (t.hasAny("زنگ ها رو نشون", "زنگ هام رو نشون", "لیست زنگ", "زنگ هامو نشون", "show alarms", "show my alarms", "my alarms")) return "SHOW"
        return null
    }

    /** → "SELFIE|seconds" / "PHOTO|seconds" / "VIDEO|0". */
    fun camera(t: String): String? {
        if (t.hasAny("صفحه", "اسکرین", "screen", "ترجمه", "translate", "متن", "text", "آخرین", "last")) return null
        val secs = Regex("(\\d{1,2}) (?:ثانیه|sec|second)").find(t)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 15)
        if (t.hasAny("سلفی", "selfie")) return "SELFIE|${secs ?: 3}"
        if (Regex("(?:^| )(?:یه |یک )?عکس (?:ازم |از من )?بگیر").containsMatchIn(t) || t.hasAny("take a photo", "take a picture", "take my picture", "take a pic"))
            return "PHOTO|${secs ?: 0}"
        if (t.hasAny("فیلم بگیر", "ویدیو بگیر", "ویدئو بگیر", "فیلمبرداری کن", "record a video", "take a video")) return "VIDEO|0"
        return null
    }

    // ------------------------------------------------------------------ multi-step agent

    private val agentApps = listOf(
        "تنظیمات", "یوتیوب", "کروم", "مرورگر", "گالری", "اینستاگرام", "اینستا", "تلگرام", "واتساپ", "نقشه", "مپ", "اسپاتیفای", "دیوار", "دیوال",
        "اسنپ", "جیمیل", "پلی استور", "گوگل پلی", "مخاطبین", "پیامک ها", "ساعت", "تقویم", "ماشین حساب", "فایل ها", "روبیکا", "ایتا", "توییتر"
    )

    fun agent(t: String): Boolean {
        if (t.hasAny("خودت انجام بده", "خودت انجامش بده", "قدم به قدم انجام بده", "برام انجامش بده", "do it for me", "do it yourself")) return true
        val start = Regex("^(?:پرسی )?(?:برو (?:تو|توی|داخل|به) |توی |تو |در |داخل )(?:برنامه(?: ی)? |اپ |اپلیکیشن )?(.+)$").find(t)
        if (start != null) {
            val rest = start.groupValues[1]
            if (agentApps.any { rest.startsWith("$it ") } && rest.contains(" و ")) return true
        }
        if (Regex("^(?:purrsi )?(?:open|go to|go into|in) (?:the )?[a-z][a-z ]{1,20}? (?:app )?(?:and|then) .{4,}$").matches(t)) return true
        return false
    }
}
