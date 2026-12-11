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

    @Test
    fun pagePadding_scalesAtCompactAndTabletBreakpoints() {
        assertEquals(10.dp, DexWindow(320.dp, 700.dp, 1f).pagePadding)
        assertEquals(16.dp, DexWindow(360.dp, 800.dp, 1f).pagePadding)
        assertEquals(24.dp, DexWindow(600.dp, 900.dp, 1f).pagePadding)
    }

    @Test
    fun contentAndSheetWidths_areBoundedOnLargeWindows() {
        val medium = DexWindow(700.dp, 1000.dp, 1f)
        val expanded = DexWindow(1200.dp, 900.dp, 1f)
        assertEquals(620.dp, medium.contentMaxWidth)
        assertEquals(640.dp, medium.sheetMaxWidth)
        assertEquals(760.dp, expanded.contentMaxWidth)
        assertEquals(720.dp, expanded.sheetMaxWidth)
    }

    @Test
    fun windowFlags_followActualDimensions() {
        val landscape = DexWindow(800.dp, 480.dp, 1.5f)
        assertEquals(true, landscape.isLandscape)
        assertEquals(true, landscape.isShort)
        assertEquals(true, landscape.isTablet)
        assertEquals(false, DexWindow(390.dp, 840.dp, 1f).isLandscape)
        assertEquals(false, DexWindow(390.dp, 840.dp, 1f).isShort)
    }

    @Test
    fun bubbleWidth_respectsCustomFractionAndMaximum() {
        val phone = DexWindow(400.dp, 800.dp, 1f)
        assertEquals(200.dp, phone.bubbleMaxWidth(fraction = 0.5f, max = 300.dp))
        assertEquals(300.dp, phone.bubbleMaxWidth(fraction = 0.9f, max = 300.dp))
    }
}
