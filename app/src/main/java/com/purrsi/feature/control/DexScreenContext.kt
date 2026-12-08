package com.purrsi.feature.control

import android.content.Context
import com.purrsi.feature.offline.DexLocalBrain

/**
 * v14.3.5 (Siri "onscreen awareness" / Gemini "ask about this screen") — «این» = what the user is looking at.
 *
 * When Purrsi is called over another app (assistant key, lock-screen button, the pet, the overlay chat),
 * «اینو خلاصه کن / ترجمه کن / توضیح بده / یادت باشه / برای علی بفرست» and "summarize / translate / remember / send this"
 * use the text of that app, read through Purrsi's accessibility helper — instant, no screenshot, no consent dialog.
 * Without the helper the existing «صفحه‌ام را ببین» screenshot flow is used. Sending always goes through a
 * confirmation card; nothing personal is read while the phone is locked.
 *
 * The parsing and the "screen or last reply?" choice are pure (unit-tested).
 */
object DexScreenContext {

    enum class Kind { SUMMARIZE, TRANSLATE, EXPLAIN, REMEMBER }

    data class Ask(val kind: Kind, val explicit: Boolean)

    enum class Source { SCREEN, REPLY, NONE }

    private const val DEI = "(?:اینو|همینو|اینارو|اینا رو|اینها رو|اینها|اینا|این|همین)"
    private const val NOUN = "(?:صفحه|متن|مقاله|پیام|نوشته|پست|خبر|ایمیل|چت|جمله|کلمه|متن صفحه)"
    private const val REMV = "(?:یادت باشه|یادت بمونه|یادت بماند|به خاطر بسپار|بخاطر بسپار)"
    private val VERBS = linkedMapOf(
        Kind.SUMMARIZE to listOf("خلاصه کن", "خلاصه کنید", "خلاصه بکن", "خلاصه بگو", "خلاصه بده", "خلاصش کن", "خلاصه اش کن", "خلاصه شو بگو"),
        Kind.TRANSLATE to listOf("ترجمه کن", "ترجمه کنید", "ترجمه بکن", "ترجمش کن", "ترجمه اش کن"),
        Kind.REMEMBER to listOf("یادت باشه", "یادت بمونه", "یادت بماند", "به خاطر بسپار", "بخاطر بسپار", "ذخیره کن", "ذخیره اش کن",
            "ذخیرش کن", "نگهش دار", "یادداشتش کن", "یادداشت کن"),
        Kind.EXPLAIN to listOf("چیه", "چیست", "چی هست", "یعنی چی", "یعنی چه", "چی میگه", "چی می گه", "چه میگه", "چی نوشته",
            "معنیش چیه", "معنی اش چیه", "توضیح بده", "توضیح بدین", "توضیحش بده", "رو توضیح بده", "درباره چیه", "در مورد چیه")
    )
    private val faRx: Regex by lazy {
        val verb = VERBS.values.flatten().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        Regex(
            "^(?:($REMV) )?$DEI(?: ($NOUN))?(?:و| رو| را)?" +
                "(?: (?:به|برای) [^ ]+| برام| واسم| برای من| کوتاه| خیلی کوتاه| یه کم| یک کم)*" +
                "(?: ($verb))?(?: برام| واسم| لطفا| لطفاً| کوتاه)*$"
        )
    }
    private val enRx = Regex(
        "^(?:(?:can|could) you )?(summari[sz]e|sum up|translate|explain|remember|save|keep|note down|note) (?:this|that|it)" +
            "(?: (page|screen|article|text|post|message|email|chat))?(?: for me| please| (?:in|into|to) [a-z]+)*$"
    )
    private val enWhat = Regex("^what(?:'s| is| does) (?:this|that)(?: (page|screen|article|text|post|message|email|chat))?(?: about| mean| say| saying)?$")

    private val tail = Regex("^(?:پرسی |purrsi |hey purrsi |لطفا |لطفاً |please )+")

    /**
     * «اینو خلاصه کن», «این صفحه رو به انگلیسی ترجمه کن», «این چیه؟», «یادت باشه اینو», "summarize this page" → [Ask].
     * Null for anything else, including sentences that carry their own text («سلام رو ترجمه کن», «یادت باشه این هفته جلسه دارم»).
     */
    fun parse(raw: String): Ask? {
        val t = DexLocalBrain.normalize(raw).replace(tail, "").trim()
        if (t.isBlank() || t.split(' ').size > 9) return null
        faRx.matchEntire(t)?.let { m ->
            val rem = m.groupValues[1]
            val noun = m.groupValues[2]
            val verb = m.groupValues[3]
            val kind = when {
                verb.isNotEmpty() -> VERBS.entries.first { verb in it.value }.key
                rem.isNotEmpty() -> Kind.REMEMBER
                else -> return null
            }
            if (rem.isNotEmpty() && kind != Kind.REMEMBER) return null
            return Ask(kind, noun.isNotEmpty() && noun != "جمله" && noun != "کلمه")
        }
        enRx.matchEntire(t)?.let { m ->
            val kind = when (m.groupValues[1]) {
                "summarize", "summarise", "sum up" -> Kind.SUMMARIZE
                "translate" -> Kind.TRANSLATE
                "explain" -> Kind.EXPLAIN
                else -> Kind.REMEMBER
            }
            return Ask(kind, m.groupValues[2].isNotEmpty() && m.groupValues[2] != "text")
        }
        enWhat.matchEntire(t)?.let { m -> return Ask(Kind.EXPLAIN, m.groupValues[1].isNotEmpty() && m.groupValues[1] != "text") }
        return null
    }

    /** Questions the screen's TEXT can answer (no picture needed). */
    fun isTextTask(question: String): Boolean {
        val a = parse(question) ?: return false
        return a.kind == Kind.SUMMARIZE || a.kind == Kind.TRANSLATE || (a.kind == Kind.EXPLAIN && a.explicit)
    }

    /**
     * What «این» means right now: the app on screen, or Purrsi's last reply. An explicit «این صفحه / this page» is
     * always the screen; otherwise the newer of "Purrsi was called over this app" and "Purrsi answered".
     */
    fun pick(explicitScreen: Boolean, screenAvailable: Boolean, invokedAt: Long, replyAt: Long?): Source = when {
        screenAvailable && (explicitScreen || replyAt == null || invokedAt >= replyAt) -> Source.SCREEN
        replyAt != null -> Source.REPLY
        else -> Source.NONE
    }

    // ------------------------------------------------------------------ runtime

    @Volatile private var invokedAt = 0L

    /** Purrsi was opened over another app (assistant key, pet tap, voice, overlay chat). */
    fun markInvoked(now: Long = System.currentTimeMillis()) { invokedAt = now }

    fun invokedAt(): Long = invokedAt

    /** (package, text) of the app on screen, or null (helper off, phone locked, only Purrsi on screen). */
    fun screen(c: Context): Pair<String, String>? {
        if (DexPhoneControl.locked(c) || !DexPhoneControl.enabled(c, PhoneGroup.VOICE)) return null
        return runCatching { DexAccessibilityService.get()?.appScreenText() }.getOrNull()
            ?.takeIf { it.second.length >= 20 }
    }

    fun appLabel(c: Context, pkg: String): String = runCatching {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.'))

    /** A short note made from the screen: «📄 Chrome: first lines…» (Purrsi's quick notes hold 280 characters). */
    fun noteFrom(app: String, text: String, max: Int = 270): String {
        val body = text.lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString(" · ")
        val head = "📄 $app: "
        val room = (max - head.length).coerceAtLeast(20)
        return head + if (body.length > room) body.take(room - 1).trimEnd() + "…" else body
    }
}
