package com.purrsi.feature.control

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The four phone-access groups; each has its own on/off switch in Settings → «دسترسی به گوشی». */
enum class PhoneGroup(val key: String, val defaultOn: Boolean) {
    /** Voice control through Android accessibility (back, home, lock, screenshot, tap, scroll, type, read screen). */
    VOICE("g_voice", true),
    /** Live Purrsi card on the lock screen + Purrsi as the phone's assistant. */
    LOCK("g_lock", false),
    /** Brightness, auto-rotate, Do Not Disturb, ringer, Wi-Fi / Bluetooth panels, app usage time. */
    SETTINGS("g_settings", true),
    /** Calls, SMS, calendar, location. */
    COMM("g_comm", true),
    /** v14.2 — reply / read messenger messages, clear or mute notifications, driving mode. */
    MESSAGING("g_msg", true),
    /** v14.2 — announce the caller, answer / reject / end by voice, call log, contact number, save contact. */
    CALLS("g_calls", true),
    /** v14.2 — gallery, share last photo / screenshot, clipboard, downloads, camera with timer. */
    MEDIA("g_media", true),
    /** v14.2 — add calendar events, steps, place reminders, battery / storage / data, alarms. */
    LIFE("g_life", true),
    /** v14.2 — multi-step agent: Purrsi does a task in an app step by step (always asks before sending / buying). */
    AGENT("g_agent", true)
}

/**
 * v14.1 — «دسترسی بیشتر به گوشی». Executes the phone-control commands from [DexControlIntents], the AI tags and
 * the Live tools. Everything is on the phone and free; nothing private is ever shown while the phone is locked.
 */
object DexPhoneControl {

    /** Executor tags handled here. */
    val CMDS = setOf(
        "NAV", "TAP", "SCROLL", "TYPE", "READ_SCREEN", "BRIGHTNESS", "ROTATION", "DND", "RINGER", "RING_VOLUME", "PANEL", "USAGE",
        "CALL", "SMS", "READ_SMS", "CALENDAR", "WHERE",
        // v14.2
        "REPLY", "READ_MSGS", "NOTIF", "DRIVE",
        "CALL_CTRL", "CALL_LOG", "CONTACT_NUM", "CONTACT_SAVE",
        "SHARE", "LAST_PHOTO", "PHOTOS", "CLIP", "DOWNLOADS", "CAMERA",
        "EVENT_ADD", "STEPS", "GEO_REMIND", "PLACE_SAVE", "GEO", "BATTERY", "STORAGE", "DATA", "ALARMS",
        "AGENT"
    )

    /** Commands that reveal personal data → refused while the phone is locked. */
    val PRIVATE_CMDS = setOf(
        "TAP", "TYPE", "READ_SCREEN", "USAGE", "CALL", "SMS", "READ_SMS", "CALENDAR", "WHERE", "PANEL",
        // v14.2 (CALL_CTRL, BATTERY, STORAGE, ALARMS NEXT and DRIVE stay usable on the lock screen)
        "REPLY", "READ_MSGS", "NOTIF", "CALL_LOG", "CONTACT_NUM", "CONTACT_SAVE", "SHARE", "LAST_PHOTO", "PHOTOS",
        "CLIP", "DOWNLOADS", "EVENT_ADD", "GEO_REMIND", "PLACE_SAVE", "GEO", "STEPS", "DATA", "AGENT"
    )

    fun groupOf(cmd: String): PhoneGroup = when (cmd) {
        "NAV", "TAP", "SCROLL", "TYPE", "READ_SCREEN" -> PhoneGroup.VOICE
        "BRIGHTNESS", "ROTATION", "DND", "RINGER", "RING_VOLUME", "PANEL", "USAGE" -> PhoneGroup.SETTINGS
        "REPLY", "READ_MSGS", "NOTIF", "DRIVE" -> PhoneGroup.MESSAGING
        "CALL_CTRL", "CALL_LOG", "CONTACT_NUM", "CONTACT_SAVE" -> PhoneGroup.CALLS
        "SHARE", "LAST_PHOTO", "PHOTOS", "CLIP", "DOWNLOADS", "CAMERA" -> PhoneGroup.MEDIA
        "EVENT_ADD", "STEPS", "GEO_REMIND", "PLACE_SAVE", "GEO", "BATTERY", "STORAGE", "DATA", "ALARMS" -> PhoneGroup.LIFE
        "AGENT" -> PhoneGroup.AGENT
        else -> PhoneGroup.COMM
    }

    // ------------------------------------------------------------------ switches

    private const val PREFS = "purr_phone_access"
    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(c: Context, g: PhoneGroup): Boolean = p(c).getBoolean(g.key, g.defaultOn)

    fun setEnabled(c: Context, g: PhoneGroup, on: Boolean) {
        p(c).edit().putBoolean(g.key, on).apply()
        DexDiagLog.record("PHONE", "group ${g.name} = $on")
        if (g == PhoneGroup.LOCK) DexLockScreen.sync(c)
    }

    /** Was this runtime permission already asked once? (we only ask once; afterwards the Settings card helps) */
    fun askedBefore(c: Context, perm: String): Boolean = p(c).getBoolean("asked_$perm", false)
    fun markAsked(c: Context, perms: Collection<String>) {
        val e = p(c).edit(); perms.forEach { e.putBoolean("asked_$it", true) }; e.apply()
    }

    fun has(c: Context, perm: String) = ContextCompat.checkSelfPermission(c, perm) == PackageManager.PERMISSION_GRANTED

    /** Tests only. */
    @Volatile var lockedOverride: Boolean? = null

    fun locked(c: Context): Boolean = lockedOverride ?: runCatching {
        (c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    }.getOrDefault(false)

    private fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA
    private fun t(c: Context, fa: String, en: String) = if (isFa(c)) fa else en
    private val main = Handler(Looper.getMainLooper())

    private fun open(c: Context, i: Intent): Boolean = runCatching {
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.onFailure { DexDiagLog.fail("PHONE", "open ${i.action?.substringAfterLast('.')} ${i.`package`.orEmpty()}", it) }.getOrDefault(false)

    // ------------------------------------------------------------------ permission status (Settings card + QA)

    fun canWriteSettings(c: Context) = Settings.System.canWrite(c)
    fun hasDndAccess(c: Context) = runCatching {
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    fun hasUsageAccess(c: Context): Boolean = runCatching {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    val COMM_PERMS = listOf(
        Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALENDAR, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION
    )

    /** v14.2 — runtime permissions per new group (background location is asked separately, on first place reminder). */
    val CALLS_PERMS = listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_CONTACTS)
    val MEDIA_PERMS: List<String> get() = listOf(DexMedia.MEDIA_PERM)
    val LIFE_PERMS: List<String> get() = listOfNotNull(
        Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR,
        if (android.os.Build.VERSION.SDK_INT >= 29) Manifest.permission.ACTIVITY_RECOGNITION else null,
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
    )

    fun openAccessibilitySettings(c: Context) = open(c, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun openWriteSettings(c: Context) =
        open(c, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${c.packageName}")))
    fun openDndAccess(c: Context) = open(c, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    fun openUsageAccess(c: Context) = open(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    fun openAssistantSettings(c: Context) =
        open(c, Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) || open(c, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) ||
            open(c, Intent(Settings.ACTION_SETTINGS))
    fun openAppDetails(c: Context) =
        open(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))

    /** Asks for runtime [perms] through a tiny invisible screen, then runs [cmd]/[payload] again when granted. */
    /** v14.2 — same as [needPerms], for the other phone modules. "" = all granted. */
    fun needPermsPublic(c: Context, perms: List<String>, cmd: String, payload: String, what: String): String = needPerms(c, perms, cmd, payload, what)

    private fun needPerms(c: Context, perms: List<String>, cmd: String, payload: String, what: String): String {
        val missing = perms.filterNot { has(c, it) }
        if (missing.isEmpty()) return ""
        if (missing.all { askedBefore(c, it) }) {
            return t(c, "اجازهٔ «$what» داده نشده؛ از تنظیمات پرسی ← «دسترسی به گوشی» اجازه بدهید.",
                "Permission for \"$what\" isn't granted — allow it in Purrsi settings → Phone access.")
        }
        if (locked(c)) return t(c, "اول گوشی را باز کنید.", "Unlock the phone first.")
        DexPermissionActivity.launch(c, missing, cmd, payload)
        return t(c, "برای «$what» یک بار اجازه لازم است…", "\"$what\" needs a one-time permission…")
    }

    // ------------------------------------------------------------------ execute

    /** Runs one command. Called on the main thread by the action executor. */
    fun execute(c: Context, cmd: String, payload: String): String {
        val g = groupOf(cmd)
        // v14.3.6: the same app-opening command again within 4 s (a repeated model tag, a double voice turn) is not
        // run twice — seen on the phone: the camera app opened 3 times in 2 s
        val now = android.os.SystemClock.elapsedRealtime()
        val sig = "$cmd|$payload"
        val prev = lastLaunch
        if (cmd in ONCE_CMDS && isRepeat(prev?.first, prev?.second ?: 0L, sig, now)) {
            DexDiagLog.record("PHONE", "cmd $cmd repeated within 4 s → skipped")
            return prevLaunchReply
        }
        DexDiagLog.record("PHONE", "cmd $cmd (${payload.length}ch)")
        // v14.3.6 security (prompt injection): the AI also reads other people's messages, web pages and screen text.
        // A command the AI produced that acts on the phone without its own confirm step now asks first.
        if (aiOrigin.get() == true && needsAiConfirm(cmd, DexMessaging.driving(c))) {
            DexDiagLog.record("PHONE", "cmd $cmd from AI → confirm first")
            val what = aiConfirmLabel(c, cmd, payload)
            DexConfirm.ask(c, NOTIF_AI_CONFIRM, t(c, "این کار را انجام بدهم؟", "Do this?"), what, t(c, "انجام بده", "Do it")) { cc ->
                executeInner(cc, g, cmd, payload)
            }
            return t(c, "«$what» — برای انجام، در اعلان «انجام بده» را بزنید.", "\"$what\" — tap Do it in the notification.")
        }
        val out = executeInner(c, g, cmd, payload)
        if (cmd in ONCE_CMDS) { lastLaunch = sig to now; prevLaunchReply = out }
        return out
    }

    /** v14.3.6: set while running commands the AI produced (chat reply tags / live voice tool calls). */
    val aiOrigin: ThreadLocal<Boolean> = ThreadLocal()
    private const val NOTIF_AI_CONFIRM = 47138

    inline fun <T> fromAi(block: () -> T): T {
        val prev = aiOrigin.get()
        aiOrigin.set(true)
        try { return block() } finally { aiOrigin.set(prev) }
    }

    /**
     * Pure: AI-produced commands that mutate the phone or expose private user data without their own confirm card.
     * (SMS / REPLY / SHARE / EVENT_ADD / CALL (not driving) already confirm; the agent confirms before sending.)
     */
    @Suppress("UNUSED_PARAMETER")
    fun needsAiConfirm(cmd: String, driving: Boolean): Boolean =
        cmd in AI_CONFIRM_CMDS // CALL decides itself (saved contact while driving = hands-free, see callNeedsConfirm)

    // AGENT: the owner's choice — an agent the AI starts asks before it begins (a typed/spoken direct command doesn't)
    val AI_CONFIRM_CMDS = setOf(
        "TAP", "TYPE", "READ_SCREEN", "READ_SMS", "READ_MSGS", "CLIP", "LAST_PHOTO",
        "WHERE", "CALENDAR", "USAGE", "CALL_LOG", "CONTACT_NUM", "GEO", "STEPS", "DATA", "NOTIF",
        "CONTACT_SAVE", "CALL_CTRL", "AGENT"
    )

    private fun aiConfirmLabel(c: Context, cmd: String, payload: String): String {
        val p = payload.replace('\n', ' ').take(80)
        return when (cmd) {
            "TAP" -> t(c, "زدن روی «$p»", "Tap \"$p\"")
            "TYPE" -> t(c, "نوشتن «$p»", "Type \"$p\"")
            "READ_SCREEN" -> t(c, "خواندن متن صفحه", "Read the current screen")
            "READ_SMS", "READ_MSGS" -> t(c, "خواندن پیام‌های شخصی", "Read private messages")
            "CLIP" -> t(c, "خواندن محتوای کلیپ‌بورد", "Read clipboard contents")
            "LAST_PHOTO" -> t(c, "خواندن آخرین عکس", "Read the latest photo")
            "WHERE" -> t(c, "دریافت موقعیت مکانی", "Get current location")
            "CALENDAR" -> t(c, "خواندن رویدادهای تقویم", "Read calendar events")
            "USAGE" -> t(c, "خواندن زمان استفاده از برنامه‌ها", "Read app usage")
            "CALL_LOG" -> t(c, "خواندن سابقه تماس", "Read call history")
            "CONTACT_NUM" -> t(c, "خواندن شماره مخاطب", "Read contact number")
            "GEO" -> t(c, "خواندن یادآورهای مکانی", "Read location reminders")
            "STEPS" -> t(c, "خواندن تعداد قدم‌ها", "Read step count")
            "DATA" -> t(c, "خواندن مصرف اینترنت", "Read data usage")
            "NOTIF" -> t(c, "مدیریت اعلان‌ها", "Manage notifications")
            "CONTACT_SAVE" -> t(c, "ذخیرهٔ مخاطب «${p.replace('|', ' ')}»", "Save contact \"${p.replace('|', ' ')}\"")
            "CALL_CTRL" -> t(c, "تماس: $p", "Call: $p")
            "CALL" -> t(c, "تماس با «$p»", "Call \"$p\"")
            "AGENT" -> t(c, "دستیار: $p", "Agent: $p")
            else -> "$cmd $p"
        }
    }

    /** Commands that open a screen / start something — running them twice in a row is never wanted. Pure set. */
    val ONCE_CMDS = setOf("CAMERA", "DOWNLOADS")
    @Volatile private var lastLaunch: Pair<String, Long>? = null
    @Volatile private var prevLaunchReply: String = ""

    /** Pure: is [now] a repeat of the same command run at [prevAt]? (for tests) */
    fun isRepeat(prevSig: String?, prevAt: Long, sig: String, now: Long): Boolean =
        prevSig == sig && now - prevAt in 0 until 4_000L

    private fun executeInner(c: Context, g: PhoneGroup, cmd: String, payload: String): String {
        if (!enabled(c, g)) {
            val name = groupName(c, g)
            return t(c, "«$name» در تنظیمات پرسی خاموش است (تنظیمات ← دسترسی به گوشی).",
                "\"$name\" is switched off in Purrsi settings (Settings → Phone access).")
        }
        val alarmsPrivate = cmd == "ALARMS" && payload.substringBefore('|') != "NEXT"
        if ((cmd in PRIVATE_CMDS || alarmsPrivate) && locked(c)) {
            return t(c, "گوشی قفل است؛ برای این کار اول گوشی را باز کنید.", "The phone is locked — unlock it first for that.")
        }
        return runCatching {
            when (cmd) {
                "NAV" -> phone(c, payload.trim().uppercase())
                "TAP" -> tap(c, payload)
                "SCROLL" -> scroll(c, payload.trim().uppercase() != "UP")
                "TYPE" -> type(c, payload)
                "READ_SCREEN" -> screenTextOrNull(c)?.take(3_000)
                    ?: t(c, "متن صفحه در دسترس نیست.", "Screen text is unavailable.")
                "BRIGHTNESS" -> brightness(c, payload.trim().uppercase())
                "ROTATION" -> rotation(c, payload.trim().uppercase() != "OFF")
                "DND" -> dnd(c, payload.trim().uppercase() != "OFF")
                "RINGER" -> ringer(c, payload.trim().uppercase())
                "RING_VOLUME" -> ringVolume(c, payload.trim().uppercase())
                "PANEL" -> panel(c, payload.trim().uppercase())
                "USAGE" -> usage(c, payload.trim())
                "CALL" -> call(c, payload.trim())
                "SMS" -> sms(c, payload)
                "READ_SMS" -> readSms(c)
                "CALENDAR" -> calendar(c, payload.trim().uppercase() == "TOMORROW")
                "WHERE" -> where(c)
                // v14.2
                "REPLY" -> DexMessaging.reply(c, payload)
                "READ_MSGS" -> DexMessaging.read(c, payload.trim())
                "NOTIF" -> DexMessaging.notif(c, payload)
                "DRIVE" -> DexMessaging.drive(c, payload.trim().uppercase() != "OFF")
                "CALL_CTRL" -> DexMessaging.callCtrl(c, payload.trim().uppercase())
                "CALL_LOG" -> DexLife.callLog(c, payload.trim().uppercase())
                "CONTACT_NUM" -> DexLife.contactNumber(c, payload.trim())
                "CONTACT_SAVE" -> DexLife.contactSave(c, payload)
                "SHARE" -> DexMedia.share(c, payload)
                "LAST_PHOTO" -> DexMedia.lastPhoto(c, payload)
                "PHOTOS" -> DexMedia.photos(c, payload.trim().uppercase())
                "CLIP" -> DexMedia.clip(c, payload.trim().uppercase().ifBlank { "EXPLAIN" })
                "DOWNLOADS" -> DexMedia.downloads(c, payload.trim().uppercase().ifBlank { "OPEN" })
                "CAMERA" -> DexMedia.camera(c, payload.trim().uppercase().ifBlank { "PHOTO|0" })
                "EVENT_ADD" -> DexLife.addEvent(c, payload)
                "STEPS" -> DexLife.steps(c)
                "GEO_REMIND" -> DexLife.geoRemind(c, payload)
                "PLACE_SAVE" -> DexLife.placeSave(c, payload.trim())
                "GEO" -> DexLife.geo(c, payload.trim().uppercase())
                "BATTERY" -> DexLife.battery(c)
                "STORAGE" -> DexLife.storage(c)
                "DATA" -> DexLife.data(c)
                "ALARMS" -> DexLife.alarms(c, payload.trim().uppercase().ifBlank { "NEXT" })
                "AGENT" -> DexAgent.start(c, payload.trim())
                else -> t(c, "انجام شد.", "Done.")
            }
        }.getOrElse {
            DexDiagLog.record("PHONE", "cmd $cmd failed: ${it.javaClass.simpleName}")
            t(c, "این کار انجام نشد.", "Couldn't do that.")
        }
    }

    fun groupName(c: Context, g: PhoneGroup): String = when (g) {
        PhoneGroup.VOICE -> t(c, "کنترل گوشی با صدا", "Voice control")
        PhoneGroup.LOCK -> t(c, "پرسی روی صفحهٔ قفل", "Purrsi on the lock screen")
        PhoneGroup.SETTINGS -> t(c, "کنترل تنظیمات گوشی", "Phone settings control")
        PhoneGroup.COMM -> t(c, "تماس، پیامک، تقویم و مکان", "Calls, SMS, calendar & location")
        PhoneGroup.MESSAGING -> t(c, "پیام‌رسان‌ها و اعلان‌ها", "Messengers & notifications")
        PhoneGroup.CALLS -> t(c, "مدیریت تماس و مخاطبین", "Calls & contacts")
        PhoneGroup.MEDIA -> t(c, "گالری، فایل‌ها، کلیپ‌بورد و دوربین", "Gallery, files, clipboard & camera")
        PhoneGroup.LIFE -> t(c, "تقویم، قدم‌ها، یادآور مکانی و وضعیت گوشی", "Calendar, steps, place reminders & phone status")
        PhoneGroup.AGENT -> t(c, "دستیار چندمرحله‌ای", "Multi-step agent")
    }

    // ------------------------------------------------------------------ (a) voice control

    private fun a11yOrHelp(c: Context): Pair<DexAccessibilityService?, String?> {
        val s = DexAccessibilityService.get()
        if (s != null) return s to null
        if (!locked(c)) {
            openAccessibilitySettings(c)
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    android.widget.Toast.makeText(c, t(c, "«Purrsi» را در «برنامه‌های نصب‌شده» روشن کنید", "Turn on \"Purrsi\" under Installed apps"),
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        return null to t(c, "برای کنترل گوشی، یک بار «Purrsi» را در تنظیمات دسترسی‌پذیری اندروید روشن کنید.",
            "To control the phone, switch on \"Purrsi\" once in Android Accessibility settings.")
    }

    private fun phone(c: Context, what: String): String {
        val (s, help) = a11yOrHelp(c)
        if (s == null) {
            // a couple of things still work without accessibility
            if (what == "HOME") {
                open(c, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                return t(c, "صفحهٔ اصلی", "Home")
            }
            return help!!
        }
        val action = when (what) {
            "BACK" -> AccessibilityService.GLOBAL_ACTION_BACK
            "HOME" -> AccessibilityService.GLOBAL_ACTION_HOME
            "RECENTS" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "POWER" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
            "LOCK" -> if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN else -1
            "SCREENSHOT" -> if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT else -1
            else -> -1
        }
        if (action < 0) return t(c, "این کار روی این نسخهٔ اندروید ممکن نیست.", "Not possible on this Android version.")
        // a short delay so Purrsi's own bubble / command bar is out of the way (and not in the screenshot)
        main.postDelayed({ s.global(action) }, if (what == "SCREENSHOT") 900L else 350L)
        return when (what) {
            "BACK" -> t(c, "↩ برگشتم", "↩ Back")
            "HOME" -> t(c, "صفحهٔ اصلی", "Home")
            "RECENTS" -> t(c, "برنامه‌های اخیر", "Recent apps")
            "NOTIFICATIONS" -> t(c, "اعلان‌ها", "Notifications")
            "QUICK_SETTINGS" -> t(c, "تنظیمات سریع", "Quick settings")
            "POWER" -> t(c, "منوی خاموش کردن", "Power menu")
            "LOCK" -> t(c, "گوشی قفل شد", "Phone locked")
            else -> t(c, "اسکرین‌شات گرفتم", "Screenshot taken")
        }
    }

    private fun tap(c: Context, label: String): String {
        val (s, help) = a11yOrHelp(c)
        s ?: return help!!
        val hit = s.tapByText(label) ?: return t(c, "«$label» را روی صفحه پیدا نکردم.", "I couldn't find \"$label\" on the screen.")
        return t(c, "زدم روی «${hit.take(40)}»", "Tapped \"${hit.take(40)}\"")
    }

    private fun scroll(c: Context, down: Boolean): String {
        val (s, help) = a11yOrHelp(c)
        s ?: return help!!
        return if (s.scroll(down)) t(c, if (down) "رفتم پایین" else "رفتم بالا", if (down) "Scrolled down" else "Scrolled up")
        else t(c, "چیزی برای اسکرول پیدا نشد.", "Nothing to scroll here.")
    }

    private fun type(c: Context, text: String): String {
        val (s, help) = a11yOrHelp(c)
        s ?: return help!!
        return if (s.typeText(text)) t(c, "نوشتم", "Typed it") else t(c, "جای نوشتنی پیدا نشد؛ اول روی کادر متن بزنید.", "No text box found — tap one first.")
    }

    /** Visible screen text through accessibility (no screenshot, no consent dialog), or null when it is off. */
    fun screenTextOrNull(c: Context): String? {
        if (!enabled(c, PhoneGroup.VOICE)) return null
        return DexAccessibilityService.get()?.screenText()?.takeIf { it.isNotBlank() }
    }

    // ------------------------------------------------------------------ (c) settings

    private fun writeSettingsOrHelp(c: Context): String? {
        if (canWriteSettings(c)) return null
        if (!locked(c)) openWriteSettings(c)
        return t(c, "یک بار اجازهٔ «تغییر تنظیمات سیستم» را به پرسی بدهید.", "Allow Purrsi to \"Modify system settings\" once.")
    }

    private fun brightness(c: Context, how: String): String {
        writeSettingsOrHelp(c)?.let { return it }
        val cr = c.contentResolver
        if (how == "AUTO") {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            return t(c, "نور خودکار روشن شد", "Auto brightness on")
        }
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val cur = runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        val pct = brightnessTarget(how, cur)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceIn(3, 255))
        return t(c, "نور صفحه ${faNum(c, pct)}٪", "Brightness $pct%")
    }

    /** Target brightness in percent for UP / DOWN / MAX / MIN / "40" (pure, unit-tested). */
    fun brightnessTarget(how: String, cur255: Int): Int {
        val curPct = (cur255 * 100 / 255).coerceIn(0, 100)
        return when (how) {
            "MAX" -> 100
            "MIN" -> 5
            "UP" -> (curPct + 20).coerceAtMost(100)
            "DOWN" -> (curPct - 20).coerceAtLeast(5)
            else -> how.toIntOrNull()?.coerceIn(1, 100) ?: curPct
        }
    }

    private fun rotation(c: Context, on: Boolean): String {
        writeSettingsOrHelp(c)?.let { return it }
        Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
        return if (on) t(c, "چرخش خودکار روشن شد", "Auto-rotate on") else t(c, "چرخش خودکار خاموش شد", "Auto-rotate off")
    }

    private fun dndOrHelp(c: Context): String? {
        if (hasDndAccess(c)) return null
        if (!locked(c)) openDndAccess(c)
        return t(c, "یک بار به پرسی اجازهٔ «دسترسی به مزاحم نشوید» بدهید.", "Allow Purrsi \"Do Not Disturb access\" once.")
    }

    private fun dnd(c: Context, on: Boolean): String {
        dndOrHelp(c)?.let { return it }
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        return if (on) t(c, "«مزاحم نشوید» روشن شد", "Do Not Disturb on") else t(c, "«مزاحم نشوید» خاموش شد", "Do Not Disturb off")
    }

    private fun ringer(c: Context, mode: String): String {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val target = when (mode) {
            "SILENT" -> AudioManager.RINGER_MODE_SILENT
            "VIBRATE" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        val ok = runCatching { am.ringerMode = target; true }.getOrDefault(false)
        if (!ok || am.ringerMode != target) {
            dndOrHelp(c)?.let { return it }
            runCatching { am.ringerMode = target }
        }
        return when (target) {
            AudioManager.RINGER_MODE_SILENT -> t(c, "گوشی بی‌صدا شد", "Phone silenced")
            AudioManager.RINGER_MODE_VIBRATE -> t(c, "حالت لرزش", "Vibrate mode")
            else -> t(c, "زنگ گوشی روشن شد", "Ringer on")
        }
    }

    private fun ringVolume(c: Context, dir: String): String {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val adj = if (dir == "DOWN") AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE
        val ok = runCatching { repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_RING, adj, if (it == 1) AudioManager.FLAG_SHOW_UI else 0) }; true }
            .getOrDefault(false)
        if (!ok) dndOrHelp(c)?.let { return it }
        return if (dir == "DOWN") t(c, "صدای زنگ کم شد", "Ring volume down") else t(c, "صدای زنگ زیاد شد", "Ring volume up")
    }

    private fun panel(c: Context, what: String): String {
        val i = when (what) {
            "WIFI" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
            "INTERNET", "DATA" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_WIRELESS_SETTINGS)
            "BLUETOOTH" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "NFC" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_NFC) else Intent(Settings.ACTION_NFC_SETTINGS)
            else -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_VOLUME) else Intent(Settings.ACTION_SOUND_SETTINGS)
        }
        open(c, i)
        return when (what) {
            "WIFI" -> t(c, "وای‌فای — با یک ضربه روشن/خاموش کنید", "Wi-Fi — one tap to switch")
            "BLUETOOTH" -> t(c, "بلوتوث — با یک ضربه روشن/خاموش کنید", "Bluetooth — one tap to switch")
            "INTERNET", "DATA" -> t(c, "اینترنت", "Internet")
            "NFC" -> "NFC"
            else -> t(c, "صداها", "Volumes")
        }
    }

    private fun usage(c: Context, app: String): String {
        if (!hasUsageAccess(c)) {
            openUsageAccess(c)
            return t(c, "یک بار به پرسی «دسترسی به آمار استفاده» بدهید.", "Allow Purrsi \"Usage access\" once.")
        }
        val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val stats = usm.queryAndAggregateUsageStats(start, System.currentTimeMillis())
        val pm = c.packageManager
        val launchable = HashSet<String>()
        runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).forEach { launchable.add(it.activityInfo.packageName) }
        }
        val rows = stats.values
            .filter { it.totalTimeInForeground >= 60_000L && it.packageName != c.packageName && it.packageName in launchable }
            .map { u ->
                val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(u.packageName, 0)).toString() }.getOrDefault(u.packageName)
                Triple(u.packageName, label, u.totalTimeInForeground)
            }
            .sortedByDescending { it.third }
        if (app.isNotBlank()) {
            val hit = rows.firstOrNull { it.first.contains(app, true) || it.second.contains(app, true) }
            val mins = ((hit?.third ?: 0L) / 60_000L).toInt()
            val name = hit?.second ?: app
            return t(c, "امروز ${fmtMin(c, mins)} با $name گذراندید.", "Today you spent ${fmtMin(c, mins)} in $name.")
        }
        val total = (rows.sumOf { it.third } / 60_000L).toInt()
        val top = rows.take(3).joinToString(if (isFa(c)) "، " else ", ") { "${it.second} ${fmtMin(c, (it.third / 60_000L).toInt())}" }
        return t(c, "امروز ${fmtMin(c, total)} با گوشی کار کردید. بیشترین: $top", "Screen time today: ${fmtMin(c, total)}. Top: $top")
    }

    private fun fmtMin(c: Context, m: Int): String {
        val h = m / 60; val r = m % 60
        return if (isFa(c)) {
            if (h > 0) "${faNum(c, h)} ساعت و ${faNum(c, r)} دقیقه" else "${faNum(c, r)} دقیقه"
        } else if (h > 0) "${h}h ${r}m" else "${r} min"
    }

    private fun faNum(c: Context, n: Int): String =
        if (isFa(c)) n.toString().map { ch -> if (ch in '0'..'9') '۰' + (ch - '0') else ch }.joinToString("") else n.toString()

    // ------------------------------------------------------------------ (d) calls, sms, calendar, location

    data class Contact(val name: String, val number: String)

    private fun contacts(c: Context): List<Contact> {
        val out = ArrayList<Contact>()
        c.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )?.use { cur ->
            while (cur.moveToNext() && out.size < 5_000) {
                val n = cur.getString(0) ?: continue
                val num = cur.getString(1) ?: continue
                out += Contact(n, num)
            }
        }
        return out
    }

    fun contactsPublic(c: Context): List<Contact> = contacts(c)
    fun findContactPublic(c: Context, spoken: String): Contact? = findContact(c, spoken)
    fun faDigits(s: String): String = s.map { ch -> if (ch in '0'..'9') '۰' + (ch - '0') else ch }.joinToString("")

    private fun findContact(c: Context, spoken: String): Contact? {
        val all = contacts(c)
        val name = DexControlIntents.bestContact(spoken, all.map { it.name }.distinct()) ?: return null
        return all.firstOrNull { it.name == name }
    }

    private fun isNumber(s: String) = s.replace(Regex("[\\s()+-]"), "").let { it.length >= 3 && it.all { ch -> ch.isDigit() } }

    private fun latinDigits(s: String) = s.map { ch ->
        when (ch) { in '۰'..'۹' -> '0' + (ch - '۰'); in '٠'..'٩' -> '0' + (ch - '٠'); else -> ch }
    }.joinToString("")

    private const val NOTIF_CALL_CONFIRM = 47137

    /**
     * v14.3.4: calls are confirmed first — except in driving mode (hands-free; the name is said aloud instead).
     * v14.3.6 security (owner's choice): hands-free only for a SAVED contact — a bare/unknown number always asks,
     * so a message or web page can't trick the AI into calling a premium number while driving.
     */
    fun callNeedsConfirm(driving: Boolean, savedContact: Boolean = true): Boolean = !driving || !savedContact

    @android.annotation.SuppressLint("MissingPermission")
    private fun call(c: Context, who: String): String {
        val raw = latinDigits(who)
        val number: String
        val label: String
        if (isNumber(raw)) {
            number = raw; label = raw
        } else {
            needPerms(c, listOf(Manifest.permission.READ_CONTACTS), "CALL", who, t(c, "مخاطبین", "contacts")).takeIf { it.isNotEmpty() }?.let { return it }
            val ct = findContact(c, who) ?: return t(c, "«$who» را در مخاطبین پیدا نکردم.", "I couldn't find \"$who\" in your contacts.")
            number = ct.number; label = ct.name
        }
        val uri = Uri.parse("tel:" + Uri.encode(number))
        return if (has(c, Manifest.permission.CALL_PHONE)) {
            if (!callNeedsConfirm(DexMessaging.driving(c), savedContact = label != number)) {
                open(c, Intent(Intent.ACTION_CALL, uri))
                return t(c, "در حال تماس با $label", "Calling $label")
            }
            // v14.3.4 (Bixby-style "moment"): a call is a sensitive action → the same Confirm card as sending/sharing
            DexConfirm.ask(
                c, NOTIF_CALL_CONFIRM, t(c, "با «$label» تماس بگیرم؟", "Call \"$label\"?"),
                if (label != number) "$label • $number" else number,
                t(c, "تماس", "Call")
            ) { cc -> open(cc, Intent(Intent.ACTION_CALL, uri)) }
            t(c, "برای تماس با $label از اعلان «تماس» را بزنید.", "Tap Call in the notification to call $label.")
        } else {
            if (!askedBefore(c, Manifest.permission.CALL_PHONE)) {
                DexPermissionActivity.launch(c, listOf(Manifest.permission.CALL_PHONE), "CALL", who)
                return t(c, "برای تماس مستقیم یک بار اجازه لازم است…", "Direct calls need a one-time permission…")
            }
            open(c, Intent(Intent.ACTION_DIAL, uri))
            t(c, "شمارهٔ $label آماده است؛ دکمهٔ تماس را بزنید", "$label is ready — press call")
        }
    }

    private fun sms(c: Context, payload: String): String {
        val who = payload.substringBefore('|').trim()
        val body = payload.substringAfter('|', "").trim()
        if (who.isBlank()) return t(c, "به چه کسی پیامک بدهم؟", "Who should I text?")
        val raw = latinDigits(who)
        val ct: Contact = if (isNumber(raw)) Contact(raw, raw) else {
            needPerms(c, listOf(Manifest.permission.READ_CONTACTS), "SMS", payload, t(c, "مخاطبین", "contacts")).takeIf { it.isNotEmpty() }?.let { return it }
            findContact(c, who) ?: return t(c, "«$who» را در مخاطبین پیدا نکردم.", "I couldn't find \"$who\" in your contacts.")
        }
        if (body.isBlank() || !has(c, Manifest.permission.SEND_SMS)) {
            if (!has(c, Manifest.permission.SEND_SMS) && !askedBefore(c, Manifest.permission.SEND_SMS) && body.isNotBlank()) {
                DexPermissionActivity.launch(c, listOf(Manifest.permission.SEND_SMS), "SMS", payload)
                return t(c, "برای فرستادن پیامک یک بار اجازه لازم است…", "Sending SMS needs a one-time permission…")
            }
            // no permission → the SMS app opens with everything filled in; the user presses send
            open(c, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(ct.number))).putExtra("sms_body", body))
            return t(c, "پیامک به ${ct.name} آماده است؛ دکمهٔ ارسال را بزنید", "Text to ${ct.name} is ready — press send")
        }
        // never send silently: a confirm notification with «ارسال» / «لغو»
        DexSmsConfirm.ask(c, ct.name, ct.number, body)
        return t(c, "پیامک به ${ct.name}: «${body.take(80)}» — در اعلان «ارسال» را بزنید", "Text to ${ct.name}: \"${body.take(80)}\" — tap Send in the notification")
    }

    private fun readSms(c: Context): String {
        needPerms(c, listOf(Manifest.permission.READ_SMS), "READ_SMS", "", t(c, "خواندن پیامک", "reading SMS")).takeIf { it.isNotEmpty() }?.let { return it }
        val since = System.currentTimeMillis() - 48 * 3_600_000L
        val rows = ArrayList<Triple<String, String, Long>>()
        c.contentResolver.query(
            Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), "date > ?", arrayOf(since.toString()), "date DESC"
        )?.use { cur ->
            while (cur.moveToNext() && rows.size < 5) rows += Triple(cur.getString(0).orEmpty(), cur.getString(1).orEmpty(), cur.getLong(2))
        }
        if (rows.isEmpty()) return t(c, "در دو روز گذشته پیامکی نیامده.", "No texts in the last two days.")
        val names = if (has(c, Manifest.permission.READ_CONTACTS)) runCatching { contacts(c) }.getOrDefault(emptyList()) else emptyList()
        fun nameOf(addr: String): String {
            val tail = addr.filter { it.isDigit() }.takeLast(9)
            return names.firstOrNull { tail.length >= 7 && it.number.filter { ch -> ch.isDigit() }.endsWith(tail) }?.name ?: addr
        }
        val tf = SimpleDateFormat("HH:mm", Locale.US)
        val lines = rows.joinToString("\n") { (a, b, d) -> "• ${nameOf(a)} (${tf.format(Date(d))}): ${b.replace('\n', ' ').take(140)}" }
        return t(c, "آخرین پیامک‌ها:\n$lines", "Latest texts:\n$lines")
    }

    private fun calendar(c: Context, tomorrow: Boolean): String {
        needPerms(c, listOf(Manifest.permission.READ_CALENDAR), "CALENDAR", if (tomorrow) "TOMORROW" else "TODAY", t(c, "تقویم", "calendar"))
            .takeIf { it.isNotEmpty() }?.let { return it }
        val day = Calendar.getInstance().apply {
            if (tomorrow) add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = day.timeInMillis
        val end = start + 24 * 3_600_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, start); ContentUris.appendId(it, end)
        }.build()
        val rows = ArrayList<String>()
        val tf = SimpleDateFormat("HH:mm", Locale.US)
        c.contentResolver.query(
            uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
            null, null, CalendarContract.Instances.BEGIN + " ASC"
        )?.use { cur ->
            while (cur.moveToNext() && rows.size < 8) {
                val title = cur.getString(0).orEmpty().ifBlank { "—" }
                val allDay = cur.getInt(2) == 1
                rows += if (allDay) "• $title (${t(c, "تمام روز", "all day")})" else "• ${tf.format(Date(cur.getLong(1)))} $title"
            }
        }
        val dayWord = if (tomorrow) t(c, "فردا", "tomorrow") else t(c, "امروز", "today")
        if (rows.isEmpty()) return t(c, "$dayWord در تقویم برنامه‌ای ندارید.", "Nothing on your calendar $dayWord.")
        return t(c, "برنامهٔ $dayWord:\n", "Your calendar $dayWord:\n") + rows.joinToString("\n")
    }

    private val geoPool by lazy { Executors.newSingleThreadExecutor() }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun where(c: Context): String {
        needPerms(c, listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), "WHERE", "", t(c, "مکان", "location"))
            .takeIf { it.isNotEmpty() && !has(c, Manifest.permission.ACCESS_COARSE_LOCATION) }?.let { return it }
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (prov in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            val l = runCatching { lm.getLastKnownLocation(prov) }.getOrNull() ?: continue
            if (best == null || l.time > best!!.time) best = l
        }
        val loc = best ?: run {
            if (Build.VERSION.SDK_INT >= 28 && !lm.isLocationEnabled && !locked(c)) open(c, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            return t(c, "مکان گوشی هنوز معلوم نیست؛ «مکان» را روشن کنید و دوباره بپرسید.", "No location yet — turn on Location and ask again.")
        }
        val ageMin = ((System.currentTimeMillis() - loc.time) / 60_000L).toInt()
        val address = runCatching {
            geoPool.submit<String?> {
                val g = Geocoder(c, if (isFa(c)) Locale("fa") else Locale.US)
                g.getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.let { a ->
                    listOfNotNull(a.thoroughfare, a.subLocality, a.locality ?: a.subAdminArea, a.adminArea).distinct().joinToString(if (isFa(c)) "، " else ", ")
                }
            }.get(2_500, TimeUnit.MILLISECONDS)
        }.getOrNull()
        val coords = "%.5f, %.5f".format(Locale.US, loc.latitude, loc.longitude)
        val old = if (ageMin > 15) t(c, " (حدود ${faNum(c, ageMin)} دقیقه پیش)", " (about $ageMin min ago)") else ""
        return if (!address.isNullOrBlank()) t(c, "شما اینجا هستید: $address$old", "You're at: $address$old")
        else t(c, "موقعیت شما: $coords$old", "Your location: $coords$old")
    }
}
