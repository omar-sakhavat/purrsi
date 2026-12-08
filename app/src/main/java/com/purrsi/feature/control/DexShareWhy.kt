package com.purrsi.feature.control

/**
 * v14.3.3 (review item 12) — when a photo can't go straight into ONE chat, say why in plain words instead of
 * silently falling back to the share sheet. Pure logic (no Android), so it is unit-tested.
 */
object DexShareWhy {
    data class Facts(
        val app: String,            // "telegram" | "whatsapp" | "" (not named)
        val isSelf: Boolean,        // Saved Messages / myself
        val tgInstalled: Boolean,   // official Telegram (Telegram X has no direct-share shortcuts)
        val tgXOnly: Boolean,       // only Telegram X is installed
        val waInstalled: Boolean,
        val contactsPerm: Boolean,
        val tgSynced: Boolean,      // Telegram's sync account / profile rows exist in the phone contacts
        val tgHasPerson: Boolean,
        val waHasPerson: Boolean
    )

    /** One short reason, or null when nothing useful can be said. */
    fun reason(f: Facts, fa: Boolean): String? {
        fun t(p: String, e: String) = if (fa) p else e
        val wantsTg = f.app == "telegram" || f.app.isEmpty()
        val wantsWa = f.app == "whatsapp"
        return when {
            !f.contactsPerm -> t("دسترسی «مخاطبین» خاموش است، پس نمی‌دانم این شخص کدام چت است.",
                "Contacts access is off, so I can't tell which chat that person is.")
            wantsTg && f.tgXOnly -> t("فقط «Telegram X» نصب است و آن ارسال مستقیم به یک چت را پشتیبانی نمی‌کند؛ تلگرام رسمی لازم است.",
                "Only Telegram X is installed and it doesn't support sharing straight into a chat; the official Telegram app is needed.")
            f.app == "telegram" && !f.tgInstalled -> t("تلگرام رسمی روی گوشی نصب نیست.", "The official Telegram app isn't installed.")
            wantsWa && !f.waInstalled -> t("واتساپ روی گوشی نصب نیست.", "WhatsApp isn't installed.")
            wantsTg && f.tgInstalled && !f.tgSynced -> t("تلگرام مخاطبینش را با گوشی همگام نکرده است (تلگرام ← تنظیمات ← حریم خصوصی ← «همگام‌سازی مخاطبین» را روشن کنید).",
                "Telegram isn't syncing its contacts to the phone (Telegram → Settings → Privacy → turn on \"Sync Contacts\").")
            wantsTg && f.isSelf -> t("حساب خودتان را در مخاطبین گوشی پیدا نکردم.", "I couldn't find your own Telegram account in the phone contacts.")
            f.app == "telegram" && !f.tgHasPerson -> t("این شخص جزو مخاطبین تلگرامِ همگام‌شده نیست.", "That person isn't among Telegram's synced contacts.")
            wantsWa && !f.waHasPerson -> t("شمارهٔ واتساپ این شخص را در مخاطبین پیدا نکردم.", "I couldn't find that person's WhatsApp number in your contacts.")
            f.app.isEmpty() && !f.tgHasPerson && !f.waHasPerson -> t("این شخص را نه در تلگرام پیدا کردم نه در واتساپ.",
                "I couldn't find that person in Telegram or WhatsApp.")
            else -> null
        }
    }

    /** Telegram only honours the direct-share id for chats it lists as "recent" (its top peers). */
    fun topPeerNote(fa: Boolean) = if (fa) "اگر تلگرام به‌جای چت، فهرست چت‌ها را نشان داد، یعنی این چت جزو چت‌های اخیرِ تلگرام نیست؛ از فهرست انتخابش کنید."
        else "If Telegram shows its chat list instead, that chat isn't one of Telegram's recent chats — just pick it from the list."
}
