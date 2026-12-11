package com.purrsi.ui.skin

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * v1.7.0 — the "graphics pass".
 *
 * Everything here is pure Canvas drawing: no bitmaps, no downloaded assets, so the APK does not grow
 * and all thirteen themes share it. The look follows the 2026 findings already collected for this
 * project: shadows became glows plus a 1px rim, bento surfaces read better with a hairline border,
 * and motion must be cheap and switch off with [DexSkinState.animatedEffects].
 *
 * Budget: one Canvas node per effect, ~20-40 primitives per frame, and the frame clock only runs
 * while `enabled` is true. Nothing here allocates in the draw pass except the paths themselves.
 */

private data class Spark(val x: Float, val y: Float, val r: Float, val phase: Float, val speed: Float, val drift: Float)

private fun sparks(seed: Int, count: Int): List<Spark> {
    val r = Random(seed)
    return List(count) {
        Spark(
            x = r.nextFloat(),
            y = r.nextFloat(),
            r = 0.6f + r.nextFloat() * 1.8f,
            phase = r.nextFloat(),
            speed = 0.35f + r.nextFloat() * 0.9f,
            drift = (r.nextFloat() - 0.5f) * 0.6f
        )
    }
}

/** A looping 0..1 clock. Returned as a lambda so callers can read it inside DrawScope. */
@Composable
private fun loopPhase(periodMs: Int, label: String): () -> Float {
    val t = rememberInfiniteTransition(label = label)
    val v by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart),
        label = label
    )
    return { v }
}

/**
 * Slow floating dust that catches the theme colour — the cheapest way to make a flat gradient feel
 * like a real room. Used by the warm, deep, gold and glass skins.
 */
@Composable
fun DexFxDust(
    color: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    count: Int = 18,
    seed: Int = 5,
    dotDp: Dp = 1.6.dp
) {
    // v1.7.0 (reported: "I see no change"): a calm or power-saved screen must NOT lose the art, only
    // the motion. Earlier this returned early, so after 20 s of idle every effect vanished and the
    // themes looked exactly like the previous release. Draw a still frame instead.
    val parts = remember(seed, count) { sparks(seed, count) }
    val phase = if (enabled) loopPhase(4600, "dust") else null
    Canvas(modifier.fillMaxSize()) {
        val p = phase?.invoke() ?: 0.35f
        parts.forEach { s ->
            val y = ((s.y - p * s.speed) % 1f + 1f) % 1f
            val x = ((s.x + p * s.drift * 0.35f) % 1f + 1f) % 1f
            val twinkle = 0.25f + 0.55f * (0.5f + 0.5f * sin((p * 6.2832f) + s.phase * 6.2832f))
            drawCircle(
                color = color.copy(alpha = (twinkle * 0.55f).coerceIn(0f, 0.7f)),
                radius = dotDp.toPx() * s.r,
                center = Offset(size.width * x, size.height * y)
            )
        }
    }
}

/** Animated aurora ribbons — the glass / holo "liquid glass" background. */
@Composable
fun DexFxAurora(a: Color, b: Color, enabled: Boolean, modifier: Modifier = Modifier) {
    val phase = if (enabled) loopPhase(11000, "aurora") else null
    Canvas(modifier.fillMaxSize()) {
        val p = phase?.invoke() ?: 0.4f
        repeat(3) { i ->
            val shift = (p + i * 0.33f) % 1f
            val baseY = size.height * (0.18f + 0.22f * i)
            val path = Path()
            path.moveTo(-size.width * 0.2f, baseY)
            var x = -size.width * 0.2f
            while (x < size.width * 1.2f) {
                val y = baseY + sin((x / size.width * 6.2832f) + shift * 6.2832f) * size.height * 0.06f
                path.lineTo(x, y)
                x += size.width * 0.08f
            }
            drawPath(
                path,
                (if (i % 2 == 0) a else b).copy(alpha = 0.10f),
                style = Stroke(26.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

/** A hairline rim-light drawn as a stroke so it sits exactly on a surface's edge. */
fun DrawScope.pixelRim(color: Color, radiusPx: Float, widthPx: Float = 1.dp.toPx()) {
    drawRoundRect(
        color = color,
        topLeft = Offset(widthPx / 2f, widthPx / 2f),
        size = Size(size.width - widthPx, size.height - widthPx),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(widthPx)
    )
}

/** Glowing horizontal "scan" line that sweeps once per period — cyber / matrix / holo chrome. */
@Composable
fun DexFxScanLine(color: Color, enabled: Boolean, modifier: Modifier = Modifier, periodMs: Int = 5200) {
    val phase = if (enabled) loopPhase(periodMs, "scan") else null
    Canvas(modifier.fillMaxSize()) {
        val y = size.height * (phase?.invoke() ?: 0.55f)
        drawRect(color.copy(alpha = 0.05f), topLeft = Offset(0f, y), size = Size(size.width, 3.dp.toPx()))
        drawRect(color.copy(alpha = 0.18f), topLeft = Offset(0f, y), size = Size(size.width, 1.dp.toPx()))
    }
}

/** Slowly rotating ring of ticks — used around the hero to read as "measuring something". */
@Composable
fun DexFxTickRing(
    color: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    ticks: Int = 48,
    ringSize: Dp = 220.dp,
    reverse: Boolean = false
) {
    val spin = rememberSpin(enabled, 26_000, reverse = reverse)
    Canvas(modifier.size(ringSize)) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        repeat(ticks) { i ->
            val a = (i / ticks.toFloat()) * 6.2832f + spin()
            val long = i % 4 == 0
            val inner = r * if (long) 0.86f else 0.91f
            drawLine(
                color = color.copy(alpha = if (long) 0.55f else 0.22f),
                start = Offset(center.x + cos(a) * inner, center.y + sin(a) * inner),
                end = Offset(center.x + cos(a) * r, center.y + sin(a) * r),
                strokeWidth = if (long) 1.6.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * One-shot spark burst. [ticket] increments each time something good happens (a pet, a finished focus
 * session, a saved secret); the burst plays once per ticket and then disappears from the tree.
 */
@Composable
fun DexFxBurst(color: Color, ticket: Int, modifier: Modifier = Modifier, particles: Int = 14) {
    if (ticket <= 0) return
    var frame by remember(ticket) { mutableIntStateOf(0) }
    LaunchedEffect(ticket) {
        frame = 0
        while (frame < 18) {
            delay(30)
            frame++
        }
    }
    if (frame >= 18) return
    val seeds = remember(ticket) { sparks(ticket * 31 + 7, particles) }
    val progress = frame / 18f
    Canvas(modifier.fillMaxSize()) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val alpha = (1f - progress).coerceIn(0f, 1f)
        seeds.forEachIndexed { i, s ->
            val ang = (i / particles.toFloat()) * 6.2832f + s.phase
            val dist = (size.minDimension * 0.5f) * (0.25f + progress * 0.9f) * (0.7f + s.speed * 0.4f)
            drawCircle(
                color = color.copy(alpha = alpha * 0.9f),
                radius = (2.4f + s.r) * (1f - progress * 0.5f),
                center = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist)
            )
        }
    }
}

/** Concentric "sonar" rings — the listening / recording state. Three rings, one strike each. */
@Composable
fun DexFxSonar(color: Color, enabled: Boolean, modifier: Modifier = Modifier, rings: Int = 3) {
    val phase = if (enabled) loopPhase(2600, "sonar") else null
    Canvas(modifier.fillMaxSize()) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val maxR = size.minDimension * 0.48f
        repeat(rings) { i ->
            val p = ((phase?.invoke() ?: 0.42f) + i / rings.toFloat()) % 1f
            drawCircle(
                color = color.copy(alpha = (1f - p) * 0.35f),
                radius = maxR * p,
                center = c,
                style = Stroke(1.4.dp.toPx())
            )
        }
    }
}

/** Vertical VU bars under the hero while Purrsi speaks; amplitude-driven, so it is real audio. */
@Composable
fun DexFxVuMeter(
    color: Color,
    amplitude: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    bars: Int = 24
) {
    val phase = loopPhase(900, "vu")
    Canvas(modifier) {
        val step = size.width / bars
        val p = if (enabled) phase() else 0f
        repeat(bars) { i ->
            val center = (bars - 1) / 2f
            val falloff = (1f - (kotlin.math.abs(i - center) / bars) * 1.2f).coerceIn(0.15f, 1f)
            val wobble = 0.55f + 0.45f * sin((p * 6.2832f) + i * 0.7f)
            val h = size.height * (0.12f + (amplitude.coerceIn(0f, 1f) * falloff * wobble) * 0.88f)
            drawRoundRect(
                color = color.copy(alpha = 0.35f + 0.45f * falloff),
                topLeft = Offset(step * i + step * 0.18f, size.height - h),
                size = Size(step * 0.64f, h),
                cornerRadius = CornerRadius(step * 0.3f, step * 0.3f)
            )
        }
    }
}

/** Star field for the arcade / synthwave skies: points, not images, plus two flare stars. */
@Composable
fun DexFxStars(color: Color, enabled: Boolean, modifier: Modifier = Modifier, count: Int = 42, seed: Int = 11) {
    val parts = remember(seed, count) { sparks(seed, count) }
    val phase = if (enabled) loopPhase(7000, "stars") else null
    Canvas(modifier.fillMaxSize()) {
        val p = phase?.invoke() ?: 0.3f
        val pts = parts.map {
            Offset(size.width * it.x, size.height * ((it.y + p * it.speed * 0.2f) % 1f))
        }
        drawPoints(pts, PointMode.Points, color.copy(alpha = 0.55f), strokeWidth = 2.2f, cap = StrokeCap.Round)
        parts.take(2).forEachIndexed { i, s ->
            val x = size.width * s.x
            val y = size.height * ((s.y + p * s.speed * 0.2f) % 1f)
            drawCircle(Color.White.copy(alpha = 0.8f), 1.6f + i, Offset(x, y))
            drawLine(Color.White.copy(alpha = 0.35f), Offset(x - 5f, y), Offset(x + 5f, y), 1f)
            drawLine(Color.White.copy(alpha = 0.35f), Offset(x, y - 5f), Offset(x, y + 5f), 1f)
        }
    }
}

/** A soft breathing glow behind the pet, tinted with the current mood colour. */
@Composable
fun DexFxGlowPulse(color: Color, enabled: Boolean, modifier: Modifier = Modifier, glowDp: Dp = 260.dp) {
    val pulse = rememberPulse(true, 3400, 0.6f, 1f)
    Box(modifier.size(glowDp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            drawCircle(
                brush = Brush.radialGradient(listOf(color.copy(alpha = 0.30f * pulse()), Color.Transparent))
            )
        }
    }
}

/** Four corner brackets — the HUD frame shared by the cyber, matrix and holo heroes. */
@Composable
fun DexFxHudCorners(color: Color, modifier: Modifier = Modifier, armDp: Dp = 14.dp, inset: Dp = 4.dp) {
    Canvas(modifier.fillMaxSize()) {
        val arm = armDp.toPx()
        val insetPx = inset.toPx()
        val w = 1.6.dp.toPx()
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(color, Offset(x, y), Offset(x + arm * dx, y), w, StrokeCap.Round)
            drawLine(color, Offset(x, y), Offset(x, y + arm * dy), w, StrokeCap.Round)
        }
        corner(insetPx, insetPx, 1f, 1f)
        corner(size.width - insetPx, insetPx, -1f, 1f)
        corner(insetPx, size.height - insetPx, 1f, -1f)
        corner(size.width - insetPx, size.height - insetPx, -1f, -1f)
    }
}
