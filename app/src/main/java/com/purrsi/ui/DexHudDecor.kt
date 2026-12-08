package com.purrsi.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.purrsi.live.LiveState
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * v13.5 "Neon HUD" decoration layer.
 * Every element here is drawn with drawWithCache: geometry is built once per size change and replayed,
 * and the only motion (HUD ring spin while a voice session is active) is a graphicsLayer rotation,
 * which the RenderThread applies without re-recording any drawing. Idle screens render zero extra frames.
 */

private data class Star(val x: Float, val y: Float, val r: Float, val a: Float, val tint: Int)

/** Static starfield + synthwave perspective floor + vignette, behind all home content. */
@Composable
fun DexStarfieldLayer(modifier: Modifier = Modifier, accent: Color = DexPurpleBright) {
    val stars = remember {
        val rnd = Random(1337)
        List(110) {
            Star(
                x = rnd.nextFloat(),
                y = rnd.nextFloat() * 0.78f,
                r = 0.5f + rnd.nextFloat() * rnd.nextFloat() * 1.9f,
                a = 0.10f + rnd.nextFloat() * 0.55f,
                tint = rnd.nextInt(3)
            )
        }
    }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val horizonY = h * 0.80f
                val floorLines = Path().apply {
                    // converging verticals
                    val vanishX = w * 0.5f
                    for (i in -9..9) {
                        val bottomX = vanishX + i * w * 0.16f
                        moveTo(vanishX + i * w * 0.018f, horizonY)
                        lineTo(bottomX, h)
                    }
                }
                val horizontals = (1..7).map { k ->
                    val t = (k / 7f)
                    horizonY + (h - horizonY) * t * t
                }
                val floorFade = Brush.verticalGradient(
                    listOf(Color.Transparent, accent.copy(alpha = 0.22f), accent.copy(alpha = 0.06f)),
                    startY = horizonY, endY = h
                )
                val horizonGlow = Brush.verticalGradient(
                    listOf(Color.Transparent, accent.copy(alpha = 0.16f), Color.Transparent),
                    startY = horizonY - h * 0.06f, endY = horizonY + h * 0.04f
                )
                val vignette = Brush.radialGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                    center = Offset(w * 0.5f, h * 0.42f),
                    radius = maxOf(w, h) * 0.78f
                )
                onDrawBehind {
                    // stars (+ tiny cross-flare on the brightest)
                    stars.forEach { s ->
                        val c = when (s.tint) {
                            0 -> Color.White
                            1 -> Color(0xFFC4B5FD)
                            else -> Color(0xFF99F6E4)
                        }.copy(alpha = s.a)
                        val p = Offset(s.x * w, s.y * h)
                        drawCircle(c, radius = s.r * density, center = p)
                        if (s.r > 1.7f) {
                            val l = s.r * density * 3.2f
                            drawLine(c.copy(alpha = s.a * 0.5f), Offset(p.x - l, p.y), Offset(p.x + l, p.y), strokeWidth = 0.8f)
                            drawLine(c.copy(alpha = s.a * 0.5f), Offset(p.x, p.y - l), Offset(p.x, p.y + l), strokeWidth = 0.8f)
                        }
                    }
                    // horizon glow + perspective floor
                    drawRect(horizonGlow, topLeft = Offset(0f, horizonY - h * 0.06f), size = Size(w, h * 0.10f))
                    drawPath(floorLines, brush = floorFade, style = Stroke(width = 1.1f))
                    horizontals.forEach { y ->
                        drawLine(brush = floorFade, start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1.1f)
                    }
                    drawRect(vignette)
                }
            }
    )
}

/**
 * Sci-fi targeting reticle around Purrsi's pedestal: tick ring, bracket arcs, cardinal nodes and a dashed
 * inner orbit. Static at idle; spins (layer-only) while listening / thinking / speaking.
 */
@Composable
fun DexStageHudRing(
    liveState: LiveState,
    isFocusActive: Boolean,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 230.dp
) {
    val targetAccent = when {
        liveState == LiveState.ERROR -> Color(0xFFEF4444)
        liveState == LiveState.LISTENING -> DexTealDot
        liveState == LiveState.SPEAKING -> DexPurpleGlow
        liveState == LiveState.THINKING || liveState == LiveState.CONNECTING -> Color(0xFF60A5FA)
        isFocusActive -> Color(0xFFF59E0B)
        else -> DexPurpleBright
    }
    val accent by animateColorAsState(targetAccent, tween(450), label = "hudAccent")
    val active = liveState == LiveState.LISTENING || liveState == LiveState.SPEAKING ||
        liveState == LiveState.THINKING || liveState == LiveState.CONNECTING

    val spin = remember { Animatable(0f) }
    val counterSpin = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            while (isActive) {
                spin.animateTo(spin.value + 360f, tween(7000, easing = LinearEasing))
                if (spin.value > 36_000f) spin.snapTo(spin.value % 360f)
            }
        }
    }
    LaunchedEffect(active) {
        if (active) {
            while (isActive) {
                counterSpin.animateTo(counterSpin.value - 360f, tween(11000, easing = LinearEasing))
                if (counterSpin.value < -36_000f) counterSpin.snapTo(counterSpin.value % 360f)
            }
        }
    }

    Box(modifier = modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        // Layer 1: outer tick ring + brackets (rotates clockwise)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = spin.value }
                .drawWithCache {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val rOuter = size.minDimension * 0.49f
                    val ticks = Path().apply {
                        for (i in 0 until 72) {
                            val a = (i / 72f) * 2f * PI.toFloat()
                            val len = if (i % 6 == 0) 9.dp.toPx() else 4.dp.toPx()
                            moveTo(c.x + cos(a) * rOuter, c.y + sin(a) * rOuter)
                            lineTo(c.x + cos(a) * (rOuter - len), c.y + sin(a) * (rOuter - len))
                        }
                    }
                    val bracketR = rOuter - 14.dp.toPx()
                    val arcSize = Size(bracketR * 2, bracketR * 2)
                    val arcTopLeft = Offset(c.x - bracketR, c.y - bracketR)
                    onDrawBehind {
                        drawPath(ticks, color = accent.copy(alpha = 0.32f), style = Stroke(width = 1.2f))
                        for (k in 0 until 4) {
                            drawArc(
                                color = accent.copy(alpha = 0.85f),
                                startAngle = k * 90f - 18f, sweepAngle = 36f, useCenter = false,
                                topLeft = arcTopLeft, size = arcSize,
                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                            )
                            val a = (k * 90f) * PI.toFloat() / 180f
                            val node = Offset(c.x + cos(a) * rOuter, c.y + sin(a) * rOuter)
                            drawCircle(accent.copy(alpha = 0.22f), radius = 6.dp.toPx(), center = node)
                            drawCircle(accent, radius = 2.6.dp.toPx(), center = node)
                        }
                    }
                }
        )
        // Layer 2: dashed inner orbit + satellite (rotates counter-clockwise)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = counterSpin.value }
                .drawWithCache {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.385f
                    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 7.dp.toPx()), 0f)
                    val sat = Offset(c.x + r, c.y)
                    onDrawBehind {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.12f), radius = r, center = c,
                            style = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                        )
                        rotate(-38f, pivot = c) {
                            drawCircle(DexTealDot.copy(alpha = 0.25f), radius = 5.dp.toPx(), center = sat)
                            drawCircle(DexTealDot, radius = 2.dp.toPx(), center = sat)
                        }
                    }
                }
        )
    }
}

/** Status line flanked by gradient HUD rules and diamond end-caps. */
@Composable
fun DexHudRule(color: Color, modifier: Modifier = Modifier, flip: Boolean = false) {
    Spacer(
        modifier = modifier
            .height(8.dp)
            .drawWithCache {
                val y = size.height / 2f
                val brush = Brush.horizontalGradient(
                    if (flip) listOf(color.copy(alpha = 0.9f), Color.Transparent)
                    else listOf(Color.Transparent, color.copy(alpha = 0.9f))
                )
                val tipX = if (flip) 0f else size.width
                val d = 3.dp.toPx()
                val diamond = Path().apply {
                    moveTo(tipX, y - d); lineTo(tipX + d, y); lineTo(tipX, y + d); lineTo(tipX - d, y); close()
                }
                onDrawBehind {
                    drawLine(brush, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    drawPath(diamond, color = color)
                }
            }
    )
}

/** Thin segmented energy meter used inside the vitality capsule. */
@Composable
fun DexEnergyMeter(energy: Int, modifier: Modifier = Modifier) {
    val segs = 10
    val lit = ((energy.coerceIn(0, 100) + 5) / 10).coerceIn(0, segs)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until segs) {
            val on = i < lit
            val c = when {
                !on -> Color.White.copy(alpha = 0.10f)
                lit <= 2 -> Color(0xFFF87171)
                lit <= 5 -> Color(0xFFFBBF24)
                else -> if (i < segs / 2) DexTealDot else DexPurpleBright
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 0.75.dp)
                    .width(4.dp)
                    .height(if (on) 9.dp else 7.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(c)
            )
        }
    }
}

/** Glossy top highlight for glass tiles (draw on top of a clipped tile). */
fun Modifier.dexGlassSheen(): Modifier = this.drawWithCache {
    val sheen = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
        startY = 0f, endY = size.height * 0.45f
    )
    val line = Brush.horizontalGradient(
        listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent)
    )
    onDrawWithContent {
        drawContent()
        drawRect(sheen, size = Size(size.width, size.height * 0.45f))
        drawLine(line, Offset(size.width * 0.12f, 1f), Offset(size.width * 0.88f, 1f), strokeWidth = 1.dp.toPx())
    }
}
