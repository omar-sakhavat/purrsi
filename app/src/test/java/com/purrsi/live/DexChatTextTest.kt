package com.purrsi.live

import org.junit.Assert.assertEquals
import org.junit.Test

class DexChatTextTest {
    @Test
    fun removesPictographsAndCleansSpacing() {
        val source = "\uD83D\uDD0B باتری ۳۲٪؛ دما ۲۹°: سلامت خوب \u2728"
        assertEquals("باتری ۳۲٪؛ دما ۲۹°: سلامت خوب", DexChatText.withoutPictographs(source))
    }

    @Test
    fun removesJoinedSequencesButKeepsPersianAndTextStatusMarks() {
        val source = "خانواده \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 آماده ✓ ✕"
        assertEquals("خانواده آماده ✓ ✕", DexChatText.withoutPictographs(source))
    }

    @Test
    fun preservesNormalLineBreaksAndPunctuation() {
        val source = "سلام \uD83D\uDC4B!\n\nخوبی؟"
        assertEquals("سلام!\n\nخوبی؟", DexChatText.withoutPictographs(source))
    }
}
