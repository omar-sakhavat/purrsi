package com.purrsi.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * v14.5 — one place that knows how big the window is.
 *
 * The app now asks these values instead of hard-coding widths, so the same code fits a small
 * 320dp phone, a normal phone, a foldable, a tablet and landscape. On a phone the values equal the
 * old numbers, so nothing moves there; only wider and taller screens get more room.
 */
enum class DexWidthClass { COMPACT, MEDIUM, EXPANDED }

data class DexWindow(
    val width: Dp,
    val height: Dp,
    val fontScale: Float
) {
    val widthClass: DexWidthClass
        get() = when {
            width < 600.dp -> DexWidthClass.COMPACT
            width < 840.dp -> DexWidthClass.MEDIUM
            else -> DexWidthClass.EXPANDED
        }

    val isTablet: Boolean get() = widthClass != DexWidthClass.COMPACT
    val isLandscape: Boolean get() = width > height
    val isShort: Boolean get() = height < 520.dp

    /** Widest the main content is allowed to get, so text lines stay readable on a tablet. */
    val contentMaxWidth: Dp
        get() = when (widthClass) {
            DexWidthClass.COMPACT -> width
            DexWidthClass.MEDIUM -> 620.dp
            DexWidthClass.EXPANDED -> 760.dp
        }

    /** Side padding of a page: smaller on a narrow phone, wider on a tablet. */
    val pagePadding: Dp
        get() = when {
            width < 340.dp -> 10.dp
            width < 600.dp -> 16.dp
            else -> 24.dp
        }

    /** Side padding inside a sheet (slightly tighter than a page). */
    val sheetPadding: Dp
        get() = when {
            width < 340.dp -> 12.dp
            width < 600.dp -> 18.dp
            else -> 24.dp
        }

    /** Widest a bottom sheet is allowed to be; on a tablet it no longer spans the whole screen. */
    val sheetMaxWidth: Dp
        get() = when (widthClass) {
            DexWidthClass.COMPACT -> width
            DexWidthClass.MEDIUM -> 640.dp
            DexWidthClass.EXPANDED -> 720.dp
        }

    /** A chat bubble keeps its old size on a phone and gets a wider (but bounded) line on a tablet. */
    fun bubbleMaxWidth(fraction: Float = 0.80f, max: Dp = 520.dp): Dp =
        (width * fraction).coerceAtMost(max).coerceAtMost(width).coerceAtLeast(minOf(200.dp, width))
}

val LocalDexWindow = compositionLocalOf { DexWindow(360.dp, 800.dp, 1f) }

/** Publish the current window size to every screen below it. */
@Composable
fun ProvideDexWindow(content: @Composable () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val window = DexWindow(
            width = maxWidth,
            height = maxHeight,
            fontScale = LocalDensity.current.fontScale
        )
        CompositionLocalProvider(LocalDexWindow provides window) { content() }
    }
}
