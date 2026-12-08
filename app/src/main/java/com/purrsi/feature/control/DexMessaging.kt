package com.purrsi.feature.control

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import com.purrsi.DexNotificationListenerService
import com.purrsi.diag.DexDiagLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * v14.2 — messengers & notifications, all through the notification access Purrsi already has:
 *  • reply in Telegram / WhatsApp / … from the message notification (always after «ارسال» in a confirm notification),
 *  • read new messenger messages, clear / mute an app's notifications,
 *  • driving mode: new messages are read aloud,
 *  • incoming calls: who is calling is spoken, and «جواب بده» / «رد کن» / «قطع کن» work.
 * Message texts stay in memory only (never written to disk).
 */
object DexMessaging {

    data class Msg(
        val key: String, val pkg: String, val appKey: String, val appLabel: String,
        val sender: String, val text: String, val at: Long, val reply: Notification.Action?
    )

    data class Ring(val key: String, val pkg: String, val name: String, val actions: List<Notification.Action>, val at: Long)

    private val msgs = ConcurrentHashMap<String, Msg>()
    @Volatile var ringing: Ring? = null
        private set
    private val announced = LinkedHashSet<String>()
    @Volatile private var lastSpoken = ""

    private const val PREFS = "purr_phone_access"
    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun fa(c: Context) = DexPhoneOut.isFa(c)
    private fun t(c: Context, fa: String, en: String) = if (fa(c)) fa else en

    fun appKeyOf(pkg: String): String = DexMoreIntents.APP_PACKAGES.entries.firstOrNull { pkg in it.value }?.key.orEmpty()

    private val OTHER_PACKAGES = mapOf(
        "youtube" to listOf("com.google.android.youtube"), "gmail" to listOf("com.google.android.gm"), "divar" to listOf("ir.divar"),
        "diwal" to listOf("app.diwal"), "snapp" to listOf("cab.snapp.passenger"), "twitter" to listOf("com.twitter.android"),
        "tiktok" to listOf("com.zhiliaoapp.musically"), "facebook" to listOf("com.facebook.katana"), "chrome" to listOf("com.android.chrome")
    )

    fun packagesFor(app: String): List<String> = DexMoreIntents.APP_PACKAGES[app] ?: OTHER_PACKAGES[app] ?: emptyList()

    private val ANSWER_WORDS = listOf("answer", "accept", "پاسخ", "جواب", "قبول", "پذیرفتن")
    private val DECLINE_WORDS = listOf("decline", "reject", "dismiss", "رد", "نپذیرفتن")
    private val END_WORDS = listOf("hang up", "end", "قطع", "پایان")

    // ------------------------------------------------------------------ listener hooks

    fun onPosted(c: Context, sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val pkg = sbn.packageName ?: return
        // ---- incoming calls (any dialer / VoIP app)
        if (n.category == Notification.CATEGORY_CALL) {
            val actions = n.actions?.toList().orEmpty()
            val labels = actions.map { it.title?.toString()?.lowercase().orEmpty() }
            val isRinging = n.fullScreenIntent != null || labels.any { l -> ANSWER_WORDS.any { l.contains(it) } }
            if (isRinging) {
                val name = callerName(c, n)
                ringing = Ring(sbn.key, pkg, name, actions, System.currentTimeMillis())
                if (DexPhoneControl.enabled(c, PhoneGroup.CALLS) && announceCalls(c) && announced.add(sbn.key)) {
                    if (announced.size > 20) announced.remove(announced.first())
                    DexDiagLog.record("CALLS", "ringing → announce")
                    DexSpeak.say(c, if (fa(c)) "$name زنگ می‌زنه" else "$name is calling", keep = true)
                }
            } else if (ringing?.key == sbn.key) ringing = null
            return
        }
        if (sbn.isOngoing || (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val appKey = appKeyOf(pkg)
        val smsApp = runCatching { Telephony.Sms.getDefaultSmsPackage(c) }.getOrNull()
        // ---- muted apps → snoozed until the mute ends
        mutedUntil(c, pkg).takeIf { it > System.currentTimeMillis() }?.let { until ->
            DexNotificationListenerService.instance()?.let { l -> runCatching { l.snoozeNotification(sbn.key, until - System.currentTimeMillis()) } }
            return
        }
        if (appKey.isEmpty() && pkg != smsApp) return
        val ex = n.extras ?: return
        val (sender, text) = senderAndText(ex)
        if (text.isBlank()) return
        val reply = n.actions?.firstOrNull { !it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }
        if (appKey.isNotEmpty() && DexPhoneControl.enabled(c, PhoneGroup.MESSAGING)) {
            msgs[sbn.key] = Msg(sbn.key, pkg, appKey, label(c, pkg), sender, text, sbn.postTime, reply)
            if (msgs.size > 40) msgs.values.minByOrNull { it.at }?.let { msgs.remove(it.key) }
        }
        // ---- driving mode: read it aloud
        if (driving(c)) {
            val sig = "${sbn.key}|${text.hashCode()}"
            if (sig != lastSpoken) {
                lastSpoken = sig
                val where = label(c, pkg)
                DexSpeak.say(c, if (fa(c)) "$sender در $where نوشته: ${text.take(200)}" else "$sender on $where: ${text.take(200)}")
            }
        }
    }

    fun onRemoved(sbn: StatusBarNotification) {
        msgs.remove(sbn.key)
        if (ringing?.key == sbn.key) ringing = null
    }

    /** After the listener (re)connects: rebuild from what is still in the shade. */
    fun rebuild(c: Context, active: Array<StatusBarNotification>?) {
        active?.forEach { runCatching { onPosted(c, it) } }
    }

    fun senderAndText(ex: Bundle): Pair<String, String> {
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val conv = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        var text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.trim().orEmpty()
        @Suppress("DEPRECATION")
        val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = arr?.lastOrNull() as? Bundle
        last?.getCharSequence("text")?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { text = it }
        val who = conv.ifBlank { title }.ifBlank { "?" }
        return who.take(60) to text.take(600)
    }

    private fun callerName(c: Context, n: Notification): String {
        val ex = n.extras
        val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val generic = listOf("incoming", "call", "تماس", "ورودی", "calling")
        val name = if (title.isBlank() || generic.any { title.lowercase().contains(it) }) text else title
        val digits = name.count { it.isDigit() }
        return when {
            name.isBlank() -> t(c, "یک نفر", "Someone")
            digits >= 6 && digits >= name.length / 2 -> t(c, "یک شمارهٔ ناشناس", "An unknown number")
            else -> name.take(40)
        }
    }

    private fun label(c: Context, pkg: String): String = runCatching {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.'))

    // ------------------------------------------------------------------ switches

    fun announceCalls(c: Context) = p(c).getBoolean("announce_calls", true)
    fun setAnnounceCalls(c: Context, on: Boolean) = p(c).edit().putBoolean("announce_calls", on).apply()

    fun driving(c: Context) = p(c).getLong("drive_until", 0L) > System.currentTimeMillis()
    fun setDriving(c: Context, on: Boolean) = p(c).edit().putLong("drive_until", if (on) System.currentTimeMillis() + 3 * 3_600_000L else 0L).apply()

    fun mutedUntil(c: Context, pkg: String) = p(c).getLong("mute_$pkg", 0L)
    fun mutedApps(c: Context): Map<String, Long> = p(c).all.filterKeys { it.startsWith("mute_") }
        .mapNotNull { (k, v) -> (v as? Long)?.takeIf { it > System.currentTimeMillis() }?.let { k.removePrefix("mute_") to it } }.toMap()

    private fun accessOrHelp(c: Context): String? {
        if (DexNotificationListenerService.isNotificationAccessGranted(c)) return null
        if (!DexPhoneControl.locked(c)) DexNotificationListenerService.openNotificationAccessSettings(c)
        return t(c, "یک بار به پرسی «دسترسی به اعلان‌ها» بدهید.", "Give Purrsi \"Notification access\" once.")
    }

    // ------------------------------------------------------------------ commands

    /** REPLY "app|who|body". */
    fun reply(c: Context, payload: String): String {
        val parts = payload.split('|')
        val app = parts.getOrNull(0).orEmpty().trim()
        val who = parts.getOrNull(1).orEmpty().trim()
        val body = parts.drop(2).joinToString("|").trim()
        if (who.isBlank()) return t(c, "به چه کسی بنویسم؟", "Who should I write to?")
        if (body.isBlank()) return t(c, "به $who چه بنویسم؟", "What should I write to $who?")
        accessOrHelp(c)?.let { return it }
        val pool = msgs.values.filter { it.reply != null && (app.isEmpty() || it.appKey == app) }.sortedByDescending { it.at }
        val name = DexControlIntents.bestContact(who, pool.map { it.sender }.distinct())
        val m = name?.let { nm -> pool.firstOrNull { it.sender == nm } }
        if (m != null) {
            DexConfirm.ask(
                c, 47132,
                t(c, "💬 به ${m.sender} در ${m.appLabel} بفرستم؟", "💬 Send to ${m.sender} on ${m.appLabel}?"), body,
                t(c, "ارسال", "Send")
            ) { cc ->
                val ok = sendRemoteInput(cc, m.reply!!, body)
                DexDiagLog.record("MSG", "reply sent=$ok app=${m.appKey} (${body.length}ch)")
                if (ok) msgs.remove(m.key)
                DexPhoneOut.toast(cc, if (ok) (if (fa(cc)) "💬 برای ${m.sender} فرستاده شد" else "💬 Sent to ${m.sender}") else (if (fa(cc)) "فرستاده نشد" else "Not sent"))
            }
            return t(c, "💬 جواب به ${m.sender} در ${m.appLabel}: «${body.take(80)}» — در اعلان «ارسال» را بزنید",
                "💬 Reply to ${m.sender} on ${m.appLabel}: \"${body.take(80)}\" — tap Send in the notification")
        }
        // v14.2.7 — Telegram: the chat (or «Saved Messages») opens straight from the user id Telegram keeps in the phone's
        // contacts — no search and no phone lookup; Purrsi types the text, finds Send and asks first
        if (app == "telegram" || (app.isEmpty() && DexTgLinks.isSelf(who))) {
            val self = DexTgLinks.isSelf(who)
            val id = DexTgLinks.userId(c, who)
            if (id != null) {
                val label = t(c, "تلگرام", "Telegram")
                val chatName = if (self) t(c, "پیام‌های ذخیره‌شده", "Saved Messages") else who
                val goal = if (fa(c)) "چت «$chatName» در تلگرام باید الان باز باشد (اگر نیست با لینک یا جستجوی تلگرام بازش کن). مطمئن شو در کادر پیام دقیقاً این متن هست (اگر نیست تایپش کن): $body — بعد دکمهٔ ارسال را بزن."
                    else "The Telegram chat \"$chatName\" should be open now (if not, open it by link or Telegram's search). Make sure the message box contains exactly this text (type it if not): $body — then tap Send."
                DexDirectSend.start(c, DexTgLinks.openMessageUri(id), DexMoreIntents.APP_PACKAGES["telegram"].orEmpty(), chatName, body, label) { cc ->
                    if (DexPhoneControl.enabled(cc, PhoneGroup.AGENT)) DexAgent.start(cc, goal) else null
                }?.let { return it }
            }
        }
        // no notification to answer → WhatsApp can open the chat with the text filled in (the user presses send)
        // v14.2.5 — the official "open chat with text" links + Purrsi finds the send button itself (asks first)
        if (app == "whatsapp" || app.isEmpty() || app == "telegram") {
            val ct = runCatching { DexPhoneControl.findContactPublic(c, who) }.getOrNull()
            val isTg = app == "telegram"
            // v14.2.8: WhatsApp's own contact entry gives the exact international number (no 07→93 guessing)
            val num = if (ct == null) "" else if (isTg) waNumber(ct.number) else DexWaLinks.numberOrGuess(c, ct.name, ct.number)
            if (ct != null && num.length >= 8) {
                val uri = if (isTg) Uri.parse("tg://resolve?phone=$num&text=" + Uri.encode(body)) else Uri.parse("https://wa.me/$num?text=" + Uri.encode(body))
                val label = if (isTg) t(c, "تلگرام", "Telegram") else t(c, "واتساپ", "WhatsApp")
                val goal = if (fa(c)) "چت ${label} با ${ct.name} باید الان باز باشد (اگر نیست، از جستجوی برنامه بازش کن). مطمئن شو در کادر پیام دقیقاً این متن هست (اگر خالی یا متفاوت است تایپش کن): $body — بعد دکمهٔ ارسال را بزن."
                    else "The $label chat with ${ct.name} should be open now (if not, open it with the app's search). Make sure the message box contains exactly this text (type it if empty or different): $body — then tap Send."
                DexDirectSend.start(c, uri, DexMoreIntents.APP_PACKAGES[if (isTg) "telegram" else "whatsapp"].orEmpty(), ct.name, body, label) { cc ->
                    if (DexPhoneControl.enabled(cc, PhoneGroup.AGENT)) DexAgent.start(cc, goal) else null
                }?.let { return it }
            }
        }
        // otherwise Purrsi can do it step by step in the app (it asks again before the final send)
        if (app.isNotEmpty() && DexPhoneControl.enabled(c, PhoneGroup.AGENT)) {
            val appName = DexMoreIntents.APPS.firstOrNull { it.first == app }?.second?.firstOrNull() ?: app
            val goal = if (fa(c)) "در $appName چت $who را باز کن و این پیام را بنویس و بفرست: $body" else "In $appName open the chat with $who, type this message and send it: $body"
            return DexAgent.start(c, goal)
        }
        return t(c, "پیامی از «$who» در اعلان‌ها نیست که جوابش را بدهم.", "There's no notification from \"$who\" to reply to.")
    }

    fun waNumber(raw: String): String {
        val d = raw.filter { it.isDigit() || it == '+' }
        return when {
            d.startsWith("+") -> d.drop(1)
            d.startsWith("00") -> d.drop(2)
            d.startsWith("07") && d.length == 10 -> "93" + d.drop(1)
            d.startsWith("09") && d.length == 11 -> "98" + d.drop(1)
            else -> d
        }
    }

    private fun sendRemoteInput(c: Context, action: Notification.Action, text: String): Boolean = runCatching {
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val res = Bundle()
        val inputs = action.remoteInputs ?: return false
        for (ri in inputs) res.putCharSequence(ri.resultKey, text)
        RemoteInput.addResultsToIntent(inputs, fill, res)
        action.actionIntent.send(c, 0, fill)
        true
    }.getOrDefault(false)

    /** READ_MSGS "app" (or "" = every messenger). */
    fun read(c: Context, app: String): String {
        accessOrHelp(c)?.let { return it }
        val list = msgs.values.filter { app.isEmpty() || it.appKey == app }.sortedByDescending { it.at }.take(6)
        val appName = if (app.isEmpty()) t(c, "پیام‌رسان‌ها", "your messengers")
        else DexMoreIntents.APPS.firstOrNull { it.first == app }?.second?.let { if (fa(c)) it.first() else it.last() } ?: app
        if (list.isEmpty()) {
            // v14.3.6: nothing unread in the shade (already opened, or Purrsi restarted) → today's messages that the
            // notification summary saw, instead of a bare «no messages»
            val pkgs = if (app.isEmpty()) DexMoreIntents.APP_PACKAGES.values.flatten().toSet() else packagesFor(app).toSet()
            val earlier = runCatching {
                val dayStart = java.util.Calendar.getInstance().apply {
                    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                }.timeInMillis
                todaysFromDigest(com.purrsi.feature.notifs.DexNotifDigest.all(c), pkgs, dayStart)
            }.getOrDefault(emptyList())
            val none = t(c, "📭 پیام نخوانده‌ای در $appName ندارید.", "📭 No unread messages in $appName.")
            if (earlier.isEmpty()) return none
            val tf = SimpleDateFormat("HH:mm", Locale.US)
            val lines = earlier.joinToString("\n") { m ->
                val time = tf.format(Date(m.ts)).let { if (fa(c)) DexPhoneControl.faDigits(it) else it }
                "• ${com.purrsi.feature.notifs.DexNotifDigest.cleanSender(m.title)} ($time): ${m.text.replace('\n', ' ').take(140)}"
            }
            return none + t(c, "\nآخرین پیام‌های امروز:\n", "\nToday's latest messages:\n") + lines
        }
        val tf = SimpleDateFormat("HH:mm", Locale.US)
        val lines = list.joinToString("\n") { m -> "• ${m.sender} (${m.appLabel}، ${tf.format(Date(m.at))}): ${m.text.replace('\n', ' ').take(140)}" }
        return t(c, "💬 پیام‌های تازه:\n", "💬 New messages:\n") + lines
    }

    /** Today's messages from [pkgs] in the notification summary, newest first (max 5). Pure. */
    fun todaysFromDigest(items: List<com.purrsi.feature.notifs.DigestItem>, pkgs: Set<String>, dayStart: Long): List<com.purrsi.feature.notifs.DigestItem> =
        items.filter { it.pkg in pkgs && it.ts >= dayStart && it.text.isNotBlank() }
            .sortedByDescending { it.ts }
            .distinctBy { it.title + "|" + it.text }
            .take(5)

    /** NOTIF "CLEAR|app" / "MUTE|app|minutes" / "UNMUTE|app". */
    fun notif(c: Context, payload: String): String {
        val parts = payload.split('|')
        val op = parts.getOrNull(0).orEmpty()
        val app = parts.getOrNull(1).orEmpty()
        accessOrHelp(c)?.let { return it }
        val l = DexNotificationListenerService.instance()
            ?: return t(c, "دسترسی اعلان‌ها هنوز وصل نشده؛ چند ثانیه بعد دوباره بگویید.", "Notification access isn't connected yet — try again in a moment.")
        val active = runCatching { l.activeNotifications?.toList() }.getOrNull().orEmpty().filter { it.packageName != c.packageName }
        val pkgs = resolvePackages(c, app, active)
        val appName = if (app.isEmpty()) "" else pkgs.firstOrNull()?.let { label(c, it) } ?: app
        return when (op) {
            "CLEAR" -> {
                if (app.isEmpty()) {
                    runCatching { l.cancelAllNotifications() }.onFailure { com.purrsi.diag.DexDiagLog.fail("NOTIF", "clear all", it) }
                    t(c, "🧹 اعلان‌ها پاک شدند", "🧹 Notifications cleared")
                } else {
                    if (pkgs.isEmpty()) return t(c, "برنامهٔ «$app» را پیدا نکردم.", "I couldn't find the app \"$app\".")
                    var n = 0
                    active.filter { it.packageName in pkgs && it.isClearable }.forEach { runCatching { l.cancelNotification(it.key); n++ } }
                    if (n == 0) t(c, "اعلانی از $appName نیست.", "No notifications from $appName.") else t(c, "🧹 اعلان‌های $appName پاک شدند", "🧹 Cleared $appName notifications")
                }
            }
            "MUTE" -> {
                if (app.isEmpty() || pkgs.isEmpty()) return t(c, "اعلان‌های کدام برنامه را ساکت کنم؟ (برای همه، «مزاحم نشوید» را روشن کنید)",
                    "Which app should I mute? (for everything, turn on Do Not Disturb)")
                val mins = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(5, 24 * 60) ?: 60
                val until = System.currentTimeMillis() + mins * 60_000L
                val e = p(c).edit(); pkgs.forEach { e.putLong("mute_$it", until) }; e.apply()
                active.filter { it.packageName in pkgs }.forEach { runCatching { l.snoozeNotification(it.key, until - System.currentTimeMillis()) } }
                val tf = SimpleDateFormat("HH:mm", Locale.US).format(Date(until))
                t(c, "🔕 اعلان‌های $appName تا ساعت ${DexPhoneControl.faDigits(tf)} ساکت شد", "🔕 $appName muted until $tf")
            }
            "UNMUTE" -> {
                val e = p(c).edit()
                val keys = if (app.isEmpty()) mutedApps(c).keys else pkgs.toSet()
                keys.forEach { e.remove("mute_$it") }; e.apply()
                runCatching { l.snoozedNotifications?.filter { app.isEmpty() || it.packageName in pkgs }?.forEach { s -> l.snoozeNotification(s.key, 1L) } }
                if (app.isEmpty()) t(c, "🔔 همهٔ اعلان‌ها دوباره فعال شدند", "🔔 All notifications are back") else t(c, "🔔 اعلان‌های $appName دوباره فعال شد", "🔔 $appName notifications are back")
            }
            else -> t(c, "انجام شد.", "Done.")
        }
    }

    private fun resolvePackages(c: Context, app: String, active: List<StatusBarNotification>): List<String> {
        if (app.isEmpty()) return emptyList()
        packagesFor(app).takeIf { it.isNotEmpty() }?.let { return it }
        val labels = active.map { it.packageName }.distinct().associateBy { label(c, it) }
        return DexControlIntents.bestLabel(app, labels.keys.toList())?.let { listOfNotNull(labels[it]) }.orEmpty()
    }

    fun drive(c: Context, on: Boolean): String {
        setDriving(c, on)
        DexDiagLog.record("MSG", "driving=$on")
        if (on && !DexNotificationListenerService.isNotificationAccessGranted(c)) accessOrHelp(c)?.let { return it }
        return if (on) t(c, "🚗 حالت رانندگی روشن شد؛ پیام‌های تازه را بلند برایتان می‌خوانم (۳ ساعت، یا بگویید «حالت رانندگی رو خاموش کن»).",
            "🚗 Driving mode on — I'll read new messages aloud (3 hours, or say \"driving mode off\").")
        else t(c, "🚗 حالت رانندگی خاموش شد.", "🚗 Driving mode off.")
    }

    // ------------------------------------------------------------------ incoming call control

    /** «جواب بده» / «رد کن» / «قطع کن» — works over the lock screen too (like the phone's own buttons). */
    @Suppress("DEPRECATION", "MissingPermission")
    fun callCtrl(c: Context, what: String): String {
        val tm = c.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager
        val canTelecom = DexPhoneControl.has(c, android.Manifest.permission.ANSWER_PHONE_CALLS)
        val ring = ringing?.takeIf { System.currentTimeMillis() - it.at < 3 * 60_000L }
        fun byAction(words: List<String>): Boolean {
            val a = ring?.actions?.firstOrNull { act -> val l = act.title?.toString()?.lowercase().orEmpty(); words.any { l.contains(it) } } ?: return false
            return runCatching { a.actionIntent.send(); true }.getOrDefault(false)
        }
        val ok = when (what) {
            "ANSWER" -> (canTelecom && runCatching { tm.acceptRingingCall(); true }.getOrDefault(false)) || byAction(ANSWER_WORDS)
            "REJECT" -> (canTelecom && android.os.Build.VERSION.SDK_INT >= 28 && runCatching { tm.endCall() }.getOrDefault(false)) || byAction(DECLINE_WORDS)
            else -> (canTelecom && android.os.Build.VERSION.SDK_INT >= 28 && runCatching { tm.endCall() }.getOrDefault(false)) || byAction(END_WORDS + DECLINE_WORDS)
        }
        DexDiagLog.record("CALLS", "ctrl $what ok=$ok telecom=$canTelecom")
        if (!ok && !canTelecom && !DexPhoneControl.askedBefore(c, android.Manifest.permission.ANSWER_PHONE_CALLS) && !DexPhoneControl.locked(c)) {
            DexPermissionActivity.launch(c, listOf(android.Manifest.permission.ANSWER_PHONE_CALLS), "CALL_CTRL", what)
            return t(c, "برای جواب دادن / قطع تماس یک بار اجازه لازم است…", "Answering / ending calls needs a one-time permission…")
        }
        if (!ok) return if (ring == null && what == "ANSWER") t(c, "الان تماسی در حال زنگ خوردن نیست.", "No call is ringing right now.")
        else t(c, "نتوانستم؛ از دکمه‌های خود گوشی استفاده کنید.", "Couldn't — please use the phone's buttons.")
        return when (what) {
            "ANSWER" -> t(c, "📞 جواب دادم", "📞 Answered")
            "REJECT" -> t(c, "📵 تماس رد شد", "📵 Call declined")
            else -> t(c, "📵 تماس قطع شد", "📵 Call ended")
        }
    }

    /** Tests only. */
    internal fun clearForTest() { msgs.clear(); ringing = null; announced.clear() }
    internal fun putForTest(m: Msg) { msgs[m.key] = m }
}
