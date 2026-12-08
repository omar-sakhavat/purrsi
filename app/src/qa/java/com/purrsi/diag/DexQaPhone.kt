package com.purrsi.diag

import android.content.Context
import android.provider.Settings
import com.purrsi.feature.control.DexAccessibilityService
import com.purrsi.feature.control.DexControlIntents
import com.purrsi.feature.control.DexLockScreen
import com.purrsi.feature.control.DexPhoneControl
import com.purrsi.feature.control.PhoneGroup
import com.purrsi.feature.offline.DexLocalBrain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * v14.1 — remote QA for phone access. Read-only status + phrase parsing; the only actions it may run are harmless
 * navigation (back / home / recents / notifications / quick settings / scroll). It never calls, texts or reads
 * private data — screen text is reported as a size only.
 */
object DexQaPhone {

    val HELP = """
        |/dex phone                 phone-access status: switches, accessibility, permissions, lock-screen card (public text)
        |/dex phonetest [text]      how phone-control phrases are understood (nothing is executed)
        |/dex phonerun <CMD> [p]    v14.2: run one new command for real (private answers masked); also: shutter | confirmtest
        |/dex phonedo uitree       v14.2.2: element list of the open app (private labels masked)
        |/dex agent <goal>          v14.2: DRY run of the multi-step agent (stops before sending anything)
        |/dex phonedo <action>      harmless test action: back | home | recents | notifications | quick | scrolldown | scrollup | screentext | battery | storage | steps | nextalarm | uisnap
    """.trimMargin()

    val PHRASES = listOf(
        "برگرد", "برو صفحه اصلی", "گوشی رو قفل کن", "اسکرین شات بگیر", "روی ارسال بزن", "برو پایین", "برنامه های اخیر",
        "نور صفحه رو کم کن", "نور صفحه ۴۰ درصد", "چرخش خودکار رو خاموش کن", "مزاحم نشوید رو روشن کن", "گوشی رو سایلنت کن",
        "صدای زنگ رو زیاد کن", "وای فای رو روشن کن", "امروز چقدر با گوشی کار کردم", "چقدر اینستاگرام استفاده کردم",
        "به علی زنگ بزن", "به مادر پیامک بده که دیر میام", "پیامک های جدید رو بخون", "برنامه فردام چیه", "من کجام",
        "go back", "take a screenshot", "tap send", "call mom", "where am i",
        // v14.2
        "به علی در تلگرام بگو دارم میام", "پیام های جدید واتساپ رو بخون", "جواب بده", "تماس رو قطع کن", "تماس های بی پاسخ",
        "شماره علی چنده", "فردا ساعت ۵ جلسه با رضا بذار", "امروز چند قدم راه رفتم", "وقتی رسیدم خونه یادم بنداز نون بخرم",
        "اینجا رو خونه ذخیره کن", "آخرین عکسم رو ببین", "اسکرین شات آخر رو برای مریم بفرست", "متن کپی شده رو ترجمه کن",
        "اعلان ها رو پاک کن", "حالت رانندگی رو روشن کن", "باتری کی پر میشه", "چقدر جا دارم", "امروز چقدر اینترنت مصرف کردم",
        "زنگ بعدی کیه", "سلفی بگیر با تایمر ۳ ثانیه", "answer the call", "read my new telegram messages", "how many steps today",
        // must NOT be phone control
        "تایمر ۱۰ دقیقه", "صدا رو کم کن", "یادم بنداز ۱۰ دقیقه دیگه به علی زنگ بزنم", "ساعت چنده"
    )

    fun cmdPhone(c: Context): String {
        val sb = StringBuilder()
        PhoneGroup.entries.forEach { g -> sb.appendLine("group ${g.name.padEnd(9)}: ${if (DexPhoneControl.enabled(c, g)) "ON" else "off"}") }
        sb.appendLine("a11y enabled   : ${DexAccessibilityService.isEnabled(c)} (connected=${DexAccessibilityService.get() != null})")
        sb.appendLine("write settings : ${DexPhoneControl.canWriteSettings(c)}")
        sb.appendLine("dnd access     : ${DexPhoneControl.hasDndAccess(c)}")
        sb.appendLine("usage access   : ${DexPhoneControl.hasUsageAccess(c)}")
        sb.appendLine("notif access   : ${com.purrsi.DexNotificationListenerService.isNotificationAccessGranted(c)} (connected=${com.purrsi.DexNotificationListenerService.instance() != null})")
        sb.appendLine("announce calls : ${com.purrsi.feature.control.DexMessaging.announceCalls(c)}, driving=${com.purrsi.feature.control.DexMessaging.driving(c)}")
        sb.appendLine("agent running  : ${com.purrsi.feature.control.DexAgent.running()}, confirms pending=${com.purrsi.feature.control.DexConfirm.pendingCount()}")
        sb.appendLine("step sensor    : ${com.purrsi.feature.control.DexLife.hasStepSensor(c)}")
        (DexPhoneControl.COMM_PERMS + DexPhoneControl.CALLS_PERMS + DexPhoneControl.MEDIA_PERMS + DexPhoneControl.LIFE_PERMS +
            listOf(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)).distinct().forEach { p ->
            sb.appendLine("perm ${p.substringAfterLast('.').padEnd(22)}: ${if (DexPhoneControl.has(c, p)) "granted" else if (DexPhoneControl.askedBefore(c, p)) "denied" else "not asked"}")
        }
        val assistant = runCatching { Settings.Secure.getString(c.contentResolver, "assistant") }.getOrNull().orEmpty()
        sb.appendLine("assistant app  : ${if (assistant.contains(c.packageName)) "Purrsi ✓" else assistant.substringBefore('/').ifBlank { "(none)" }}")
        sb.appendLine("phone locked   : ${DexPhoneControl.locked(c)}")
        runCatching {
            val card = DexLockScreen.card(c)
            sb.appendLine("lock card      : ${card.title} | ${card.text} | countdown in ${(card.countdownToMs - System.currentTimeMillis()) / 60_000L} min")
        }.onFailure { sb.appendLine("lock card      : ERROR ${it.javaClass.simpleName}") }
        return sb.toString().trimEnd()
    }

    fun cmdPhoneTest(text: String?): String {
        val list = if (text.isNullOrBlank()) PHRASES else listOf(text)
        return list.joinToString("\n") { p ->
            val f = DexControlIntents.parse(p)
            val k = runCatching { DexLocalBrain.classify(p) }.getOrNull()
            "${p.padEnd(40)} → ${f?.let { "${it.cmd}:${it.payload}" } ?: "-"}   (local=$k)"
        }
    }

    // ------------------------------------------------------------------ v14.2 QA

    /** Results of these commands hold nothing private and are shown in full; the rest only as a shape. */
    private val PUBLIC_RESULT = setOf("BATTERY", "STORAGE", "DATA", "ALARMS", "STEPS", "DRIVE")

    fun mask(r: String): String {
        val lines = r.lines()
        return "«${r.take(2)}…» ${r.length} chars, ${lines.size} lines (content hidden — private)"
    }

    /** /dex phonerun <CMD> [payload] — runs one v14.2 command for real; private answers are masked. */
    suspend fun cmdPhoneRun(c: Context, arg: String): String {
        val cmd = arg.substringBefore(' ').trim().uppercase()
        val payload = arg.substringAfter(' ', "").trim()
        if (cmd.isBlank()) return "usage: /dex phonerun <CMD> [payload]   e.g. phonerun READ_MSGS telegram | phonerun shutter | phonerun confirmtest"
        if (cmd == "SHUTTER") {
            withContext(Dispatchers.Main) { DexPhoneControl.execute(c, "CAMERA", "PHOTO|0") }
            delay(3_000)
            val s = DexAccessibilityService.get() ?: return "accessibility helper not connected"
            val found = withContext(Dispatchers.Main) { s.findShutter() != null }
            withContext(Dispatchers.Main) { s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }
            return "camera opened, shutter button found=$found (nothing was photographed), pressed back"
        }
        if (cmd == "SHARETEST") {
            // v14.2.8 DRY: which direct-share intent "share the last photo with <who> in <app>" would use — nothing opens
            val app = payload.substringBefore('|').trim().lowercase()
            val who = payload.substringAfter('|', "").trim().ifBlank { "saved messages" }
            val r = com.purrsi.feature.control.DexMedia.directShareIntent(c, app, who, android.net.Uri.parse("content://media/external/images/media/0"))
                ?: return "no direct share for that chat (tg contacts=${com.purrsi.feature.control.DexTgLinks.contacts(c).size}, wa contacts=${com.purrsi.feature.control.DexWaLinks.contacts(c).size}) → the normal share sheet would open"
            val i = r.first
            val sc = i.getStringExtra(com.purrsi.feature.control.DexMedia.EXTRA_SHORTCUT_ID)
            val jid = i.getStringExtra("jid")
            val resolves = c.packageManager.queryIntentActivities(i, 0).size
            return "app=${r.second} pkg=${i.`package`} activities=$resolves" +
                (sc?.let { "\nshortcut=did3_<${it.removePrefix("did3_").length} digits>" } ?: "") +
                (jid?.let { "\njid=<${it.substringBefore('@').length} digits>@${it.substringAfter('@')}" } ?: "") +
                "\n(dry: nothing was opened or sent)"
        }
        if (cmd == "APPMEM") {
            if (payload.equals("clear", true)) { com.purrsi.feature.control.DexAppMemory.clear(c); return "app memory cleared" }
            val els = com.purrsi.feature.control.DexAppMemory.elements(c)
            val ex = com.purrsi.feature.control.DexAppMemory.experiences(c)
            return "appmem elements=${els.size} goals=${ex.size}" + els.groupBy { it.pkg }.entries.take(8).joinToString("") { (p, l) -> "\n- ${p.substringAfterLast('.')}: ${l.size} (" + l.take(6).joinToString(", ") { it.kind } + ")" }
        }
        if (cmd == "ROUTINES") {
            if (payload.equals("clear", true)) { com.purrsi.feature.control.DexRoutines.clear(c); com.purrsi.feature.control.DexAppMemory.clear(c); return "routine + app memory cleared" }
            val all = com.purrsi.feature.control.DexRoutines.all(c)
            return "routines=${all.size}" + all.take(10).joinToString("") { r -> "\n- ${r.steps.size} steps, used ${r.uses}× : " + r.steps.joinToString(" → ") { it.a + if (it.sens) "*" else "" } }
        }
        if (cmd == "REPLYTEST") {
            // v14.2.5 fast path: deep link + Purrsi finds the box/send button itself — DRY (nothing is tapped)
            val pkg = withContext(Dispatchers.Main) {
                com.purrsi.feature.control.DexDirectSend.open(c, android.net.Uri.parse("tg://resolve?domain=BotFather&text=" + android.net.Uri.encode("QA test")),
                    com.purrsi.feature.control.DexMoreIntents.APP_PACKAGES["telegram"].orEmpty())
            } ?: return "no Telegram app could open tg://resolve"
            val t0 = System.currentTimeMillis()
            val r = com.purrsi.feature.control.DexDirectSend.prepare(c, pkg, "QA test", dry = true)
            return "opened in $pkg\ndirect: $r (${System.currentTimeMillis() - t0} ms)"
        }
        if (cmd == "REPLYTESTAGENT") {
            // same path as a Telegram REPLY, but to the public @BotFather chat and as a DRY run (stops before Send)
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("tg://resolve?domain=BotFather&text=" + android.net.Uri.encode("QA test")))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            var used = ""
            withContext(Dispatchers.Main) {
                com.purrsi.feature.control.DexMoreIntents.APP_PACKAGES["telegram"].orEmpty().firstOrNull { pkg ->
                    runCatching { c.startActivity(android.content.Intent(i).setPackage(pkg)); true }.getOrDefault(false)
                }?.let { used = it }
            }
            if (used.isBlank()) return "no Telegram app could open tg://resolve"
            delay(2_500)
            return "opened in $used\n" + cmdAgent(c, "The Telegram chat with BotFather should be open now (if not, open it with Telegram search). Make sure the message box contains exactly this text (type it if empty or different): QA test — then tap Send.")
        }
        if (cmd == "APPS") {
            val pm = c.packageManager
            return com.purrsi.feature.control.DexMoreIntents.APP_PACKAGES.entries.joinToString("\n") { (k, pkgs) ->
                "$k: " + pkgs.joinToString(", ") { p -> p + "=" + (pm.getLaunchIntentForPackage(p) != null) }
            }
        }
        if (cmd == "CONFIRMTEST") {
            val before = com.purrsi.feature.control.DexConfirm.pendingCount()
            val r = withContext(Dispatchers.Main) { DexPhoneControl.execute(c, "EVENT_ADD", "QA test event|2030-01-01|10:00|30") }
            val shown = com.purrsi.feature.control.DexConfirm.pendingCount() - before
            delay(1_500)
            val cancelled = withContext(Dispatchers.Main) { com.purrsi.feature.control.DexConfirm.cancelId(c, 47133) }
            return "EVENT_ADD → $r\nconfirm shown=$shown, cancelled=$cancelled (nothing was written to the calendar)"
        }
        if (cmd !in DexPhoneControl.CMDS) return "unknown cmd $cmd"
        if (cmd in setOf("REPLY", "AGENT", "CALL_CTRL", "CONTACT_SAVE", "SHARE", "EVENT_ADD", "NOTIF")) {
            return "$cmd is not run remotely (it acts on the phone / needs the user) — use /dex agent for a dry run"
        }
        val t0 = System.currentTimeMillis()
        val r = withContext(Dispatchers.Main) { DexPhoneControl.execute(c, cmd, payload) }
        val ms = System.currentTimeMillis() - t0
        return "$cmd:${if (cmd in PUBLIC_RESULT) payload else "<${payload.length}ch>"} (${ms} ms) → " + if (cmd in PUBLIC_RESULT) r else mask(r)
    }

    /** /dex agent <goal> — DRY run of the multi-step agent: it stops before any send / buy / delete step. */
    suspend fun cmdAgent(c: Context, goal: String?): String {
        val g = goal?.trim().orEmpty().ifBlank { "Open the Clock app and show the Alarm tab" }
        val start = withContext(Dispatchers.Main) { com.purrsi.feature.control.DexAgent.startDry(c, g) }
        delay(1_500)
        var waited = 0
        while (com.purrsi.feature.control.DexAgent.running() && waited < 170) { delay(1_000); waited++ }
        val log = runCatching { com.purrsi.feature.control.DexAgent.lastLog.toList() }.getOrDefault(emptyList())
        return buildString {
            appendLine("goal   : $g")
            appendLine("start  : ${start.take(80)}")
            appendLine("steps  : ${log.size} in ~${waited + 2}s")
            log.forEach { appendLine("  $it") }
            appendLine("result : ${com.purrsi.feature.control.DexAgent.lastResult.take(200)}")
        }.trimEnd()
    }

    suspend fun cmdPhoneDo(c: Context, action: String?): String {
        val a = action?.trim()?.lowercase().orEmpty()
        if (a == "screentext") {
            val s = DexAccessibilityService.get() ?: return "accessibility helper not connected"
            val txt = withContext(Dispatchers.Main) { s.screenText() }
            return "screen text: ${txt.length} chars, ${txt.lines().size} lines (content not shown — private)"
        }
        val (cmd, payload) = when (a) {
            "back" -> "NAV" to "BACK"
            "home" -> "NAV" to "HOME"
            "recents" -> "NAV" to "RECENTS"
            "notifications" -> "NAV" to "NOTIFICATIONS"
            "quick" -> "NAV" to "QUICK_SETTINGS"
            "scrolldown" -> "SCROLL" to "DOWN"
            "scrollup" -> "SCROLL" to "UP"
            // v14.2 (answers contain no private data)
            "battery" -> "BATTERY" to ""
            "storage" -> "STORAGE" to ""
            "steps" -> "STEPS" to ""
            "nextalarm" -> "ALARMS" to "NEXT"
            "uisnap" -> {
                val s = DexAccessibilityService.get() ?: return "accessibility helper not connected"
                val (pkg, nodes) = withContext(Dispatchers.Main) { s.snapshot() }
                return "ui snapshot: app=$pkg, ${nodes.size} elements (${nodes.count { it.click }} clickable, ${nodes.count { it.edit }} editable) — labels not shown (private)"
            }
            "uitree" -> {
                val s = DexAccessibilityService.get() ?: return "accessibility helper not connected"
                val (pkg, nodes) = withContext(Dispatchers.Main) { s.snapshot() }
                val dm = c.resources.displayMetrics
                return buildString {
                    appendLine("app=$pkg ${nodes.size} elements (private labels shown only as their length)")
                    nodes.forEach { u ->
                        val k = when { u.edit -> "edit"; u.click -> "btn"; u.scroll -> "list"; else -> "text" }
                        appendLine("${u.id}. $k ${u.cls.take(18)} ${com.purrsi.feature.control.DexUiMask.mask(u.label)}" +
                            (if (u.vid.isNotBlank()) " vid=${u.vid.take(28)}" else "") +
                            " @${u.bounds.centerX() * 1000 / dm.widthPixels.coerceAtLeast(1)},${u.bounds.centerY() * 1000 / dm.heightPixels.coerceAtLeast(1)}")
                    }
                }.trimEnd()
            }
            else -> return "unknown action '$a'\n$HELP"
        }
        val r = withContext(Dispatchers.Main) { DexPhoneControl.execute(c, cmd, payload) }
        delay(600)
        return "$cmd:$payload → $r"
    }
}
