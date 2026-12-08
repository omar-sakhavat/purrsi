package com.purrsi.feature.control

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.purrsi.diag.DexDiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v14.2.5 — fast, AI-free send: the messenger opens the chat itself (official deep link with the text filled in:
 * Telegram tg://resolve?phone=…&text=…, WhatsApp wa.me/<number>?text=…), Purrsi finds the message box and the send
 * button by their names, shows the chat title in a confirmation («ارسال» / «لغو») and only then taps send.
 * When the screen isn't what it expects, the multi-step agent takes over (it confirms again before sending).
 */
object DexDirectSend {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val NOTIF = 47132

    @Volatile var lastResult: String = ""
        private set

    private fun t(c: Context, fa: String, en: String) = if (DexPhoneOut.isFa(c)) fa else en

    /** Opens [uri] in the first of [pkgs] that accepts it. Returns the package, or null. */
    fun open(c: Context, uri: Uri, pkgs: List<String>): String? {
        val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return pkgs.firstOrNull { pkg -> runCatching { c.startActivity(Intent(i).setPackage(pkg)); true }.getOrDefault(false) }
    }

    /**
     * Opens the chat and, in the background, prepares the send (with confirmation). Returns the message for the user,
     * or null when no app could open the link. [fallback] runs (on the main thread) when the send button isn't found.
     */
    fun start(c0: Context, uri: Uri, pkgs: List<String>, chatName: String, body: String, appLabel: String, fallback: (Context) -> String?): String? {
        val c = c0.applicationContext
        val pkg = open(c, uri, pkgs) ?: return null
        DexDiagLog.record("MSG", "direct: chat opened in ${pkg.substringAfterLast('.')}")
        if (DexAccessibilityService.get() == null) {
            return t(c, "💬 چت $chatName در $appLabel با متن آماده باز شد؛ دکمهٔ ارسال را بزنید.", "💬 The $appLabel chat with $chatName is open with the text ready — press send.")
        }
        scope.launch {
            val r = prepare(c, pkg, body, dry = false, chatName = chatName, appLabel = appLabel)
            if (r.startsWith("FALLBACK")) withContext(Dispatchers.Main) { fallback(c)?.let { msg -> runCatching { DexPhoneOut.toast(c, msg.take(120)) } } }
        }
        return t(c, "💬 چت $chatName در $appLabel باز شد؛ قبل از ارسال از شما می‌پرسم.", "💬 Opened the $appLabel chat with $chatName — I'll ask before sending.")
    }

    /**
     * Waits for the chat, makes sure the box holds [body], finds the send button and asks the user (or, when [dry],
     * only reports). Returns "ASKED …", "DRY …" or "FALLBACK …".
     */
    suspend fun prepare(c: Context, pkg: String, body: String, dry: Boolean, chatName: String = "", appLabel: String = ""): String {
        val a11y = DexAccessibilityService.get() ?: return done("FALLBACK no accessibility")
        // 1) the chat screen of that app, with a message box (max ~7 s)
        var ui: DexAccessibilityService.ChatUi? = null
        for (i in 0 until 28) { // v14.2.7: checks 4× a second instead of 2× (the chat usually shows in < 1 s)
            delay(250)
            val u = withContext(Dispatchers.Main) { a11y.chatUi() }
            if (u.pkg == pkg && u.edit != null) { ui = u; break }
        }
        val u0 = ui ?: return done("FALLBACK chat not shown")
        // 2) the text must be in the box (some app versions ignore the link's text)
        var u = u0
        var typed = false
        if (u.editText.trim() != body.trim()) {
            typed = withContext(Dispatchers.Main) { a11y.setTextOn(u.edit, body) }
            delay(300)
            u = withContext(Dispatchers.Main) { a11y.chatUi() }
        }
        // 3) the send button (Telegram shows it only once there is text)
        var tries = 0
        while (u.send == null && tries < 12) { delay(250); u = withContext(Dispatchers.Main) { a11y.chatUi() }; tries++ }
        val textOk = u.editText.trim() == body.trim()
        if (u.send == null || !textOk) return done("FALLBACK send=${u.send != null} textOk=$textOk typed=$typed")
        val title = u.title.ifBlank { chatName }
        if (dry) return done("DRY ok: app=${DexAgentFast.appTag(pkg)} title=${DexUiMask.mask(title)} textOk=$textOk typed=$typed send=found")
        withContext(Dispatchers.Main) {
            DexConfirm.ask(
                c, NOTIF,
                t(c, "💬 به «$title» در $appLabel بفرستم؟", "💬 Send to \"$title\" on $appLabel?"), body,
                t(c, "ارسال", "Send")
            ) { cc -> scope.launch { sendNow(cc, pkg, body, title) } }
            runCatching { DexSpeak.say(c, t(c, "بفرستم؟", "Send it?")) }
        }
        return done("ASKED title=${DexUiMask.mask(title)}")
    }

    /** After «ارسال»: re-checks that the same chat with the same text is still on screen, then taps send. */
    private suspend fun sendNow(c: Context, pkg: String, body: String, title: String) {
        val a11y = DexAccessibilityService.get()
        var ok = false
        if (a11y != null) {
            // v14.2.6: Purrsi runs over and points at the send button first, then the checks run again on the fresh screen
            val first = withContext(Dispatchers.Main) { a11y.chatUi().send?.let { b -> android.graphics.Rect().also { b.getBoundsInScreen(it) } } }
            if (first != null) DexAgent.pointAt(c, first.exactCenterX(), first.exactCenterY())
            val u = withContext(Dispatchers.Main) { a11y.chatUi() }
            val btn = u.send
            if (u.pkg == pkg && btn != null && u.editText.trim() == body.trim()) ok = withContext(Dispatchers.Main) {
                val r = android.graphics.Rect().also { btn.getBoundsInScreen(it) }
                a11y.clickNode(btn).also { if (it) a11y.showTouch(r.exactCenterX(), r.exactCenterY()) }
            }
        }
        DexDiagLog.record("MSG", "direct send ok=$ok")
        withContext(Dispatchers.Main) {
            DexPhoneOut.toast(c, if (ok) t(c, "💬 برای «$title» فرستاده شد", "💬 Sent to \"$title\"")
                else t(c, "فرستاده نشد — صفحهٔ چت عوض شده بود. پیام در کادر مانده است.", "Not sent — the chat screen changed. The text is still in the box."))
        }
    }

    private fun done(r: String): String { lastResult = r; DexDiagLog.record("MSG", "direct: " + r.substringBefore(' ') ); return r }
}
