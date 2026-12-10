package com.purrsi.feature.notifs

import android.content.Context
import com.purrsi.ui.DexBidi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DigestItem(
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val ts: Long,
    val key: String
)

data class DigestGroup(
    val pkg: String,
    val app: String,
    val count: Int,
    val senders: List<String>,
    val messaging: Boolean,
    val lastTs: Long
)

/**
 * v13.15 (wave 5) — notification summary.
 *
 * Every normal notification (not media, ongoing, foreground-service or group summaries) is kept ON THE PHONE for
 * ~36 h and grouped by app + sender: «تلگرام: ۵ پیام از علی و مریم». This works offline and never leaves the phone.
 * Only when the user asks for a «smart summary» is the text of these notifications sent once to Gemini (or the
 * Cloudflare backup) to be summarized.
 */
object DexNotifDigest {
    private const val PREFS = "purr_notif_digest"
    private const val K_ITEMS = "items"
    private const val K_MUTED = "muted"
    private const val K_ENABLED = "enabled"
    private const val K_CLEARED = "cleared_at"
    const val MAX_ITEMS = 250
    const val KEEP_MS = 36 * 3_600_000L

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    val MESSAGING = setOf(
        "org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus", "org.thunderdog.challegram",
        "com.whatsapp", "com.whatsapp.w4b", "com.google.android.apps.messaging", "com.samsung.android.messaging",
        "com.android.mms", "com.instagram.android", "com.facebook.orca", "com.facebook.mlite", "org.thoughtcrime.securesms",
        "com.imo.android.imoim", "com.viber.voip", "ir.eitaa.messenger", "ir.resaneh1.iptv", "ir.nasim", "com.discord",
        "com.snapchat.android", "com.skype.raider", "com.microsoft.teams", "com.google.android.gm", "jp.naver.line.android"
    )

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    /** «علی (۳ پیام)» / "Ali (2 messages)" → «علی». */
    fun cleanSender(title: String): String = title
        .replace(Regex("\\s*[(（]\\s*[0-9۰-۹]+[^)）]*[)）]\\s*$"), "")
        .replace(Regex("\\s*[:：]\\s*$"), "")
        .trim()
        .take(40)

    fun groups(items: List<DigestItem>): List<DigestGroup> =
        items.groupBy { it.pkg }.map { (pkg, list) ->
            // v14.3.5: people first, group chats («Name: text» bodies) after them
            val senders = list.sortedWith(compareBy<DigestItem> { isGroupLine(it) }.thenByDescending { it.ts })
                .map { cleanSender(it.title) }.filter { it.isNotBlank() }.distinct()
            DigestGroup(pkg, list.last().app.ifBlank { pkg.substringAfterLast('.') }, list.size, senders, pkg in MESSAGING, list.maxOf { it.ts })
        }.sortedWith(compareByDescending<DigestGroup> { it.messaging }.thenByDescending { it.count }.thenByDescending { it.lastTs })

    private fun n(v: Int, isFa: Boolean) = if (isFa) DexBidi.toPersianDigits(v.toString()) else v.toString()

    private fun joinNames(names: List<String>, isFa: Boolean, max: Int = 2): String {
        val shown = names.take(max)
        val more = names.size - shown.size
        val base = if (shown.size >= 2) shown.dropLast(1).joinToString("، ") + (if (isFa) " و " else " and ") + shown.last()
        else shown.joinToString("")
        return if (more > 0) base + (if (isFa) " و ${n(more, true)} نفر دیگر" else " and $more more") else base
    }

    /** One line per app, e.g. «۵ پیام تلگرام از علی و مریم». */
    fun groupLine(g: DigestGroup, isFa: Boolean): String {
        val what = if (g.messaging) (if (isFa) "پیام" else if (g.count == 1) "message" else "messages")
        else (if (isFa) "اعلان" else if (g.count == 1) "notification" else "notifications")
        val from = if (g.messaging && g.senders.isNotEmpty()) (if (isFa) " از " else " from ") + joinNames(g.senders, isFa) else ""
        return if (isFa) "${n(g.count, true)} $what ${g.app}$from" else "${g.count} ${g.app} $what$from"
    }

    /** «۵ پیام تلگرام از علی و مریم، ۲ اعلان یوتیوب و ۳ اعلان دیگر». Empty when there's nothing. */
    fun summarize(groups: List<DigestGroup>, isFa: Boolean, maxGroups: Int = 4): String {
        if (groups.isEmpty()) return ""
        val shown = groups.take(maxGroups).map { groupLine(it, isFa) }
        val rest = groups.drop(maxGroups).sumOf { it.count }
        val parts = if (rest > 0) shown + (if (isFa) "${n(rest, true)} اعلان دیگر" else "$rest more notifications") else shown
        return if (parts.size >= 2) parts.dropLast(1).joinToString(if (isFa) "، " else ", ") + (if (isFa) " و " else " and ") + parts.last()
        else parts.first()
    }

    private val notifWords = listOf("اعلان", "نوتیف", "notification", "notifications", "پیام هام", "پیامهام", "پیام‌هام", "پیامام", "پیام های من", "پیامهای من", "what did i miss", "چی از دست دادم", "کی پیام داده", "who messaged", "any messages", "پیام جدید")
    private val sendWords = listOf("بفرست", "ارسال", "بده به", "جواب بده", "پاسخ بده", "send", "reply", "text ")

    private fun norm(raw: String) = raw.lowercase().replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک')
        .replace(Regex("[؟?!.،,:;«»\"]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun mentionsNotifs(t: String) = notifWords.any { t.contains(it.replace('\u200C', ' ')) }

    /** «اعلان‌هامو خلاصه کن» / "summarize my notifications" → the user explicitly wants the AI summary. */
    fun wantsSmartSummary(raw: String): Boolean {
        val t = norm(raw)
        return (mentionsNotifs(t) || t.contains("پیام")) && (t.contains("خلاصه") || t.contains("summar") || t.contains("هوشمند"))
    }

    /** «اعلان‌هام چی بود؟» → answered on the phone (counts + senders, no AI). */
    fun isLocalQuestion(raw: String): Boolean {
        val t = norm(raw)
        if (!mentionsNotifs(t) || wantsSmartSummary(raw)) return false
        if (sendWords.any { t.contains(it) }) return false
        return listOf("چی", "چه", "کی", "کیا", "چند", "بگو", "بخون", "نشون", "دارم", "اومده", "آمده", "بود", "what", "who", "any", "show", "read", "miss", "how many").any { t.contains(it) }
    }

    // ------------------------------------------------------------------ storage

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun parse(raw: String?): List<DigestItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let {
                    DigestItem(it.optString("p"), it.optString("a"), it.optString("t"), it.optString("x"), it.optLong("ts"), it.optString("k"))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encode(items: List<DigestItem>): String {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("p", it.pkg).put("a", it.app).put("t", it.title).put("x", it.text).put("ts", it.ts).put("k", it.key)) }
        return arr.toString()
    }

    fun isEnabled(c: Context) = prefs(c).getBoolean(K_ENABLED, true)
    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(K_ENABLED, on).apply()
        if (!on) clear(c, wipe = true)
        _version.value++
    }

    fun muted(c: Context): Set<String> = prefs(c).getStringSet(K_MUTED, emptySet())?.toSet().orEmpty()
    fun mute(c: Context, pkg: String) {
        prefs(c).edit().putStringSet(K_MUTED, muted(c) + pkg).apply()
        save(c, all(c).filterNot { it.pkg == pkg })
    }
    fun unmute(c: Context, pkg: String) {
        prefs(c).edit().putStringSet(K_MUTED, muted(c) - pkg).apply()
        _version.value++
    }

    /** App label for a muted package (it may no longer be in the digest). */
    fun labelFor(c: Context, pkg: String): String = runCatching {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.'))

    /**
     * Notification previews can contain private messages, OTPs and personal details. Encrypt the local digest
     * with Android Keystore AES-GCM and migrate the previous plaintext preference on first read.
     */
    private fun readStored(c: Context): String {
        val p = prefs(c)
        val stored = p.getString(K_ITEMS, null).orEmpty()
        if (stored.isBlank()) return ""
        if (com.purrsi.data.DexSecretBox.isSealed(stored)) {
            return com.purrsi.data.DexSecretBox.open(stored)
        }
        val sealed = com.purrsi.data.DexSecretBox.seal(stored)
        if (com.purrsi.data.DexSecretBox.isSealed(sealed)) {
            p.edit().putString(K_ITEMS, sealed).apply()
            return stored
        }
        // Do not keep message previews in plaintext if the Keystore cannot protect them.
        p.edit().remove(K_ITEMS).apply()
        return ""
    }

    @Synchronized
    fun all(c: Context): List<DigestItem> = parse(readStored(c))

    @Synchronized
    private fun save(c: Context, items: List<DigestItem>) {
        val sealed = com.purrsi.data.DexSecretBox.seal(encode(items))
        if (!com.purrsi.data.DexSecretBox.isSealed(sealed)) return
        prefs(c).edit().putString(K_ITEMS, sealed).apply()
        _version.value++
    }

    /**
     * Called by the notification listener. Updates of the same notification with the same text are ignored;
     * a messaging app re-posting the same key with a new message counts as a new message.
     */
    @Synchronized
    fun record(c: Context, pkg: String, app: String, title: String, text: String, key: String, now: Long = System.currentTimeMillis()) {
        if (!isEnabled(c) || pkg in muted(c)) return
        val t = title.trim().take(80)
        val x = text.trim().replace(Regex("\\s+"), " ").take(220)
        if (t.isBlank() && x.isBlank()) return
        val items = all(c).filter { now - it.ts < KEEP_MS }.toMutableList()
        if (items.any { it.pkg == pkg && it.title == t && it.text == x && (it.key == key || now - it.ts < 10 * 60_000L) }) return
        items += DigestItem(pkg, app.take(40), t, x, now, key.take(180))
        save(c, items.takeLast(MAX_ITEMS))
    }

    fun clearedAt(c: Context) = prefs(c).getLong(K_CLEARED, 0L)

    /** «پاک کردن» in the card: hides what's there now (still used by the next morning brief unless [wipe]). */
    fun clear(c: Context, wipe: Boolean = false) {
        if (wipe) {
            // A hard clear must remove the ciphertext even if the Keystore is temporarily unavailable.
            prefs(c).edit().putLong(K_CLEARED, 0L).remove(K_ITEMS).apply()
            _version.value++
        } else {
            prefs(c).edit().putLong(K_CLEARED, System.currentTimeMillis()).apply()
            _version.value++
        }
    }

    fun since(c: Context, fromMs: Long): List<DigestItem> = all(c).filter { it.ts >= fromMs }

    /** What the card shows: the last 24 h, after the last «clear». */
    fun recent(c: Context, now: Long = System.currentTimeMillis()): List<DigestItem> =
        since(c, maxOf(now - 24 * 3_600_000L, clearedAt(c)))

    // ------------------------------------------------------------------ v14.3.5: who is waiting for an answer?

    private val askRx = Regex(
        "(?:[؟?]\\s*$|^(?:کی|چرا|کجا|کجایی|چطور|چطوری|چند|چی|چه|آیا|میای|میایی|میتونی|می تونی|میشه|می شه|داری|هستی|خونه ای|رسیدی|" +
            "can you|could you|are you|will you|do you|did you|when|where|why|how|what)(?: |$))"
    )

    /** Telegram / WhatsApp group notifications carry «Sender: text» in the body. Pure. */
    fun isGroupLine(it: DigestItem): Boolean = Regex("^[^:\\n]{2,30}:\\s").containsMatchIn(it.text)

    /** A direct (not group, not app) message that asks something: «فردا میای؟», "are you home?". Pure. */
    fun needsReply(it: DigestItem): Boolean {
        if (it.pkg !in MESSAGING) return false
        if (isGroupLine(it)) return false
        val t = norm(it.text)
        if (t.isBlank() || Regex("^\\d+ (?:new )?messages?$|^[۰-۹0-9]+ پیام").containsMatchIn(t)) return false
        return askRx.containsMatchIn(it.text.trim().lowercase()) || askRx.containsMatchIn(t)
    }

    /**
     * People whose LAST message asks something (a later message from them that isn't a question clears it), newest first:
     * (sender, question). Pure.
     */
    fun waitingForReply(items: List<DigestItem>, max: Int = 3): List<Pair<String, String>> =
        items.filter { it.pkg in MESSAGING }.groupBy { cleanSender(it.title) }.filterKeys { it.isNotBlank() }
            .mapNotNull { (who, l) -> l.maxByOrNull { it.ts }?.takeIf { needsReply(it) }?.let { Triple(who, it.text.take(70), it.ts) } }
            .sortedByDescending { it.third }.take(max).map { it.first to it.second }

    fun waitingLine(items: List<DigestItem>, isFa: Boolean): String {
        val w = waitingForReply(items)
        if (w.isEmpty()) return ""
        val list = w.joinToString(if (isFa) "، " else ", ") { (who, q) -> "$who («$q»)" }
        return if (isFa) "منتظر جواب: $list" else "Waiting for your reply: $list"
    }

    fun localAnswer(c: Context, isFa: Boolean): String {
        if (!com.purrsi.DexNotificationListenerService.isNotificationAccessGranted(c)) {
            return if (isFa) "برای خلاصهٔ اعلان‌ها، اول در کارت «خلاصهٔ اعلان‌ها» به پرسی دسترسی اعلان‌ها را بده."
            else "To summarize notifications, first allow notification access in the Notification summary card."
        }
        val g = groups(recent(c))
        if (g.isEmpty()) return if (isFa) "از آخرین باری که نگاه کردی اعلان تازه‌ای نیامده." else "No new notifications since you last checked."
        val total = g.sumOf { it.count }
        val waiting = waitingLine(recent(c), isFa).let { if (it.isBlank()) "" else "\n" + it + "." }
        return if (isFa) "${n(total, true)} اعلان داری: ${summarize(g, true, 5)}.$waiting\nاگر خواستی بگو «اعلان‌هام رو خلاصه کن» یا «علی چی گفت؟»."
        else "You have $total notifications: ${summarize(g, false, 5)}.$waiting\nSay \"summarize my notifications\" or \"what did Ali say?\"."
    }

    // ------------------------------------------------------------------ v14.3.5: messages as personal context

    /** «علی چی گفت؟» → name = «علی»; «امروز کی پیام داده؟» → name = null (who wrote today). */
    data class PersonAsk(val name: String?)

    private val notNames = setOf(
        "کی", "کیا", "کسی", "چه کسی", "چه کسایی", "من", "تو", "اون", "او", "این", "پرسی", "امروز", "دیروز", "کسایی", "کیه",
        "who", "anyone", "somebody", "someone", "anybody", "you", "i", "purrsi", "it", "he", "she", "they"
    )
    private val appNames = listOf(
        "تلگرام", "واتساپ", "واتس اپ", "واتس‌اپ", "اینستاگرام", "اینستا", "پیامک", "ایمیل", "جیمیل", "سیگنال", "ایمو", "وایبر", "روبیکا", "ایتا",
        "مسنجر", "دیسکورد", "اسکایپ", "telegram", "whatsapp", "instagram", "sms", "email", "gmail", "signal", "imo", "viber", "messenger", "discord", "skype"
    )
    private const val P_ASK = "(?:چی بود|چیه|چی بوده|چی هست|چی میگه|چی می گه|بخون|بخوان|بگو|رو بخون|رو بگو|را بخوان)"

    fun personQuery(raw: String): PersonAsk? {
        val t = norm(raw).replace(Regex("^(?:پرسی |purrsi |لطفا |لطفاً |please )+"), "").trim()
        if (t.isBlank() || t.split(' ').size > 9) return null
        // who wrote (today)?
        if (Regex("^(?:امروز |دیروز )?(?:کی|کیا|چه کسی|چه کسایی)(?: امروز)? (?:بهم |به من )?(?:پیام|مسیج)(?: داده| دادن| دادند| داده اند| داد| فرستاده| فرستادن)(?: امروز)?$").matches(t) ||
            Regex("^who (?:has )?(?:messaged|texted|wrote|written to|sent) me(?: anything)?(?: today)?$").matches(t)
        ) return PersonAsk(null)
        val name = Regex("^(.{2,30}?) (?:چی|چه)(?: بهم| به من)? (?:گفت|گفته|گفته بود|نوشت|نوشته|نوشته بود|پیام داد|پیام داده|فرستاد|فرستاده)$").find(t)?.groupValues?.get(1)
            ?: Regex("^(?:آخرین |اخرین )?پیام(?: های| ها|ای|های)? (?:آخر |اخر )?(?:از )?(.{2,30}?)(?: رو| را)? $P_ASK$").find(t)?.groupValues?.get(1)
            ?: Regex("^(?:آخرین |اخرین )?پیام (?:آخر |اخر )?(.{2,30}?)$").find(t)?.groupValues?.get(1)?.takeIf { t.startsWith("آخرین") || t.startsWith("اخرین") || t.contains(" آخر ") }
            ?: Regex("^(?:از )?(.{2,30}?) (?:بهم |به من )?پیام(?:ی)? (?:داده|داد|فرستاده|اومده|آمده|دارم|نداده|نیومده)(?: یا نه)?$").find(t)?.groupValues?.get(1)
            ?: Regex("^what did (.{2,30}?) (?:say|write|text|send)(?: me)?$").find(t)?.groupValues?.get(1)
            ?: Regex("^(?:what was |what's |read |read me )?(?:the |my )?last (?:message|text) from (.{2,30}?)$").find(t)?.groupValues?.get(1)
            ?: Regex("^(?:did|has) (.{2,30}?) (?:message|messaged|text|texted|write|written|wrote)(?: to)? me(?: yet)?$").find(t)?.groupValues?.get(1)
            ?: Regex("^any (?:messages?|texts?) from (.{2,30}?)$").find(t)?.groupValues?.get(1)
            ?: return null
        val n = name.trim().removePrefix("از ").removeSuffix(" رو").removeSuffix(" را").trim()
        if (n.length < 2 || n in notNames || n.split(' ').size > 3) return null
        if (appNames.any { n == it || n.endsWith(" $it") || n.startsWith("$it ") }) return null
        if (n.contains("اعلان") || n.contains("notification") || n.startsWith("های") || n.contains("جدید")) return null
        return PersonAsk(n)
    }

    private fun normName(s: String) = norm(s).replace(" ", "")

    /** Messages from [name]: the sender is the notification title, or «علی: …» inside a group notification. */
    fun fromPerson(items: List<DigestItem>, name: String): List<DigestItem> {
        val q = normName(name)
        if (q.length < 2) return emptyList()
        return items.filter { it ->
            normName(cleanSender(it.title)).contains(q) ||
                it.text.substringBefore(':', "").takeIf { p -> p.length in 2..30 }?.let { p -> normName(p).contains(q) } == true
        }.sortedBy { it.ts }
    }

    fun ago(ts: Long, now: Long, isFa: Boolean): String {
        val m = ((now - ts) / 60_000L).coerceAtLeast(0)
        return when {
            m < 1 -> if (isFa) "همین الان" else "just now"
            m < 60 -> if (isFa) "${n(m.toInt(), true)} دقیقه پیش" else "$m min ago"
            m < 24 * 60 -> if (isFa) "${n((m / 60).toInt(), true)} ساعت پیش" else "${m / 60} h ago"
            else -> if (isFa) "دیروز ${DexBidi.toPersianDigits(SimpleDateFormat("HH:mm", Locale.US).format(Date(ts)))}"
            else "yesterday ${SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))}"
        }
    }

    /** The answer text (pure; [dayStart] = local midnight for «امروز»). */
    fun personAnswerFor(items: List<DigestItem>, ask: PersonAsk, isFa: Boolean, now: Long, dayStart: Long): String {
        if (ask.name == null) {
            val today = items.filter { it.ts >= dayStart && it.pkg in MESSAGING }
            val bySender = today.groupBy { cleanSender(it.title) }.filterKeys { it.isNotBlank() }
                .entries.sortedByDescending { e -> e.value.maxOf { it.ts } }
            if (bySender.isEmpty()) return if (isFa) "امروز کسی در پیام‌رسان‌ها به تو پیام نداده (از اعلان‌هایی که دیدم)." else "Nobody has messaged you today (from the notifications I saw)."
            val shown = bySender.take(6).joinToString(if (isFa) "، " else ", ") { (who, l) ->
                if (isFa) "$who (${n(l.size, true)}، ${l.last().app})" else "$who (${l.size}, ${l.last().app})"
            }
            val more = bySender.size - 6
            return if (isFa) "امروز ${n(bySender.size, true)} نفر پیام داده‌اند: $shown" + (if (more > 0) " و ${n(more, true)} نفر دیگر." else ".") +
                " بپرس «علی چی گفت؟» تا پیامش را بگویم."
            else "${bySender.size} people messaged you today: $shown" + (if (more > 0) " and $more more." else ".") + " Ask \"what did Ali say?\" to hear it."
        }
        val name = ask.name
        val list = fromPerson(items, name)
        if (list.isEmpty()) return if (isFa) "در اعلان‌های ۳۶ ساعت گذشته پیامی از «$name» ندیدم." else "I haven't seen a message from \"$name\" in the last 36 hours of notifications."
        val last = list.takeLast(3)
        val q = normName(name)
        val who = list.asReversed().map { cleanSender(it.title) }.firstOrNull { normName(it).contains(q) }?.ifBlank { null } ?: name
        fun line(it: DigestItem): String {
            val inGroup = !normName(cleanSender(it.title)).contains(q) && it.text.contains(':')
            val body = if (inGroup) it.text.substringAfter(':').trim() else it.text
            val where = if (inGroup) "${it.app}، ${cleanSender(it.title)}" else it.app
            val s = "«${body.take(160)}» ($where، ${ago(it.ts, now, isFa)})"
            return if (isFa) s else s.replace("، ", ", ")
        }
        return if (list.size == 1) {
            if (isFa) "آخرین پیام $who: ${line(list[0])}" else "$who's last message: ${line(list[0])}"
        } else {
            val head = if (isFa) "$who ${n(list.size, true)} پیام داده؛ آخرین‌ها:" else "$who sent ${list.size} messages; the latest:"
            head + last.joinToString("") { "\n• " + line(it) }
        }
    }

    fun personAnswer(c: Context, raw: String, isFa: Boolean, now: Long = System.currentTimeMillis()): String {
        if (!com.purrsi.DexNotificationListenerService.isNotificationAccessGranted(c)) {
            return if (isFa) "برای جواب دادن از روی پیام‌ها، اول در کارت «خلاصهٔ اعلان‌ها» به پرسی دسترسی اعلان‌ها را بده."
            else "To answer from your messages, first allow notification access in the Notification summary card."
        }
        val ask = personQuery(raw) ?: return localAnswer(c, isFa)
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        return personAnswerFor(all(c).filter { now - it.ts < KEEP_MS }, ask, isFa, now, cal.timeInMillis)
    }

    /** The one request where notification text goes to the AI (only when the user asked for it). */
    fun aiContext(c: Context, isFa: Boolean, maxItems: Int = 45): String {
        val items = recent(c).takeLast(maxItems)
        if (items.isEmpty()) return if (isFa) "(اعلان تازه‌ای روی گوشی نیست.)" else "(No recent notifications on the phone.)"
        val tf = SimpleDateFormat("HH:mm", Locale.US)
        val lines = items.joinToString("\n") { "- ${tf.format(Date(it.ts))} [${it.app}] ${cleanSender(it.title)}: ${it.text.take(160)}" }
        return (if (isFa) "اعلان‌های اخیر گوشی کاربر (فقط برای همین خلاصه):\n" else "The user's recent phone notifications (for this summary only):\n") + lines
    }

    fun aiInstruction(isFa: Boolean): String = if (isFa)
        "اعلان‌های زیر را کوتاه و اولویت‌بندی‌شده خلاصه کن: اول چیزهایی که جواب یا کار لازم دارند، بعد بقیه بر اساس برنامه و شخص. حداکثر ۶ خط، بدون تکرار متن کامل."
    else "Summarize the notifications below briefly by priority: first anything that needs a reply or action, then the rest grouped by app and person. At most 6 lines."
}
