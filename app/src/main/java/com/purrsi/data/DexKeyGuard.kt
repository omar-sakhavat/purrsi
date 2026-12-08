package com.purrsi.data

/**
 * v13.3: Single source of truth for turning user-pasted secrets into HTTP-header-safe tokens.
 *
 * Root cause of the v13.2 crash found on the API-30 emulator run:
 *   java.lang.IllegalArgumentException: Unexpected char 0x634 at 0 in x-goog-api-key value
 * OkHttp rejects any non-ASCII header value and throws from `Request.Builder.header()`, which sat
 * outside the per-node try/catch and killed the process. Persian keyboards / RTL clipboards routinely
 * inject invisible bidi marks (U+200E/U+200F/U+202A..U+202E), ZWNJ (U+200C), NBSP, quotes or Persian
 * digits around a copied key — and the "Paste" button happily stored arbitrary clipboard text.
 *
 * Rules:
 *  - [sanitize] keeps only `[A-Za-z0-9_.-]`, maps Persian/Arabic-Indic digits to ASCII, drops everything
 *    else. Every API-key / token header value MUST go through it.
 *  - [isForeignText] detects input that is clearly *not* a key (real letters in another script, sentences)
 *    so the UI can refuse to save it instead of silently storing garbage.
 */
object DexKeyGuard {

    private fun mapDigit(ch: Char): Char = when (ch) {
        in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0') // Persian digits
        in '\u0660'..'\u0669' -> '0' + (ch - '\u0660') // Arabic-Indic digits
        else -> ch
    }

    private fun isKeyChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == '.'

    /** Characters a user may legitimately have around a pasted key (whitespace, bidi/format marks, quotes). */
    private fun isHarmlessNoise(c: Char): Boolean {
        if (c.isWhitespace()) return true
        val t = Character.getType(c)
        if (t == Character.FORMAT.toInt() || t == Character.CONTROL.toInt() || t == Character.SPACE_SEPARATOR.toInt()) {
            return true
        }
        return c == '"' || c == '\'' || c == '`' || c == '\u00A0' || c == '\u200C' || c == '\u200D' ||
            c == '\u00AB' || c == '\u00BB' || c == '\u201C' || c == '\u201D' || c == '\u2018' || c == '\u2019'
    }

    /** Header-safe token: only `[A-Za-z0-9_.-]`, Persian/Arabic digits normalised. Never throws. */
    fun sanitize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val c = mapDigit(ch)
            if (isKeyChar(c)) sb.append(c)
        }
        return sb.toString()
    }

    /**
     * True when [raw] contains real text that cannot be part of a key (e.g. a Persian sentence pasted by
     * mistake). Pure noise (spaces, RTL marks, quotes, Persian digits) does NOT count.
     */
    fun isForeignText(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return false
        for (ch in raw) {
            val c = mapDigit(ch)
            if (isKeyChar(c) || isHarmlessNoise(c)) continue
            return true
        }
        return false
    }

    /** Value safe to put in ANY OkHttp header (visible ASCII only). Use for non-key headers built from user text. */
    fun headerSafe(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return raw.filter { it in '\u0021'..'\u007E' }
    }

    /** Stored secrets that are clearly corrupt (foreign text) are treated as "no key" instead of crashing later. */
    fun cleanStored(raw: String?): String = if (isForeignText(raw)) "" else sanitize(raw)
}
