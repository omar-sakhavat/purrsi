package com.purrsi

import com.purrsi.feature.vision.DexOcr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v14.0.2 — QA privacy masking + camera-photo OCR helpers. */
class V1402FixesTest {

    @Test
    fun adaptiveThresholdKeepsInkInShadow() {
        // paper brightens from 90 (shadow) to 230 (light); two "letters" 40 below the local paper level
        val w = 120; val h = 40
        val g = IntArray(w * h) { i -> 90 + (i % w) * 140 / w }
        fun ink(x0: Int) { for (y in 15 until 25) for (x in x0 until x0 + 6) g[y * w + x] = g[y * w + x] - 40 }
        ink(10); ink(100)
        val out = DexOcr.adaptiveThreshold(g, w, h, window = 25)
        assertEquals(0, out[20 * w + 12])   // ink in the shadow
        assertEquals(0, out[20 * w + 102])  // ink in the light
        assertEquals(255, out[5 * w + 12])  // shadowed paper stays paper (a global threshold would blacken it)
        assertEquals(255, out[5 * w + 102])
        val inkShare = out.count { it == 0 }.toFloat() / out.size
        assertTrue("too much ink: $inkShare", inkShare < 0.1f)
    }

    @Test
    fun pickBetterPrefersConfidenceThenLetters() {
        assertEquals("b", DexOcr.pickBetter("a" to 50, "b" to 80)!!.first)
        assertEquals("a", DexOcr.pickBetter("a" to 80, "b" to 60)!!.first)
        assertEquals("longer text", DexOcr.pickBetter("short" to 70, "longer text" to 72)!!.first)
        assertEquals("a", DexOcr.pickBetter("a" to 40, null)!!.first)
        assertEquals("b", DexOcr.pickBetter("" to 0, "b" to 10)!!.first)
    }
}
