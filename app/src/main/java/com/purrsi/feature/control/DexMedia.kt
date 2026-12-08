package com.purrsi.feature.control

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.purrsi.data.PurrsiPreferences
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.GeminiChatClient
import com.purrsi.net.DexConnectivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * v14.2 — gallery, files, clipboard and camera:
 *  «آخرین عکسم رو ببین» (Gemini looks at it), «عکس‌های دیروز», «اسکرین‌شات آخر رو بفرست برای علی» (the share sheet opens —
 *  the user picks and sends), «متن کپی‌شده رو ترجمه کن», «آخرین فایل دانلودی رو باز کن», «یه سلفی بگیر با تایمر ۳ ثانیه».
 */
object DexMedia {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private fun fa(c: Context) = DexPhoneOut.isFa(c)
    private fun t(c: Context, fa: String, en: String) = if (fa(c)) fa else en

    val MEDIA_PERM: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun open(c: Context, i: Intent): Boolean = runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        .onFailure { com.purrsi.diag.DexDiagLog.fail("MEDIA", "open ${i.action?.substringAfterLast('.')} ${i.`package`.orEmpty()}", it) }.getOrDefault(false)

    data class Img(val uri: Uri, val at: Long, val name: String)

    /** Newest image; [screenshots] = only screenshots, otherwise camera photos first (then anything but screenshots). */
    fun latest(c: Context, screenshots: Boolean): Img? {
        val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        var shot: Img? = null
        var camera: Img? = null
        var other: Img? = null
        c.contentResolver.query(uri, proj, null, null, MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { cur ->
            var n = 0
            while (cur.moveToNext() && n < 200) {
                n++
                val img = Img(ContentUris.withAppendedId(uri, cur.getLong(0)), cur.getLong(1) * 1000L, cur.getString(2).orEmpty())
                val bucket = cur.getString(3).orEmpty().lowercase()
                val isShot = bucket.contains("screenshot") || img.name.lowercase().startsWith("screenshot")
                when {
                    isShot -> if (shot == null) shot = img
                    bucket == "camera" || bucket.contains("dcim") -> if (camera == null) camera = img
                    else -> if (other == null) other = img
                }
                if (screenshots && shot != null) break
                if (!screenshots && camera != null) break
            }
        }
        return if (screenshots) shot else camera ?: other
    }

    private fun countBetween(c: Context, from: Long, to: Long): Int {
        var n = 0
        c.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
            MediaStore.Images.Media.DATE_ADDED + " >= ? AND " + MediaStore.Images.Media.DATE_ADDED + " < ?",
            arrayOf((from / 1000).toString(), (to / 1000).toString()), null
        )?.use { cur -> while (cur.moveToNext()) if (!cur.getString(1).orEmpty().lowercase().contains("screenshot")) n++ }
        return n
    }

    private fun needMedia(c: Context, cmd: String, payload: String): String? =
        DexPhoneControl.needPermsPublic(c, listOf(MEDIA_PERM), cmd, payload, t(c, "عکس‌ها و فایل‌ها", "photos & files")).takeIf { it.isNotEmpty() }

    // ------------------------------------------------------------------ gallery

    fun lastPhoto(c: Context, question: String): String {
        needMedia(c, "LAST_PHOTO", question)?.let { return it }
        val img = latest(c, false) ?: return t(c, "📷 عکسی در گالری پیدا نکردم.", "📷 No photos in the gallery.")
        val online = DexConnectivity.isOnline(c)
        if (!online) {
            open(c, Intent(Intent.ACTION_VIEW).setDataAndType(img.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            return t(c, "📷 آخرین عکس را باز کردم (برای توضیح دادنش اینترنت لازم است).", "📷 Opened your last photo (describing it needs internet).")
        }
        val app = c.applicationContext
        scope.launch {
            val bmp = runCatching { decode(app, img.uri, 1280) }.getOrNull()
            if (bmp == null) { DexPhoneOut.show(app, t(app, "🖼 آخرین عکس", "🖼 Last photo"), t(app, "عکس باز نشد.", "Couldn't open the photo.")); return@launch }
            val b64 = com.purrsi.feature.vision.DexScreenSee.toJpegBase64(bmp)
            bmp.recycle()
            val q = question.trim()
            val prompt = if (fa(app)) "این آخرین عکس گالری کاربر است. به فارسی ساده و کوتاه (حداکثر ۴ جمله) بگو در عکس چه دیده می‌شود" +
                (if (q.isNotBlank()) " و به این خواستهٔ کاربر جواب بده: «$q»" else "") + ". هیچ تگ [ACTION] ننویس."
            else "This is the user's latest gallery photo. In plain short English (max 4 sentences) say what's in it" +
                (if (q.isNotBlank()) " and answer: \"$q\"" else "") + ". No [ACTION] tags."
            val r = GeminiChatClient.runQuickPrompt(app, prompt, b64)
            val ans = r.getOrNull()?.first?.let { com.purrsi.actions.PurrsiActionExecutor.stripActionTags(it) }?.takeIf { it.isNotBlank() }
                ?: t(app, "نتوانستم عکس را ببینم؛ دوباره امتحان کنید.", "Couldn't look at the photo — please try again.")
            DexDiagLog.record("MEDIA", "last photo described ok=${r.isSuccess}")
            DexPhoneOut.show(app, t(app, "🖼 آخرین عکس شما", "🖼 Your last photo"), ans)
        }
        return t(c, "🖼 دارم آخرین عکس‌تان را نگاه می‌کنم…", "🖼 Looking at your last photo…")
    }

    private fun decode(c: Context, uri: Uri, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > maxSide * 2) sample *= 2
        return c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    fun photos(c: Context, day: String): String {
        needMedia(c, "PHOTOS", day)?.let { return it }
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val today = cal.timeInMillis
        val (from, to, word) = when (day) {
            "YESTERDAY" -> Triple(today - 86_400_000L, today, t(c, "دیروز", "yesterday"))
            "WEEK" -> Triple(today - 6 * 86_400_000L, System.currentTimeMillis() + 60_000L, t(c, "این هفته", "this week"))
            else -> Triple(today, System.currentTimeMillis() + 60_000L, t(c, "امروز", "today"))
        }
        val n = countBetween(c, from, to)
        if (n == 0) return t(c, "📷 $word عکسی نگرفته‌اید.", "📷 No photos $word.")
        open(c, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY))
        return t(c, "📷 $word ${DexPhoneControl.faDigits(n.toString())} عکس گرفته‌اید؛ گالری را باز کردم.", "📷 $n photos $word — opened the gallery.")
    }

    /** SHARE "SCREENSHOT|app|who" / "PHOTO|app|who" → the share sheet (or the app) opens; the user sends it. */
    // ------------------------------------------------------------------ v14.3.4: "send this" = Purrsi's last reply

    @Volatile private var lastReplyText: String? = null
    @Volatile private var lastReplyAt = 0L
    private const val LAST_REPLY_TTL_MS = 15 * 60_000L

    /** Called when Purrsi answers (chat / voice backup), so «اینو برای علی بفرست» knows what "this" is. */
    fun rememberReply(text: String?, now: Long = System.currentTimeMillis()) {
        val clean = text?.trim().orEmpty()
        if (clean.length < 2) return
        lastReplyText = clean.take(3_500); lastReplyAt = now
    }

    fun lastReply(now: Long = System.currentTimeMillis()): String? =
        lastReplyText?.takeIf { now - lastReplyAt <= LAST_REPLY_TTL_MS }

    /** When [lastReply] was given (null when there is none / it expired). */
    fun lastReplyAt(now: Long = System.currentTimeMillis()): Long? = if (lastReply(now) != null) lastReplyAt else null

    private fun shareText(c: Context, app: String, who: String, explicitScreen: Boolean = false): String {
        // v14.3.5: «این» = the app on screen when Purrsi was called over it (or «این صفحه رو…»), else Purrsi's last reply
        val scr = DexScreenContext.screen(c)
        val src = DexScreenContext.pick(explicitScreen, scr != null, DexScreenContext.invokedAt(), lastReplyAt())
        val text = when (src) {
            DexScreenContext.Source.SCREEN -> scr!!.second.take(3_500)
            DexScreenContext.Source.REPLY -> lastReply()
            DexScreenContext.Source.NONE -> null
        } ?: return t(c, "📤 هنوز جوابی نیست که بفرستم؛ اول سؤالت را بپرس، بعد بگو «اینو برای … بفرست».",
            "📤 There's no reply to send yet — ask first, then say \"send this to …\".")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val forWho = if (who.isNotBlank()) t(c, " برای $who", " to $who") else ""
        val what = if (src == DexScreenContext.Source.SCREEN) {
            val app0 = DexScreenContext.appLabel(c, scr!!.first)
            t(c, "متن صفحهٔ «$app0»", "the text of the $app0 screen")
        } else t(c, "آخرین جواب پرسی", "Purrsi's last reply")
        val preview = "«" + text.take(140).replace('\n', ' ') + if (text.length > 140) "…»" else "»"
        if (who.isNotBlank() && (app == "telegram" || app == "whatsapp" || app.isEmpty())) {
            directShareIntent(c, app, who, null, "text/plain", text)?.let { (intent, appLabel) ->
                val chat = if (DexTgLinks.isSelf(who)) t(c, "پیام‌های ذخیره‌شده", "Saved Messages") else who
                DexConfirm.ask(
                    c, NOTIF_SHARE, t(c, "📤 $what را برای «$chat» در $appLabel بفرستم؟", "📤 Share $what with \"$chat\" in $appLabel?"),
                    preview + "\n" + t(c, "چت باز می‌شود و متن آماده است؛ ارسال با خودتان است.", "The chat opens with the text ready — you send it."),
                    t(c, "باز کن", "Open")
                ) { cc ->
                    if (!open(cc, intent)) open(cc, Intent.createChooser(Intent(send), t(cc, "فرستادن$forWho", "Send$forWho")))
                }
                return t(c, "📤 برای فرستادن $what$forWho از اعلان تأیید کنید.", "📤 Confirm in the notification to share $what$forWho.")
            }
        }
        if (app.isNotEmpty()) {
            for (pkg in DexMessaging.packagesFor(app)) {
                if (open(c, Intent(send).setPackage(pkg))) return t(c, "📤 $what$forWho آماده است؛ مخاطب را انتخاب کنید و بفرستید.", "📤 $what$forWho is ready — pick the chat and send.")
            }
        }
        open(c, Intent.createChooser(send, t(c, "فرستادن$forWho", "Send$forWho")))
        return t(c, "📤 $what$forWho: برنامه و مخاطب را انتخاب کنید و بفرستید.", "📤 $what$forWho — pick the app and the person, then send.")
    }

    fun share(c: Context, payload: String): String {
        if (payload.startsWith("TEXT|")) {
            val p = payload.split('|')
            return shareText(c, p.getOrNull(1).orEmpty(), p.getOrNull(2).orEmpty(), p.getOrNull(3) == "SCREEN")
        }
        needMedia(c, "SHARE", payload)?.let { return it }
        val parts = payload.split('|')
        val shot = parts.getOrNull(0) == "SCREENSHOT"
        val app = parts.getOrNull(1).orEmpty()
        val who = parts.getOrNull(2).orEmpty()
        val img = latest(c, shot) ?: return if (shot) t(c, "اسکرین‌شاتی پیدا نکردم.", "No screenshots found.") else t(c, "عکسی پیدا نکردم.", "No photos found.")
        val send = Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, img.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val what = if (shot) t(c, "اسکرین‌شات آخر", "your last screenshot") else t(c, "آخرین عکس", "your last photo")
        val forWho = if (who.isNotBlank()) t(c, " برای $who", " to $who") else ""
        // v14.2.8 — straight into ONE chat: Telegram's own direct-share shortcut ("did3_<user id>") / WhatsApp's jid.
        // The app opens its preview with the Send button; Purrsi asks first and never presses Send itself.
        if (who.isNotBlank() && (app == "telegram" || app == "whatsapp" || app.isEmpty())) {
            directShareIntent(c, app, who, img.uri)?.let { (intent, appLabel) ->
                val chat = if (DexTgLinks.isSelf(who)) t(c, "پیام‌های ذخیره‌شده", "Saved Messages") else who
                DexConfirm.ask(
                    c, NOTIF_SHARE, t(c, "📤 $what را برای «$chat» در $appLabel بفرستم؟", "📤 Share $what with \"$chat\" in $appLabel?"),
                    t(c, "چت باز می‌شود و پیش‌نمایش با دکمهٔ ارسال می‌آید؛ ارسال با خودتان است.", "The chat opens with a preview and a Send button — you send it.") +
                        (if (appLabel == t(c, "تلگرام", "Telegram")) " " + DexShareWhy.topPeerNote(fa(c)) else ""),
                    t(c, "باز کن", "Open")
                ) { cc ->
                    if (!open(cc, intent)) {
                        open(cc, Intent.createChooser(Intent(send), t(cc, "فرستادن$forWho", "Send$forWho")))
                    }
                }
                return t(c, "📤 برای فرستادن $what$forWho از اعلان تأیید کنید.", "📤 Confirm in the notification to share $what$forWho.")
            }
        }
        // v14.3.3 (item 12): no direct chat → say why, then fall back to the app / share sheet as before
        val why = if (who.isNotBlank() && (app == "telegram" || app == "whatsapp" || app.isEmpty())) whyNoDirect(c, app, who) else null
        if (why != null) com.purrsi.diag.DexDiagLog.record("SHARE", "no direct chat (app=${app.ifEmpty { "any" }}): $why")
        val whyTail = why?.let { "\n" + t(c, "ℹ️ مستقیم نشد: ", "ℹ️ Not direct: ") + it }.orEmpty()
        if (app.isNotEmpty()) {
            if (app == "whatsapp" && who.isNotBlank()) {
                runCatching { DexPhoneControl.findContactPublic(c, who) }.getOrNull()?.let { ct ->
                    send.putExtra("jid", DexWaLinks.jidOf(DexWaLinks.numberOrGuess(c, ct.name, ct.number)))
                }
            }
            for (pkg in DexMessaging.packagesFor(app)) {
                if (open(c, Intent(send).setPackage(pkg))) return t(c, "📤 $what$forWho آماده است؛ مخاطب را انتخاب کنید و بفرستید.", "📤 $what$forWho is ready — pick the chat and send.") + whyTail
            }
        }
        open(c, Intent.createChooser(send, t(c, "فرستادن$forWho", "Send$forWho")))
        return t(c, "📤 $what$forWho: برنامه و مخاطب را انتخاب کنید و بفرستید.", "📤 $what$forWho — pick the app and the person, then send.") + whyTail
    }

    /** The plain reason a direct one-chat share wasn't possible (all read on the phone; nothing goes out). */
    fun whyNoDirect(c: Context, app: String, who: String): String? = runCatching {
        fun installed(p: String) = runCatching { c.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false)
        val tgPkgs = DexMessaging.packagesFor("telegram")
        val tgOfficial = tgPkgs.filter { it.startsWith("org.telegram.messenger") }.any { installed(it) }
        val tgAny = tgPkgs.any { installed(it) }
        val perm = DexPhoneControl.has(c, android.Manifest.permission.READ_CONTACTS)
        val self = DexTgLinks.isSelf(who)
        val facts = DexShareWhy.Facts(
            app = app, isSelf = self, tgInstalled = tgOfficial, tgXOnly = tgAny && !tgOfficial,
            waInstalled = DexMessaging.packagesFor("whatsapp").any { installed(it) }, contactsPerm = perm,
            tgSynced = perm && (DexTgLinks.selfId(c) != null || DexTgLinks.contacts(c).isNotEmpty()),
            tgHasPerson = perm && DexTgLinks.userId(c, who) != null,
            waHasPerson = perm && DexWaLinks.number(c, who) != null
        )
        DexShareWhy.reason(facts, fa(c))
    }.onFailure { com.purrsi.diag.DexDiagLog.fail("SHARE", "why", it) }.getOrNull()

    private const val NOTIF_SHARE = 47136
    const val EXTRA_SHORTCUT_ID = "android.intent.extra.shortcut.ID"

    /** Telegram reads this shortcut id for a direct share (its dynamic shortcuts are "did3_<peer id>"). */
    fun tgShortcutId(peerId: Long) = "did3_$peerId"

    /**
     * The intent that opens ONE chat with the file, or null when the person isn't known to Telegram/WhatsApp here.
     * Telegram first when asked (or when the person is a Telegram contact and no app was named), WhatsApp otherwise.
     */
    fun directShareIntent(c: Context, app: String, who: String, uri: Uri?, mime: String = "image/*", text: String? = null): Pair<Intent, String>? {
        fun base() = if (text != null) Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            else Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        fun installed(pkgs: List<String>) = pkgs.firstOrNull { p -> runCatching { c.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false) }
        if (app == "telegram" || app.isEmpty()) {
            // official Telegram only (Telegram X has no such shortcuts)
            val pkg = installed(DexMessaging.packagesFor("telegram").filter { it.startsWith("org.telegram.messenger") })
            val id = DexTgLinks.userId(c, who)
            if (pkg != null && id != null) return base().setPackage(pkg).putExtra(EXTRA_SHORTCUT_ID, tgShortcutId(id)) to t(c, "تلگرام", "Telegram")
            if (app == "telegram") return null
        }
        val wa = installed(DexMessaging.packagesFor("whatsapp")) ?: return null
        val num = DexWaLinks.number(c, who)
            ?: runCatching { DexPhoneControl.findContactPublic(c, who) }.getOrNull()?.let { ct -> DexMessaging.waNumber(ct.number) }?.takeIf { app == "whatsapp" && it.length >= 8 }
            ?: return null
        return base().setPackage(wa).putExtra("jid", DexWaLinks.jidOf(num)) to t(c, "واتساپ", "WhatsApp")
    }

    // ------------------------------------------------------------------ files

    fun downloads(c: Context, what: String): String {
        if (what == "LAST" && DexPhoneControl.has(c, MEDIA_PERM) && Build.VERSION.SDK_INT >= 29) {
            val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val hit = runCatching {
                c.contentResolver.query(uri, arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.MIME_TYPE, MediaStore.Downloads.DISPLAY_NAME), null, null,
                    MediaStore.Downloads.DATE_ADDED + " DESC")?.use { cur ->
                    if (cur.moveToFirst()) Triple(ContentUris.withAppendedId(uri, cur.getLong(0)), cur.getString(1) ?: "*/*", cur.getString(2).orEmpty()) else null
                }
            }.getOrNull()
            if (hit != null && open(c, Intent(Intent.ACTION_VIEW).setDataAndType(hit.first, hit.second).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))) {
                return t(c, "📥 آخرین دانلود را باز کردم: ${hit.third.take(50)}", "📥 Opened your last download: ${hit.third.take(50)}")
            }
        } else if (what == "LAST" && !DexPhoneControl.has(c, MEDIA_PERM)) {
            needMedia(c, "DOWNLOADS", what)?.let { return it }
        }
        open(c, Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        return t(c, "📥 پوشهٔ دانلودها را باز کردم.", "📥 Opened your downloads.")
    }

    // ------------------------------------------------------------------ clipboard

    /** CLIP READ / TRANSLATE / SUMMARIZE / EXPLAIN — Android only lets the app in front read the clipboard, so a tiny invisible screen reads it. */
    fun clip(c: Context, mode: String): String {
        val ok = open(c, Intent(c, DexClipActivity::class.java).putExtra(DexClipActivity.EXTRA_MODE, mode).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        if (!ok) return t(c, "کلیپ‌بورد خوانده نشد.", "Couldn't read the clipboard.")
        return when (mode) {
            "TRANSLATE" -> t(c, "📋 دارم متن کپی‌شده را ترجمه می‌کنم…", "📋 Translating what you copied…")
            "SUMMARIZE" -> t(c, "📋 دارم متن کپی‌شده را خلاصه می‌کنم…", "📋 Summarizing what you copied…")
            "READ" -> t(c, "📋 متن کپی‌شده:", "📋 What you copied:")
            else -> t(c, "📋 دارم متن کپی‌شده را بررسی می‌کنم…", "📋 Looking at what you copied…")
        }
    }

    internal fun onClipText(c0: Context, mode: String, text: String) {
        val c = c0.applicationContext
        val clean = text.trim()
        if (clean.isBlank()) { DexPhoneOut.show(c, t(c, "📋 کلیپ‌بورد", "📋 Clipboard"), t(c, "کلیپ‌بورد خالی است؛ اول یک متن کپی کنید.", "The clipboard is empty — copy some text first.")); return }
        if (mode == "READ") { DexPhoneOut.show(c, t(c, "📋 متن کپی‌شده", "📋 Copied text"), clean.take(1_500)); return }
        scope.launch {
            val fa = fa(c)
            val title = when (mode) {
                "TRANSLATE" -> t(c, "📋 ترجمهٔ متن کپی‌شده", "📋 Translation")
                "SUMMARIZE" -> t(c, "📋 خلاصهٔ متن کپی‌شده", "📋 Summary")
                else -> t(c, "📋 دربارهٔ متن کپی‌شده", "📋 About the copied text")
            }
            val out: String? = if (mode == "TRANSLATE") {
                val persian = clean.count { it in '\u0600'..'\u06FF' } > clean.length / 3
                val target = if (persian) "en" else if (fa) "fa" else "en"
                com.purrsi.feature.translate.DexTranslate.translateText(c, clean.take(3_000), target).getOrNull()
            } else {
                val ask = if (mode == "SUMMARIZE") {
                    if (fa) "این متن را به فارسی در حداکثر ۴ جملهٔ کوتاه خلاصه کن:\n\n" else "Summarize this text in at most 4 short sentences:\n\n"
                } else {
                    if (fa) "این متن را که کاربر کپی کرده به فارسی ساده و کوتاه توضیح بده (اگر سؤال است جوابش را بده):\n\n" else "Briefly explain this copied text in plain English (answer it if it's a question):\n\n"
                }
                val p = ask + clean.take(4_000) + if (fa) "\n\nهیچ تگ [ACTION] ننویس." else "\n\nNo [ACTION] tags."
                GeminiChatClient.runQuickPrompt(c, p).getOrNull()?.first?.let { com.purrsi.actions.PurrsiActionExecutor.stripActionTags(it) }
                    ?: com.purrsi.feature.offline.DexCloudAi.chat(c, if (fa) "به فارسی کوتاه جواب بده." else "Answer briefly.", listOf(true to p), 450).getOrNull()
            }
            DexDiagLog.record("MEDIA", "clip $mode ok=${!out.isNullOrBlank()} (${clean.length}ch)")
            DexPhoneOut.show(c, title, out?.trim()?.takeIf { it.isNotBlank() } ?: t(c, "الان نشد؛ دوباره امتحان کنید.", "Couldn't do it right now — please try again."))
        }
    }

    // ------------------------------------------------------------------ camera

    /** CAMERA "SELFIE|3" / "PHOTO|0" / "VIDEO|0": opens the camera; with a timer, Purrsi counts down and presses the shutter. */
    fun camera(c: Context, payload: String): String {
        val kind = payload.substringBefore('|')
        val secs = payload.substringAfter('|', "0").toIntOrNull()?.coerceIn(0, 15) ?: 0
        if (kind == "VIDEO") {
            open(c, Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA))
            return t(c, "🎥 دوربین فیلم‌برداری باز شد.", "🎥 Video camera opened.")
        }
        val i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        if (kind == "SELFIE") {
            i.putExtra("android.intent.extras.CAMERA_FACING", 1).putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                .putExtra("android.intent.extra.USE_FRONT_CAMERA", true).putExtra("camerafacing", "front")
        }
        if (!open(c, i)) return t(c, "دوربین باز نشد.", "Couldn't open the camera.")
        val a11y = DexAccessibilityService.get()
        if (secs <= 0 || a11y == null) {
            return if (kind == "SELFIE") t(c, "🤳 دوربین سلفی باز شد" + (if (a11y == null && secs > 0) "؛ برای تایمر خودکار، «کنترل گوشی با صدا» را روشن کنید." else "."),
                "🤳 Selfie camera opened" + (if (a11y == null && secs > 0) " — turn on Voice control for the automatic timer." else "."))
            else t(c, "📷 دوربین باز شد.", "📷 Camera opened.")
        }
        val app = c.applicationContext
        // give the camera ~1.8 s to open, then count down on Purrsi's bubble and press the shutter
        for (k in secs downTo 1) {
            main.postDelayed({ runCatching { PurrsiPreferences.pushReminderOverlayAlert(app, (if (fa(app)) "📸 " + DexPhoneControl.faDigits(k.toString()) else "📸 $k") + "…") } },
                1_800L + (secs - k) * 1_000L)
        }
        main.postDelayed({
            val ok = DexAccessibilityService.get()?.clickShutter() == true
            DexDiagLog.record("MEDIA", "shutter ok=$ok")
            if (!ok) DexPhoneOut.toast(app, if (fa(app)) "دکمهٔ عکس را پیدا نکردم؛ خودتان بزنید." else "Couldn't find the shutter — please press it.")
        }, 1_800L + secs * 1_000L)
        return t(c, "📸 تا ${DexPhoneControl.faDigits(secs.toString())} ثانیهٔ دیگر عکس می‌گیرم… لبخند!", "📸 Taking the picture in $secs seconds… smile!")
    }
}

/** v14.2 — invisible screen: reads the clipboard the moment it has focus (Android 10+ rule), then closes. */
class DexClipActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.postDelayed({ if (!done) read() }, 1_200L)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !done) read()
    }

    private fun read() {
        done = true
        val text = runCatching {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        }.getOrNull().orEmpty()
        DexMedia.onClipText(applicationContext, intent.getStringExtra(EXTRA_MODE) ?: "EXPLAIN", text)
        finish()
        overridePendingTransitionCompat()
    }

    @Suppress("DEPRECATION")
    private fun overridePendingTransitionCompat() = runCatching { overridePendingTransition(0, 0) }

    companion object { const val EXTRA_MODE = "mode" }
}
