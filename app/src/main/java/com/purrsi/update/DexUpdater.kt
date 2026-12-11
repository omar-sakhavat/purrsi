package com.purrsi.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.purrsi.BuildConfig
import com.purrsi.data.PurrsiPreferences
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.DexNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Purrsi 1.1 — in-app updates through our own small Cloudflare Worker (tools/update-server), no GitHub API in the app.
 *
 *  • the server learns about a new version from GitHub Actions the moment a release is published;
 *  • the app asks it every ~6 h (JobScheduler, network required), whenever Settings opens, and on the
 *    «check for updates» button;
 *  • a newer version → notification → download inside the app → SHA-256 + package + versionCode + same signing key
 *    are all verified → the system installer opens (Android always asks for one «Install» tap for sideloaded apps).
 */
object DexUpdater {

    data class Release(
        val versionCode: Long,
        val versionName: String,
        val url: String,
        val sha256: String,
        val size: Long,
        val notesFa: String,
        val notesEn: String,
        val abi: String
    )

    enum class Phase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, ERROR }

    // UI state (Compose reads these directly)
    val phase = mutableStateOf(Phase.IDLE)
    val progress = mutableIntStateOf(-1)
    val message = mutableStateOf("")
    val latest = mutableStateOf<Release?>(null)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private const val JOB_ID = 47151
    const val NOTIF_ID = 47150
    private const val CHANNEL = "purr_updates"
    private const val PREFS_AUTO = "purr_update_auto_check"
    private const val PREFS_LAST_CHECK = "purr_update_last_check_ms"
    private const val PREFS_NOTIFIED_VC = "purr_update_notified_vc"
    private const val PREFS_PENDING_APK = "purr_update_pending_apk"
    private const val DIR = "ota"

    val serverUrl: String get() = BuildConfig.PURRSI_UPDATE_URL.trim().trimEnd('/')
    fun isConfigured(): Boolean = serverUrl.startsWith("https://")

    // ------------------------------------------------------------------ versions
    @Suppress("DEPRECATION")
    fun installedVersionCode(context: Context): Long = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
    }.getOrDefault(0L)

    fun installedVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("").ifBlank { "?" }

    // ------------------------------------------------------------------ settings
    fun isAutoCheck(context: Context): Boolean = PurrsiPreferences.getPrefs(context).getBoolean(PREFS_AUTO, true)

    fun setAutoCheck(context: Context, on: Boolean) {
        PurrsiPreferences.getPrefs(context).edit().putBoolean(PREFS_AUTO, on).apply()
        schedule(context)
    }

    fun lastCheckMs(context: Context): Long = PurrsiPreferences.getPrefs(context).getLong(PREFS_LAST_CHECK, 0L)

    // ------------------------------------------------------------------ parsing / trust (pure, unit-tested)
    /** Only https on GitHub's own release hosts. */
    fun isTrustedDownloadUrl(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (!u.scheme.equals("https", ignoreCase = true)) return false
        val host = u.host?.lowercase() ?: return false
        return host == "github.com" || host == "objects.githubusercontent.com" || host == "release-assets.githubusercontent.com"
    }

    fun preferredAbi(supportedAbis: Array<String>): String? =
        supportedAbis.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" }

    fun parseRelease(o: JSONObject, expectedAbi: String): Release? {
        val vc = o.optLong("versionCode", 0L)
        val vn = o.optString("versionName", "").trim()
        val url = o.optString("url", "").trim()
        val sha = o.optString("sha256", "").trim().lowercase()
        val size = o.optLong("size", 0L)
        val abi = o.optString("abi", "").trim()
        if (expectedAbi !in setOf("arm64-v8a", "armeabi-v7a") || abi != expectedAbi) return null
        if (vc <= 0 || vn.isBlank() || vn.length > 32) return null
        if (!isTrustedDownloadUrl(url)) return null
        if (!Regex("^[0-9a-f]{64}$").matches(sha)) return null
        if (size !in 1_000_000L..200_000_000L) return null
        fun txt(k: String) = o.optString(k, "").let { if (it == "null") "" else it }.take(1500)
        return Release(vc, vn, url, sha, size, txt("notes_fa"), txt("notes_en"), abi)
    }

    fun isNewer(context: Context, r: Release?): Boolean = r != null && r.versionCode > installedVersionCode(context)

    // ------------------------------------------------------------------ check
    /** Asks the update server. Returns the release when it is newer than the installed app, null when up to date. */
    suspend fun check(context: Context, fromUser: Boolean): Result<Release?> = withContext(Dispatchers.IO) {
        val c = context.applicationContext
        val fa = isFa(c)
        if (!isConfigured()) {
            return@withContext Result.failure(IllegalStateException(if (fa) "به‌روزرسانی داخل برنامه در این نسخه فعال نیست." else "In-app updates are not enabled in this build."))
        }
        if (fromUser) setUi(Phase.CHECKING, -1, if (fa) "در حال بررسی…" else "Checking…")
        runCatching {
            val client = DexNetwork.clientForContext(c).newBuilder()
                .callTimeout(25, TimeUnit.SECONDS).build()
            val abi = preferredAbi(Build.SUPPORTED_ABIS)
                ?: error("This device ABI is not supported by official Purrsi updates")
            val req = Request.Builder()
                .url("$serverUrl/v1/latest?channel=stable&abi=${java.net.URLEncoder.encode(abi, "UTF-8")}&vc=${installedVersionCode(c)}")
                .header("User-Agent", "Purrsi/${installedVersionName(c)} (Android ${Build.VERSION.SDK_INT})")
                .build()
            client.newCall(req).execute().use { resp ->
                PurrsiPreferences.getPrefs(c).edit().putLong(PREFS_LAST_CHECK, System.currentTimeMillis()).apply()
                when {
                    resp.code == 204 -> null
                    !resp.isSuccessful -> error("HTTP ${resp.code}")
                    else -> parseRelease(JSONObject(resp.body?.string().orEmpty()), abi)?.takeIf { isNewer(c, it) }
                }
            }
        }.onSuccess { rel ->
            latest.value = rel
            if (rel == null) {
                setUi(Phase.UP_TO_DATE, -1, if (fa) "آخرین نسخه را داری ✓" else "You're on the latest version ✓")
            } else {
                setUi(Phase.AVAILABLE, -1, if (fa) "نسخهٔ ${rel.versionName} آمده." else "Version ${rel.versionName} is available.")
            }
            DexDiagLog.record("OTA", if (rel == null) "up to date" else "available vc=${rel.versionCode}")
        }.onFailure { e ->
            if (fromUser) setUi(Phase.ERROR, -1, (if (fa) "سرور به‌روزرسانی در دسترس نیست: " else "Update server unreachable: ") + DexDiagLog.sanitizeFreeText(e.message ?: e.javaClass.simpleName, 120))
            DexDiagLog.record("OTA", "check failed: ${e.javaClass.simpleName}")
        }
    }

    // ------------------------------------------------------------------ download + verify
    suspend fun download(context: Context, rel: Release): Result<File> = withContext(Dispatchers.IO) {
        val c = context.applicationContext
        val fa = isFa(c)
        setUi(Phase.DOWNLOADING, 0, if (fa) "در حال دانلود…" else "Downloading…")
        runCatching {
            val dir = File(c.cacheDir, DIR).apply { mkdirs() }
            val safeVersion = rel.versionName.replace(Regex("[^0-9A-Za-z.\\-]"), "_")
            val out = File(dir, "Purrsi-$safeVersion-${rel.abi}.apk")
            dir.listFiles()?.forEach { if (it.name != out.name) it.delete() } // keep only this version + ABI
            if (!(out.exists() && out.length() == rel.size && sha256(out) == rel.sha256)) {
                val tmp = File(dir, out.name + ".part")
                val client = DexNetwork.clientForContext(c).newBuilder()
                    .readTimeout(60, TimeUnit.SECONDS).callTimeout(15, TimeUnit.MINUTES).build()
                client.newCall(Request.Builder().url(rel.url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    // GitHub redirects to its CDN; the final host must still be one of GitHub's
                    if (!isTrustedDownloadUrl(resp.request.url.toString())) error("untrusted redirect")
                    val body = resp.body ?: error("empty body")
                    val total = body.contentLength().takeIf { it > 0 } ?: rel.size
                    if (total > 200_000_000L) error("too big")
                    var done = 0L
                    var last = -1
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { o ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                o.write(buf, 0, n)
                                done += n
                                if (done > rel.size + 1_000_000L) error("larger than announced")
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != last) { last = pct; withContext(Dispatchers.Main) { progress.intValue = pct } }
                            }
                        }
                    }
                }
                if (tmp.length() != rel.size) { tmp.delete(); error("size mismatch") }
                if (sha256(tmp) != rel.sha256) { tmp.delete(); error("checksum mismatch") }
                if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
            }
            verifyApk(c, out, rel)?.let { why -> out.delete(); error(why) }
            out
        }.onSuccess {
            setUi(Phase.READY, 100, if (fa) "دانلود شد و امضا تأیید شد. روی «نصب» بزن." else "Downloaded and verified. Tap Install.")
            DexDiagLog.record("OTA", "downloaded + verified vc=${rel.versionCode}")
        }.onFailure { e ->
            setUi(Phase.ERROR, -1, (if (fa) "دانلود نشد: " else "Download failed: ") + DexDiagLog.sanitizeFreeText(e.message ?: e.javaClass.simpleName, 120))
            DexDiagLog.record("OTA", "download failed: ${e.message}")
        }
    }

    /** null = OK, otherwise the reason it must not be installed. */
    @Suppress("DEPRECATION")
    private fun verifyApk(context: Context, apk: File, rel: Release): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        else android.content.pm.PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return "not an APK"
        if (archive.packageName != context.packageName) return "different app"
        val apkAbis = runCatching {
            ZipFile(apk).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                    .mapNotNull { it.name.split('/').getOrNull(1) }
                    .toSet()
            }
        }.getOrElse { return "invalid APK archive" }
        if (apkAbis != setOf(rel.abi)) return "APK ABI mismatch"
        val vc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archive.longVersionCode else archive.versionCode.toLong()
        if (vc != rel.versionCode || vc <= installedVersionCode(context)) return "version mismatch"
        val mine = pm.getPackageInfo(context.packageName, flags)
        fun certs(pi: android.content.pm.PackageInfo): Set<String> {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.signingInfo?.apkContentsSigners?.toList().orEmpty()
            else pi.signatures?.toList().orEmpty()
            return sigs.map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
        }
        val a = certs(archive)
        return if (a.isNotEmpty() && a == certs(mine)) null else "signature differs"
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun readyApk(context: Context, rel: Release?): File? {
        rel ?: return null
        val safeVersion = rel.versionName.replace(Regex("[^0-9A-Za-z.\\-]"), "_")
        val f = File(File(context.cacheDir, DIR), "Purrsi-$safeVersion-${rel.abi}.apk")
        return f.takeIf {
            it.exists() && it.length() == rel.size &&
                sha256(it) == rel.sha256 && verifyApk(context.applicationContext, it, rel) == null
        }
    }

    // ------------------------------------------------------------------ install
    /** Opens the system installer (call from a visible Activity). Returns false when the user must first allow installs. */
    fun startInstall(activity: android.app.Activity, apk: File): Boolean {
        val fa = isFa(activity)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            PurrsiPreferences.getPrefs(activity).edit().putString(PREFS_PENDING_APK, apk.absolutePath).apply()
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            }
            message.value = if (fa) "«اجازه از این منبع» را روشن کن و به پرسی برگرد؛ نصب خودش ادامه پیدا می‌کند." else "Turn on «Allow from this source» and come back — the install continues by itself."
            return false
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apk)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching { activity.startActivity(i); true }.getOrElse {
            message.value = if (fa) "نصب‌کنندهٔ اندروید باز نشد." else "Couldn't open the Android installer."
            false
        }
    }

    /** MainActivity.onResume: continue an install that waited for the «allow from this source» permission. */
    fun resumePendingInstall(activity: android.app.Activity) {
        val prefs = PurrsiPreferences.getPrefs(activity)
        val path = prefs.getString(PREFS_PENDING_APK, null) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) return
        prefs.edit().remove(PREFS_PENDING_APK).apply()
        val f = File(path)
        if (f.exists() && f.parentFile?.name == DIR) startInstall(activity, f)
    }

    // ------------------------------------------------------------------ background
    fun schedule(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!isConfigured() || !isAutoCheck(context)) { js.cancel(JOB_ID); return }
        if (js.getPendingJob(JOB_ID) != null) return
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, DexUpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.HOURS.toMillis(6), TimeUnit.HOURS.toMillis(1))
            .setPersisted(true) // RECEIVE_BOOT_COMPLETED is declared
            .build()
        runCatching { js.schedule(info) }
    }

    /** Called by [DexUpdateJob]. Posts one notification per new version. */
    suspend fun backgroundCheck(context: Context) {
        val c = context.applicationContext
        if (!isAutoCheck(c)) return
        val rel = check(c, fromUser = false).getOrNull() ?: return
        val prefs = PurrsiPreferences.getPrefs(c)
        if (prefs.getLong(PREFS_NOTIFIED_VC, 0L) >= rel.versionCode) return
        prefs.edit().putLong(PREFS_NOTIFIED_VC, rel.versionCode).apply()
        notifyAvailable(c, rel)
    }

    private fun notifyAvailable(c: Context, rel: Release) {
        val fa = isFa(c)
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, if (fa) "به‌روزرسانی پرسی" else "Purrsi updates", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            c, NOTIF_ID, Intent(c, DexUpdateInstallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notes = (if (fa) rel.notesFa else rel.notesEn).ifBlank { rel.notesFa.ifBlank { rel.notesEn } }
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (fa) "نسخهٔ تازهٔ پرسی آمد: ${rel.versionName}" else "New Purrsi version: ${rel.versionName}")
            .setContentText(notes.ifBlank { if (fa) "برای دانلود و نصب بزن." else "Tap to download and install." })
            .setStyle(NotificationCompat.BigTextStyle().bigText(notes.ifBlank { if (fa) "برای دانلود و نصب بزن." else "Tap to download and install." }))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    // ------------------------------------------------------------------ helpers
    private suspend fun setUi(p: Phase, pct: Int, msg: String) = withContext(Dispatchers.Main) {
        phase.value = p; progress.intValue = pct; message.value = msg
    }

    private fun isFa(c: Context) = runCatching { PurrsiPreferences.getUiLanguage(c) == com.purrsi.data.UiLanguage.FA }.getOrDefault(true)
}
