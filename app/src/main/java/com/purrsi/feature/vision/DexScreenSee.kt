package com.purrsi.feature.vision

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Base64
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.offline.DexCloudAi
import com.purrsi.feature.offline.DexOfflineTranslate
import com.purrsi.live.GeminiChatClient
import com.purrsi.net.DexConnectivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

enum class SeePhase { IDLE, ASKING, CAPTURING, THINKING, DONE, ERROR }

data class SeeState(
    val phase: SeePhase = SeePhase.IDLE,
    val question: String = "",
    val answer: String = "",
    /** "Gemini", "Cloudflare AI", "آفلاین"… */
    val route: String = "",
    val error: String? = null,
    val id: Long = 0L
)

/**
 * v14.0 (wave 6) — «صفحه‌ام را ببین»: one screenshot (Android asks "start recording?" each time) →
 *  1) Gemini looks at the picture (free key, through the relay),
 *  2) otherwise the text on the screen is read on the phone (OCR) and the free Cloudflare AI answers about it,
 *  3) with no internet Purrsi shows the text it read (plus an offline translation when possible).
 * The picture is never stored; the answer is shown on the island / bubble, in a notification and in the hub card.
 */
object DexScreenSee {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(SeeState())
    val state: StateFlow<SeeState> = _state
    private var nextId = 0L

    @Synchronized
    private fun emit(s: SeeState) {
        _state.value = s.copy(id = ++nextId)
    }

    fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    fun busy(): Boolean = _state.value.phase in setOf(SeePhase.ASKING, SeePhase.CAPTURING, SeePhase.THINKING)

    /** Starts the flow from anywhere (overlay, voice, the app). */
    fun start(c: Context, question: String? = null) {
        if (busy()) return
        val q = question?.trim().orEmpty()
        emit(SeeState(SeePhase.ASKING, question = q))
        DexDiagLog.record("SEE", "start q=${q.length}ch")
        // v14.3.5: «اینو خلاصه کن / ترجمه کن / این صفحه چی میگه» → the app's text through accessibility: instant, no picture
        if (com.purrsi.feature.control.DexScreenContext.isTextTask(q)) {
            val scr = com.purrsi.feature.control.DexScreenContext.screen(c)
            if (scr != null && scr.second.length >= 120) {
                val app = c.applicationContext
                emit(_state.value.copy(phase = SeePhase.THINKING))
                DexDiagLog.record("SEE", "screen text ${scr.second.length}ch (no screenshot)")
                scope.launch {
                    val a = runCatching { analyzeText(app, scr.second, q) }.getOrElse {
                        DexDiagLog.record("SEE", "text analyze crashed: ${it.javaClass.simpleName}")
                        null
                    }
                    if (a == null) fail(app, "CAPTURE")
                    else emit(_state.value.copy(phase = SeePhase.DONE, answer = a.text, route = a.route, error = null))
                }
                return
            }
        }
        // v14.1: with Purrsi's accessibility helper on (Android 11+) the screenshot needs no consent dialog
        val a11y = com.purrsi.feature.control.DexAccessibilityService.get()
        if (a11y != null && android.os.Build.VERSION.SDK_INT >= 30 &&
            com.purrsi.feature.control.DexPhoneControl.enabled(c, com.purrsi.feature.control.PhoneGroup.VOICE)
        ) {
            val app = c.applicationContext
            markCapturing()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                a11y.screenshot { bmp ->
                    if (bmp != null) {
                        DexDiagLog.record("SEE", "a11y screenshot ${bmp.width}x${bmp.height}")
                        onCaptured(app, bmp)
                    } else {
                        DexDiagLog.record("SEE", "a11y screenshot failed → consent flow")
                        launchConsent(app)
                    }
                }
            }, 450L)
            return
        }
        launchConsent(c)
    }

    private fun launchConsent(c: Context) {
        val i = Intent(c, DexScreenSeeActivity::class.java)
            .putExtra(DexScreenSeeActivity.EXTRA_QUESTION, _state.value.question)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { c.startActivity(i) }.onFailure { fail(c, "START") }
    }

    internal fun markCapturing() {
        emit(_state.value.copy(phase = SeePhase.CAPTURING))
    }

    fun fail(c: Context, code: String) {
        val fa = isFa(c)
        val msg = when (code) {
            "DENIED" -> if (fa) "اجازهٔ دیدن صفحه داده نشد." else "Screen permission was not granted."
            "UNSUPPORTED" -> if (fa) "این گوشی اجازهٔ گرفتن تصویر صفحه را نمی‌دهد." else "This phone does not allow screen capture."
            "CAPTURE" -> if (fa) "تصویر صفحه گرفته نشد؛ دوباره امتحان کنید." else "Couldn't capture the screen — please try again."
            else -> if (fa) "«صفحه‌ام را ببین» شروع نشد." else "Couldn't start \"look at my screen\"."
        }
        DexDiagLog.record("SEE", "fail $code")
        emit(_state.value.copy(phase = SeePhase.ERROR, error = msg, answer = ""))
    }

    fun reset() {
        if (!busy()) emit(SeeState())
    }

    /** Screenshot tests / previews: show a finished answer. */
    fun previewDone(answer: String, route: String) {
        emit(SeeState(SeePhase.DONE, answer = answer, route = route))
    }

    private const val ANSWER_CHANNEL = "purr_screen_answer"
    const val ANSWER_NOTIF_ID = 47017

    /** The full answer as an expandable notification (tap = the hub, where the last answer is kept). */
    fun postAnswerNotification(c: Context, answer: String, route: String) {
        runCatching {
            val fa = isFa(c)
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    android.app.NotificationChannel(
                        ANSWER_CHANNEL, if (fa) "جواب «صفحه‌ام را ببین»" else "Look-at-my-screen answers",
                        android.app.NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { setSound(null, null) }
                )
            }
            val open = android.app.PendingIntent.getActivity(
                c, ANSWER_NOTIF_ID,
                Intent(c, com.purrsi.MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("open_tab", 2); putExtra("open_sub_tab", 0)
                },
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val n = androidx.core.app.NotificationCompat.Builder(c, ANSWER_CHANNEL)
                .setSmallIcon(com.purrsi.R.drawable.ic_qs_purrsi)
                .setContentTitle((if (fa) "پرسی صفحه را دید" else "Purrsi looked at your screen") + if (route.isNotBlank()) (if (fa) "، " else " · ") + route else "")
                .setContentText(answer.substringBefore('\n').take(120))
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(answer))
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            nm.notify(ANSWER_NOTIF_ID, n)
        }
    }

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    fun prompt(question: String, isFa: Boolean): String {
        val q = question.trim()
        return if (isFa) {
            "این تصویرِ صفحهٔ گوشی من است. " +
                (if (q.isNotBlank()) "سؤال من: «$q». کوتاه و دقیق جواب بده." else "بگو روی صفحه چه می‌بینی و اگر لازم است چه کاری باید بکنم؛ کوتاه.") +
                " اگر متنی به زبان دیگری هست، بخش مهمش را ترجمه کن. حداکثر ۶ جمله، به فارسی روان، بدون مقدمه."
        } else {
            "This is a screenshot of my phone screen. " +
                (if (q.isNotBlank()) "My question: \"$q\". Answer briefly and precisely." else "Tell me what's on the screen and what I can do here, briefly.") +
                " If there is text in another language, translate the important part. At most 6 sentences, no preamble."
        }
    }

    fun ocrPrompt(screenText: String, question: String, isFa: Boolean): String = buildString {
        append(if (isFa) "متنی که از صفحهٔ گوشی کاربر خوانده شده:\n" else "Text read from the user's phone screen:\n")
        append(screenText.take(3_000))
        append("\n\n")
        append(
            if (question.isNotBlank()) (if (isFa) "سؤال کاربر: $question" else "User's question: $question")
            else if (isFa) "بگو این صفحه دربارهٔ چیست و چه کاری می‌شود کرد." else "Say what this screen is about and what the user can do."
        )
    }

    fun ocrSystem(isFa: Boolean): String =
        if (isFa) "تو پرسی هستی. فقط متنِ خوانده‌شده از صفحه را داری (تصویر را نمی‌بینی). کوتاه، دقیق و به فارسی روان جواب بده؛ حداکثر ۵ جمله."
        else "You are Purrsi. You only have the text read from the screen (you can't see the picture). Answer briefly and precisely; at most 5 sentences."

    fun offlineAnswer(screenText: String, translation: String?, isFa: Boolean): String {
        val t = screenText.trim()
        if (t.isBlank()) return if (isFa) "روی صفحه متنی برای خواندن پیدا نکردم." else "I couldn't find any text to read on the screen."
        return buildString {
            append(if (isFa) "اینترنت نیست؛ متنی که روی صفحه خواندم:\n" else "No internet — here's the text I read on the screen:\n")
            append(t.take(700))
            if (t.length > 700) append("…")
            if (!translation.isNullOrBlank()) {
                append(if (isFa) "\n\nترجمه: " else "\n\nTranslation: ")
                append(translation.take(500))
            }
        }
    }

    fun toJpegBase64(bmp: Bitmap, maxSide: Int = 1280, quality: Int = 78): String {
        val (w, h) = DexOcr.scaledSize(bmp.width, bmp.height, maxSide)
        val img = if (w != bmp.width) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
        val bos = ByteArrayOutputStream()
        img.compress(Bitmap.CompressFormat.JPEG, quality, bos)
        if (img !== bmp) img.recycle()
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    // ------------------------------------------------------------------ analysis

    data class Answer(val text: String, val route: String)

    /** Called by [DexScreenSeeService] with the captured frame. */
    internal fun onCaptured(c: Context, bmp: Bitmap) {
        val app = c.applicationContext
        val q = _state.value.question
        emit(_state.value.copy(phase = SeePhase.THINKING))
        scope.launch {
            val a = runCatching { analyze(app, bmp, q) }.getOrElse {
                DexDiagLog.record("SEE", "analyze crashed: ${it.javaClass.simpleName}")
                null
            }
            runCatching { bmp.recycle() }
            if (a == null) fail(app, "CAPTURE")
            else {
                emit(_state.value.copy(phase = SeePhase.DONE, answer = a.text, route = a.route, error = null))
                // v1.8.0: every looked-at screen becomes searchable later ("where did I see that code?").
                // Only the recognised text is stored; the image stays in app-private storage.
                runCatching {
                    if (a.text.length > 20) {
                        com.purrsi.feature.clipboard.DexShotLibrary.add(
                            c = app,
                            app = runCatching {
                                val pkg = com.purrsi.feature.control.DexScreenContext.screen(app)?.first.orEmpty()
                                if (pkg.isBlank()) "screen" else com.purrsi.feature.control.DexScreenContext.appLabel(app, pkg)
                            }.getOrDefault("screen"),
                            text = a.text,
                            imageRef = ""
                        )
                    }
                }
            }
        }
    }

    /** v14.3.5 — the same three steps as [analyze], but from the text accessibility read (no picture, no OCR). */
    suspend fun analyzeText(c: Context, screenText: String, question: String): Answer {
        val fa = isFa(c)
        val online = DexConnectivity.isOnline(c)
        val tag = if (fa) " (متن صفحه)" else " (screen text)"
        if (online && PurrsiPreferences.getApiKey(c).isNotBlank()) {
            GeminiChatClient.runQuickPrompt(c, ocrSystem(fa) + "\n\n" + ocrPrompt(screenText, question, fa)).onSuccess { (text, _) ->
                val clean = com.purrsi.actions.PurrsiActionExecutor.stripActionTags(text)
                if (clean.isNotBlank()) return Answer(clean, "Gemini$tag")
            }
            DexDiagLog.record("SEE", "gemini (text) failed → Cloudflare")
        }
        if (online && DexCloudAi.isAvailable(c)) {
            DexCloudAi.chat(c, ocrSystem(fa), listOf(true to ocrPrompt(screenText, question, fa)), 600).onSuccess {
                if (it.isNotBlank()) return Answer(it.trim(), "Cloudflare AI$tag")
            }
        }
        val home = if (fa) "fa" else "en"
        val src = DexOfflineTranslate.guessSource(screenText)
        val tr = if (src != home) DexOfflineTranslate.translate(screenText.take(1_500), home, src).getOrNull() else null
        return Answer(offlineAnswer(screenText, tr, fa), if (fa) "آفلاین (متن صفحه)" else "Offline (screen text)")
    }

    suspend fun analyze(c: Context, bmp: Bitmap, question: String): Answer {
        val fa = isFa(c)
        val online = DexConnectivity.isOnline(c)
        // 1) Gemini sees the picture itself
        if (online && PurrsiPreferences.getApiKey(c).isNotBlank()) {
            val b64 = withContext(Dispatchers.Default) { toJpegBase64(bmp) }
            val r = GeminiChatClient.runQuickPrompt(c, prompt(question, fa), b64)
            r.onSuccess { (text, _) ->
                val clean = com.purrsi.actions.PurrsiActionExecutor.stripActionTags(text)
                if (clean.isNotBlank()) {
                    DexDiagLog.record("SEE", "gemini ok ${clean.length}ch")
                    return Answer(clean, "Gemini")
                }
            }
            DexDiagLog.record("SEE", "gemini failed → OCR")
        }
        // 2) read the screen on the phone
        val t0 = System.currentTimeMillis()
        val ocrRes = DexOcr.recognize(c, bmp, OcrScript.AUTO)
        val ocr = ocrRes.getOrNull()
        val text = ocr?.text.orEmpty()
        DexDiagLog.record("SEE", "ocr ${text.length}ch ${ocr?.engine ?: ocrRes.exceptionOrNull()?.message} in ${System.currentTimeMillis() - t0}ms online=$online")
        if (online && text.isNotBlank() && DexCloudAi.isAvailable(c)) {
            val r = DexCloudAi.chat(c, ocrSystem(fa), listOf(true to ocrPrompt(text, question, fa)), 600)
            r.onSuccess {
                DexDiagLog.record("SEE", "cloudflare ok")
                return Answer(it.trim(), if (fa) "Cloudflare AI + خواندن متن" else "Cloudflare AI + OCR")
            }
            DexDiagLog.record("SEE", "cloudflare failed → offline")
        }
        // 3) offline: the text itself (+ ML Kit translation into the user's language when the packs are there)
        val home = if (fa) "fa" else "en"
        val tr = if (text.isNotBlank() && ocr != null && ocr.lang != home) {
            DexOfflineTranslate.translate(text.take(1_500), home, ocr.lang).getOrNull()
        } else null
        DexDiagLog.record("SEE", "offline answer, translated=${tr != null}")
        return Answer(offlineAnswer(text, tr, fa), if (fa) "آفلاین (خواندن متن)" else "Offline (OCR)")
    }
}
