package com.purrsi.github

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.DexNetwork
import com.purrsi.live.GeminiRegionCloakEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v9.1 GitHub Cloud CI/CD Bridge:
 * 1) 1-Tap In-App OTA Updater (supports both Private & Public GitHub Releases + FileProvider installer)
 * 2) 1-Tap Live Phone Hardware/VAD/Network Telemetry -> GitHub Issues Bridge!
 */
object DexGitHubBridge {

    val otaScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var pendingAutoInstallApkPath: String? = null

    fun resumePendingInstallIfAllowed(context: Context): Boolean {
        val pending = pendingAutoInstallApkPath ?: return false
        val f = File(pending)
        if (!f.exists()) {
            pendingAutoInstallApkPath = null
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canInstall = runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
            if (!canInstall) return false
        }
        pendingAutoInstallApkPath = null
        triggerApkInstall(context, f, "OTA")
        return true
    }

    data class GitHubReleaseInfo(
        val tagName: String,
        val title: String,
        val notes: String,
        val publishedAt: String,
        val htmlUrl: String,
        val apkAssetId: Long,
        val apkName: String,
        val apkSizeBytes: Long,
        val browserDownloadUrl: String,
        val installedVersionName: String,
        val isNewerThanInstalled: Boolean
    )

    data class OtaInstallOutcome(
        val ok: Boolean,
        val needsInstallPermissionGrant: Boolean = false,
        val message: String,
        val cachedApkPath: String? = null
    )

    data class IssueSubmitOutcome(
        val ok: Boolean,
        val issueNumber: Int = 0,
        val issueUrl: String = "",
        val message: String,
        val fallbackReportMarkdown: String = ""
    )

    fun getInstalledVersionName(context: Context): String {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "9.1.0"
        }.getOrDefault("9.1.0")
    }

    fun compareSemanticVersions(remoteTag: String, localVer: String): Int {
        fun parseParts(s: String): List<Int> {
            return Regex("""\d+""").findAll(s).mapNotNull { it.value.toIntOrNull() }.toList()
        }
        val r = parseParts(remoteTag)
        val l = parseParts(localVer)
        val maxLen = maxOf(r.size, l.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv.compareTo(lv)
        }
        return 0
    }

    fun parseReleaseJson(relObj: JSONObject, installedVer: String): GitHubReleaseInfo? {
        val tagName = relObj.optString("tag_name", "").trim()
        if (tagName.isBlank()) return null
        val title = relObj.optString("name", tagName).ifBlank { tagName }
        val body = relObj.optString("body", "").trim()
        val pub = relObj.optString("published_at", "")
        val htmlUrl = relObj.optString("html_url", "")

        val assets = relObj.optJSONArray("assets") ?: JSONArray()
        var chosenAsset: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            if (name.endsWith(".apk", ignoreCase = true)) {
                chosenAsset = a
                break
            }
        }
        if (chosenAsset == null) return null

        val assetId = chosenAsset.optLong("id", 0L)
        val apkName = chosenAsset.optString("name", "Purrsi-Update.apk")
        val apkSize = chosenAsset.optLong("size", 0L)
        // v14.3.6 security: an update is only downloaded from GitHub over HTTPS
        val dlUrl = chosenAsset.optString("browser_download_url", "").takeIf { isTrustedDownloadUrl(it) }.orEmpty()

        return GitHubReleaseInfo(
            tagName = tagName,
            title = title,
            notes = body,
            publishedAt = pub,
            htmlUrl = htmlUrl,
            apkAssetId = assetId,
            apkName = apkName,
            apkSizeBytes = apkSize,
            browserDownloadUrl = dlUrl,
            installedVersionName = installedVer,
            isNewerThanInstalled = compareSemanticVersions(tagName, installedVer) > 0
        )
    }

    suspend fun checkLatestRelease(context: Context): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val repo = PurrsiPreferences.getGitHubRepo(context)
            val token = PurrsiPreferences.getGitHubToken(context)
            val installedVer = getInstalledVersionName(context)
            val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
            val httpClient = DexNetwork.clientForContext(context, isWebSocket = false)

            fun buildGhRequest(url: String): Request {
                val b = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Purrsi-Android")
                if (token.isNotBlank()) {
                    b.header("Authorization", "Bearer ${com.purrsi.data.DexKeyGuard.sanitize(token)}")
                }
                return b.build()
            }

            val latestReq = buildGhRequest("https://api.github.com/repos/$repo/releases/latest")
            var relJson: JSONObject? = null

            httpClient.newCall(latestReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    relJson = JSONObject(raw)
                } else if (resp.code == 404) {
                    val listReq = buildGhRequest("https://api.github.com/repos/$repo/releases?per_page=5")
                    httpClient.newCall(listReq).execute().use { listResp ->
                        val listRaw = listResp.body?.string().orEmpty()
                        if (listResp.isSuccessful) {
                            val arr = JSONArray(listRaw)
                            if (arr.length() > 0) {
                                relJson = arr.optJSONObject(0)
                            } else {
                                error(
                                    if (isFa) "هنوز هیچ نسخه Release در مخزن گیت‌هاب ($repo) منتشر نشده است."
                                    else "No releases published yet in GitHub repo ($repo)."
                                )
                            }
                        } else if (listResp.code == 404 || listResp.code == 401) {
                            error(
                                if (isFa) "مخزن $repo خصوصی (Private) است؛ لطفاً توکن گیت‌هاب (github_pat_...) را در همین بخش بچسبانید و ذخیره کنید."
                                else "Repository $repo is Private; please paste & save your GitHub PAT (github_pat_...) above."
                            )
                        } else {
                            error("GitHub HTTP ${listResp.code}: ${listRaw.take(140)}")
                        }
                    }
                } else if (resp.code == 401 || resp.code == 403) {
                    error(
                        if (isFa) "توکن گیت‌هاب نامعتبر یا منقضی است (HTTP ${resp.code})."
                        else "GitHub token rejected (HTTP ${resp.code})."
                    )
                } else {
                    error("GitHub HTTP ${resp.code}: ${raw.take(140)}")
                }
            }

            val parsed = relJson?.let { parseReleaseJson(it, installedVer) }
                ?: error(
                    if (isFa) "نسخه منتشرشده در گیت‌هاب فاقد فایل نصبی .apk است."
                    else "Latest GitHub release does not contain an .apk asset."
                )

            DexDiagLog.record("OTA", "Checked $repo -> latest=${parsed.tagName}, installed=$installedVer, newer=${parsed.isNewerThanInstalled}")
            parsed
        }
    }

    suspend fun downloadAndInstallReleaseApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgressPercent: (Int) -> Unit = {}
    ): OtaInstallOutcome = withContext(Dispatchers.IO) {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        try {
            val repo = PurrsiPreferences.getGitHubRepo(context)
            val token = PurrsiPreferences.getGitHubToken(context)
            val baseClient = DexNetwork.clientForContext(context, isWebSocket = false)
            val noRedirectClient = baseClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .build()
            val streamClient = baseClient.newBuilder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .build()

            val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
            otaDir.listFiles()?.forEach { runCatching { it.delete() } }
            val outApk = File(otaDir, "Purrsi-${release.tagName.replace(Regex("[^0-9A-Za-z._-]"), "_")}.apk")

            DexDiagLog.record("OTA", "Downloading ${release.apkName} (${release.apkSizeBytes} bytes)...")

            val finalDownloadUrl = if (token.isNotBlank() && release.apkAssetId > 0L) {
                val assetApiUrl = "https://api.github.com/repos/$repo/releases/assets/${release.apkAssetId}"
                val hopReq = Request.Builder()
                    .url(assetApiUrl)
                    .header("Accept", "application/octet-stream")
                    .header("Authorization", "Bearer ${com.purrsi.data.DexKeyGuard.sanitize(token)}")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Purrsi-Android")
                    .build()
                noRedirectClient.newCall(hopReq).execute().use { hopResp ->
                    when (hopResp.code) {
                        301, 302, 303, 307, 308 -> hopResp.header("Location")
                            ?: error("Missing redirect Location from GitHub asset API")
                        200 -> {
                            streamBodyToFile(hopResp.body, release.apkSizeBytes, outApk, onProgressPercent)
                            ""
                        }
                        else -> error("GitHub Asset HTTP ${hopResp.code}")
                    }
                }
            } else {
                release.browserDownloadUrl
            }

            if (finalDownloadUrl.isNotBlank()) {
                val dlReq = Request.Builder()
                    .url(finalDownloadUrl)
                    .header("User-Agent", "Purrsi-Android")
                    .build()
                streamClient.newCall(dlReq).execute().use { dlResp ->
                    if (!dlResp.isSuccessful) {
                        error("Download HTTP ${dlResp.code}")
                    }
                    streamBodyToFile(dlResp.body, release.apkSizeBytes, outApk, onProgressPercent)
                }
            }

            if (!outApk.exists() || outApk.length() < 200_000L) {
                error("فایل دانلودشده ناقص است (${outApk.length()} bytes)")
            }
            val magic = ByteArray(4)
            outApk.inputStream().use { it.read(magic) }
            if (magic[0] != 0x50.toByte() || magic[1] != 0x4B.toByte()) {
                error("فرمت فایل دانلودشده APK معتبر نیست")
            }

            DexDiagLog.record("OTA", "APK verified on disk (${outApk.length()} bytes), launching installer")
            withContext(Dispatchers.Main) {
                triggerApkInstall(context, outApk, release.tagName)
            }
        } catch (t: Throwable) {
            val err = t.message?.take(180) ?: "خطای دانلود"
            DexDiagLog.record("OTA", "OTA failed: $err")
            OtaInstallOutcome(
                ok = false,
                message = if (isFa) "خطا در دریافت آپدیت گیت‌هاب: $err" else "OTA update failed: $err"
            )
        }
    }

    /** v14.3.6: only https links on GitHub's own download hosts. */
    fun isTrustedDownloadUrl(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (!u.scheme.equals("https", ignoreCase = true)) return false
        val host = u.host?.lowercase() ?: return false
        return host == "github.com" || host == "api.github.com" || host == "objects.githubusercontent.com" ||
            host == "release-assets.githubusercontent.com" || host.endsWith(".githubusercontent.com")
    }

    /** v14.3.6: same package name and same signing certificate as the running app. */
    @Suppress("DEPRECATION")
    fun isSameAppAndSigner(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        else android.content.pm.PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return@runCatching false
        if (archive.packageName != context.packageName) return@runCatching false
        val mine = pm.getPackageInfo(context.packageName, flags)
        fun certs(pi: android.content.pm.PackageInfo): Set<String> {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.signingInfo?.apkContentsSigners?.toList().orEmpty()
            else pi.signatures?.toList().orEmpty()
            return sigs.map { java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }.toSet()
        }
        val a = certs(archive)
        a.isNotEmpty() && a == certs(mine)
    }.getOrDefault(false)

    private suspend fun streamBodyToFile(
        body: okhttp3.ResponseBody?,
        expectedBytes: Long,
        outFile: File,
        onProgressPercent: (Int) -> Unit
    ) {
        val b = body ?: error("Empty response body")
        val total = if (b.contentLength() > 0) b.contentLength() else expectedBytes
        var downloaded = 0L
        var lastPct = -1
        b.byteStream().use { input ->
            FileOutputStream(outFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    if (total > 0) {
                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            withContext(Dispatchers.Main.immediate) {
                                onProgressPercent(pct)
                            }
                        }
                    }
                }
                output.flush()
            }
        }
        withContext(Dispatchers.Main.immediate) {
            onProgressPercent(100)
        }
    }

    fun triggerApkInstall(context: Context, apkFile: File, versionLabel: String = ""): OtaInstallOutcome {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        if (!apkFile.exists()) {
            return OtaInstallOutcome(
                ok = false,
                message = if (isFa) "فایل نصبی پیدا نشد." else "APK file not found."
            )
        }
        // v14.3.6 security: the file must be Purrsi, signed with the same key as the installed app
        if (!isSameAppAndSigner(context, apkFile)) {
            runCatching { apkFile.delete() }
            DexDiagLog.record("OTA", "rejected: package or signature mismatch")
            return OtaInstallOutcome(
                ok = false,
                message = if (isFa) "این فایل نسخهٔ اصلی پرسی نیست (امضا فرق دارد)؛ نصب نشد." else "This file is not an official Purrsi build (signature differs) — not installed."
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canInstall = runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
            if (!canInstall) {
                runCatching {
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(permIntent)
                }
                return OtaInstallOutcome(
                    ok = true,
                    needsInstallPermissionGrant = true,
                    cachedApkPath = apkFile.absolutePath.also { pendingAutoInstallApkPath = it },
                    message = if (isFa) {
                        "فایل نسخه $versionLabel دانلود شد. گزینه «اجازه نصب از این منبع» را فعال کرده و به برنامه برگردید."
                    } else {
                        "Downloaded $versionLabel. Enable 'Allow from this source' and return to install."
                    }
                )
            }
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return OtaInstallOutcome(
            ok = true,
            cachedApkPath = apkFile.absolutePath,
            message = if (isFa) {
                "نصب نسخه $versionLabel آماده است. روی «به‌روزرسانی» بزنید."
            } else {
                "Installer opened for $versionLabel. Tap Update."
            }
        )
    }

    suspend fun submitPhoneTelemetryIssue(
        context: Context,
        userNote: String,
        includeLivePing: Boolean = true
    ): IssueSubmitOutcome = withContext(Dispatchers.IO) {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val apiKey = PurrsiPreferences.getApiKey(context)
        val liveDiag = if (includeLivePing && apiKey.isNotBlank()) {
            runCatching { GeminiRegionCloakEngine.testLiveRegionCloak(context, apiKey, isFa) }.getOrNull()
        } else null

        val reportMd = DexDiagLog.buildFullPhoneReportMarkdown(context, userNote, liveDiag)
        val token = PurrsiPreferences.getGitHubToken(context)
        val repo = PurrsiPreferences.getGitHubRepo(context)
        val httpClient = DexNetwork.clientForContext(context, isWebSocket = false)

        if (token.isBlank()) {
            return@withContext IssueSubmitOutcome(
                ok = false,
                fallbackReportMarkdown = reportMd,
                message = if (isFa) {
                    "گزارش فنی آماده شد. برای ارسال خودکار، توکن گیت‌هاب را ذخیره کنید یا از گزینه «کپی / اشتراک» استفاده کنید."
                } else {
                    "Diagnostic report ready. Save a GitHub token to upload directly, or tap Share."
                }
            )
        }

        try {
            val appVer = getInstalledVersionName(context)
            val shortTs = SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date())
            val title = "[Phone-Test] ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}) — v$appVer [$shortTs]"

            val payload = JSONObject().apply {
                put("title", title)
                put("body", reportMd)
                put("labels", JSONArray().put("phone-telemetry"))
            }

            val req = Request.Builder()
                .url("https://api.github.com/repos/$repo/issues")
                .header("Authorization", "Bearer ${com.purrsi.data.DexKeyGuard.sanitize(token)}")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "Purrsi-Android")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val obj = JSONObject(raw)
                    val num = obj.optInt("number", 0)
                    val url = obj.optString("html_url", "")
                    DexDiagLog.record("TELEMETRY", "Submitted phone report -> GitHub Issue #$num")
                    IssueSubmitOutcome(
                        ok = true,
                        issueNumber = num,
                        issueUrl = url,
                        fallbackReportMarkdown = reportMd,
                        message = if (isFa) {
                            "گزارش فنی با شماره #$num در گیت‌هاب ثبت شد."
                        } else {
                            "Diagnostic report submitted as Issue #$num."
                        }
                    )
                } else {
                    IssueSubmitOutcome(
                        ok = false,
                        fallbackReportMarkdown = reportMd,
                        message = if (isFa) {
                            "خطا در ثبت گزارش گیت‌هاب (HTTP ${resp.code}). می‌توانید با دکمه «کپی/اشتراک» گزارش را ارسال کنید."
                        } else {
                            "GitHub Issue HTTP ${resp.code}. Use Share button."
                        }
                    )
                }
            }
        } catch (t: Throwable) {
            IssueSubmitOutcome(
                ok = false,
                fallbackReportMarkdown = reportMd,
                message = if (isFa) {
                    "خطای شبکه هنگام ارسال به گیت‌هاب: ${t.message?.take(100)}"
                } else {
                    "Network error uploading issue: ${t.message?.take(100)}"
                }
            )
        }
    }

    fun copyAndShareReport(context: Context, markdown: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Purrsi Phone Telemetry", markdown))
        }
        runCatching {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Purrsi Mobile Phone Telemetry Report")
                putExtra(Intent.EXTRA_TEXT, markdown)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(shareIntent, "Share Purrsi Telemetry").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }
}
