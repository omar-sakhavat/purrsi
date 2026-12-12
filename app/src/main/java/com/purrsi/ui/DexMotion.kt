package com.purrsi.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * v1.8.0 — one motion system for the whole app.
 *
 * Research backing (Apple's "Designing Fluid Interfaces" distilled by 2026 UX writing, plus the
 * Android haptics design principles): a tap must be acknowledged immediately, an entering element
 * settles in ~200 ms, and anything the user *decided* on gets ~350 ms. Linear easing reads as
 * mechanical, overshoot reads as cheap unless the gesture carried momentum, and every duration has
 * to collapse to zero when the system "remove animations" flag is on — with the *state change* kept,
 * not removed.
 *
 * These are plain numbers, not Compose specs, so they can be asserted in a unit test.
 */
object DexMotion {
    /** Instant acknowledgement of a press. The 2026 convention is 100–150 ms. */
    const val TAP_MS = 110
    /** Toggle, checkbox, small state flips. */
    const val FLIP_MS = 180
    /** Things that appear / disappear. */
    const val ENTER_MS = 220
    const val EXIT_MS = 160
    /** Things the user deliberately committed to: sheet, page, big card. */
    const val COMMIT_MS = 350
    /** Idle breathing cycle, slow enough to read as life and not as animation. */
    const val BREATH_MS = 4200

    val tapScale: Float = 0.97f
    val pressScale: Float = 0.94f

    /** Spring for momentum-free UI: critically damped, no bounce. */
    const val SPRING_DAMPING = 1.0f
    const val SPRING_STIFFNESS = 380f
    /** Spring for a flicked / dragged element, where a little overshoot is correct. */
    const val SPRING_BOUNCE_DAMPING = 0.78f

    fun tap(reduced: Boolean): Int = if (reduced) 0 else TAP_MS
    fun flip(reduced: Boolean): Int = if (reduced) 0 else FLIP_MS
    fun enter(reduced: Boolean): Int = if (reduced) 0 else ENTER_MS
    fun exit(reduced: Boolean): Int = if (reduced) 0 else EXIT_MS
    fun commit(reduced: Boolean): Int = if (reduced) 0 else COMMIT_MS

    /** Small vertical travel for cards that slide in; zeroed with reduced motion. */
    fun rise(reduced: Boolean): Dp = if (reduced) 0.dp else 10.dp
}

/** Corner radii used everywhere, so the 13 themes cannot drift apart. */
object DexSpace {
    val card: Dp = 18.dp
    val chip: Dp = 12.dp
    val pill: Dp = 24.dp
    val gap: Dp = 8.dp
    val gapL: Dp = 12.dp
    val pad: Dp = 14.dp
}
