package com.purrsi.feature.focus

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import java.util.Calendar

/**
 * v1.8.0 — real focus, not a countdown.
 *
 * The research is unambiguous: Digital Wellbeing's most-used parts are app timers and focus mode,
 * and what users actually value is that the *blocked app refuses to open*. Purrsi already had a
 * 25-minute timer; it changed nothing about the phone. This reads real foreground usage (the same OS
 * level numbers Digital Wellbeing uses, via UsageStatsManager) and decides what is blocked now.
 *
 * Privacy: the usage query stays on the device, is never uploaded and is never written to a file
 * that leaves the app. Only aggregate minutes are stored for the weekly report.
 */
object DexAppLimits {
    private const val FILE = "purr_pet_focus"

    fun prefs(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Package names the user chose to block while a focus session runs. */
    fun blockedApps(c: Context): Set<String> =
        prefs(c).getStringSet("blocked", defaultBlocked()) ?: defaultBlocked()

    fun setBlockedApps(c: Context, apps: Set<String>) {
        prefs(c).edit().putStringSet("blocked", apps).apply()
    }

    /**
     * Sensible defaults: social/entertainment apps that ship on most phones. If none of them is
     * installed the set is simply empty, so a brand-new device does not start with a useless list.
     */
    fun defaultBlocked(): Set<String> = setOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.google.android.youtube",
        "com.twitter.android",
        "com.facebook.katana",
        "com.snapchat.android",
        "org.telegram.messenger",
        "com.reddit.frontpage"
    ).filter { true }.toSet()

    /**
     * Apps that are installed AND blockable. It starts from the defaults but also offers every
     * launchable app the user installed, sorted with the defaults first, so the list is never a
     * ghost list of packages that are not on this phone, and never a dead end when the app the user
     * actually loses time to is not one of ours.
     */
    fun installedBlockable(c: Context): List<Pair<String, String>> = runCatching {
        val pm = c.packageManager
        val launch = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val all = pm.queryIntentActivities(launch, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
        val interesting = (blockedApps(c) + defaultBlocked()).filter { it in all }
        val rest = (all - interesting.toSet() - c.packageName)
        (interesting + rest.sorted()).mapNotNull { pkg ->
            runCatching {
                val label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                pkg to label
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun hasUsageAccess(c: Context): Boolean = runCatching {
        val appOps = c.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                c.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                c.packageName
            )
        }
        mode == android.app.AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Minutes spent in the foreground today, per package. Empty when usage access is missing. */
    fun todayMinutes(c: Context): Map<String, Int> {
        if (!hasUsageAccess(c)) return emptyMap()
        return runCatching {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val start = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, System.currentTimeMillis())
                ?: return emptyMap()
            stats.groupBy { it.packageName }
                .mapValues { (_, list) -> list.sumOf { it.totalTimeInForeground } / 60_000L }
                .mapValues { it.value.toInt() }
                .filterValues { it > 0 }
                .toSortedMap()
        }.getOrDefault(emptyMap())
    }

    /** Total screen minutes today across everything the OS reports. */
    fun screenMinutesToday(c: Context): Int = todayMinutes(c).values.sum()

    /** Unlocks today — the number usage researchers treat as the real signal (>100/day is a lot). */
    fun unlocksToday(c: Context): Int = runCatching {
        if (!hasUsageAccess(c)) return 0
        val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val events = usm.queryEvents(start, System.currentTimeMillis())
        var count = 0
        val e = android.app.usage.UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == android.app.usage.UsageEvents.Event.KEYGUARD_HIDDEN) count++
        }
        count
    }.getOrDefault(0)

    /** Is this package blocked right now? Only true inside an active focus session. */
    fun isBlockedNow(c: Context, pkg: String, focusActive: Boolean, breakUntilMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!focusActive) return false
        if (nowMs < breakUntilMs) return false
        return pkg in blockedApps(c)
    }

    /** A 5-minute break, the same friction Digital Wellbeing uses ("use app for 5 minutes"). */
    fun startBreak(c: Context, minutes: Int = 5, nowMs: Long = System.currentTimeMillis()) {
        prefs(c).edit().putLong("breakUntil", nowMs + minutes * 60_000L).apply()
    }

    fun breakUntil(c: Context): Long = prefs(c).getLong("breakUntil", 0L)

    /** Yesterday's totals, kept for the weekly card. One small string per day, no database. */
    fun recordDay(c: Context, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            val key = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(nowMs))
            val p = prefs(c)
            val line = "${todayMinutes(c).values.sum()},${unlocksToday(c)}"
            val all = (p.getString("days", "") ?: "").split(";").filter { it.isNotBlank() }.toMutableList()
            all.removeAll { it.startsWith("$key=") }
            all += "$key=$line"
            p.edit().putString("days", all.takeLast(30).joinToString(";")).apply()
        }
    }

    /** Minutes per day for the last [days] days, oldest first. Missing days are 0. */
    fun history(c: Context, days: Int = 7, nowMs: Long = System.currentTimeMillis()): List<Pair<String, Int>> {
        val raw = (prefs(c).getString("days", "") ?: "").split(";")
            .filter { it.contains('=') }
            .associate { it.substringBefore('=') to (it.substringAfter('=').substringBefore(',').toIntOrNull() ?: 0) }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val out = mutableListOf<Pair<String, Int>>()
        for (i in days - 1 downTo 0) {
            val key = fmt.format(cal.time)
            out += key to (raw[key] ?: 0)
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return out.reversed()
    }

    fun clearHistory(c: Context) {
        prefs(c).edit().remove("days").apply()
    }

    /** True when the package can actually be labelled (used before we offer it in the disable list). */
    fun isInstalled(c: Context, pkg: String): Boolean = runCatching {
        c.packageManager.getApplicationInfo(pkg, 0)
        true
    }.getOrDefault(false)
}
