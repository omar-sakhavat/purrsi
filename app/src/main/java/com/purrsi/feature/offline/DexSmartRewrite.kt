package com.purrsi.feature.offline

import android.content.Context

/**
 * v1.8.0 — fast, private rewriting of Persian/English text before it is sent.
 *
 * Why this and not "AI inside the chat box": the 2026 research on on-device AI says the features
 * people keep are the short, repetitive, private ones — and that speed decides adoption (Google's own
 * example went from 13 s to under 2 s before the feature was considered usable). So this is two
 * layers:
 *
 *  1. a deterministic local fixer that is instant and needs no model: spacing, half-spaces, Arabic
 *     letter forms, Persian digits, punctuation, doubled spaces, broken ZWNJ;
 *  2. an optional model rewrite, routed through cloud AI when it is configured, so behaviour never
 *     silently fails on phones without a local model (the user's choice: local if possible, else
 *     cloud).
 *
 * The local layer alone fixes what people actually notice: «میخوام» → «می‌خوام».
 */
enum class RewriteStyle(val fa: String, val en: String) {
    TIDY("مرتب‌سازی", "Tidy"),
    SHORTER("کوتاه‌تر", "Shorter"),
    FORMAL("رسمی‌تر", "More formal"),
    FRIENDLY("خودی‌تر", "Friendlier");

    fun label(isFa: Boolean) = if (isFa) fa else en
}

data class RewriteResult(val text: String, val changed: Boolean, val usedModel: Boolean, val ms: Long)

object DexSmartRewrite {

    /**
     * The half-space rules. Order matters: the plural/progressive prefixes are matched with the space
     * on the correct side, which is the mistake a naive "ها " → "ها‌" pair makes ("کتاب ها" has the
     * space before the suffix, not after it).
     */
    private val ZWNJ_PAIRS = listOf(
        "می " to "می\u200C", "نمی " to "نمی\u200C",
        " ها" to "\u200Cها", " های" to "\u200Cهای", " هایی" to "\u200Cهایی",
        " تر" to "\u200Cتر", " ترین" to "\u200Cترین"
    )

    /**
     * The instant pass. Idempotent: `tidy(tidy(x)) == tidy(x)`, which the unit test asserts because a
     * non-idempotent fixer slowly destroys text if a user taps the button twice.
     */
    fun tidy(input: String): String {
        var s = input.replace("\r\n", "\n")
        s = s.replace('\u064A', '\u06CC').replace('\u0643', '\u06A9')
        s = s.replace("\u0640", "")
        for ((from, to) in ZWNJ_PAIRS) s = s.replace(from, to)
        // collapse accidental double ZWNJ and ZWNJ next to a real space
        s = s.replace("\u200C\u200C", "\u200C").replace(" \u200C", "\u200C").replace("\u200C ", "\u200C")
        // English punctuation spacing: "hello ,world" -> "hello, world"
        // 1.9.2: the *space-inserting* rule must never touch a digit. "12:30", "1,000" and "3.5" are
        // numbers, not punctuation followed by a word; the guard was there for one direction only.
        s = s.replace(Regex("\\s+([,.!?;:])"), "$1")
        s = s.replace(Regex("([,.!?;:!])(?=[^\\s\\d])"), "$1 ")
        s = s.replace(Regex("[ \\t]{2,}"), " ")
        // Persian typography: in a predominantly Persian sentence the ASCII punctuation marks are the
        // wrong characters, and every Persian keyboard/user hits this. Only applied when the text is
        // actually Arabic-script, so an English message is never touched.
        val scriptChars = s.count { it in '\u0600'..'\u06FF' }
        if (scriptChars > s.count { it.isLetter() } / 2 && scriptChars > 0) {
            s = s.replace(',', '\u060C').replace(';', '\u061B').replace('?', '\u061F')
            // 1.9.2: never convert a thousands separator. "1,000 تومان" became "1،000" which is wrong
            // in both languages; a comma between two digits is a number, not punctuation.
            s = s.replace(Regex("(\\d)\\u060C(\\d)"), "$1,$2")
        }
        return s.trim()
    }

    /**
     * Persian typography for the *display* path only. Not part of [tidy]: converting digits inside a
     * message the user is about to send changes a phone number or a price, which is worse than a
     * half-fixed sentence.
     */
    fun toFaDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(if (ch in '0'..'9') '\u06F0' + (ch - '0') else ch)
        }
        return sb.toString()
    }

    /** Prompt used when the model layer is available. Kept short: long instructions cost latency. */
    fun promptFor(text: String, style: RewriteStyle, isFa: Boolean): String = if (isFa) {
        val how = when (style) {
            RewriteStyle.TIDY -> "فقط نقطه‌گذاری و نیم‌فاصله و املا را درست کن"
            RewriteStyle.SHORTER -> "بدون از دست دادن معنی، کوتاه‌ترش کن"
            RewriteStyle.FORMAL -> "رسمی‌تر و مؤدبانه‌تر بنویس"
            RewriteStyle.FRIENDLY -> "خودی‌تر و صمیمی‌تر بنویس"
        }
        "متن زیر را بازنویسی کن: $how. هیچ توضیحی اضافه نکن، فقط متن نهایی را بده.\n\n$text"
    } else {
        val how = when (style) {
            RewriteStyle.TIDY -> "fix only spelling, spacing and punctuation"
            RewriteStyle.SHORTER -> "make it shorter without losing meaning"
            RewriteStyle.FORMAL -> "make it more formal"
            RewriteStyle.FRIENDLY -> "make it friendlier"
        }
        "Rewrite the text below: $how. Output only the final text, no commentary.\n\n$text"
    }

    /**
     * Full rewrite. The model call is injected so this file stays testable and so the caller decides
     * which brain to use (local first, cloud fallback — the user's chosen policy).
     */
    suspend fun rewrite(
        context: Context,
        input: String,
        style: RewriteStyle,
        isFa: Boolean,
        model: (suspend (String) -> String?)? = null
    ): RewriteResult {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val tidied = tidy(input)
        if (style == RewriteStyle.TIDY || model == null) {
            return RewriteResult(tidied, tidied != input, usedModel = false, ms = android.os.SystemClock.elapsedRealtime() - t0)
        }
        val out = runCatching { model(promptFor(tidied, style, isFa)) }.getOrNull()
        val cleaned = out?.trim()?.takeIf { it.length > 1 && it.length < tidied.length * 3 }
        return if (cleaned != null) {
            if (!isFa) RewriteResult(cleaned, cleaned != input, usedModel = true, ms = android.os.SystemClock.elapsedRealtime() - t0)
            else RewriteResult(tidy(cleaned), tidy(cleaned) != input, usedModel = true, ms = android.os.SystemClock.elapsedRealtime() - t0)
        } else {
            RewriteResult(tidied, tidied != input, usedModel = false, ms = android.os.SystemClock.elapsedRealtime() - t0)
        }
    }
}
