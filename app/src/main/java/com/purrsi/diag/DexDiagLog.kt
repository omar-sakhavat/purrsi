package com.purrsi.diag

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowInsets
import androidx.core.content.ContextCompat
import com.purrsi.DexApplication
import com.purrsi.DexNotificationListenerService
import com.purrsi.data.PurrsiPreferences
import com.purrsi.live.CloakTestReport
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * v9.1 Live Phone Telemetry & Diagnostic Ring-Buffer Engine.
 * Captures real-device DisplayCutout geometry, microphone VAD floors, US Edge node latencies,
 * active Gemini 4/3.8 model negotiation, and crash traces — strictly masking all secrets/keys!
 */
object DexDiagLog {

    private const val MAX_EVENTS = 100
    private val events = ArrayDeque<String>(MAX_EVENTS + 4)

    fun maskSecret(secret: String): String {
        val trimmed = secret.trim()
        if (trimmed.isBlank()) return "(empty)"
        if (trimmed.length <= 10) return "***(${trimmed.length} chars)"
        return "${trimmed.take(6)}***...${trimmed.takeLast(4)} (${trimmed.length} chars)"
    }

    fun sanitizeFreeText(message: String, maxLen: Int = 360): String {
        return message
            .replace(Regex("""AIza[0-9A-Za-z_-]{12,}"""), "AIza***REDACTED")
            .replace(Regex("""AQ\.[0-9A-Za-z._-]{12,}"""), "AQ.***REDACTED")
            .replace(Regex("""github_pat_[0-9A-Za-z_]{12,}"""), "github_pat_***REDACTED")
            .replace(Regex("""ghp_[0-9A-Za-z]{12,}"""), "ghp_***REDACTED")
            .replace(
                Regex("""(?i)\b(?:api[\s_-]*key|access[\s_-]*token|authorization|token|secret)\s*[:=]\s*[^\s,;]+"""),
                "[credential redacted]"
            )
            .replace(Regex("""(?i)\b(?:https?://|www\.)[^\s<>()\[\]{}]+"""), "[URL redacted]")
            .replace(Regex("""(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b"""), "[email redacted]")
            .replace(Regex("""(?<![\w])\+?(?:\d[\s().-]*){9,14}\d(?![\w])"""), "[phone redacted]")
            .take(maxLen)
    }

    @Synchronized
    fun record(tag: String, message: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "[$ts][$tag] ${sanitizeFreeText(message)}"
        if (events.size >= MAX_EVENTS) {
            events.removeFirst()
        }
        events.addLast(line)
        // v13.4.2: mirror to logcat so the QA agent can read it even after a process restart
        runCatching { android.util.Log.w("DexDiag", line) } // W: Samsung drops app I-level logs
    }

    /** v14.3.3 (review item 10): a failure that used to be swallowed silently — class + short message only, no user data. */
    fun fail(tag: String, what: String, t: Throwable) {
        record(tag, "$what failed: ${t.javaClass.simpleName}" + (t.message?.let { ": " + it.take(120) } ?: ""))
    }

    @Synchronized
    fun snapshotEvents(): List<String> = events.toList()

    @Synchronized
    fun clear() {
        events.clear()
    }

    /**
     * Inspects real hardware DisplayCutout on Android P+ and caches exact pixel coordinates
     * so we can tune the Selfie Camera Dynamic Island to the user's exact phone screen!
     */
    fun captureWindowCutoutMetrics(context: Context, insets: WindowInsets?) {
        if (insets == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cutout = insets.displayCutout
            val desc = if (cutout == null) {
                "no_display_cutout"
            } else {
                val rects = cutout.boundingRects.joinToString("; ") { r ->
                    "[${r.left},${r.top}-${r.right},${r.bottom} (${r.width()}x${r.height()})]"
                }
                "safeTop=${cutout.safeInsetTop}px, safeBottom=${cutout.safeInsetBottom}px, rects=$rects"
            }
            val prev = PurrsiPreferences.getLastCutoutInfo(context)
            if (prev != desc) {
                PurrsiPreferences.setLastCutoutInfo(context, desc)
                record("CUTOUT", desc)
            }
        }
    }

    fun getAppVersionLabel(context: Context): String {
        return runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            "${pi.versionName} (code=$vCode)"
        }.getOrDefault("9.1.0")
    }

    fun buildFullPhoneReportMarkdown(
        context: Context,
        userNote: String = "",
        liveDiag: CloakTestReport? = null
    ): String {
        val dm = context.resources.displayMetrics
        val cfg = context.resources.configuration
        val nowIso = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val appVer = getAppVersionLabel(context)

        val overlayOk = Settings.canDrawOverlays(context)
        val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val postNotifOk = if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val notifListenerOk = DexNotificationListenerService.isNotificationAccessGranted(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOptIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        val canInstallApk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else true

        val apiKey = PurrsiPreferences.getApiKey(context)
        val verifiedModel = PurrsiPreferences.getVerifiedWorkingModel(context, apiKey)
        val selectedModel = PurrsiPreferences.getChatModel(context)
        val crashTrace = DexApplication.getLastCrashTrace(context)
        val recentLogs = snapshotEvents()

        return buildString {
            appendLine("## 📱 گزارش زنده سخت‌افزار و دیباگ گوشی — Purrsi Mobile `v$appVer`")
            appendLine("- **زمان ثبت:** `$nowIso`")
            if (userNote.isNotBlank()) {
                appendLine()
                appendLine("### 💬 یادداشت و بازخورد کاربر")
                appendLine("> ${sanitizeFreeText(userNote).replace("\n", "\n> ")}")
            }
            appendLine()
            appendLine("### 1) مشخصات گوشی و نمایشگر (`Hardware & DisplayCutout`)")
            appendLine("- **مدل دستگاه:** `${Build.MANUFACTURER} ${Build.BRAND} ${Build.MODEL}` (`product=${Build.PRODUCT}`, `device=${Build.DEVICE}`)")
            appendLine("- **نسخه اندروید:** `Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})` | **معماری پردازنده:** `${Build.SUPPORTED_ABIS.joinToString(",")}`")
            appendLine("- **ابعاد صفحه:** `${dm.widthPixels}x${dm.heightPixels}px` | `density=${dm.density}` (`${dm.densityDpi}dpi`) | `fontScale=${cfg.fontScale}`")
            appendLine("- **مختصات ناچ دوربین (`DisplayCutout`):** `${PurrsiPreferences.getLastCutoutInfo(context)}`")
            appendLine("- **زبان فعال برنامه:** `${PurrsiPreferences.getUiLanguage(context).code}` | **اندازه پرسی:** `${PurrsiPreferences.getPetSizeDp(context)}dp`")

            appendLine()
            appendLine("### 2) وضعیت دسترسی‌ها و قابلیت‌های فعال (`Permissions & State`)")
            appendLine("- `SYSTEM_ALERT_WINDOW (Overlay)`: **$overlayOk**")
            appendLine("- `RECORD_AUDIO (Microphone)`: **$micOk**")
            appendLine("- `POST_NOTIFICATIONS`: **$postNotifOk** | `NotificationListener`: **$notifListenerOk**")
            appendLine("- `IgnoreBatteryOptimizations`: **$batteryOptIgnored** | `CanInstallOTA`: **$canInstallApk**")
            appendLine("- `PetActive`: **${PurrsiPreferences.isServiceEnabled(context)}** | `InNotch`: **${PurrsiPreferences.isCatInsideNotch(context)}** | `DynamicNotch`: **${PurrsiPreferences.isDynamicNotchEnabled(context)}**")
            appendLine("- `3D Accessory`: **`${PurrsiPreferences.getAccessory(context).id}`** | `BeatSync`: **${PurrsiPreferences.isBeatSyncEnabled(context)}** | `Voice`: **`${PurrsiPreferences.getVoiceOption(context).voiceName}`**")

            appendLine()
            appendLine("### 3) وضعیت جمنای و مسیریابی شبکه (`Gemini & Routing`)")
            appendLine("- **کلید جمنای (ماسک‌شده):** `${maskSecret(apiKey)}`")
            appendLine("- **مدل انتخابی کاربر:** `${selectedModel.modelId}` | **مدل تاییدشده (`VerifiedModel`):** `${verifiedModel?.takeIf { it.isNotBlank() } ?: "(هنوز تست نشده)"}`")
            appendLine("- **مسیریاب خودکار بدون تحریم‌شکن:** `${PurrsiPreferences.isRegionCloakEnabled(context)}`")
            appendLine("- **رله اختصاصی:** `${if (PurrsiPreferences.getRelayBaseUrl(context).isBlank()) "(خاموش)" else "فعال"}` | **پروکسی شخصی:** `${if (PurrsiPreferences.getCustomProxy(context).isBlank()) "(خاموش)" else "فعال"}`")
            if (liveDiag != null) {
                appendLine("- **نتیجه تست زنده شبکه در لحظه ارسال:** `ok=${liveDiag.ok}` | `node=${liveDiag.nodeBadge}` | `latency=${liveDiag.latencyMs}ms` | `verifiedModel=${liveDiag.verifiedModel ?: "-"}`")
                appendLine("  - `${sanitizeFreeText(liveDiag.message)}`")
            }

            appendLine()
            appendLine("### 4) وضعیت پایداری و کرش (`Crash Diagnostics`)")
            if (crashTrace.isNullOrBlank()) {
                appendLine("`CLEAN — هیچ کرشی ثبت نشده است (0 crashes)`")
            } else {
                appendLine("```text")
                appendLine(sanitizeFreeText(crashTrace, maxLen = 3500))
                appendLine("```")
            }

            appendLine()
            appendLine("### 5) لاگ زنده رویدادها (`Live Telemetry Ring Buffer — ${recentLogs.size} events`)")
            appendLine("```text")
            if (recentLogs.isEmpty()) {
                appendLine("(هنوز رویدادی در این نشست ثبت نشده است)")
            } else {
                recentLogs.forEach { appendLine(it) }
            }
            appendLine("```")
        }
    }
}
