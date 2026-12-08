package com.purrsi.feature.control

/**
 * v14.2.2 — pure helpers for the multi-step agent: privacy masking of on-screen labels (for QA logs) and the
 * "obviously harmless" label check used to skip needless confirmations.
 */
object DexUiMask {

    /** Generic UI words. A label made ONLY of these words is not private and can be shown in QA logs. */
    private val VOCAB = setOf(
        "search", "chat", "chats", "global", "saved", "messages", "message", "send", "back", "navigate", "up", "menu",
        "more", "options", "close", "cancel", "attach", "attachment", "emoji", "emojis", "sticker", "stickers", "gif",
        "voice", "record", "camera", "contacts", "contact", "settings", "new", "compose", "write", "type", "text", "box",
        "open", "navigation", "drawer", "archive", "archived", "folder", "folders", "all", "unread", "calls", "call",
        "edit", "done", "ok", "mute", "video", "info", "profile", "tab", "tabs", "home", "clock", "alarm", "alarms",
        "timer", "stopwatch", "bedtime", "add", "delete", "share", "copy", "forward", "reply", "keyboard", "button",
        "clear", "go", "next", "previous", "list", "no", "label", "(no", "label)", "input", "field", "story", "stories",
        "status", "updates", "communities", "lock", "unlock", "notifications", "show", "hide", "filter", "sort",
        "جستجو", "ارسال", "پیام", "پیام‌ها", "پیامها", "ذخیره", "شده", "منو", "بازگشت", "بیشتر", "بستن", "لغو", "پیوست",
        "تنظیمات", "چت", "چت‌ها", "مخاطبین", "مخاطب", "تماس", "تماس‌ها", "ویرایش", "جدید", "نوشتن", "ضبط", "صدا", "دوربین",
        "زنگ", "ساعت", "هشدار", "تایمر", "تأیید", "تایید", "باشه", "حذف", "اشتراک", "کپی", "پاسخ", "برگشت", "پیش‌نویس"
    )

    private val SPLIT = Regex("[\\s,.:;!?/|\\-–—«»\"']+")

    private fun words(label: String): List<String> = label.lowercase().split(SPLIT).filter { it.isNotBlank() }

    /** Shows [label] only when it is made of generic UI words; otherwise just its length. Pure. */
    fun mask(label: String): String {
        val w = words(label)
        return if (w.isNotEmpty() && w.all { it in VOCAB }) "\"" + label.take(40) + "\"" else "‹${label.length}ch›"
    }

    /** Words that can never send, pay or delete anything. */
    private val SAFE = setOf(
        "search", "جستجو", "back", "navigate", "up", "بازگشت", "برگشت", "menu", "منو", "more", "options", "بیشتر",
        "close", "بستن", "emoji", "emojis", "sticker", "stickers", "gif", "keyboard", "global", "chat", "chats",
        "saved", "messages", "tab", "open", "drawer", "navigation", "filter", "sort", "show", "settings", "تنظیمات"
    )

    /** True when [label] is made ONLY of harmless navigation words (Search, Back, Menu, Saved Messages…). Pure. */
    fun isHarmless(label: String): Boolean {
        val w = words(label)
        return w.isNotEmpty() && w.all { it in SAFE }
    }
}
