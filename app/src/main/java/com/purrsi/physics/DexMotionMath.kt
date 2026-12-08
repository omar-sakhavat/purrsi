package com.purrsi.physics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v13.6 — pure, allocation-free motion math used by the overlay motion engine (unit-tested on the JVM).
 *
 * Every routine is time-based (not tick-based), so motion keeps the same speed on 60/90/120 Hz screens
 * and when a frame is dropped, instead of "stuttering" like the old fixed 42 ms step loops.
 */
object DexMotionMath {

    /**
     * Trapezoidal velocity profile: accelerate for [accelSec], cruise at [speed], decelerate for [accelSec].
     * Returns the travelled fraction (0..1) of [distance] at time [t] seconds, plus the total duration.
     */
    fun trapezoidDuration(distance: Float, speed: Float, accelSec: Float): Float {
        if (distance <= 0f || speed <= 0f) return 0f
        val a = effectiveAccel(distance, speed, accelSec)
        return distance / speed + a
    }

    /** Shortens the ramp on short hops so tiny moves never take longer than they need to. */
    fun effectiveAccel(distance: Float, speed: Float, accelSec: Float): Float {
        if (distance <= 0f || speed <= 0f) return 0f
        // a ramp of `a` seconds covers speed*a/2 px; never let both ramps exceed the whole distance
        val maxA = distance / speed
        return min(accelSec, maxA).coerceAtLeast(0f)
    }

    fun trapezoidFraction(t: Float, distance: Float, speed: Float, accelSec: Float): Float {
        if (distance <= 0f || speed <= 0f) return 1f
        val a = effectiveAccel(distance, speed, accelSec)
        val total = distance / speed + a
        if (t <= 0f) return 0f
        if (t >= total) return 1f
        val s = when {
            a <= 0f -> speed * t
            t < a -> speed * t * t / (2f * a)
            t <= total - a -> speed * a / 2f + speed * (t - a)
            else -> {
                val r = total - t
                distance - speed * r * r / (2f * a)
            }
        }
        return (s / distance).coerceIn(0f, 1f)
    }

    // ---- Easing curves (t in 0..1) ----
    fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
    }

    fun easeOutCubic(t: Float): Float {
        val x = 1f - t.coerceIn(0f, 1f)
        return 1f - x * x * x
    }

    fun easeOutBack(t: Float, overshoot: Float = 1.45f): Float {
        val x = t.coerceIn(0f, 1f) - 1f
        return 1f + (overshoot + 1f) * x * x * x + overshoot * x * x
    }

    fun easeInQuad(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x
    }

    fun easeInOutSine(t: Float): Float = (-(cos(PI * t.coerceIn(0f, 1f)) - 1.0) / 2.0).toFloat()

    /** Parabolic hop height (0 at both ends, 1 at the apex). */
    fun hopArc(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return 4f * x * (1f - x)
    }

    /** Ballistic flight duration for a hop with apex height [apexPx] under [gravityPxPerSec2]. */
    fun hopDurationSec(apexPx: Float, gravityPxPerSec2: Float): Float {
        if (apexPx <= 0f || gravityPxPerSec2 <= 0f) return 0.18f
        return (2f * sqrt(2f * apexPx / gravityPxPerSec2)).coerceIn(0.18f, 0.9f)
    }

    /** Gait frames-per-second that matches the ground speed so paws never "skate". */
    fun gaitFpsForSpeed(speedDpPerSec: Float): Int {
        // ~94 dp/s ≈ 12 fps (one 12-frame stride per second); sprint saturates at 26 fps
        return (speedDpPerSec / 7.8f).toInt().coerceIn(9, 26)
    }

    /** Critically-damped spring step (frame-rate independent smoothing toward [target]). */
    fun smoothDamp(current: Float, target: Float, dtSec: Float, halfLifeSec: Float = 0.08f): Float {
        if (halfLifeSec <= 0f) return target
        val k = 1f - 2f.pow(-dtSec / halfLifeSec)
        return current + (target - current) * k
    }

    /** Clamps a desired x so the whole sprite stays on screen (with a margin). */
    fun clampX(x: Int, spritePx: Int, screenPx: Int, marginPx: Int): Int {
        val maxX = max(marginPx + 1, screenPx - spritePx - marginPx)
        return x.coerceIn(marginPx, maxX)
    }

    /**
     * Horizontal bias for the speech bubble / mini menu so they never stick out of the screen:
     * -1 = grow to the right of the sprite, 0 = centred, +1 = grow to the left.
     */
    fun bubbleBias(spriteLeftPx: Int, spritePx: Int, screenPx: Int, bubbleHalfPx: Int): Float {
        val centre = spriteLeftPx + spritePx / 2
        return when {
            centre - bubbleHalfPx < 0 -> -1f
            centre + bubbleHalfPx > screenPx -> 1f
            else -> 0f
        }
    }

    /** Smooth walk "bob" (0..1) for a 12-frame stride with two foot-falls. */
    fun strideBob(frameStep: Int): Float = kotlin.math.abs(sin(frameStep * PI / 6.0)).toFloat()
}
