package com.purrsi.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit

/**
 * The one design standard.
 *
 * 1.8.2 — Purrsi had grown 13 themes, 2 surface families (classic palette, skinned palette) and five
 * independently invented size ladders: 46dp circles, 48dp tiles, 74dp tiles, 9sp captions, 10sp
 * captions, 11.5sp labels. That is why screens looked "almost" consistent and then something was
 * always 2dp or 1sp off.
 *
 * Everything below is the *only* place a size may be defined. Rules:
 *  - Sizes come from the scale, never from a literal in a composable.
 *  - A 4dp grid for spacing, 2dp for hairlines. Icon sizes are 4dp apart.
 *  - Touch targets are never smaller than 48dp (Android's minimum); a visually smaller control gets
 *    padding, not a smaller hit area.
 *  - Type sizes are a fixed ladder. Persian (Vazirmatn) sits one step up at the same nominal size
 *    because its x-height is smaller than Latin's, which is the second reason text "looked wrong".
 *  - Radii follow the theme's own personality through [dexRadius] (pixel themes are never rounded).
 */
object DexMetrics {

    // ── spacing: a 4dp grid, with 2dp for optical hairlines ────────────────────────────────────────
    object Space {
        val hair: Dp = 2.dp
        val xs: Dp = 4.dp
        val s: Dp = 8.dp
        val m: Dp = 12.dp
        val l: Dp = 16.dp
        val xl: Dp = 24.dp
        val xxl: Dp = 32.dp

        /** Gap between the main blocks of a screen (header, hero, controls, tiles). */
        val block: Dp = 12.dp

        /** Page margin for a phone. Tablets keep the same margin and cap the content width. */
        val page: Dp = 16.dp
    }

    // ── touch targets ─────────────────────────────────────────────────────────────────────────────
    object Touch {
        /** Android's hard minimum. Nothing interactive may be smaller than this. */
        val min: Dp = 48.dp

        /** Standard square icon action (header, tabs). */
        val action: Dp = 48.dp

        /** Dense icon action used inside the island only (never in the main app). */
        val islandAction: Dp = 40.dp

        /** Round primary (microphone) button. */
        val primary: Dp = 56.dp
    }

    // ── icons ─────────────────────────────────────────────────────────────────────────────────────
    object Icon {
        val xs: Dp = 12.dp
        val s: Dp = 14.dp
        val m: Dp = 16.dp
        val l: Dp = 20.dp
        val xl: Dp = 24.dp
    }

    // ── type ladder ───────────────────────────────────────────────────────────────────────────────
    object Type {
        val caption: TextUnit = 10.sp
        val label: TextUnit = 11.sp
        val body: TextUnit = 13.sp
        val bodyStrong: TextUnit = 14.sp
        val title: TextUnit = 17.sp
        val heading: TextUnit = 22.sp
        val display: TextUnit = 28.sp

        /**
         * Persian text needs to render slightly larger at the same nominal size, because Vazirmatn's
         * x-height is smaller than the Latin faces used beside it. Call sites use [forLang] instead of
         * picking a size by hand.
         */
        fun forLang(size: TextUnit, isFa: Boolean): TextUnit =
            if (isFa) (size.value * 1.06f).sp else size
    }

    // ── components ────────────────────────────────────────────────────────────────────────────────
    object Card {
        val padding: Dp = 14.dp
        val gap: Dp = 10.dp
        val barHeight: Dp = 6.dp
        val minHeight: Dp = 56.dp
    }

    object Tile {
        /** A four-across tile and a two-across tile do not have the same comfortable height. */
        val stacked: Dp = 72.dp
        val row: Dp = 50.dp
        val gridLarge: Dp = 120.dp
    }

    /** Card radius per theme family. Pixel themes are square; glass themes are very round. */
    fun radius(pixel: Boolean = false, glass: Boolean = false): Dp = when {
        pixel -> 0.dp
        glass -> 24.dp
        else -> 16.dp
    }
}
