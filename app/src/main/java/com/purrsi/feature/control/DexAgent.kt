package com.purrsi.feature.control

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.offline.DexCloudAi
import com.purrsi.live.GeminiChatClient
import com.purrsi.net.DexConnectivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * v14.2 — multi-step agent. Purrsi reads the screen (accessibility + a small screenshot for the AI, v14.2.2), asks the free AI for the next
 * single step, does it, and repeats (max 15 steps). Anything that sends, buys, pays, deletes or posts is ALWAYS
 * confirmed by the user first («انجام بده» / «لغو» in a notification). A «توقف» button stops it at any time.
 */
object DexAgent {

    data class Step(val action: String, val id: Int = 0, val text: String = "", val sensitive: Boolean = false, val say: String = "", val x: Int = -1, val y: Int = -1,
                    val progress: String = "", val expect: String = "")

    private const val MAX_STEPS = 15
    private const val NOTIF_PROGRESS = 47134
    private const val NOTIF_CONFIRM = 47135

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var job: Job? = null
    @Volatile private var stopToken: String? = null
    @Volatile private var runGeneration: Long = 0L

    internal fun ownsRun(generation: Long, currentGeneration: Long): Boolean = generation == currentGeneration

    fun running() = job?.isActive == true

    /** QA: the last run's steps (actions + element kinds only, no screen text) and its result. */
    @Volatile var lastLog: List<String> = emptyList()
    /** Which AI lane answered the last step ("fast" = agent lane, "chat" = old chain) — shown in the QA log. */
    @Volatile var lastRoute: String = ""
        private set
    @Volatile var lastResult: String = ""
        private set
    /** QA dry run: stop at the first step that would need the user's confirmation instead of asking. */
    @Volatile private var dryRun = false

    @Synchronized fun stop(c: Context, why: String? = null) {
        runGeneration++
        job?.cancel(); job = null
        stopToken?.let { DexConfirm.resolve(c, it, false) }; stopToken = null
        val dryNode = if (dryRun) dryTypedNode else null
        val dryPrevious = dryTypedPrev.orEmpty()
        if (dryRun) { dryRun = false; dryTypedNode = null; dryTypedPrev = null }
        main.post {
            DexAccessibilityService.get()?.watchChanges(false)
            if (dryNode != null) runCatching {
                dryNode.refresh()
                if (dryNode.isEditable) DexAccessibilityService.get()?.setTextOn(dryNode, dryPrevious)
            }.onFailure { DexDiagLog.fail("AGENT", "restore stopped dry-run text", it) }
        }
        why?.let { DexPhoneOut.show(c, if (DexPhoneOut.isFa(c)) "دستیار" else "Agent", it, NOTIF_PROGRESS) }
    }

    private fun t(c: Context, fa: String, en: String) = if (DexPhoneOut.isFa(c)) fa else en

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    private val SENSITIVE_WORDS = listOf(
        "send", "post", "publish", "share", "pay", "buy", "purchase", "order", "checkout", "delete", "remove", "confirm", "transfer", "submit", "call", "continue", "next", "allow", "grant", "install", "subscribe", "accept", "agree", "save",
        "ارسال", "بفرست", "فرستادن", "انتشار", "پست", "پرداخت", "خرید", "بخر", "سفارش", "حذف", "پاک", "تأیید", "تایید", "انتقال", "ثبت", "تماس", "ادامه", "بعدی", "اجازه", "نصب", "اشتراک", "قبول", "موافق", "ذخیره"
    )

    /** A tap / key press that sends, buys, deletes… must be confirmed. Pure. */
    fun isSensitive(label: String, aiFlag: Boolean): Boolean {
        // The model's explicit warning always wins, even when the visible label looks harmless.
        if (aiFlag) return true
        // An unlabeled target cannot be classified safely; coordinate taps must ask before proceeding.
        if (label.isBlank() || label.equals("(no label)", ignoreCase = true)) return true
        if (DexUiMask.isHarmless(label)) return false
        val l = label.lowercase()
        return SENSITIVE_WORDS.any { w -> l == w || l.startsWith("$w ") || l.endsWith(" $w") || (w.length >= 4 && l.contains(w)) }
    }

    /** Parses the model's JSON (tolerates ```json fences and text around it). Pure. */
    fun parseStep(raw: String): Step? {
        val start = raw.indexOf('{').takeIf { it >= 0 } ?: return null
        val end = raw.lastIndexOf('}').takeIf { it > start }
        val o = end?.let { e -> runCatching { JSONObject(raw.substring(start, e + 1)) }.getOrNull() } ?: salvage(raw.substring(start)) ?: return null
        val a = o.optString("action").trim().lowercase()
        if (a !in setOf("tap", "tapxy", "type", "scroll", "back", "home", "open", "link", "wait", "done", "fail")) return null
        return Step(
            action = a,
            id = o.optInt("id", 0),
            text = o.optString("text", o.optString("app", o.optString("dir", ""))).trim(),
            sensitive = o.optBoolean("sensitive", false),
            say = o.optString("say", "").trim().take(160),
            x = o.optInt("x", -1),
            y = o.optInt("y", -1),
            progress = o.optString("progress", "").trim().take(240),
            expect = o.optString("expect", "").trim().take(160)
        )
    }

    /** A cut-off / slightly broken answer: rebuild the JSON from the fields that are complete. Pure. */
    private fun salvage(raw: String): JSONObject? {
        val o = JSONObject()
        Regex("\"(action|text|say|progress|expect)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(raw).forEach { o.put(it.groupValues[1], it.groupValues[2]) }
        Regex("\"(id|x|y)\"\\s*:\\s*(-?\\d+)").findAll(raw).forEach { o.put(it.groupValues[1], it.groupValues[2].toInt()) }
        Regex("\"sensitive\"\\s*:\\s*(true|false)").find(raw)?.let { o.put("sensitive", it.groupValues[1] == "true") }
        return o.takeIf { it.has("action") }
    }

    fun describe(nodes: List<Pair<Int, String>>): String = nodes.joinToString("\n") { "${it.first}. ${it.second}" }

    fun prompt(fa: Boolean, goal: String, pkg: String, screen: String, history: List<String>, step: Int, progress: String = "", lastExpect: String = ""): String = buildString {
        append("You control an Android phone for the user, ONE step at a time, using only the elements listed below.\n")
        append("GOAL: ").append(goal).append('\n')
        append("IMPORTANT: the phone may already be on some screen from before. Before ANY send / sensitive step, check that you are in exactly the app, chat and screen the GOAL names (look at the title at the top); if not, go there first (back, search…). Never send in the wrong chat.\n")
        append("STEP ").append(step).append(" of max ").append(MAX_STEPS).append(". Current app package: ").append(pkg.ifBlank { "?" }).append('\n')
        if (history.isNotEmpty()) append("DONE SO FAR:\n").append(history.takeLast(8).joinToString("\n") { "- $it" }).append('\n')
        if (progress.isNotBlank()) append("YOUR PROGRESS NOTE FROM THE LAST STEP: ").append(progress).append('\n')
        if (lastExpect.isNotBlank()) append("AFTER THE LAST STEP YOU EXPECTED: ").append(lastExpect).append("\nFIRST CHECK the screen now: did that happen? If not, the last step failed or did nothing — fix that before going on.\n")
        append("A screenshot is attached when available; its numbered boxes are the element ids below. SCREEN ELEMENTS (id. [kind] label @x,y = centre on a 0-1000 grid):\n").append(screen.ifBlank { "(nothing readable)" }).append('\n')
        append(
            """
Reply with ONLY one JSON object, no other text:
{"action":"tap|tapxy|type|scroll|back|home|open|link|wait|done|fail","id":<element id for tap/type>,"x":<0-1000, tapxy only>,"y":<0-1000, tapxy only>,"text":"<text to type / app name to open / link to open / scroll dir down|up>","sensitive":<true if this step sends, posts, pays, buys, deletes, calls or submits>,"say":"<very short note for the user in ${if (fa) "Persian" else "English"}>","progress":"<short English note: which parts of the goal are done and what is left>","expect":"<what the screen should show after this step>"}
Rules: link = open a deep link — MUCH FASTER than searching inside an app, so ALWAYS prefer it when one reaches the target (Purrsi fills in {…} placeholders on the phone; URL-encode WORDS / MESSAGE):
- Telegram Saved Messages: tg://openmessage?user_id={tg:me} · a Telegram contact: tg://openmessage?user_id={tg:CONTACT NAME} · a public username: tg://resolve?domain=USERNAME · by phone: tg://resolve?phone={phone:CONTACT NAME} · share text to any Telegram chat (chat picker): tg://msg_url?url=MESSAGE · Telegram settings: tg://settings (or tg://settings/privacy, /devices, /language, /themes, /folders)
- WhatsApp chat with text: https://wa.me/{phone:CONTACT NAME}?text=MESSAGE · share text (WhatsApp chat picker): whatsapp://send?text=MESSAGE
- SMS draft: smsto:{phone:CONTACT NAME}?body=MESSAGE · dialer (does not call): tel:{phone:CONTACT NAME} · e-mail draft: mailto:ADDRESS?subject=S&body=B
- YouTube search https://m.youtube.com/results?search_query=WORDS · maps search https://www.google.com/maps/search/?api=1&query=WORDS · navigation google.navigation:q=PLACE · Play Store market://search?q=WORDS or market://details?id=PACKAGE · web search https://www.google.com/search?q=WORDS · Spotify spotify:search:WORDS
- Android settings pages: settings:wifi|bluetooth|display|sound|location|apps|battery|data|network|airplane|date|language|accessibility|storage|security|nfc|developer|dnd|main
A link only opens / pre-fills; the final send / call still needs a sensitive tap. If the history says a chat was already opened by link, continue there — do not search for it. The small cartoon cat on the screen is Purrsi (this assistant) — ignore it. Prefer tap with an id. tapxy = tap a point you see in the screenshot (0-1000 grid, x from left, y from top) ONLY when the target has no usable element (e.g. "(no label)" items or nothing listed). sensitive MUST be true for any tap on a send / post / pay / delete / call button, whether by id or by tapxy. open = launch an app by name (e.g. Telegram). type = put the text into the [edit] element with that id (it replaces what is there); after typing a message, tap the send button (often an unlabeled-looking button right of the text box, labeled Send / ارسال). If the last step says "screen unchanged", do something different (scroll, back, another element). Search fields: tap the search icon first, then type into the [edit] that appears. If the goal is reached say done; if impossible say fail with the reason in say. Never invent ids.
""".trimIndent()
        )
    }

    // ------------------------------------------------------------------ run

    /** QA: same as [start] but never sends — it stops at the first step that would need confirmation. */
    @Synchronized fun startDry(c0: Context, goal: String): String = start(c0, goal, keepDry = true)

    @Synchronized fun start(c0: Context, goal0: String): String = start(c0, goal0, keepDry = false)

    @Synchronized private fun start(c0: Context, goal0: String, keepDry: Boolean): String {
        val c = c0.applicationContext
        val goal = goal0.trim()
        if (goal.isBlank()) return t(c, "چه کاری انجام بدهم؟", "What should I do?")
        if (DexPhoneControl.locked(c)) return t(c, "اول گوشی را باز کنید.", "Unlock the phone first.")
        if (DexAccessibilityService.get() == null) {
            DexPhoneControl.openAccessibilitySettings(c)
            return t(c, "برای این کار، «پرسی» را در «دسترس‌پذیری» روشن کنید (صفحه باز شد).", "Turn on Purrsi in Accessibility for this (the page is open).")
        }
        if (!DexConnectivity.isOnline(c)) return t(c, "دستیار چندمرحله‌ای به اینترنت نیاز دارد.", "The multi-step agent needs internet.")
        stop(c)
        dryRun = keepDry
        val thisRun = runGeneration
        DexDiagLog.record("AGENT", "start (${goal.length}ch)")
        stopToken = DexConfirm.ask(c, NOTIF_PROGRESS, t(c, "پرسی دارد کار را انجام می‌دهد…", "Purrsi is working on it…"), goal, t(c, "توقف", "Stop")) { cc ->
            if (ownsRun(thisRun, runGeneration)) {
                stopToken = null
                stop(cc, t(cc, "متوقف شد.", "Stopped."))
            }
        }
        runCatching { PurrsiPreferences.triggerPoseFromApp(c, PurrsiPose.LAPTOP) }
        job = scope.launch { runLoop(c, goal, thisRun) }
        return t(c, "باشه، قدم‌به‌قدم انجامش می‌دهم (هر وقت خواستید «توقف» را بزنید): $goal", "OK, doing it step by step (tap Stop any time): $goal")
    }

    private suspend fun <T> onMain(f: () -> T): T = withContext(Dispatchers.Main) { f() }

    private suspend fun runLoop(c: Context, goal: String, thisRun: Long) {
        if (!ownsRun(thisRun, runGeneration)) return
        val fa = DexPhoneOut.isFa(c)
        val history = ArrayList<String>()
        val log = ArrayList<String>()
        lastLog = log; lastResult = ""
        var prevScreen = ""
        var lastSig = ""
        var repeats = 0
        var result: String? = null
        var progress = "" // the model's own task-progress note (Mobile-Agent-v2 style planning)
        var lastExpect = "" // what the model expected after its last step (checked on the next screen = reflection)
        var typedBox: Rect? = null // the text box last typed into — a tap on its row (the send button) is always confirmed
        val dm = c.resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(1); val sh = dm.heightPixels.coerceAtLeast(1)
        fun grid(r: Rect) = "@${(r.centerX() * 1000L / sw).coerceIn(0, 1000)},${(r.centerY() * 1000L / sh).coerceIn(0, 1000)}"
        fun onTypedRow(r: Rect): Boolean = typedBox?.let { b -> r.centerY() in b.top..b.bottom && r.centerX() > b.centerX() } ?: false
        var lastAction = ""
        try {
            DexAccessibilityService.get()?.let { a -> onMain { a.watchChanges(true) } }
            dryTypedNode = null; dryTypedPrev = null
            // v14.2.9 VerifyLoop: what the screen looked like before Purrsi did anything (checked again at "done")
            val startSig = currentSig()?.second.orEmpty()
            // v14.2.9: a goal that names an Android settings page opens it straight away (no "open Settings → find it")
            settingsPageInGoal(goal)?.let { page ->
                val url = "settings:$page"
                if (onMain { openLink(c, url) }) {
                    history += "opened Android settings page $url directly with a link — it should be open now; continue from there"
                    log += "0. quick link [settings:$page]"
                    lastAction = "link"
                }
            }
            // v14.2.7 quick start: a Telegram chat named in the goal (or Saved Messages) is opened with a direct link
            // before the first AI request — that saves the whole "open the app → search → pick" part.
            quickLink(c, goal)?.let { (label, done) -> history += done; log += "0. quick link [$label]" }
            // v14.2.8 routine memory: a goal done before is replayed without the AI (labels re-checked, sends confirmed)
            val rec = ArrayList<DexRoutines.RStep>()
            var recOk = true
            var recAddedLast = false
            DexRoutines.find(c, goal)?.let { (r, fill) ->
                val out = replay(c, goal, r, fill, log, history, rec, thisRun)
                if (out != null) {
                    result = if (out.startsWith("")) {
                        val (pkgNow, sigNow) = currentSig() ?: ("" to "")
                        val v = verifyDone(history.count { !it.startsWith("waited") }, sigNow != startSig, appPackagesInGoal(goal), pkgNow)
                        if (v != "ok") { DexRoutines.failed(c, r.template); log += "verify: $v" }
                        verdictText(c, v, out.removePrefix(""))
                    } else out
                    return
                }
                if (history.isNotEmpty()) lastAction = "open"
            }
            // v14.3.1 model-free steps: «open X (and tap Y)» opens X straight away; Y is tapped by the phone when exactly
            // one button carries that name; a settings-page-only goal ends as soon as the page is in front.
            val fastPlan = if (history.isEmpty()) DexAgentFast.parseSimpleGoal(goal) else null
            var fastOpened = false
            var fastTapped = false
            val openOnlySettings = log.any { it.startsWith("0. quick link [settings:") } && DexAgentFast.isOpenOnlySettingsGoal(goal)
            fastPlan?.app?.let { app ->
                if (onMain { PurrsiActionExecutor.openAppPublic(c, app) }) {
                    history += "opened app $app"; rec += DexRoutines.RStep("open", text = app)
                    log += "0. fast open [${app.take(24)}]"; lastAction = "open"; fastOpened = true
                }
            }
            val memHints = HashMap<String, String>()
            for (step in 1..MAX_STEPS) {
                if (!ownsRun(thisRun, runGeneration)) return
                val a0 = DexAccessibilityService.get()
                if (a0 != null) {
                    when {
                        step == 1 && history.isEmpty() -> a0.settle(600, 2_000)
                        lastAction in setOf("open", "link") || step == 1 -> a0.settle(500, 2_600, 450)
                        else -> a0.settle(250, 1_800)
                    }
                } else delay(1_300)
                val a11y = DexAccessibilityService.get() ?: run { result = t(c, "دسترس‌پذیری خاموش شد.", "Accessibility was turned off."); return }
                if (DexPhoneControl.locked(c)) { result = t(c, "گوشی قفل شد؛ متوقف شدم.", "The phone locked — stopped."); return }
                var snap = onMain { a11y.snapshot() }
                // v14.2.8: an app that is still starting shows nothing yet — wait a little instead of asking the AI
                var tries = 0
                while ((snap.second.isEmpty() || snap.first.isBlank()) && tries < 4) { a11y.settle(350, 900, 300); snap = onMain { a11y.snapshot() }; tries++ }
                val (pkg, nodes) = snap
                val screen = describe(nodes.map { u ->
                    val kind = when { u.edit -> "edit"; u.click -> "button"; u.scroll -> "list"; else -> "text" }
                    u.id to "[$kind] ${u.label} ${grid(u.bounds)}"
                })
                val screenSig = pkg + "|" + screen.hashCode()
                val unchanged = history.isNotEmpty() && screenSig == prevScreen
                if (unchanged) history[history.size - 1] = history.last() + " → screen unchanged"
                if (unchanged && recAddedLast && rec.isNotEmpty()) rec.removeAt(rec.lastIndex) // it did nothing: don't learn it
                recAddedLast = false
                prevScreen = screenSig
                // v14.2.7: the screenshot only when the element list isn't enough (unlabeled items, almost empty list,
                // last step did nothing, or a point-tap) — a text-only request answers noticeably faster
                val needImg = nodes.count { it.label == "(no label)" } >= 2 || nodes.size < 6 || unchanged || lastAction == "tapxy"
                val img = if (needImg && android.os.Build.VERSION.SDK_INT >= 30) shot(a11y, nodes) else null
                // v14.3.1 AppMemory: what worked in this app before (only learned from runs the phone verified)
                val memHint = if (pkg.isBlank() || pkg == c.packageName) "" else memHints.getOrPut(pkg) { DexAppMemory.hint(c, pkg, goal) }
                val p = prompt(fa, goal, if (pkg == c.packageName) "Purrsi (this assistant)" else pkg, screen, history, step, progress, lastExpect) +
                    (if (memHint.isNotBlank()) "\n" + memHint else "")
                // v14.3.1: steps the phone can decide by itself (no AI request)
                val fastStep: Step? = when {
                    openOnlySettings && step == 1 && pkg == "com.android.settings" -> Step("done", say = t(c, "صفحهٔ تنظیمات باز شد.", "The settings page is open."))
                    fastOpened && !fastTapped && !fastPlan?.target.isNullOrBlank() && pkg != c.packageName -> {
                        val i = DexAgentFast.uniqueMatch(fastPlan?.target.orEmpty(), nodes.map { (if (it.edit) "" else it.label) to it.click })
                        val n = nodes.getOrNull(i)
                        if (n != null && !isSensitive(n.label, false)) { fastTapped = true; Step("tap", id = n.id) } else null
                    }
                    fastOpened && fastTapped && !unchanged && lastAction == "tap" -> Step("done", say = t(c, "انجام شد.", "Done."))
                    fastOpened && fastPlan?.target == null && step == 1 && pkg != c.packageName -> Step("done", say = t(c, "باز شد.", "Opened."))
                    else -> null
                }
                if (fastStep != null) lastRoute = "phone"
                var reply: String? = null
                var s0: Step? = fastStep
                if (s0 == null) { reply = ask(c, p, img); s0 = reply?.let { parseStep(it) } }
                if (s0 == null) { // one more try, text only (a busy / rate-limited model or a malformed answer)
                    log += "$step. retry (" + (if (reply == null) "no answer" else "bad answer: " + reply.substringAfter("\"action\"", "no action").take(24).replace('\n', ' ')) + ")"
                    delay(1_500)
                    reply = ask(c, p, null)
                    s0 = reply?.let { parseStep(it) }
                }
                if (!ownsRun(thisRun, runGeneration)) return
                val s = s0 ?: run { result = t(c, "هوش مصنوعی جواب درستی نداد؛ متوقف شدم.", "The AI didn't give a usable step — stopped."); return }
                val sig = "${s.action}|${s.id}|${s.text}"
                repeats = if (sig == lastSig) repeats + 1 else 0
                lastSig = sig
                if (repeats >= 3) { result = t(c, "در یک قدم گیر کردم؛ متوقف شدم.", "I got stuck on one step — stopped."); return }
                lastAction = s.action
                if (s.progress.isNotBlank()) progress = s.progress
                lastExpect = s.expect
                if (s.say.isNotBlank()) runCatching { PurrsiPreferences.pushReminderOverlayAlert(c, "" + s.say) }
                DexDiagLog.record("AGENT", "step $step ${s.action}")
                val node = nodes.firstOrNull { it.id == s.id }
                val nodeKind = node?.let { u -> when { u.edit -> "edit"; u.click -> "button"; u.scroll -> "list"; else -> "text" } } ?: "-"
                log += "$step. ${s.action} [$nodeKind]" + (node?.let { " " + DexUiMask.mask(it.label) + (if (it.vid.isNotBlank()) " vid=" + it.vid.take(24) else "") } ?: "") +
                    (if (s.action == "tapxy") " xy=${s.x},${s.y}" else "") + (if (s.sensitive) " S" else "") +
                    " app=${DexAgentFast.appTag(pkg)} els=${nodes.size} nolabel=${nodes.count { it.label == "(no label)" }} img=${img != null} ai=$lastRoute"
                when (s.action) {
                    "done" -> {
                        val sigNow = currentSig()?.second ?: screenSig
                        val v = verifyDone(history.count { !it.startsWith("waited") }, sigNow != startSig, appPackagesInGoal(goal), pkg)
                        if (v != "ok") log += "verify: $v"
                        if (v == "ok" && recOk && rec.isNotEmpty()) runCatching { DexRoutines.save(c, goal, rec, s.say) }
                        if (v == "ok" && recOk && rec.isNotEmpty()) runCatching { DexAppMemory.learn(c, goal, rec) }
                        result = verdictText(c, v, s.say.ifBlank { t(c, "انجام شد.", "Done.") }); return
                    }
                    "fail" -> { result = t(c, "نشد: ", "Couldn't: ") + s.say.ifBlank { "—" }; return }
                    "wait" -> { delay(1_500); history += "waited" }
                    "back" -> { onMain { a11y.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }; history += "pressed back"; rec += DexRoutines.RStep("back"); recAddedLast = true }
                    "home" -> { onMain { a11y.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }; history += "pressed home"; rec += DexRoutines.RStep("home"); recAddedLast = true }
                    "scroll" -> { onMain { a11y.scroll(!s.text.equals("up", true)) }; history += "scrolled ${s.text.ifBlank { "down" }}"; rec += DexRoutines.RStep("scroll", text = s.text); recAddedLast = true }
                    "link" -> {
                        val url = resolveLink(c, s.text)
                        val sensitiveLink = url?.let(::isSensitiveLink) == true
                        val approved = !sensitiveLink || (!dryRun && confirm(
                            c,
                            t(c, "پیوند تماس یا پیام را باز کنم؟", "Open this phone or messaging link?"),
                            s.say.ifBlank { goal }
                        ))
                        val ok = url != null && approved && onMain { openLink(c, url) }
                        // the history keeps the link as the AI wrote it ({phone:…} stays a placeholder — no numbers go out)
                        history += "opened link ${s.text.take(90)}" + when { url == null -> " (refused: unknown contact or link type)"; !approved -> " (cancelled: confirmation required)"; !ok -> " (failed)"; else -> "" }
                        if (ok) { rec += DexRoutines.RStep("link", text = s.text); recAddedLast = true }
                    }
                    "open" -> {
                        val ok = onMain { PurrsiActionExecutor.openAppPublic(c, s.text) }
                        history += "opened app ${s.text}" + if (ok) "" else " (maybe failed)"
                        if (ok) { rec += DexRoutines.RStep("open", text = s.text); recAddedLast = true }
                    }
                    "tap" -> {
                        if (node == null) { history += "tap id ${s.id} failed: no such element"; continue }
                        val sens = (isSensitive(node.label, s.sensitive) || (!node.edit && onTypedRow(node.bounds) && !DexUiMask.isHarmless(node.label)))
                        if (sens && dryRun) {
                            if (recOk) runCatching { DexRoutines.save(c, goal, rec + DexRoutines.RStep("tap", node.label, nodeKind, node.vid, pkg, sens = true), "") }
                            result = "DRY: reached a confirm step — would ask before tapping ${DexUiMask.mask(node.label)}"; return
                        }
                        if (sens && !confirm(c, t(c, "«${node.label.take(40)}» را بزنم؟", "Tap \"${node.label.take(40)}\"?"), where(c, nodes, sh) + s.say.ifBlank { goal })) {
                            result = t(c, "لغو شد؛ چیزی فرستاده نشد.", "Cancelled — nothing was sent."); return
                        }
                        pointAt(c, node.bounds.exactCenterX(), node.bounds.exactCenterY())
                        val ok = onMain { a11y.clickNode(node.node) }
                        onMain { a11y.showTouch(node.bounds.exactCenterX(), node.bounds.exactCenterY()) }
                        if (sens) typedBox = null
                        history += "tapped [${s.id}] ${node.label}" + if (ok) "" else " (failed)"
                        if (ok) { rec += DexRoutines.RStep("tap", node.label, nodeKind, node.vid, pkg, sens = sens); recAddedLast = true }
                    }
                    "tapxy" -> {
                        if (s.x !in 0..1000 || s.y !in 0..1000) { history += "tapxy failed: x/y must be 0-1000"; continue }
                        recOk = false // a point-tap can't be re-checked by label → this run is not learned
                        val px = s.x * sw / 1000f; val py = s.y * sh / 1000f
                        // the smallest listed element under the point tells what is being tapped
                        val under = nodes.filter { it.bounds.contains(px.toInt(), py.toInt()) }.minByOrNull { it.bounds.width().toLong() * it.bounds.height() }
                        val lbl = under?.label.orEmpty()
                        val pt = Rect(px.toInt(), py.toInt(), px.toInt() + 1, py.toInt() + 1)
                        val sens = isSensitive(lbl, s.sensitive) || (onTypedRow(pt) && !DexUiMask.isHarmless(lbl))
                        if (sens && dryRun) {
                            result = "DRY: reached a confirm step — would ask before tapping at ${s.x},${s.y} ${DexUiMask.mask(lbl)}"; return
                        }
                        val what = lbl.takeIf { it.isNotBlank() && it != "(no label)" } ?: s.say.ifBlank { t(c, "این دکمه", "this button") }
                        if (sens && !confirm(c, t(c, "«${what.take(40)}» را بزنم؟", "Tap \"${what.take(40)}\"?"), where(c, nodes, sh) + s.say.ifBlank { goal })) {
                            result = t(c, "لغو شد؛ چیزی فرستاده نشد.", "Cancelled — nothing was sent."); return
                        }
                        pointAt(c, px, py)
                        val ok = onMain { a11y.tapAt(px, py) }
                        onMain { a11y.showTouch(px, py) }
                        if (sens) typedBox = null
                        history += "tapped point ${s.x},${s.y}" + (if (lbl.isNotBlank()) " ($lbl)" else "") + if (ok) "" else " (failed)"
                    }
                    "type" -> {
                        rememberDryText(node?.node)
                        val ok = onMain { a11y.setTextOn(node?.node, s.text) }
                        typedBox = node?.bounds ?: nodes.firstOrNull { it.edit }?.bounds
                        history += "typed \"${s.text.take(60)}\" into ${node?.label ?: "focused field"}" + if (ok) "" else " (failed)"
                        if (ok) { rec += DexRoutines.RStep("type", node?.label.orEmpty(), "edit", node?.vid.orEmpty(), pkg, s.text); recAddedLast = true }
                    }
                }
            }
            result = t(c, "به حداکثر ${DexPhoneControl.faDigits(MAX_STEPS.toString())} قدم رسیدم؛ متوقف شدم.", "Reached $MAX_STEPS steps — stopped.")
        } finally {
            // A cancelled older run must never clear the newer run's observer, token, result or job.
            if (ownsRun(thisRun, runGeneration)) {
                DexAccessibilityService.get()?.let { a -> main.post { a.watchChanges(false) } }
                val r = result
                lastResult = r ?: "cancelled"
                if (dryRun) restoreDryText()
                if (r != null && dryRun) {
                    dryRun = false
                    DexDiagLog.record("AGENT", "dry end")
                    job = null
                    stopToken?.let { tok -> stopToken = null; main.post { DexConfirm.resolve(c, tok, false) } }
                } else {
                    if (r != null) {
                        DexDiagLog.record("AGENT", "end (${r.length}ch)")
                        stopToken?.let { tok -> stopToken = null; main.post { DexConfirm.resolve(c, tok, false) } }
                        main.post { DexPhoneOut.show(c, t(c, "دستیار", "Agent"), r, NOTIF_PROGRESS + 10) }
                        runCatching { PurrsiPreferences.pushReminderOverlayAlert(c, "" + r.take(150)) }
                    }
                    job = null
                }
            }
        }
    }

    // ------------------------------------------------------------------ v14.2.9 VerifyLoop + dry-run cleanup

    /** The text box a DRY run typed into and what it held before — put back when the dry run ends (no draft left behind). */
    @Volatile private var dryTypedNode: android.view.accessibility.AccessibilityNodeInfo? = null
    @Volatile private var dryTypedPrev: String? = null

    private fun rememberDryText(n: android.view.accessibility.AccessibilityNodeInfo?) {
        if (!dryRun || n == null || dryTypedNode != null) return
        dryTypedNode = n
        dryTypedPrev = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 26 && n.isShowingHintText) "" else n.text?.toString().orEmpty()
        }.getOrDefault("")
    }

    private suspend fun restoreDryText() {
        val n = dryTypedNode ?: return
        val prev = dryTypedPrev.orEmpty()
        dryTypedNode = null; dryTypedPrev = null
        val a = DexAccessibilityService.get() ?: return
        runCatching { onMain { n.refresh(); if (n.isEditable) a.setTextOn(n, prev) } }
        DexDiagLog.record("AGENT", "dry: text box restored (${prev.length}ch)")
    }

    /** (package, signature) of the current screen — the signature changes when any listed element / label changes. */
    private suspend fun currentSig(): Pair<String, String>? {
        val a = DexAccessibilityService.get() ?: return null
        val (pkg, nodes) = runCatching { onMain { a.snapshot() } }.getOrNull() ?: return null
        return pkg to (pkg + "|" + nodes.joinToString("\n") { it.label + "@" + it.bounds.centerX() / 20 + "," + it.bounds.centerY() / 20 }.hashCode())
    }

    /**
     * Host-side check of a "done" claim (Coati's VerifyLoop idea): "wrongapp" when the goal names an app but another one
     * is in front, "noeffect" when Purrsi acted but the screen is exactly as it was at the start, otherwise "ok".
     */
    fun verifyDone(acted: Int, changedFromStart: Boolean, goalPkgs: Collection<String>, pkg: String): String = when {
        goalPkgs.isNotEmpty() && pkg.isNotBlank() && pkg !in goalPkgs -> "wrongapp"
        acted > 0 && !changedFromStart -> "noeffect"
        else -> "ok"
    }

    private fun verdictText(c: Context, verdict: String, say: String): String = when (verdict) {
        "noeffect" -> t(c, "احتمالاً انجام نشد — صفحه بعد از کارهایم عوض نشد. ", "Probably not done — the screen didn't change after my steps. ") + say
        "wrongapp" -> t(c, "مطمئن نیستم انجام شد — برنامه‌ای که گفتید جلوی صفحه نیست. ", "Not sure it's done — the app you named isn't on screen. ") + say
        else -> "$say"
    }

    /** Packages of the messenger / app names that appear in the goal (empty = the goal names no known app). */
    fun appPackagesInGoal(goal: String): Set<String> {
        val g = " " + com.purrsi.feature.offline.DexLocalBrain.normalize(goal).lowercase() + " "
        return DexMoreIntents.APPS.filter { (_, names) -> names.any { nm -> g.contains(com.purrsi.feature.offline.DexLocalBrain.normalize(nm).lowercase()) } }
            .flatMap { (key, _) -> DexMessaging.packagesFor(key) }.toSet()
    }

    private val SETTINGS_WORDS = listOf("settings", "setting", "تنظیمات")
    private val SETTINGS_KEYWORDS: List<Pair<String, List<String>>> = listOf(
        "wifi" to listOf("wi-fi", "wifi", "wi fi", "وای فای", "وایفای"),
        "bluetooth" to listOf("bluetooth", "بلوتوث"),
        "display" to listOf("display", "brightness", "نمایشگر", "صفحه نمایش", "روشنایی"),
        "sound" to listOf("sound settings", "ringtone", "تنظیمات صدا"),
        "location" to listOf("location", "gps", "مکان", "موقعیت", "لوکیشن"),
        "battery" to listOf("battery", "باتری"),
        "language" to listOf("language", "زبان"),
        "accessibility" to listOf("accessibility", "دسترس پذیری", "دسترسپذیری"),
        "storage" to listOf("storage", "حافظه"),
        "date" to listOf("date & time", "date and time", "تاریخ و ساعت", "تاریخ"),
        "nfc" to listOf("nfc"),
        "developer" to listOf("developer", "توسعه دهنده", "برنامه نویس"),
        "dnd" to listOf("do not disturb", "مزاحم نشوید"),
        "airplane" to listOf("airplane", "flight mode", "حالت پرواز", "هواپیما"),
        "data" to listOf("mobile data", "roaming", "داده تلفن", "رومینگ"),
        "apps" to listOf("apps settings", "app settings", "تنظیمات برنامه")
    )

    /** "Open the Wi-Fi settings" / «تنظیمات بلوتوث را باز کن» → "wifi" / "bluetooth" (a key of SETTINGS_PAGES), else null. */
    fun settingsPageInGoal(goal: String): String? {
        val g = com.purrsi.feature.offline.DexLocalBrain.normalize(goal).lowercase().replace('\u200c', ' ')
        if (SETTINGS_WORDS.none { g.contains(it) }) return null
        if (appPackagesInGoal(goal).isNotEmpty()) return null // «تنظیمات تلگرام» = the app's own settings, not Android's
        return SETTINGS_KEYWORDS.firstOrNull { (_, words) -> words.any { g.contains(it) } }?.first
    }

    /**
     * Replays a learned routine. Returns the final result (done / DRY / cancelled), or null when the screen didn't fit
     * — then the AI loop continues from here ([history] / [rec] hold what was already done).
     */
    private suspend fun replay(
        c: Context, goal: String, r: DexRoutines.Routine, fill: String, log: MutableList<String>, history: MutableList<String>,
        rec: MutableList<DexRoutines.RStep>, thisRun: Long
    ): String? {
        val sh = c.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        var prev = if (history.isEmpty()) "" else "link"
        for ((i, st) in r.steps.withIndex()) {
            if (!ownsRun(thisRun, runGeneration)) return null
            val a11y = DexAccessibilityService.get() ?: return null
            if (DexPhoneControl.locked(c)) return t(c, "گوشی قفل شد؛ متوقف شدم.", "The phone locked — stopped.")
            when {
                i == 0 && prev.isEmpty() -> a11y.settle(400, 1_600)
                prev in setOf("open", "link") -> a11y.settle(500, 2_600, 450)
                else -> a11y.settle(250, 1_600)
            }
            var snap = onMain { a11y.snapshot() }
            var tries = 0
            while ((snap.second.isEmpty() || snap.first.isBlank()) && tries < 4) { a11y.settle(350, 900, 300); snap = onMain { a11y.snapshot() }; tries++ }
            val (pkg, nodes) = snap
            fun kindOf(u: DexAccessibilityService.UiNode) = when { u.edit -> "edit"; u.click -> "button"; u.scroll -> "list"; else -> "text" }
            val node = if (st.a == "tap" || st.a == "type") {
                val index = DexRoutines.findStepNodeIndex(st, nodes.map { DexRoutines.NodeKey(it.label, kindOf(it), it.vid) })
                index?.let(nodes::get)
            } else null
            val fits = when (st.a) {
                "tap", "type" -> node != null && (st.pkg.isBlank() || st.pkg == pkg)
                else -> true
            }
            if (!fits) {
                log += "R${i + 1}. replay stopped (the screen is different) → AI"
                DexRoutines.failed(c, r.template)
                return null
            }
            if (!ownsRun(thisRun, runGeneration)) return null
            log += "R${i + 1}. ${st.a}" + (node?.let { " [${kindOf(it)}] " + DexUiMask.mask(it.label) } ?: "") + (if (st.sens) " S" else "") + " app=${DexAgentFast.appTag(pkg)}"
            when (st.a) {
                "back" -> { onMain { a11y.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }; history += "pressed back" }
                "home" -> { onMain { a11y.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }; history += "pressed home" }
                "scroll" -> { onMain { a11y.scroll(!st.text.equals("up", true)) }; history += "scrolled ${st.text.ifBlank { "down" }}" }
                "open" -> { onMain { PurrsiActionExecutor.openAppPublic(c, st.text) }; history += "opened app ${st.text}" }
                "link" -> {
                    val url = resolveLink(c, st.text.replace(DexRoutines.SLOT, android.net.Uri.encode(fill))) ?: run { DexRoutines.failed(c, r.template); return null }
                    if (isSensitiveLink(url)) {
                        if (dryRun) return "DRY (replay, no AI): reached a phone or messaging link — would ask before opening it"
                        if (!confirm(c, t(c, "پیوند تماس یا پیام را باز کنم؟", "Open this phone or messaging link?"), goal)) {
                            return t(c, "لغو شد؛ پیوند باز نشد.", "Cancelled — link was not opened.")
                        }
                    }
                    if (!onMain { openLink(c, url) }) { DexRoutines.failed(c, r.template); return null }
                    history += "opened link ${st.text.take(90)}"
                }
                "type" -> {
                    val txt = st.text.replace(DexRoutines.SLOT, fill)
                    rememberDryText(node?.node)
                    val typed = onMain { a11y.setTextOn(node?.node, txt) }
                    if (!typed) {
                        log += "R${i + 1}. replay stopped (text field rejected input) → AI"
                        DexRoutines.failed(c, r.template)
                        return null
                    }
                    history += "typed \"${txt.take(60)}\" into ${node?.label ?: "focused field"}"
                }
                "tap" -> {
                    val n = node ?: return null
                    val sens = st.sens || isSensitive(n.label, false)
                    if (sens && dryRun) return "DRY (replay, no AI): reached a confirm step — would ask before tapping ${DexUiMask.mask(n.label)}"
                    if (sens && !confirm(c, t(c, "«${n.label.take(40)}» را بزنم؟", "Tap \"${n.label.take(40)}\"?"), where(c, nodes, sh) + goal)) {
                        return t(c, "لغو شد؛ چیزی فرستاده نشد.", "Cancelled — nothing was sent.")
                    }
                    pointAt(c, n.bounds.exactCenterX(), n.bounds.exactCenterY())
                    val clicked = onMain { a11y.clickNode(n.node) }
                    if (!clicked) {
                        log += "R${i + 1}. replay stopped (target rejected click) → AI"
                        DexRoutines.failed(c, r.template)
                        return null
                    }
                    onMain { a11y.showTouch(n.bounds.exactCenterX(), n.bounds.exactCenterY()) }
                    history += "tapped ${n.label}"
                }
            }
            rec += st.copy(text = st.text.replace(DexRoutines.SLOT, fill))
            prev = st.a
        }
        DexRoutines.used(c, r.template)
        return "" + r.done.ifBlank { t(c, "انجام شد (از حافظهٔ کارها).", "Done (from routine memory).") }
    }

    /** "In: <screen title>\n" — the top-most readable label (chat name…), so the user sees WHERE the tap happens. */
    private fun where(c: Context, nodes: List<DexAccessibilityService.UiNode>, sh: Int): String {
        val title = nodes.filter { it.bounds.top < sh * 0.14 && it.label.isNotBlank() && it.label != "(no label)" && !it.edit && !DexUiMask.isHarmless(it.label) }
            .minByOrNull { it.bounds.top }?.label?.take(40) ?: return ""
        return t(c, "در: $title\n", "In: $title\n")
    }

    /** Purrsi (the pet) runs over and points at the spot, then the tap happens (~0.4 s later). */
    suspend fun pointAt(c: Context, x: Float, y: Float) {
        if (!PurrsiPreferences.isServiceEnabled(c)) return
        runCatching { PurrsiPreferences.triggerAgentTapFromApp(c, x.toInt(), y.toInt()) }
        delay(380) // he dashes in ~0.2–0.35 s; the tap lands while he points
    }

    private val LINK_SCHEMES = setOf("tg", "https", "http", "geo", "market", "whatsapp", "settings", "tel", "sms", "smsto", "mailto", "spotify", "google.navigation")

    /** Phone and SMS links can initiate an external communication flow and must never auto-run from AI or memory. */
    fun isSensitiveLink(url: String): Boolean = android.net.Uri.parse(url).scheme?.lowercase() in setOf("tel", "sms", "smsto")

    /** settings:<page> → the Android settings screen (opened directly instead of scrolling through Settings). */
    private val SETTINGS_PAGES = mapOf(
        "main" to android.provider.Settings.ACTION_SETTINGS,
        "wifi" to android.provider.Settings.ACTION_WIFI_SETTINGS,
        "bluetooth" to android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,
        "display" to android.provider.Settings.ACTION_DISPLAY_SETTINGS,
        "sound" to android.provider.Settings.ACTION_SOUND_SETTINGS,
        "location" to android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS,
        "apps" to android.provider.Settings.ACTION_APPLICATION_SETTINGS,
        "battery" to android.content.Intent.ACTION_POWER_USAGE_SUMMARY,
        "data" to android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS,
        "network" to android.provider.Settings.ACTION_WIRELESS_SETTINGS,
        "airplane" to android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS,
        "date" to android.provider.Settings.ACTION_DATE_SETTINGS,
        "language" to android.provider.Settings.ACTION_LOCALE_SETTINGS,
        "accessibility" to android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS,
        "storage" to android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
        "security" to android.provider.Settings.ACTION_SECURITY_SETTINGS,
        "nfc" to android.provider.Settings.ACTION_NFC_SETTINGS,
        "developer" to android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        "dnd" to android.provider.Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
    )

    /** Quick start for Telegram goals: (label for the log, history line) or null. Placeholders never leave the phone. */
    private suspend fun quickLink(c: Context, goal: String): Pair<String, String>? {
        val n = com.purrsi.feature.offline.DexLocalBrain.normalize(goal)
        if (!(n.contains("telegram") || n.contains("تلگرام"))) return null
        val (label, id) = when {
            DexTgLinks.mentionsSaved(goal) -> "saved" to (DexTgLinks.selfId(c) ?: return null)
            else -> DexTgLinks.contactInGoal(c, goal)?.let { "contact" to it.userId } ?: return null
        }
        val pkgs = DexMoreIntents.APP_PACKAGES["telegram"].orEmpty()
        onMain { DexDirectSend.open(c, DexTgLinks.openMessageUri(id), pkgs) } ?: return null
        val what = if (label == "saved") "Saved Messages" else "the contact named in the goal"
        return label to "opened the Telegram chat ($what) directly with a link — it should be open now; continue from there (do not search)"
    }

    /** Fills {phone:NAME} from the contacts (on the phone) and allows only safe link types. Null = refused. */
    fun resolveLink(c: Context, raw: String): String? {
        var url = raw.trim()
        // {tg:NAME} / {tg:me} → the Telegram user id from the phone's contacts (fastest: no search, no phone lookup)
        Regex("^tg://openmessage\\?user_id=\\{tg:([^}]+)\\}$").find(url)?.let { t ->
            val id = DexTgLinks.userId(c, t.groupValues[1].trim()) ?: return null
            return DexTgLinks.openMessageUri(id).toString()
        }
        if (url.startsWith("{tg:")) {
            val id = DexTgLinks.userId(c, url.removePrefix("{tg:").substringBefore('}').trim()) ?: return null
            return DexTgLinks.openMessageUri(id).toString()
        }
        if (url.startsWith("settings:")) return url.takeIf { url.substringAfter(':').lowercase() in SETTINGS_PAGES }
        val m = Regex("\\{phone:([^}]+)\\}").find(url)
        if (m != null) {
            val ct = runCatching { DexPhoneControl.findContactPublic(c, m.groupValues[1].trim()) }.getOrNull() ?: return null
            val sch = url.substringBefore(':').lowercase()
            val isWa = sch == "whatsapp" || url.contains("wa.me/")
            val num = (if (isWa) DexWaLinks.numberOrGuess(c, ct.name, ct.number) else DexMessaging.waNumber(ct.number)).takeIf { it.length >= 8 } ?: return null
            url = url.replace(m.value, if (sch == "tel" || sch == "sms" || sch == "smsto") "+$num" else num)
        }
        val scheme = url.substringBefore(':').lowercase()
        if (scheme !in LINK_SCHEMES || url.contains("{")) return null
        return url
    }

    private fun openLink(c: Context, url: String): Boolean {
        if (url.startsWith("settings:")) {
            val act = SETTINGS_PAGES[url.substringAfter(':').lowercase()] ?: return false
            return runCatching { c.startActivity(android.content.Intent(act).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
        }
        val uri = android.net.Uri.parse(url)
        val pkgs = when {
            url.startsWith("tg:") || uri.host?.endsWith("t.me") == true -> DexMoreIntents.APP_PACKAGES["telegram"].orEmpty()
            url.startsWith("whatsapp:") || uri.host == "wa.me" -> DexMoreIntents.APP_PACKAGES["whatsapp"].orEmpty()
            else -> emptyList()
        }
        if (pkgs.isNotEmpty()) DexDirectSend.open(c, uri, pkgs)?.let { return true }
        return runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }

    /** Small JPEG of the screen for the AI (Android 11+); null when it can't be taken. */
    private suspend fun shot(a11y: DexAccessibilityService, nodes: List<DexAccessibilityService.UiNode>): String? = withTimeoutOrNull(3_000) {
        val d = CompletableDeferred<Bitmap?>()
        onMain { a11y.screenshot { d.complete(it) } }
        val bmp = d.await() ?: return@withTimeoutOrNull null
        withContext(Dispatchers.Default) {
            runCatching {
                val w = 540
                val h = (bmp.height * w.toFloat() / bmp.width).toInt().coerceAtLeast(1)
                val small0 = Bitmap.createScaledBitmap(bmp, w, h, true)
                val small = if (small0.isMutable) small0 else small0.copy(Bitmap.Config.ARGB_8888, true).also { if (it !== small0 && small0 !== bmp) small0.recycle() }
                marks(small, nodes, w.toFloat() / bmp.width)
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 60, out)
                if (small !== bmp) small.recycle()
                android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
            }.onFailure { com.purrsi.diag.DexDiagLog.fail("AGENT", "screenshot", it) }.getOrNull().also { bmp.recycle() }
        }
    }

    /** Each route gets its own time limit, so a slow first route never eats the time of the fallbacks. */
    /** Set-of-Mark (as in Google's M3A agent): a box + its id number on every tappable / typeable element. */
    private fun marks(b: Bitmap, nodes: List<DexAccessibilityService.UiNode>, k: Float) {
        runCatching {
            val cv = android.graphics.Canvas(b)
            val box = android.graphics.Paint().apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 2f; color = 0xFFFF2D55.toInt() }
            val tag = android.graphics.Paint().apply { color = 0xFFFF2D55.toInt() }
            val txt = android.graphics.Paint().apply { color = 0xFFFFFFFF.toInt(); textSize = 13f; isFakeBoldText = true; isAntiAlias = true }
            nodes.filter { it.click || it.edit || it.label == "(no label)" }.take(70).forEach { u ->
                val l = u.bounds.left * k; val t = u.bounds.top * k; val r = u.bounds.right * k; val btm = u.bounds.bottom * k
                cv.drawRect(l, t, r, btm, box)
                val s = u.id.toString()
                val tw = txt.measureText(s) + 6f
                cv.drawRect(l, t, l + tw, t + 16f, tag)
                cv.drawText(s, l + 3f, t + 13f, txt)
            }
        }
    }

    /** v14.2.8 — the step JSON as a Gemini response schema (enforced by the API: no broken / cut-off answers). */
    val STEP_SCHEMA: JSONObject by lazy {
        fun sch(type: String) = JSONObject().put("type", type)
        val actions = org.json.JSONArray(listOf("tap", "tapxy", "type", "scroll", "back", "home", "open", "link", "wait", "done", "fail"))
        val order = listOf("action", "id", "x", "y", "text", "sensitive", "say", "progress", "expect")
        JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("action", sch("STRING").put("enum", actions))
                .put("id", sch("INTEGER")).put("x", sch("INTEGER")).put("y", sch("INTEGER"))
                .put("text", sch("STRING")).put("sensitive", sch("BOOLEAN"))
                .put("say", sch("STRING")).put("progress", sch("STRING")).put("expect", sch("STRING")))
            .put("required", org.json.JSONArray(listOf("action")))
            .put("propertyOrdering", org.json.JSONArray(order))
    }

    private const val AGENT_SYSTEM = "You operate an Android phone for the user, one step at a time. Follow the rules in the message and reply with exactly one JSON object."

    private suspend fun ask(c: Context, p: String, img: String? = null): String? {
        // fast lane first (Flash-Lite, minimal thinking, schema-enforced JSON); then the old chain as fallback
        // v14.3.3: a failed / timed-out route is logged (class + short message) instead of vanishing silently
        val fast = withTimeoutOrNull(if (img != null) 12_000 else 9_000) {
            GeminiChatClient.runAgentPrompt(c, AGENT_SYSTEM, p, img, STEP_SCHEMA).onFailure { com.purrsi.diag.DexDiagLog.fail("AGENT", "fast lane", it) }.getOrNull()
        }
        if (fast == null) com.purrsi.diag.DexDiagLog.record("AGENT", "fast lane gave nothing (timeout or error) → chat fallback")
        fast?.takeIf { it.contains('{') }?.let { lastRoute = "fast"; return it }
        lastRoute = "chat"
        if (img != null) withTimeoutOrNull(18_000) { GeminiChatClient.runQuickPrompt(c, p, img).getOrNull()?.first }?.takeIf { it.contains('{') }?.let { return it }
        withTimeoutOrNull(14_000) { GeminiChatClient.runQuickPrompt(c, p).getOrNull()?.first }?.takeIf { it.contains('{') }?.let { return it }
        return withTimeoutOrNull(14_000) { DexCloudAi.chat(c, "You are a phone automation planner. Reply with JSON only.", listOf(true to p), 300).getOrNull() }
    }

    /** Suspends until the user taps «انجام بده» / «لغو» (or 2 minutes pass → no). */
    private suspend fun confirm(c: Context, title: String, body: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        onMain {
            DexConfirm.ask(c, NOTIF_CONFIRM, "$title", body, t(c, "انجام بده", "Do it"), onCancel = { d.complete(false) }) { d.complete(true) }
        }
        runCatching { DexSpeak.say(c, title) }
        return withTimeoutOrNull(120_000) { d.await() } ?: false
    }
}