package com.purrsi

import androidx.compose.ui.unit.dp
import com.purrsi.ui.DexWindow
import org.junit.Assert.assertEquals
import org.junit.Test

class DexResponsiveTest {
    @Test
    fun bubbleWidth_neverExceedsAvailableWindowWidth() {
        val narrow = DexWindow(width = 160.dp, height = 700.dp, fontScale = 1f)
        assertEquals(160.dp, narrow.bubbleMaxWidth())
    }

    @Test
    fun bubbleWidth_preservesPhoneFraction() {
        val phone = DexWindow(width = 360.dp, height = 800.dp, fontScale = 1f)
        assertEquals(288.dp, phone.bubbleMaxWidth())
    }

    @Test
    fun bubbleWidth_capsTabletLineLength() {
        val tablet = DexWindow(width = 900.dp, height = 1200.dp, fontScale = 1f)
        assertEquals(520.dp, tablet.bubbleMaxWidth())
    }

    @Test
    fun widthClasses_followWindowBreakpoints() {
        assertEquals(com.purrsi.ui.DexWidthClass.COMPACT, DexWindow(599.dp, 800.dp, 1f).widthClass)
        assertEquals(com.purrsi.ui.DexWidthClass.MEDIUM, DexWindow(600.dp, 800.dp, 1f).widthClass)
        assertEquals(com.purrsi.ui.DexWidthClass.EXPANDED, DexWindow(840.dp, 800.dp, 1f).widthClass)
    }
}
