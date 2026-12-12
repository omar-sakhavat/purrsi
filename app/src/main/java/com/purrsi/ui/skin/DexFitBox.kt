package com.purrsi.ui.skin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * One screen, never a scroll.
 *
 * 1.8.1: every theme home was a `verticalScroll` column with `heightIn(min = maxHeight)`. On a tall
 * phone it filled the screen, on a short one (or with a larger system font, or with the new pet card)
 * it overflowed and the last block — in the shop screenshot the gift row and the coin total — was
 * simply cut off mid-line. A phone UI should not need scrolling to show its own home screen.
 *
 * This measures the content at the full width with an unbounded height, then:
 *  - if it fits, it is laid out at its natural size, anchored to the top (nothing is stretched);
 *  - if it does not fit, the whole block is scaled down uniformly (never squashed on one axis), so the
 *    complete home screen stays visible with no scrollbar and no clipped row. The scale floors at
 *    [minScale]; below that the content would become unreadable, so it is centred and clipped instead
 *    of being shrunk further.
 *
 * It mirrors what iOS does with a fixed-height screen: the design is authored once and the system
 * scales the type and layout together, rather than adding a scroll area.
 */
@Composable
fun DexFitBox(
    modifier: Modifier = Modifier,
    minScale: Float = 0.72f,
    contentAlignment: Alignment = Alignment.TopCenter,
    content: @Composable () -> Unit
) {
    SubcomposeLayout(modifier = modifier.clipToBounds()) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val bounded = width > 0 && height > 0 && height != Constraints.Infinity

        // Measure the natural content height: same width, unbounded height.
        val natural = subcompose(0, content).map { it.measure(Constraints(maxWidth = width)) }
        val naturalH = natural.maxOfOrNull { it.height } ?: 0
        val naturalW = natural.maxOfOrNull { it.width } ?: 0

        // The natural-size placement is a second pass only when it fits; otherwise the measured
        // content is reused and transformed, which keeps this to a single composition.
        val scale = if (bounded && naturalH > height) {
            (height.toFloat() / naturalH.toFloat()).coerceAtLeast(minScale)
        } else {
            1f
        }

        val w = if (scale == 1f) naturalW else width
        val h = if (bounded) height else naturalH
        val x = if (scale == 1f) ((w - naturalW) / 2).coerceAtLeast(0) else 0
        val y = if (scale == 1f) 0 else 0

        layout(w, h) {
            natural.forEach { placeable ->
                placeable.placeRelativeWithLayer(x, y) {
                    if (scale != 1f) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        // Re-centre horizontally after scaling from the top-centre origin.
                        translationX = ((width - naturalW) / 2f) * (1f - scale)
                    }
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
fun dexActionSize(widthDp: Int, count: Int, gapDp: Int, reservedDp: Int = 0): androidx.compose.ui.unit.Dp {
    val usable = widthDp - reservedDp - gapDp * (count - 1).coerceAtLeast(0)
    val each = if (count > 0) usable / count else usable
    return each.coerceIn(34, 48).dp
}
