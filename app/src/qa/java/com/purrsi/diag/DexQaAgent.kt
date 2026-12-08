package com.purrsi.diag

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.mutableStateOf
import com.purrsi.DexApplication
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexKeyGuard
import com.purrsi.data.UiLanguage
import com.purrsi.live.DexNetwork
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.live.GeminiRegionCloakEngine
import com.purrsi.live.LiveState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * v13.4 — Dex QA Agent: on-device test runner + remote diagnostics channel.
 *
 * - Runs real tests on the user's own phone (key, network nodes, chat, live voice, frame/CPU perf,
 *   crash/ANR history from ApplicationExitInfo, own-process logcat).
 * - Optional remote mode (v14.3.6): ONLY test builds, ONLY the «Purrsi Tester» app signed with the same key, ONLY
 *   while the 3-hour switch is on. Whitelisted commands below; no shell / arbitrary code. Secrets are always masked.
 */
object DexQaAgent {

    private const val PREF = "purr_qa_agent"
    private const val K_ENABLED_UNTIL = "enabled_until"
    private const val K_ISSUE = "issue_number"
    private const val K_LAST_ID = "last_handled_comment_id"
    private const val ISSUE_TITLE = "Dex QA Agent channel"
    private const val SESSION_MS = 3L * 60 * 60 * 1000
    private const val MAX_COMMENT = 60_000

    /** UI-observable state for the settings card. */
    val statusText = mutableStateOf("")
    val isRunning = mutableStateOf(false)
    val isLocalTestRunning = mutableStateOf(false)
    val lastLocalReport = mutableStateOf<String?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    @Volatile private var resumedActivity: WeakReference<Activity>? = null
    private lateinit var app: Application

    val HELP = """
        |Dex QA Agent commands (sent by the Purrsi Tester app):
        |/dex help                  this list
        |/dex info                  device, app version, permissions, settings (secrets masked)
        |/dex exitinfo [n]          last n process deaths: crash / ANR (with main-thread trace) / low-memory kill
        |/dex crash                 last recorded Java crash stack trace
        |/dex events                in-app diagnostic timeline (voice turns, disconnect reasons, TTS) incl. previous runs
        |/dex logcat [lines] [word] own-process logcat (default 300 lines)
        |/dex perf [seconds]        CPU per thread, frames/s, slow frames, memory (default 20 s, app must be open)
        |/dex net                   reachability + latency of every cloak node
        |/dex conn                  in-app connection test (same as the settings button)
        |/dex chat <text>           real chat request with the saved key; shows reply or exact error
        |/dex quota                 today's free-quota estimate per model (v14.3.0)
        |/dex model <id> [text]     one direct request to one model (e.g. gemma-4-26b-a4b-it): code, ms, reply
        |/dex modelsee <id>         same with a screenshot of the screen (vision check)
        |/dex local <text>          what the on-phone brain understands (no AI, nothing is executed)
        |/dex web [question]        Tavily web search status; with a question: one real search (hit count, sites, ms) (v14.3.1)
        |/dex voice [seconds]       opens a real Gemini Live voice session briefly (uses the mic), reports states
        |/dex selftest              everything above in one report
        |/dex stop                  turn the agent off
    """.trimMargin() + "\n" + DexQaWave67.HELP + "\n" + DexQaPhone.HELP

    // ---------------------------------------------------------------- lifecycle

    fun install(application: Application) {
        app = application
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { resumedActivity = WeakReference(activity) }
            override fun onActivityPaused(activity: Activity) {
                if (resumedActivity?.get() === activity) resumedActivity = null
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        if (isEnabled(application)) startLoop(application)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getLong(K_ENABLED_UNTIL, 0L) > System.currentTimeMillis()

    fun setEnabled(ctx: Context, on: Boolean) {
        val c = ctx.applicationContext
        prefs(c).edit().putLong(K_ENABLED_UNTIL, if (on) System.currentTimeMillis() + SESSION_MS else 0L).apply()
        if (on) startLoop(c) else stopLoop(c)
    }

    private fun isFa(ctx: Context) = PurrsiPreferences.getUiLanguage(ctx) == UiLanguage.FA

    private fun stopLoop(ctx: Context) {
        isRunning.value = false
        statusText.value = if (isFa(ctx)) "خاموش" else "Off"
    }

    /**
     * v14.3.6 security: Purrsi itself no longer talks to GitHub (no token, no polling, nobody else's comments).
     * The separate «Purrsi Tester» app (same signing key only) does the networking and reaches these commands
     * through [DexQaProvider], which is compiled in only for test builds and works only while this switch is on.
     */
    private fun startLoop(ctx: Context) {
        isRunning.value = true
        statusText.value = if (isFa(ctx)) "روشن — «پرسی تستر» می‌تواند وصل شود (تا ۳ ساعت)" else "On — Purrsi Tester can connect (up to 3 h)"
    }

    /** Local "run full test" button: runs selftest and shows it (Copy) — nothing is uploaded. */
    fun runLocalSelfTest(ctx: Context) {
        if (isLocalTestRunning.value) return
        val c = ctx.applicationContext
        isLocalTestRunning.value = true
        scope.launch {
            val report = runCatching { cmdSelfTest(c) }.getOrElse { "selftest error: ${it.message}" }
            withContext(Dispatchers.Main) {
                lastLocalReport.value = maskSecrets(report)
                isLocalTestRunning.value = false
            }
        }
    }

    /** Called by [DexQaProvider] (binder thread). Masks secrets; "stop" turns the session off. */
    fun runForTester(ctx: Context, cmd: String): String {
        val c = ctx.applicationContext
        if (!isEnabled(c)) return "test mode is off on the phone (Settings → QA agent)"
        DexDiagLog.record("QA", "tester cmd (${cmd.length}ch)")
        val timeout = if (cmd.trim().lowercase(Locale.US).startsWith("agent")) 170_000L else 110_000L
        val out = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(timeout) { runCatching { execute(c, cmd) }.getOrElse { "agent error: ${it.javaClass.simpleName}: ${it.message}" } }
                ?: "timeout after ${timeout / 1000} s"
        }
        if (cmd.trim().lowercase(Locale.US).startsWith("stop")) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { setEnabled(c, false) }
        }
        return maskSecrets(out).take(MAX_COMMENT)
    }

    // ---------------------------------------------------------------- command router

    suspend fun execute(ctx: Context, raw: String): String {
        val parts = raw.split(Regex("\\s+"), limit = 3).filter { it.isNotBlank() }
        val name = parts.getOrNull(0)?.lowercase(Locale.US) ?: "help"
        val a1 = parts.getOrNull(1)
        return when (name) {
            "help" -> HELP
            "info", "ping" -> cmdInfo(ctx)
            "exitinfo" -> cmdExitInfo(ctx, a1?.toIntOrNull()?.coerceIn(1, 20) ?: 8)
            "crash" -> DexApplication.getLastCrashTrace(ctx) ?: "no recorded Java crash"
            "events" -> cmdEvents()
            "logcat" -> cmdLogcat(a1?.toIntOrNull()?.coerceIn(20, 3000) ?: 300,
                if (a1?.toIntOrNull() == null) a1 else parts.getOrNull(2))
            "perf" -> cmdPerf(ctx, a1?.toIntOrNull()?.coerceIn(5, 60) ?: 20)
            "net" -> cmdNet(ctx)
            "conn" -> cmdConn(ctx)
            "chat" -> cmdChat(ctx, raw.substringAfter("chat", "").trim().ifBlank { "Reply with exactly: OK" })
            // v14.3.0
            "quota" -> cmdQuota(ctx)
            "model" -> cmdModel(ctx, a1.orEmpty(), parts.getOrNull(2).orEmpty().ifBlank { "سلام! در یک جمله خودت را معرفی کن." }, image = false)
            "modelsee" -> cmdModel(ctx, a1.orEmpty(), "What is on this screen? One short sentence.", image = true)
            "local" -> cmdLocal(ctx, raw.substringAfter("local", "").trim())
            "web" -> cmdWeb(ctx, raw.substringAfter("web", "").trim())
            "voice" -> cmdVoice(ctx, a1?.toIntOrNull()?.coerceIn(5, 30) ?: 12)
            "selftest" -> cmdSelfTest(ctx)
            "stop" -> "agent stopping"
            // v14.0.1: waves 6 + 7
            "ocr" -> DexQaWave67.cmdOcr(ctx)
            "intents" -> DexQaWave67.cmdIntents(raw.substringAfter("intents", "").trim().ifBlank { null })
            "vnote" -> DexQaWave67.cmdVoiceNote(ctx, a1?.toIntOrNull()?.coerceIn(3, 20) ?: 6)
            "see" -> DexQaWave67.cmdSee(ctx, raw.substringAfter("see", "").trim().ifBlank { null })
            "game" -> DexQaWave67.cmdGame(ctx)
            "pet" -> DexQaWave67.cmdPet(ctx)
            "walk" -> DexQaWave67.cmdWalk(ctx)
            "wave67" -> DexQaWave67.cmdAll(ctx)
            // v14.1: phone access
            "phone" -> DexQaPhone.cmdPhone(ctx)
            "phonetest" -> DexQaPhone.cmdPhoneTest(raw.substringAfter("phonetest", "").trim().ifBlank { null })
            "phonedo" -> DexQaPhone.cmdPhoneDo(ctx, a1)
            // v14.2
            "phonerun" -> DexQaPhone.cmdPhoneRun(ctx, raw.substringAfter("phonerun", "").trim())
            "agent" -> DexQaPhone.cmdAgent(ctx, raw.substringAfter("agent", "").trim().ifBlank { null })
            else -> "unknown command '$name'\n\n$HELP"
        }
    }

    // ---------------------------------------------------------------- commands

    fun cmdInfo(ctx: Context): String {
        val sb = StringBuilder()
        val dm = ctx.resources.displayMetrics
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        sb.appendLine("app        : ${DexDiagLog.getAppVersionLabel(ctx)}")
        sb.appendLine("device     : ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        sb.appendLine("abi        : ${Build.SUPPORTED_ABIS.joinToString()}")
        sb.appendLine("screen     : ${dm.widthPixels}x${dm.heightPixels} @${dm.densityDpi}dpi, refresh ${refreshRate(ctx)} Hz")
        sb.appendLine("memClass   : ${am.memoryClass} MB, lowRam=${am.isLowRamDevice}")
        sb.appendLine("overlay    : ${Settings.canDrawOverlays(ctx)}")
        sb.appendLine("mic        : ${granted(Manifest.permission.RECORD_AUDIO)}")
        if (Build.VERSION.SDK_INT >= 33) sb.appendLine("notif      : ${granted(Manifest.permission.POST_NOTIFICATIONS)}")
        sb.appendLine("batteryOpt : ignoring=${pm.isIgnoringBatteryOptimizations(ctx.packageName)}, powerSave=${pm.isPowerSaveMode}")
        sb.appendLine("ui lang    : ${PurrsiPreferences.getUiLanguage(ctx)}")
        // v14.3.3 (item 9): is the Baseline Profile installed / compiled yet?
        sb.appendLine("profile    : ${runCatching {
            val st = androidx.profileinstaller.ProfileVerifier.getCompilationStatusAsync().get(2, java.util.concurrent.TimeUnit.SECONDS)
            "result=${st.profileInstallResultCode} compiled=${st.isCompiledWithProfile} enqueued=${st.hasProfileEnqueuedForCompilation()}"
        }.getOrElse { it.javaClass.simpleName }}")
        sb.appendLine("chat model : ${runCatching { PurrsiPreferences.getChatModel(ctx).modelId }.getOrDefault("?")}")
        sb.appendLine("api key    : ${keySummary(PurrsiPreferences.getApiKey(ctx))}")
        sb.appendLine("alt key    : ${keySummary(runCatching { PurrsiPreferences.getNoVpnAltKey(ctx) }.getOrDefault(""))}")
        sb.appendLine("nodes      : ${runCatching { GeminiRegionCloakEngine.buildOrderedCandidateNodes(ctx).joinToString { maskUrl(it.baseUrl) } }.getOrDefault("?")}")
        sb.appendLine()
        sb.appendLine("-- preferences (secrets masked) --")
        runCatching {
            PurrsiPreferences.getPrefs(ctx).all.toSortedMap().forEach { (k, v) ->
                sb.appendLine("$k = ${maskPref(k, v)}")
            }
        }
        return sb.toString()
    }

    private val SECRET_WORDS = listOf("key", "token", "secret", "pass", "relay", "url", "auth", "cookie")
    private val PRIVATE_WORDS = listOf(
        "history", "memor", "note", "clip", "notif", "alert", "reminder", "_text", "json", "message", "msg",
        "chat_log", "transcript", "summary", "prompt", "contact", "address", "home", "work_loc", "location", "name", "todo", "task"
    )

    /** v14.0.2 — what a preference may show on the (GitHub) QA channel: secrets and personal content only as a length. */
    fun maskPref(k: String, v: Any?): String {
        val lk = k.lowercase(Locale.US)
        val len = v?.toString()?.length ?: 0
        return when {
            v is Boolean || v is Int || v is Long || v is Float -> v.toString()
            SECRET_WORDS.any { lk.contains(it) } -> "<masked $len chars>"
            PRIVATE_WORDS.any { lk.contains(it) } -> "<$len chars>"
            len > 60 -> "<$len chars>"
            else -> v.toString()
        }
    }

    /** v14.0.3 — only the host of a relay/proxy URL (the private relay path is a secret). */
    fun maskUrl(u: String): String = runCatching {
        val uri = java.net.URI(u.trim())
        val path = uri.path.orEmpty().trim('/')
        "${uri.scheme}://${uri.host}" + if (path.isNotEmpty()) "/<${path.length} chars>" else ""
    }.getOrDefault("<${u.length} chars>")

    private fun keySummary(k: String): String {
        if (k.isBlank()) return "(none)"
        val clean = DexKeyGuard.sanitize(k)
        val shape = when {
            clean.startsWith("AIza") && clean.length == 39 -> "AIza format OK"
            clean.startsWith("AIza") -> "AIza but length ${clean.length} (expected 39)"
            clean.startsWith("AQ.") -> "AQ. format"
            else -> "unknown format"
        }
        val dirty = if (clean != k.trim()) ", had invisible/extra chars" else ""
        return "${clean.take(4)}…${clean.takeLast(2)} (${clean.length} chars, $shape$dirty)"
    }

    private fun refreshRate(ctx: Context): String = runCatching {
        @Suppress("DEPRECATION")
        val d = (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
        String.format(Locale.US, "%.0f", d.refreshRate)
    }.getOrDefault("?")

    fun cmdExitInfo(ctx: Context, n: Int): String {
        if (Build.VERSION.SDK_INT < 30) return "ApplicationExitInfo needs Android 11+"
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val list = runCatching { am.getHistoricalProcessExitReasons(ctx.packageName, 0, n) }.getOrElse { return "exitinfo error: ${it.message}" }
        if (list.isEmpty()) return "no recorded process exits"
        val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        list.forEachIndexed { i, e ->
            sb.appendLine("#$i ${fmt.format(Date(e.timestamp))}  ${reasonName(e.reason)}  status=${e.status} importance=${e.importance} pss=${e.pss / 1024}MB rss=${e.rss / 1024}MB")
            e.description?.takeIf { it.isNotBlank() }?.let { sb.appendLine("    desc: ${it.take(300)}") }
            if (e.reason == ApplicationExitInfo.REASON_ANR || e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                e.reason == ApplicationExitInfo.REASON_CRASH) {
                val trace = runCatching { e.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                if (!trace.isNullOrBlank()) {
                    val main = extractMainThread(trace)
                    sb.appendLine("    trace (main thread):")
                    main.lineSequence().take(45).forEach { sb.appendLine("      $it") }
                }
            }
        }
        return sb.toString()
    }

    private fun extractMainThread(trace: String): String {
        val start = trace.indexOf("\"main\"")
        if (start < 0) return trace.take(3000)
        val end = trace.indexOf("\n\n", start).let { if (it < 0) trace.length else it }
        return trace.substring(start, end)
    }

    @androidx.annotation.RequiresApi(30)
    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_CRASH -> "CRASH(java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH(native)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY(killed by system)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED(killed)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED(force stop/swipe)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "REASON_$r"
    }

    fun cmdEvents(): String {
        val live = DexDiagLog.snapshotEvents()
        val fromLog = cmdLogcat(3000, "DexDiag")
        return "-- this process --\n" + live.joinToString("\n").ifBlank { "(none)" } +
            "\n\n-- logcat (includes earlier processes) --\n" + fromLog.lineSequence().toList().takeLast(150).joinToString("\n")
    }

    fun cmdLogcat(lines: Int, word: String?): String {
        val out = runCatching {
            val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main,system,crash", "-t", lines.toString())
                .redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            text
        }.getOrElse { return "logcat error: ${it.message}" }
        val filtered = if (word.isNullOrBlank()) out
        else out.lineSequence().filter { it.contains(word, ignoreCase = true) }.joinToString("\n")
        return maskSecrets(filtered).takeLast(MAX_COMMENT - 2000).ifBlank { "(no matching lines)" }
    }

    internal fun maskSecrets(s: String): String = s
        .replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "AIza***")
        .replace(Regex("gh[pousr]_[0-9A-Za-z]{20,}"), "gh*_***")
        .replace(Regex("github_pat_[0-9A-Za-z_]{20,}"), "github_pat_***")

    // ---- perf

    private class ThreadSample(val name: String, val ticks: Long)

    private fun readProcTicks(path: String): Pair<String, Long>? = runCatching {
        val st = File(path).readText()
        val name = st.substringAfter('(').substringBeforeLast(')')
        val rest = st.substringAfterLast(") ").split(' ')
        // rest[0] = state (field 3) → utime field 14 = rest[11], stime field 15 = rest[12]
        name to (rest[11].toLong() + rest[12].toLong())
    }.getOrNull()

    private fun sampleThreads(): Map<String, ThreadSample> {
        val m = HashMap<String, ThreadSample>()
        File("/proc/self/task").listFiles()?.forEach { t ->
            readProcTicks("${t.path}/stat")?.let { (n, ticks) -> m[t.name] = ThreadSample(n, ticks) }
        }
        return m
    }

    suspend fun cmdPerf(ctx: Context, seconds: Int): String {
        val hz = runCatching { Os.sysconf(OsConstants._SC_CLK_TCK) }.getOrDefault(100L).coerceAtLeast(1L)
        val cores = Runtime.getRuntime().availableProcessors()
        val activity = resumedActivity?.get()
        val frames = ArrayList<Long>(4096)
        val frameThread: HandlerThread? = if (activity != null) HandlerThread("purr-qa-frames").also { it.start() } else null
        val listener: Window.OnFrameMetricsAvailableListener? = if (activity != null) {
            Window.OnFrameMetricsAvailableListener { _, fm, _ ->
                val d = fm.getMetric(FrameMetrics.TOTAL_DURATION)
                synchronized(frames) { frames.add(d) }
            }
        } else null
        if (activity != null && listener != null && frameThread != null) {
            val h = Handler(frameThread.looper)
            withContext(Dispatchers.Main) {
                runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, h) }
            }
        }
        val proc0 = readProcTicks("/proc/self/stat")?.second ?: 0L
        val thr0 = sampleThreads()
        val t0 = System.nanoTime()
        delay(seconds * 1000L)
        val wallS = (System.nanoTime() - t0) / 1e9
        val proc1 = readProcTicks("/proc/self/stat")?.second ?: 0L
        val thr1 = sampleThreads()
        if (activity != null && listener != null) {
            withContext(Dispatchers.Main) { runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) } }
        }
        frameThread?.quitSafely()
        val mi = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        val cpuPct = (proc1 - proc0).toDouble() / hz / wallS * 100.0

        val sb = StringBuilder()
        sb.appendLine("window      : ${activity?.javaClass?.simpleName ?: "(no activity in foreground — frame stats unavailable)"}")
        sb.appendLine("duration    : ${"%.1f".format(Locale.US, wallS)} s, cores=$cores")
        sb.appendLine("process CPU : ${"%.1f".format(Locale.US, cpuPct)}% of one core")
        val tops = thr1.mapNotNull { (tid, s) ->
            val before = thr0[tid]?.ticks ?: 0L
            val d = s.ticks - before
            if (d > 0) s.name to d else null
        }.sortedByDescending { it.second }.take(8)
        sb.appendLine("top threads :")
        tops.forEach { (n, d) -> sb.appendLine("   ${n.padEnd(18)} ${"%.1f".format(Locale.US, d.toDouble() / hz / wallS * 100)}%") }
        val fr = synchronized(frames) { frames.toList() }.sorted()
        if (activity != null) {
            val budgetNs = (1e9 / (refreshRate(ctx).toDoubleOrNull() ?: 60.0)).toLong()
            val slow = fr.count { it > budgetNs }
            val veryslow = fr.count { it > 700_000_000L / 10 } // >70 ms
            fun pct(p: Double) = if (fr.isEmpty()) 0.0 else fr[((fr.size - 1) * p).toInt()] / 1e6
            sb.appendLine("frames      : ${fr.size} rendered (${"%.1f".format(Locale.US, fr.size / wallS)}/s) — idle screen should be ~0/s")
            sb.appendLine("slow frames : $slow over budget ${budgetNs / 1_000_000.0} ms, $veryslow over 70 ms")
            sb.appendLine("frame ms    : p50 ${"%.1f".format(Locale.US, pct(0.5))}  p90 ${"%.1f".format(Locale.US, pct(0.9))}  p99 ${"%.1f".format(Locale.US, pct(0.99))}  max ${"%.1f".format(Locale.US, (fr.lastOrNull() ?: 0L) / 1e6)}")
        }
        sb.appendLine("memory      : PSS ${mi.totalPss / 1024} MB (java ${mi.dalvikPss / 1024}, native ${mi.nativePss / 1024}, other ${mi.otherPss / 1024})")
        return sb.toString()
    }

    // ---- network / AI

    fun cmdNet(ctx: Context): String {
        val client = DexNetwork.clientForContext(ctx, isWebSocket = false)
        val sb = StringBuilder()
        val nodes = runCatching { GeminiRegionCloakEngine.buildOrderedCandidateNodes(ctx) }.getOrElse { return "nodes error: ${it.message}" }
        val targets = nodes.map { it.baseUrl } + listOf("https://generativelanguage.googleapis.com", "https://api.github.com")
        val urlRe = Regex("https?://[^\\s,)]+")
        targets.distinct().forEach { t ->
            val url = urlRe.find(t)?.value ?: return@forEach
            val t0 = System.currentTimeMillis()
            val r = runCatching {
                client.newCall(Request.Builder().url(url).get().header("User-Agent", "Purrsi-QA").build()).execute().use { it.code }
            }
            val ms = System.currentTimeMillis() - t0
            sb.appendLine("${maskUrl(url).take(70).padEnd(70)} ${r.map { "HTTP $it" }.getOrElse { "FAIL ${it.javaClass.simpleName}: ${it.message?.take(80)}" }}  ${ms}ms")
        }
        return sb.toString()
    }

    fun cmdConn(ctx: Context): String {
        val key = PurrsiPreferences.getApiKey(ctx)
        if (key.isBlank()) return "no API key saved"
        val t0 = System.currentTimeMillis()
        val r = runCatching { GeminiRegionCloakEngine.testLiveRegionCloak(ctx, key, isFa(ctx)) }
            .getOrElse { return "connection test threw ${it.javaClass.simpleName}: ${it.message}" }
        return "ok=${r.ok} badge=${r.nodeBadge} latency=${r.latencyMs}ms model=${r.verifiedModel}\nmessage: ${r.message}\n(total ${System.currentTimeMillis() - t0} ms)"
    }

    suspend fun cmdChat(ctx: Context, text: String): String {
        if (PurrsiPreferences.getApiKey(ctx).isBlank()) return "no API key saved"
        val t0 = System.currentTimeMillis()
        // v14.3.2: same web step as the chat screen (Tavily only for fresh-fact questions)
        val web = com.purrsi.live.DexWebSearch.augment(ctx, text, PurrsiPreferences.getUiLanguage(ctx) == com.purrsi.data.UiLanguage.FA)
        val webMs = System.currentTimeMillis() - t0
        val prompt = if (web != null && web.block.isNotBlank()) web.block.trim() + "\n\nUSER QUESTION: " + text.take(500) else text.take(500)
        val r = withTimeoutOrNull(90_000) { GeminiChatClient.runQuickPrompt(ctx, prompt) }
            ?: return "chat timed out after 90 s"
        val ms = System.currentTimeMillis() - t0
        val webLine = if (web == null) "web: not needed" else "web: ${web.hits.size} hits in ${webMs}ms" + (web.error?.let { " ($it)" } ?: "") +
            web.hits.joinToString("") { " · " + it.domain }
        return r.fold(
            onSuccess = { (reply, src) -> "PASS in ${ms}ms\nreply: ${reply.take(1500)}\nsources: ${src.size}\n$webLine" },
            onFailure = { "FAIL in ${ms}ms\nerror: ${it.message?.take(1500)}" }
        )
    }

    private suspend fun cmdWeb(ctx: Context, q: String): String {
        val ws = com.purrsi.live.DexWebSearch
        val head = "key=" + (if (ws.hasKey(ctx)) "set" else "none (keyless mode)") + " used this month=${ws.usedThisMonth(ctx)}/${ws.MONTHLY_FREE}" +
            (if (ws.keylessPausedUntil(ctx) > System.currentTimeMillis()) " keyless paused" else "")
        if (q.isBlank()) return head + "\nneedsWeb samples: " + listOf("آخرین اخبار هرات", "قیمت طلا امروز", "ساعت چنده", "یک شعر بگو", "who won the match yesterday").joinToString { "${it.take(14)}=${ws.needsWeb(it)}" }
        val r = ws.search(ctx, q) ?: return "$head\nno search (keyless paused after a rate limit)"
        return "$head\nneedsWeb=${ws.needsWeb(q)} topic=${ws.topicOf(q)} hits=${r.hits.size} ms=${r.ms}" + (r.error?.let { " error=$it" } ?: "") +
            r.hits.joinToString("") { "\n- ${it.domain} (${it.snippet.length} chars)" }
    }

    fun cmdQuota(ctx: Context): String {
        val sb = StringBuilder(com.purrsi.live.DexQuotaMeter.line(ctx, false)).append('\n')
        val s = com.purrsi.live.DexQuotaMeter.summary(ctx)
        sb.append("requests counted today: ${s.usedToday}; fastLow=${com.purrsi.live.DexQuotaMeter.isFastLow(ctx)}\n")
        GeminiRegionCloakEngine.defaultMultimodalModelChain.forEach { m ->
            sb.append("  $m used=${com.purrsi.live.DexQuotaMeter.used(ctx, m)} left=${com.purrsi.live.DexQuotaMeter.remaining(ctx, m) ?: "?"} " +
                "cooldown=${GeminiRegionCloakEngine.cooldownRemainingMs(m) / 1000}s\n")
        }
        return sb.toString()
    }

    /** One raw request to one model (no fallback) — proves a model id works on this key / tier. */
    suspend fun cmdModel(ctx: Context, model: String, text: String, image: Boolean): String = withContext(Dispatchers.IO) {
        val key = PurrsiPreferences.getApiKey(ctx)
        if (key.isBlank()) return@withContext "no API key saved"
        if (model.isBlank()) return@withContext "usage: /dex model <model-id> [text]"
        val parts = JSONArray().put(JSONObject().put("text", text.take(400)))
        if (image) {
            val b64 = qaScreenshotB64()
                ?: return@withContext "no screenshot available (accessibility screenshot needs API 30+ and the Purrsi accessibility service)"
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
        }
        val gen = JSONObject().put("maxOutputTokens", 200)
        GeminiRegionCloakEngine.defaultThinkingLevel(model)?.let { gen.put("thinkingConfig", JSONObject().put("thinkingLevel", it)) }
        val payload = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "You are Purrsi, a short and friendly phone assistant."))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", gen)
        val t0 = System.currentTimeMillis()
        val r = GeminiRegionCloakEngine.executeGeminiPost(ctx, "/v1beta/models/$model:generateContent", key, payload.toString())
        val ms = System.currentTimeMillis() - t0
        r.fold(
            onSuccess = { resp ->
                val txt = if (resp.isSuccessful) GeminiChatClient.extractGeminiText(resp.body).orEmpty() else ""
                "HTTP ${resp.httpCode} in ${ms}ms via ${resp.nodeUsed.id}\n" +
                    (if (resp.isSuccessful) "reply: ${txt.take(600)}" else "body: ${resp.body.take(600)}")
            },
            onFailure = { "FAIL in ${ms}ms: ${it.message?.take(300)}" }
        )
    }

    private suspend fun qaScreenshotB64(): String? = withTimeoutOrNull(4_000) {
        val a11y = com.purrsi.feature.control.DexAccessibilityService.get() ?: return@withTimeoutOrNull null
        val d = kotlinx.coroutines.CompletableDeferred<android.graphics.Bitmap?>()
        withContext(Dispatchers.Main) { a11y.screenshot { d.complete(it) } }
        val bmp = d.await() ?: return@withTimeoutOrNull null
        withContext(Dispatchers.Default) {
            runCatching { com.purrsi.feature.vision.DexScreenSee.toJpegBase64(bmp, 720, 70) }.getOrNull().also { bmp.recycle() }
        }
    }

    /** What the on-phone brain makes of [text] — classification only, nothing runs. */
    fun cmdLocal(ctx: Context, text: String): String {
        if (text.isBlank()) return "usage: /dex local <text>"
        return com.purrsi.feature.offline.DexLocalBrain.explainForQa(ctx, text)
    }

    suspend fun cmdVoice(ctx: Context, seconds: Int): String {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return "SKIP: microphone permission not granted (open the app and tap the mic once)"
        }
        val key = PurrsiPreferences.getApiKey(ctx)
        if (key.isBlank()) return "no API key saved"
        // v1.0.1: the test client claims the microphone, which hangs up the user's own voice chat — never do that
        if (GeminiLiveClient.anyVoiceSessionActive()) {
            return "SKIP: a voice chat is running on the phone right now — the test would hang it up. Try again when it ends."
        }
        val log = StringBuilder()
        val t0 = System.currentTimeMillis()
        val client = withContext(Dispatchers.Main) { GeminiLiveClient(ctx) }
        var reachedListening = -1L
        var sawError = false
        try {
            withContext(Dispatchers.Main) { client.connect(key) }
            var last: LiveState? = null
            var lastErr: String? = null
            val deadline = t0 + seconds * 1000L
            while (System.currentTimeMillis() < deadline) {
                val (st, err, badge) = withContext(Dispatchers.Main) {
                    Triple(client.state.value, client.errorMessage.value, client.voiceModeBadge.value)
                }
                val dt = System.currentTimeMillis() - t0
                if (st != last) { log.appendLine("+${dt}ms state=$st badge=$badge"); last = st }
                if (err != null && err != lastErr) { log.appendLine("+${dt}ms error: ${err.take(400)}"); lastErr = err }
                if (st == LiveState.LISTENING && reachedListening < 0) reachedListening = dt
                if (st == LiveState.ERROR) { sawError = true; break }
                delay(250)
            }
        } finally {
            withContext(Dispatchers.Main) {
                runCatching { client.disconnect() }
                runCatching { client.releaseAll() }
            }
        }
        val fg = resumedActivity?.get() != null
        val verdict = when {
            reachedListening >= 0 && !sawError -> "PASS — LISTENING after ${reachedListening}ms and stayed up without error"
            reachedListening >= 0 -> "FAIL — reached LISTENING after ${reachedListening}ms, then ERROR"
            else -> "FAIL — never reached LISTENING"
        }
        val note = if (!fg) "\nNOTE: Purrsi was NOT in the foreground — Android blocks the microphone for background apps, so open Purrsi and repeat." else ""
        return "$verdict (app in foreground: $fg)$note\n$log"
    }

    suspend fun cmdSelfTest(ctx: Context): String {
        val sb = StringBuilder()
        fun section(t: String, body: String) { sb.appendLine("===== $t ====="); sb.appendLine(body.trimEnd()); sb.appendLine() }
        section("INFO", cmdInfo(ctx).substringBefore("-- preferences"))
        section("PROCESS EXITS (crash / ANR / kills)", cmdExitInfo(ctx, 6))
        section("LAST JAVA CRASH", DexApplication.getLastCrashTrace(ctx)?.take(4000) ?: "none")
        section("NETWORK", runCatching { cmdNet(ctx) }.getOrElse { "error ${it.message}" })
        section("CONNECTION TEST", runCatching { cmdConn(ctx) }.getOrElse { "error ${it.message}" })
        section("CHAT", runCatching { cmdChat(ctx, "Reply with exactly: OK") }.getOrElse { "error ${it.message}" })
        section("VOICE (live session, 12 s)", runCatching { cmdVoice(ctx, 12) }.getOrElse { "error ${it.message}" })
        section("PERF (15 s)", runCatching { cmdPerf(ctx, 15) }.getOrElse { "error ${it.message}" })
        section("DIAG EVENTS", DexDiagLog.snapshotEvents().takeLast(60).joinToString("\n").ifBlank { "(none)" })
        section("LOGCAT (errors/warnings)", cmdLogcat(1500, null).lineSequence()
            .filter { Regex("\\s[EWF]\\s").containsMatchIn(it) }.toList().takeLast(80).joinToString("\n"))
        return sb.toString()
    }

    /** v14.2.8 — commands that act on the phone are skipped when they waited too long (e.g. while the agent was off). */
    fun isStaleActing(cmd: String, ageMs: Long): Boolean {
        val c = cmd.trim().lowercase()
        val acting = c.startsWith("agent") || c.startsWith("phonerun") || c.startsWith("phonedo")
        return acting && ageMs > 2 * 60_000L
    }

    private fun isoUtc(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
}
