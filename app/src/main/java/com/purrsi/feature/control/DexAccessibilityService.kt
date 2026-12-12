package com.purrsi.feature.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.purrsi.diag.DexDiagLog
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * v14.1 — «کنترل گوشی با صدا». An accessibility service the user switches on once; then Purrsi can press
 * back / home / recents, lock the phone, take a screenshot, open notifications / quick settings, scroll,
 * tap a button by its name and type into the focused field. It also lets «صفحه‌ام را ببین» take the
 * screenshot without the per-time Android consent dialog (API 30+).
 *
 * Nothing is collected in the background: the service ignores events and only reads the screen when the
 * user gives a command.
 */
class DexAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        ref = WeakReference(this)
        DexDiagLog.record("A11Y", "connected")
    }

    /** v14.2.7 — time of the last screen change in another app (only the time is kept — never the content). */
    @Volatile var lastChangeAt = 0L
        private set

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val p = event?.packageName?.toString() ?: return
        if (p == packageName || p == "com.android.systemui") return // Purrsi's own pet / ripple animate all the time
        lastChangeAt = android.os.SystemClock.uptimeMillis()
        // v1.8.0 — real focus mode. This is the single hook the whole feature needs: when an app the
        // user chose to block comes to the foreground during a focus session, send them home and offer
        // a five minute break. Only the package name is used; window content is never read.
        if (com.purrsi.feature.focus.DexFocusGate.isForegroundEvent(event)) {
            runCatching {
                val ctx = this
                val focusActive = com.purrsi.data.PurrsiPreferences.getRemainingFocusSeconds(ctx) > 0
                if (focusActive) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    lastFocusBlockAt = com.purrsi.feature.focus.DexFocusGate.onForeground(
                        service = this,
                        pkg = p,
                        focusActive = true,
                        blocked = com.purrsi.feature.focus.DexAppLimits.blockedApps(ctx),
                        breakUntilMs = breakWallClockMs(com.purrsi.feature.focus.DexAppLimits.breakUntil(ctx)),
                        lastBlockedAtMs = lastFocusBlockAt,
                        nowMs = now,
                        isFa = java.util.Locale.getDefault().language == "fa"
                    )
                }
            }
        }
    }

    /**
     * The break window is stored as wall-clock time (it must survive a reboot) while the debounce is
     * measured on the monotonic clock. This converts one to the other so a device that sat idle for a
     * day cannot accidentally keep a stale break alive.
     */
    private fun breakWallClockMs(breakUntilWall: Long): Long {
        if (breakUntilWall <= 0L) return 0L
        val leftWall = breakUntilWall - System.currentTimeMillis()
        if (leftWall <= 0L) return 0L
        return android.os.SystemClock.elapsedRealtime() + leftWall
    }

    private var lastFocusBlockAt = 0L

    /**
     * v14.2.7 — while the agent / direct send works it listens for content changes too, so it can move on as soon as
     * the screen is still instead of waiting a fixed time. Switched off again right after.
     */
    fun watchChanges(on: Boolean) {
        runCatching {
            val info = serviceInfo ?: return
            val base = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            info.eventTypes = if (on) base or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED else base
            serviceInfo = info
        }
        lastChangeAt = android.os.SystemClock.uptimeMillis()
    }

    /** Waits until no other app changed the screen for [quietMs] (at least [minMs], at most [maxMs]). */
    suspend fun settle(minMs: Long, maxMs: Long, quietMs: Long = 350L) {
        val start = android.os.SystemClock.uptimeMillis()
        kotlinx.coroutines.delay(minMs)
        while (android.os.SystemClock.uptimeMillis() - start < maxMs) {
            if (android.os.SystemClock.uptimeMillis() - lastChangeAt >= quietMs) return
            kotlinx.coroutines.delay(90L)
        }
    }
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (ref?.get() === this) ref = null
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (ref?.get() === this) ref = null
        return super.onUnbind(intent)
    }

    // ------------------------------------------------------------------ actions

    fun global(action: Int): Boolean = runCatching { performGlobalAction(action) }.getOrDefault(false)

    /** Every visible node, roots of all interactive windows (the island overlay is skipped). */
    private fun roots(): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>()
        runCatching {
            windows?.forEach { w ->
                val r = w.root ?: return@forEach
                if (r.packageName?.toString() == packageName) return@forEach
                list += r
            }
        }
        if (list.isEmpty()) rootInActiveWindow?.let { list += it }
        return list
    }

    private fun walk(n: AccessibilityNodeInfo?, depth: Int = 0, out: (AccessibilityNodeInfo) -> Unit) {
        if (n == null || depth > 40) return
        out(n)
        for (i in 0 until n.childCount) walk(runCatching { n.getChild(i) }.getOrNull(), depth + 1, out)
    }

    private fun label(n: AccessibilityNodeInfo): String =
        listOfNotNull(n.text?.toString(), n.contentDescription?.toString(), if (Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null)
            .joinToString(" ").trim()

    /** Taps the visible element whose text / description best matches [query]. Returns the matched label. */
    fun tapByText(query: String): String? {
        val cands = ArrayList<Pair<AccessibilityNodeInfo, String>>()
        roots().forEach { r -> walk(r) { n -> if (n.isVisibleToUser) label(n).takeIf { it.isNotBlank() }?.let { cands += n to it } } }
        val best = DexControlIntents.bestLabel(query, cands.map { it.second }) ?: return null
        val node = cands.first { it.second == best }.first
        return if (clickNode(node)) best else null
    }

    /** Clicks [node] (or the nearest clickable parent); falls back to a tap gesture on its centre. */
    fun clickNode(node: AccessibilityNodeInfo): Boolean {
        // v14.2.6 — a plain text inside a custom-drawn row (Telegram search results…): ACTION_CLICK on a parent list
        // "succeeds" but does nothing, so press it like a finger instead
        if (!node.isClickable && !node.isEditable) {
            val b0 = Rect(); node.getBoundsInScreen(b0)
            if (!b0.isEmpty && tapAt(b0.exactCenterX(), b0.exactCenterY())) return true
        }
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 6) {
            if (cur.isClickable && runCatching { cur.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) return true
            cur = cur.parent; hops++
        }
        val b = Rect(); node.getBoundsInScreen(b)
        return !b.isEmpty && tapAt(b.exactCenterX(), b.exactCenterY())
    }

    /**
     * v14.2.6 — a short paw-ripple where the agent taps (accessibility overlay: no extra permission, ignores touches,
     * so the real tap goes straight through to the app).
     */
    fun showTouch(x: Float, y: Float) {
        runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            val d = resources.displayMetrics.density
            val size = (96 * d).toInt()
            val view = object : android.view.View(this) {
                var f = 0f
                val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = 0xFFFF9F0A.toInt() }
                val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF9F0A.toInt() }
                override fun onDraw(canvas: android.graphics.Canvas) {
                    val cx = width / 2f; val cy = height / 2f
                    val a = ((1f - f) * 255).toInt().coerceIn(0, 255)
                    ring.alpha = a; ring.strokeWidth = 4 * d * (1f - f) + d
                    canvas.drawCircle(cx, cy, (10 + 34 * f) * d, ring)
                    dot.alpha = (a * 0.85f).toInt()
                    // a tiny paw: one pad + four toes
                    val r = 5 * d * (1f - 0.4f * f)
                    canvas.drawCircle(cx, cy + r * 0.6f, r, dot)
                    for (i in 0 until 4) {
                        val ang = Math.toRadians((-150 + i * 40).toDouble())
                        canvas.drawCircle(cx + (r * 1.7f * Math.cos(ang)).toFloat(), cy + (r * 1.7f * Math.sin(ang)).toFloat() - r * 0.2f, r * 0.45f, dot)
                    }
                }
            }
            val lp = android.view.WindowManager.LayoutParams(
                size, size,
                android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT
            ).apply {
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                this.x = (x - size / 2f).toInt(); this.y = (y - size / 2f).toInt()
            }
            wm.addView(view, lp)
            val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(650L)
            anim.addUpdateListener { view.f = it.animatedValue as Float; view.invalidate() }
            anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { runCatching { wm.removeView(view) } }
            })
            anim.start()
        }
    }

    /** v14.2 — one visible element for the multi-step agent. */
    data class UiNode(
        val id: Int, val node: AccessibilityNodeInfo, val label: String, val cls: String,
        val click: Boolean, val edit: Boolean, val scroll: Boolean, val bounds: Rect, val vid: String = ""
    )

    /** True when [n] or a child (3 levels) has readable text — then the child is listed instead of [n]. */
    private fun hasLabelledChild(n: AccessibilityNodeInfo, depth: Int = 0): Boolean {
        if (depth > 3) return false
        for (i in 0 until n.childCount) {
            val ch = runCatching { n.getChild(i) }.getOrNull() ?: continue
            if (label(ch).isNotBlank() || hasLabelledChild(ch, depth + 1)) return true
        }
        return false
    }

    /** v14.2 — app windows only (no keyboard, status bar, navigation bar or Purrsi's own overlay). */
    private fun appRoots(): List<AccessibilityNodeInfo> {
        // (window, root) of every app window except Purrsi's own; the focused / active one first
        val wins = ArrayList<Pair<android.view.accessibility.AccessibilityWindowInfo, AccessibilityNodeInfo>>()
        runCatching {
            windows?.forEach { w ->
                if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) return@forEach
                val r = w.root ?: return@forEach
                if (r.packageName?.toString() == packageName) return@forEach
                wins += w to r
            }
        }
        // Samsung shows heads-up notifications / panels as System UI "app" windows — never let them hide the real app
        val real = wins.filter { it.second.packageName?.toString() != "com.android.systemui" }.ifEmpty { wins }
        val main = real.firstOrNull { it.first.isFocused } ?: real.firstOrNull { it.first.isActive } ?: real.firstOrNull()
        val list = ArrayList<AccessibilityNodeInfo>()
        if (main != null) {
            val pkg = main.second.packageName?.toString()
            list += main.second
            real.forEach { if (it !== main && it.second.packageName?.toString() == pkg) list += it.second }
        }
        if (list.isEmpty()) rootInActiveWindow?.takeIf { it.packageName?.toString() != packageName }?.let { list += it }
        return list
    }

    /**
     * v14.2 — the current app + its visible elements for the agent. Buttons, text boxes and lists always come first
     * (a long chat must never push the message box out of the list); plain text fills the rest. Ids follow screen order.
     */
    fun snapshot(max: Int = 110): Pair<String, List<UiNode>> {
        val rootsNow = appRoots()
        val pkg = rootsNow.firstOrNull()?.packageName?.toString()
            ?: runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull().orEmpty()
        val raw = ArrayList<UiNode>()
        rootsNow.forEach { r ->
            walk(r) { n ->
                if (!n.isVisibleToUser) return@walk
                val edit = n.isEditable
                val click = n.isClickable || n.isLongClickable
                val scroll = n.isScrollable
                var lbl = label(n)
                // a view id is only a useful name for something you can tap / type into (not for layout containers)
                if (lbl.isBlank() && (click || edit)) lbl = n.viewIdResourceName?.substringAfterLast('/')?.replace('_', ' ').orEmpty()
                if (edit && lbl.isBlank()) lbl = "text box"
                lbl = lbl.replace('\n', ' ').take(50)
                if (lbl.isBlank() && !edit && !scroll && !click) return@walk
                if (lbl.isBlank() && click && hasLabelledChild(n)) return@walk // its labelled child is listed
                if (lbl.isBlank()) lbl = "(no label)" // custom-drawn items (Telegram X, Flutter…) — the AI sees them in the screenshot
                val b = Rect(); n.getBoundsInScreen(b)
                if (b.width() <= 1 || b.height() <= 1) return@walk
                raw += UiNode(0, n, lbl, n.className?.toString()?.substringAfterLast('.').orEmpty(), click, edit, scroll, b,
                    n.viewIdResourceName?.substringAfterLast('/').orEmpty())
            }
        }
        val seen = HashSet<String>()
        val unique = raw.filter { seen.add("${it.label}|${it.bounds.centerX() / 20}|${it.bounds.centerY() / 20}") }
        val interactive = unique.filter { it.edit || it.click || it.scroll }
        val plain = unique.filterNot { it.edit || it.click || it.scroll }
        val keep = (interactive.take(max) + plain.take((max - interactive.size).coerceAtLeast(0))).toSet()
        val list = unique.filter { it in keep }
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            .mapIndexed { i, u -> u.copy(id = i + 1) }
        return pkg to list
    }

    /** v14.2.5 — what a chat screen shows: its app, title, message box (+ its text) and the send button. */
    data class ChatUi(val pkg: String, val title: String, val edit: AccessibilityNodeInfo?, val editText: String, val send: AccessibilityNodeInfo?)

    private val SEND_WORDS = setOf("send", "ارسال", "إرسال", "بفرست", "send message", "ارسال پیام", "отправить")
    private val SEND_IDS = setOf("send", "send_button", "chat_send", "btn_send", "entry_send", "send_btn", "sendbutton", "conversation_send")

    fun chatUi(): ChatUi {
        val roots = appRoots()
        val pkg = roots.firstOrNull()?.packageName?.toString().orEmpty()
        val sh = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        var edit: AccessibilityNodeInfo? = null; var editB = Rect()
        val sends = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
        val tops = ArrayList<Pair<String, Int>>()
        roots.forEach { r ->
            walk(r) { n ->
                if (!n.isVisibleToUser) return@walk
                val b = Rect(); n.getBoundsInScreen(b)
                if (b.width() <= 1 || b.height() <= 1) return@walk
                val lbl = label(n).replace('\n', ' ').trim()
                val vid = n.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
                if (n.isEditable) { if (edit == null || b.top >= editB.top) { edit = n; editB = b } ; return@walk }
                val desc = (n.contentDescription?.toString() ?: n.text?.toString() ?: "").trim().lowercase()
                if (desc in SEND_WORDS || vid in SEND_IDS) sends += n to b
                if (b.top < sh * 0.14 && lbl.isNotBlank() && !DexUiMask.isHarmless(lbl) && lbl.length in 2..60) tops += lbl to b.top
            }
        }
        // the send button sits on the message box's row (or just below/right of it)
        val e = edit
        val send = sends.filter { (_, b) -> e == null || (b.centerY() >= editB.top - editB.height() && b.centerY() <= editB.bottom + editB.height()) }
            .maxByOrNull { it.second.centerX() }?.first
        val title = tops.minByOrNull { it.second }?.first.orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= 26) e?.hintText?.toString() else null
        val txt = e?.text?.toString().orEmpty().let { if (it == hint || (e?.let { n -> Build.VERSION.SDK_INT >= 26 && n.isShowingHintText } == true)) "" else it }
        return ChatUi(pkg, title, e, txt, send)
    }

    /** v14.2 — sets the text of [node] (or the focused editable field). */
    fun setTextOn(node: AccessibilityNodeInfo?, text: String): Boolean {
        val target = node?.takeIf { it.isEditable } ?: runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.takeIf { it.isEditable }
        if (target == null) { node?.let { clickNode(it) }; return typeText(text) }
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        runCatching { target.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        if (runCatching { target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)) return true
        clickNode(target) // some apps only accept text after a real tap
        return runCatching { target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false) || typeText(text)
    }

    /** v14.2 — presses the camera app's shutter button (by id / description); false when it can't be found. */
    fun clickShutter(): Boolean = findShutter()?.let { clickNode(it) } ?: false

    /** v14.2 — the camera app's shutter button, if it can be found. */
    fun findShutter(): AccessibilityNodeInfo? {
        val words = listOf("shutter", "take picture", "take photo", "capture", "عکس گرفتن", "گرفتن عکس", "شاتر", "دکمه عکس")
        var hit: AccessibilityNodeInfo? = null
        roots().forEach { r ->
            walk(r) { n ->
                if (hit != null || !n.isVisibleToUser) return@walk
                val id = n.viewIdResourceName?.lowercase().orEmpty()
                val l = label(n).lowercase()
                if (id.contains("shutter") || words.any { l.contains(it) }) hit = n
            }
        }
        return hit
    }

    fun tapAt(x: Float, y: Float): Boolean = runCatching {
        val p = Path().apply { moveTo(x, y) }
        dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null)
    }.getOrDefault(false)

    /** Scrolls the biggest scrollable thing on screen; falls back to a swipe gesture. */
    fun scroll(forward: Boolean): Boolean {
        var best: AccessibilityNodeInfo? = null
        var area = 0
        roots().forEach { r ->
            walk(r) { n ->
                if (n.isScrollable && n.isVisibleToUser) {
                    val b = Rect(); n.getBoundsInScreen(b)
                    val a = b.width() * b.height()
                    if (a > area) { area = a; best = n }
                }
            }
        }
        val act = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (best?.performAction(act) == true) return true
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val (y0, y1) = if (forward) dm.heightPixels * 0.72f to dm.heightPixels * 0.30f else dm.heightPixels * 0.30f to dm.heightPixels * 0.72f
        return runCatching {
            val p = Path().apply { moveTo(x, y0); lineTo(x, y1) }
            dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 320)).build(), null, null)
        }.getOrDefault(false)
    }

    /** Types [text] into the focused (or first visible editable) field. */
    fun typeText(text: String): Boolean {
        var target: AccessibilityNodeInfo? = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (target?.isEditable != true) {
            target = null
            roots().forEach { r -> walk(r) { n -> if (target == null && n.isEditable && n.isVisibleToUser) target = n } }
        }
        val t = target ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return t.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** The visible text of the screen, top to bottom (for «what's on my screen» without a picture). */
    fun screenText(max: Int = 4_000): String {
        val items = ArrayList<Pair<Int, String>>()
        roots().forEach { r ->
            walk(r) { n ->
                if (!n.isVisibleToUser) return@walk
                val t = n.text?.toString()?.trim().orEmpty()
                if (t.isNotEmpty()) { val b = Rect(); n.getBoundsInScreen(b); items += b.top to t }
            }
        }
        val sb = StringBuilder()
        items.sortedBy { it.first }.map { it.second }.distinct().forEach { if (sb.length < max) sb.appendLine(it) }
        return sb.toString().trim()
    }

    /**
     * v14.3.5 — the text of the app the user is looking at (never Purrsi's own windows / System UI), top to bottom,
     * with its package. Null when only Purrsi (or nothing readable) is on screen. For «اینو خلاصه کن / بفرست / یادت باشه».
     */
    fun appScreenText(max: Int = 4_000): Pair<String, String>? {
        val rootsNow = appRoots()
        val pkg = rootsNow.firstOrNull()?.packageName?.toString() ?: return null
        if (pkg == packageName || pkg == "com.android.systemui") return null
        val items = ArrayList<Pair<Int, String>>()
        rootsNow.forEach { r ->
            walk(r) { n ->
                if (!n.isVisibleToUser || n.isPassword) return@walk
                val t = n.text?.toString()?.trim().orEmpty()
                if (t.isNotEmpty()) { val b = Rect(); n.getBoundsInScreen(b); items += b.top to t }
            }
        }
        val sb = StringBuilder()
        items.sortedBy { it.first }.map { it.second }.distinct().forEach { if (sb.length < max) sb.appendLine(it) }
        val text = sb.toString().trim().take(max)
        return if (text.isBlank()) null else pkg to text
    }

    /** One screenshot without the MediaProjection consent (Android 11+). */
    fun screenshot(onResult: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { onResult(null); return }
        runCatching {
            takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val bmp = runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        copy
                    }.getOrNull()
                    runCatching { result.hardwareBuffer.close() }
                    onResult(bmp)
                }

                override fun onFailure(errorCode: Int) {
                    DexDiagLog.record("A11Y", "screenshot failed code=$errorCode")
                    onResult(null)
                }
            })
        }.onFailure { onResult(null) }
    }

    companion object {
        @Volatile private var ref: WeakReference<DexAccessibilityService>? = null
        private val shotExecutor by lazy { Executors.newSingleThreadExecutor() }

        /** The running service, or null when the user hasn't switched it on. */
        fun get(): DexAccessibilityService? = ref?.get()

        fun component(c: Context) = ComponentName(c, DexAccessibilityService::class.java)

        /** Switched on in Android settings (it may still be binding). */
        fun isEnabled(c: Context): Boolean = runCatching {
            val flat = component(c).flattenToString()
            val short = component(c).flattenToShortString()
            val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            list.split(':').any { it.equals(flat, true) || it.equals(short, true) }
        }.getOrDefault(false) || get() != null
    }
}
