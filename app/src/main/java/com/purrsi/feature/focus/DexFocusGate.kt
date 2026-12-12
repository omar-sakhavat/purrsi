package com.purrsi.feature.focus

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * v1.8.0 — the part of "real focus" that actually does something.
 *
 * Reading usage stats tells you *after the fact* that you lost 40 minutes. Digital Wellbeing's own
 * description of Focus Mode is that the paused app **cannot be opened** while the mode runs, with a
 * deliberate "use app for 5 minutes" escape hatch. That is what this object implements: when the
 * accessibility service reports a foreground window of a blocked package during a focus session,
 * Purrsi sends the user home and offers a break.
 *
 * Design constraints that come straight from the platform guidance:
 *  - it never reads window content (no `getRootInActiveWindow`, no text), only the package name of
 *    TYPE_WINDOW_STATE_CHANGED events, which the service already receives anyway;
 *  - it refuses to act on system UI, the launcher, Purrsi itself or anything not in the list;
 *  - it is silent when [blockedPackages] is empty, which is the default for a fresh install;
 *  - it debounces: one block per 3 s per package, so a re-entry cannot produce a toast storm.
 *
 * Note the layering: the decision logic lives in pure functions so it can be unit tested without an
 * Android device, and the service is a one-line caller.
 */
object DexFocusGate {

    /** Pure decision: should this foreground package be sent away right now? */
    fun shouldBlock(
        pkg: String?,
        selfPackage: String,
        blocked: Set<String>,
        focusActive: Boolean,
        breakUntilMs: Long,
        lastBlockedAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (!focusActive) return false
        if (pkg.isNullOrBlank()) return false
        if (pkg == selfPackage) return false
        if (pkg == "com.android.systemui") return false
        // launchers and the settings surface must always be reachable, otherwise the phone is bricked
        if (pkg.startsWith("com.android.launcher") || pkg.contains("launcher")) return false
        if (pkg == "com.android.settings") return false
        if (nowMs < breakUntilMs) return false
        if (pkg !in blocked) return false
        // debounce: a single block action, not one per content change
        if (nowMs - lastBlockedAtMs < 3_000L) return false
        return true
    }

    /**
     * The visible-but-not-nagging notice. It is a toast rather than a screen takeover on purpose:
     * blocking should feel like a nudge from the cat, not like the phone breaking.
     */
    fun blockLine(pkg: String, isFa: Boolean): String {
        val name = friendlyName(pkg)
        return if (isFa) "«$name» در حالت تمرکز بسته است — برای ۵ دقیقه استراحت؟" else "«$name» is paused during focus — take 5 minutes?"
    }

    fun breakLine(minutes: Int, isFa: Boolean): String =
        if (isFa) "باشه، ${minutes} دقیقه استراحت" else "Okay, a ${minutes}-minute break"

    fun doneLine(isFa: Boolean): String =
        if (isFa) "تمرکز تمام شد. پرسی می‌گه آفرین." else "Focus finished. Purrsi says well done."

    /** Package → a name a human recognises, for the handful of apps this feature is actually about. */
    fun friendlyName(pkg: String): String = when (pkg) {
        "com.instagram.android" -> "Instagram"
        "com.zhiliaoapp.musically" -> "TikTok"
        "com.google.android.youtube" -> "YouTube"
        "com.twitter.android" -> "X"
        "com.facebook.katana" -> "Facebook"
        "com.snapchat.android" -> "Snapchat"
        "org.telegram.messenger" -> "Telegram"
        "com.reddit.frontpage" -> "Reddit"
        "com.whatsapp" -> "WhatsApp"
        else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    /** Called from the service for every foreground change. Cheap: a few string comparisons. */
    fun onForeground(
        service: AccessibilityService,
        pkg: String,
        focusActive: Boolean,
        blocked: Set<String>,
        breakUntilMs: Long,
        lastBlockedAtMs: Long,
        nowMs: Long,
        isFa: Boolean
    ): Long {
        val block = shouldBlock(
            pkg = pkg,
            selfPackage = service.packageName,
            blocked = blocked,
            focusActive = focusActive,
            breakUntilMs = breakUntilMs,
            lastBlockedAtMs = lastBlockedAtMs,
            nowMs = nowMs
        )
        if (!block) return lastBlockedAtMs
        runCatching {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            android.widget.Toast.makeText(service, blockLine(pkg, isFa), android.widget.Toast.LENGTH_SHORT).show()
        }
        return nowMs
    }

    /** True when this event is a foreground change worth inspecting at all. */
    fun isForegroundEvent(event: AccessibilityEvent?): Boolean =
        event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
}
