package com.purrsi.live

/** Removes pictographic glyphs from assistant text while preserving ordinary punctuation and text marks. */
object DexChatText {
    private val punctuationBefore = Regex("[ \\t]+([,.;:!?،؛؟])")
    private val repeatedSpaces = Regex("[ \\t]{2,}")
    private val trailingLineSpaces = Regex("[ \\t]+(?=\\n)")

    fun withoutPictographs(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (!isPictograph(cp)) out.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return out.toString()
            .replace(punctuationBefore, "$1")
            .replace(repeatedSpaces, " ")
            .replace(trailingLineSpaces, "")
            .trim()
    }

    private fun isPictograph(cp: Int): Boolean {
        if (cp == 0x2713 || cp == 0x2715) return false // ✓ and ✕ are plain status marks in this UI.
        return cp in 0x1F000..0x1FAFF ||
            cp in 0x2300..0x23FF ||
            cp in 0x2600..0x27BF ||
            cp in 0x2B00..0x2BFF ||
            cp == 0xFE0F || cp == 0x200D
    }
}
