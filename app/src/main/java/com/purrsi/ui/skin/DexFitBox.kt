package com.purrsi.ui.skin

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One screen, never a scroll.
 *
 * 1.8.1: every theme home was a `verticalScroll` column with `heightIn(min = maxHeight)`. On a tall
 * phone it filled the screen; on a short one (or with a larger system font, or with the new pet card)
 * it overflowed and the last block — in the shop screenshot the gift row and the coin total — was cut
 * off mid-line. A phone UI should not need scrolling to show its own home screen.
 *
 * This measures the content once at the available width with an unbounded height, then:
 *  - if it fits, it is laid out at its natural size, anchored to the top (nothing stretched);
 *  - if it does not fit, the whole block is scaled down uniformly (never squashed on one axis) so the
 *    complete screen stays visible with no scrollbar and no clipped row. The scale floors at
 *    [minScale]; below that it would be unreadable, so the block is clipped rather than shrunk further.
 *
 * Width is capped at [maxContentWidth] so a line of text does not run the full width of a panel;
 * the block stays horizontally centred inside the space it was given.
 */
@Composable
fun DexFitBox(
    modifier: Modifier = Modifier,
    /**
     * 1.9.2: 0.72 was too aggressive. On a short screen a 13-section home was shrunk until captions were
     * ~7sp and the bottom tab bar was clipped by the scale floor. 0.86 keeps text legible; past that the
     * block is clipped at the bottom edge (which is honest) instead of being unreadable (which is not).
     */
    minScale: Float = 0.86f,
    maxContentWidth: Dp = 620.dp,
    /**
     * Reports the content's natural height in pixels once it has been measured, so a *container* can
     * resize itself to its content instead of guessing (the island does this: it used an estimated
     * height and left an empty band under the controls).
     */
    onNaturalHeightPx: ((Int) -> Unit)? = null,
    /**
     * 1.9.2: called with true when the content cannot fit even at [minScale]. The caller then re-composes
     * with a scrollable column instead — a clipped card looks broken, a scrollable one is simply longer.
     */
    onOverflow: ((Boolean) -> Unit)? = null,
    contentAlignment: Alignment = Alignment.TopCenter,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val capPx = with(density) { maxContentWidth.roundToPx() }

    SubcomposeLayout(modifier = modifier.clipToBounds()) { constraints ->
        val outerW = constraints.maxWidth
        val outerH = constraints.maxHeight
        val bounded = outerW > 0 && outerH > 0 && outerH != Constraints.Infinity
        val width = if (outerW == Constraints.Infinity) capPx else minOf(outerW, capPx)

        val measured = subcompose(0, content).map { it.measure(Constraints(maxWidth = width)) }
        val naturalW = measured.maxOfOrNull { it.width } ?: 0
        val naturalH = measured.maxOfOrNull { it.height } ?: 0

        if (onNaturalHeightPx != null && naturalH > 0) onNaturalHeightPx(naturalH)

        val needed = if (bounded && naturalH > outerH && naturalH > 0) outerH.toFloat() / naturalH.toFloat() else 1f
        val scale = needed.coerceAtLeast(minScale)
        if (onOverflow != null) onOverflow(needed < minScale)

        val layoutW = if (outerW == Constraints.Infinity) width else outerW
        val layoutH = if (bounded) outerH else naturalH
        val centreX = ((layoutW - naturalW) / 2).coerceAtLeast(0)

        layout(layoutW, layoutH) {
            measured.forEach { placeable ->
                val px = if (scale == 1f) centreX else ((layoutW - naturalW * scale) / 2f).toInt()
                placeable.placeRelativeWithLayer(px, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/**
 * A row of fixed-size icon actions that gets smaller instead of pushing the row past the screen edge.
 * 1.8.1: the header/tab rows used a hard-coded 48dp per action; with three actions, a tab track and a
 * scaled Persian label the row overflowed on a 360dp phone and the settings button was drawn half off
 * screen. Call sites pass the width budget and get a size that actually fits.
 */
fun dexActionSize(widthDp: Int, count: Int, gapDp: Int, reservedDp: Int = 0): Dp {
    val usable = widthDp - reservedDp - gapDp * (count - 1).coerceAtLeast(0)
    val each = if (count > 0) usable / count else usable
    // Floors at the design standard: 40dp in dense rows, 48dp when there is room.
    val floor = com.purrsi.ui.DexMetrics.Touch.islandAction.value.toInt()
    val ceiling = com.purrsi.ui.DexMetrics.Touch.action.value.toInt()
    return each.coerceIn(floor, ceiling).dp
}
