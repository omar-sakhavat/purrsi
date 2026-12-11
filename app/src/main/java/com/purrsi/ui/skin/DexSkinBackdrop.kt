package com.purrsi.ui.skin

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.random.Random
import com.purrsi.live.LiveState
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.getValue

/**
 * v13.7 full-screen backdrops, one per skin. Static art is recorded once with drawWithCache; the few moving
 * parts (scan bar, aurora blobs, code rain, petals) are separate layers moved with graphicsLayer only.
 */
@Composable
fun DexSkinBackdrop(
    skin: DexSkin,
    modifier: Modifier = Modifier,
    animate: Boolean = DexSkinState.animatedEffects,
    /** Purrsi 1.5: the backdrop reacts to the assistant state for every theme, not only CLASSIC. */
    liveState: LiveState = LiveState.IDLE,
    focusActive: Boolean = false
) {
    val fx = animate
    Box(modifier.fillMaxSize()) {
        when (skin) {
            DexSkin.CYBER -> CyberBackdrop(fx)
            DexSkin.GLASS -> GlassBackdrop(fx)
            DexSkin.NOTHING -> DotGridBackdrop(Color.Black, Color(0xFF1A1A1A), 18f, 1.1f)
            DexSkin.ARCADE -> ArcadeBackdrop(fx)
            DexSkin.BRUTAL -> DotGridBackdrop(Color(0xFFFFF4E0), Color(0x22111111), 16f, 1.2f)
            DexSkin.HOLO -> HoloBackdrop()
            DexSkin.SYNTHWAVE -> SynthBackdrop(fx)
            DexSkin.MATRIX -> MatrixBackdrop(fx)
            DexSkin.SAKURA -> SakuraBackdrop(fx)
            DexSkin.EMBER -> EmberBackdrop(fx)
            DexSkin.OCEAN -> OceanBackdrop(fx)
            DexSkin.GOLD -> GoldBackdrop(fx)
            // Purrsi 1.5: CLASSIC is no longer handled by a special case in MainActivity; it draws the
            // obsidian/aurora canvas here with the rest of the themes.
            DexSkin.CLASSIC -> ClassicBackdrop(animate, liveState, focusActive)
        }
    }
}

@Composable
private fun DotGridBackdrop(bg: Color, dot: Color, stepDp: Float, rDp: Float) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val step = stepDp.dp.toPx()
            val r = rDp.dp.toPx()
            onDrawBehind {
                drawRect(bg)
                var y = step / 2
                while (y < size.height) {
                    var x = step / 2
                    while (x < size.width) {
                        drawCircle(dot, r, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
        }
    )
}

@Composable
private fun CyberBackdrop(fx: Boolean) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val step = 26.dp.toPx()
            val grid = Color(0xFF00F0FF).copy(alpha = 0.07f)
            val lines = 2.dp.toPx()
            onDrawBehind {
                drawRect(Color(0xFF0A0A12))
                drawRect(Brush.radialGradient(listOf(Color(0xFFFF2A6D).copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width, 0f), radius = size.width * 1.1f))
                drawRect(Brush.radialGradient(listOf(Color(0xFF00F0FF).copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, size.height), radius = size.width * 1.0f))
                var x = 0f
                while (x < size.width) { drawLine(grid, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                var y = 0f
                while (y < size.height) { drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                var s = 0f
                while (s < size.height) { drawRect(Color.Black.copy(alpha = 0.18f), Offset(0f, s), Size(size.width, lines / 2)); s += lines * 2 }
            }
        }
    )
    if (fx) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hPx = with(LocalDensity.current) { maxHeight.toPx() }
            val t = rememberInfiniteTransition(label = "cyberScan")
            val y = t.animateFloat(-0.15f, 1.05f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "scanY")
            Spacer(
                Modifier.fillMaxWidth().height(90.dp)
                    .graphicsLayer { translationY = y.value * hPx }
                    .drawWithCache {
                        val b = Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF00F0FF).copy(alpha = 0.07f), Color.Transparent))
                        onDrawBehind { drawRect(b) }
                    }
            )
        }
    }
}

@Composable
private fun GlassBackdrop(fx: Boolean) {
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val base = Brush.verticalGradient(listOf(Color(0xFF2A1065), Color(0xFF1A1B4B), Color(0xFF3A0B3F)))
        onDrawBehind { drawRect(base) }
    })
    val t = if (fx) rememberInfiniteTransition(label = "aurora") else null
    val a = t?.animateFloat(0f, 1f, infiniteRepeatable(tween(9000), RepeatMode.Reverse), label = "a1")
    val b = t?.animateFloat(0f, 1f, infiniteRepeatable(tween(11000), RepeatMode.Reverse, StartOffset(2000)), label = "a2")
    val c = t?.animateFloat(0f, 1f, infiniteRepeatable(tween(8000), RepeatMode.Reverse, StartOffset(4000)), label = "a3")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        AuroraBlob(Color(0xFF7C3AED), w * 0.95f, Modifier.offset(x = w * 0.30f, y = -h * 0.06f)) { a?.value ?: 0.5f }
        AuroraBlob(Color(0xFF2563EB), w * 0.90f, Modifier.offset(x = -w * 0.30f, y = h * 0.34f)) { b?.value ?: 0.5f }
        AuroraBlob(Color(0xFFDB2777), w * 0.85f, Modifier.offset(x = w * 0.35f, y = h * 0.66f)) { c?.value ?: 0.5f }
    }
}

@Composable
private fun AuroraBlob(color: Color, size: androidx.compose.ui.unit.Dp, modifier: Modifier, phase: () -> Float) {
    Spacer(
        modifier.size(size)
            .graphicsLayer {
                val p = phase()
                translationX = (p - 0.5f) * 90f * density
                translationY = (p - 0.5f) * 70f * density
                scaleX = 0.92f + p * 0.18f
                scaleY = 0.92f + p * 0.18f
            }
            .drawWithCache {
                val br = Brush.radialGradient(listOf(color.copy(alpha = 0.78f), color.copy(alpha = 0.28f), Color.Transparent))
                onDrawBehind { drawCircle(br) }
            }
    )
}

@Composable
private fun ArcadeBackdrop(fx: Boolean) {
    val stars = remember { val r = Random(7); List(40) { Triple(r.nextFloat(), r.nextFloat(), r.nextInt(2)) } }
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val px = 3.dp.toPx()
            onDrawBehind {
                drawRect(Color(0xFF1B1A3A))
                stars.filter { it.third == 0 }.forEach { drawRect(Color.White.copy(alpha = 0.5f), Offset(it.first * size.width, it.second * size.height), Size(px, px)) }
                var s = 0f
                while (s < size.height) { drawRect(Color.Black.copy(alpha = 0.22f), Offset(0f, s), Size(size.width, px / 2)); s += px * 2 }
                drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)), radius = size.maxDimension * 0.75f))
            }
        }
    )
    val t = if (fx) rememberInfiniteTransition(label = "twinkle") else null
    val tw = t?.animateFloat(0.15f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "tw")
    Spacer(
        Modifier.fillMaxSize().graphicsLayer { alpha = tw?.value ?: 0.7f }.drawWithCache {
            val px = 3.dp.toPx()
            onDrawBehind {
                stars.filter { it.third == 1 }.forEach { drawRect(Color(0xFFFFD23F), Offset(it.first * size.width, it.second * size.height), Size(px, px)) }
            }
        }
    )
}

@Composable
private fun HoloBackdrop() {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val step = 20.dp.toPx()
            val center = Offset(size.width / 2, size.height * 0.38f)
            val maxD = size.maxDimension * 0.65f
            onDrawBehind {
                drawRect(Color(0xFF020617))
                drawRect(Brush.radialGradient(listOf(Color(0xFF0E7490).copy(alpha = 0.85f), Color(0xFF020617)), center = center, radius = size.width * 0.95f))
                var x = 0f
                while (x < size.width) {
                    val a = (1f - kotlin.math.abs(x - center.x) / maxD).coerceIn(0f, 1f) * 0.08f
                    drawLine(Color(0xFF5EEAD4).copy(alpha = a), Offset(x, 0f), Offset(x, size.height), 1f); x += step
                }
                var y = 0f
                while (y < size.height) {
                    val a = (1f - kotlin.math.abs(y - center.y) / maxD).coerceIn(0f, 1f) * 0.08f
                    drawLine(Color(0xFF5EEAD4).copy(alpha = a), Offset(0f, y), Offset(size.width, y), 1f); y += step
                }
            }
        }
    )
}

@Composable
private fun SynthBackdrop(fx: Boolean) {
    val stars = remember { val r = Random(11); List(60) { Offset(r.nextFloat(), r.nextFloat() * 0.55f) } }
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val horizon = size.height * 0.80f
            val sky = Brush.verticalGradient(listOf(Color(0xFF0B0314), Color(0xFF2A0B3D), Color(0xFF5B1550)), endY = horizon)
            val floorBrush = Brush.verticalGradient(listOf(Color(0xFFF472B6).copy(alpha = 0.75f), Color(0xFFC026D3).copy(alpha = 0.25f)), startY = horizon, endY = size.height)
            onDrawBehind {
                drawRect(sky, size = Size(size.width, horizon))
                drawRect(Color(0xFF14061F), Offset(0f, horizon), Size(size.width, size.height - horizon))
                stars.forEach { drawCircle(Color.White.copy(alpha = 0.55f), 1.1f * density, Offset(it.x * size.width, it.y * size.height)) }
                drawLine(Color(0xFFF472B6), Offset(0f, horizon), Offset(size.width, horizon), 2f * density)
                val vx = size.width / 2
                for (i in -10..10) drawLine(floorBrush, Offset(vx + i * size.width * 0.03f, horizon), Offset(vx + i * size.width * 0.22f, size.height), 1.2f * density)
                for (k in 1..6) {
                    val tt = k / 6f
                    val y = horizon + (size.height - horizon) * tt * tt
                    drawLine(floorBrush, Offset(0f, y), Offset(size.width, y), 1.2f * density)
                }
            }
        }
    )
}

private const val RainGlyphs = "01アイウエオカキクケコサシスセソ<>/=+*پرسی"

@Composable
private fun EmberBackdrop(fx: Boolean) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            onDrawBehind {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF120A07), Color(0xFF1B0D08), Color(0xFF090504))))
                drawRect(
                    Brush.radialGradient(
                        listOf(Color(0xFFF97316).copy(alpha = 0.24f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 1.05f), radius = size.width * 0.95f
                    )
                )
            }
        }
    )
    val sparks = remember { val r = Random(23); List(16) { Triple(r.nextFloat(), 5200 + r.nextInt(4200), r.nextInt(5000)) } }
    val t = if (fx) rememberInfiniteTransition(label = "embers") else null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }
        sparks.forEachIndexed { i, (x0, dur, delayMs) ->
            val a = t?.animateFloat(0f, 1f, infiniteRepeatable(tween(dur, easing = LinearEasing), initialStartOffset = StartOffset(delayMs)), label = "e$i")
            Spacer(
                Modifier.align(Alignment.TopStart).size(4.dp)
                    .graphicsLayer {
                        val p = a?.value ?: ((i * 0.13f) % 1f)
                        translationX = x0 * wPx + kotlin.math.sin(p * 6.28f * 1.5f) * 18f * density
                        translationY = hPx * 0.95f - p * (hPx * 0.95f)
                        alpha = (1f - p) * 0.9f
                    }
                    .drawWithCache { onDrawBehind { drawCircle(Color(0xFFFDBA74), radius = size.minDimension / 2) } }
            )
        }
    }
}

@Composable
private fun OceanBackdrop(fx: Boolean) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val glow = Offset(size.width * 0.30f, size.height * 0.18f)
            onDrawBehind {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF04141F), Color(0xFF03101A), Color(0xFF020A12))))
                drawRect(Brush.radialGradient(listOf(Color(0xFF22D3EE).copy(alpha = 0.16f), Color.Transparent), center = glow, radius = size.width * 0.85f))
                // slow caustic bands, static so the screen stays cheap
                var y = 0f
                var k = 0
                val step = 34.dp.toPx()
                while (y < size.height) {
                    val wave = Path().apply {
                        moveTo(0f, y)
                        var x = 0f
                        val amp = 8.dp.toPx() * (1f + (k % 3) * 0.35f)
                        while (x <= size.width) {
                            lineTo(x, y + kotlin.math.sin((x / size.width) * 6.28f + k) * amp)
                            x += 18.dp.toPx()
                        }
                    }
                    drawPath(wave, Color(0xFF38BDF8).copy(alpha = 0.07f), style = androidx.compose.ui.graphics.drawscope.Stroke(1f * density))
                    y += step; k++
                }
            }
        }
    )
    if (fx) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hPx = with(LocalDensity.current) { maxHeight.toPx() }
            val t = rememberInfiniteTransition(label = "seaShine")
            val y = t.animateFloat(-0.3f, 1.1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "shineY")
            Spacer(
                Modifier.fillMaxWidth().height(160.dp)
                    .graphicsLayer { translationY = y.value * hPx }
                    .drawWithCache {
                        val b = Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF22D3EE).copy(alpha = 0.06f), Color.Transparent))
                        onDrawBehind { drawRect(b) }
                    }
            )
        }
    }
}

@Composable
private fun GoldBackdrop(fx: Boolean) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val step = 22.dp.toPx()
            onDrawBehind {
                drawRect(Color(0xFF0A0803))
                drawRect(Brush.radialGradient(listOf(Color(0xFFE9C46A).copy(alpha = 0.14f), Color.Transparent), center = Offset(size.width * 0.5f, size.height * 0.22f), radius = size.width * 0.9f))
                var x = -size.height
                while (x < size.width) {
                    drawLine(Color(0xFFE9C46A).copy(alpha = 0.05f), Offset(x, 0f), Offset(x + size.height, size.height), 1f)
                    x += step
                }
            }
        }
    )
    if (fx) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = with(LocalDensity.current) { maxWidth.toPx() }
            val t = rememberInfiniteTransition(label = "goldSheen")
            val x = t.animateFloat(-0.4f, 1.2f, infiniteRepeatable(tween(11000, easing = LinearEasing)), label = "sheenX")
            Spacer(
                Modifier.fillMaxHeight().width(140.dp)
                    .graphicsLayer { translationX = x.value * wPx; rotationZ = 18f }
                    .drawWithCache {
                        val b = Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFF4D58D).copy(alpha = 0.07f), Color.Transparent))
                        onDrawBehind { drawRect(b) }
                    }
            )
        }
    }
}

@Composable
private fun MatrixBackdrop(fx: Boolean) {
    Spacer(Modifier.fillMaxSize().drawWithCache { onDrawBehind { drawRect(Color(0xFF010A04)) } })
    val cols = 12
    val seeds = remember { val r = Random(42); List(cols) { Triple(r.nextFloat(), 4200 + r.nextInt(5200), r.nextInt(3000)) } }
    val t = if (fx) rememberInfiniteTransition(label = "rain") else null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }
        val colW = maxWidth / cols
        seeds.forEachIndexed { i, (seed, dur, delayMs) ->
            val anim = t?.animateFloat(-0.6f, 1.05f, infiniteRepeatable(tween(dur, easing = LinearEasing), initialStartOffset = StartOffset(delayMs)), label = "col$i")
            Spacer(
                Modifier.offset(x = colW * i).width(colW).height(maxHeight * 0.55f)
                    .graphicsLayer { translationY = (anim?.value ?: seed) * hPx; alpha = 0.55f + seed * 0.4f }
                    .drawWithCache {
                        val r = Random(i * 31 + 7)
                        val glyphH = 16.dp.toPx()
                        val n = (size.height / glyphH).toInt().coerceAtLeast(1)
                        val chars = List(n) { RainGlyphs[r.nextInt(RainGlyphs.length)].toString() }
                        val paint = android.graphics.Paint().apply {
                            isAntiAlias = true
                            textSize = 13.dp.toPx()
                            typeface = android.graphics.Typeface.MONOSPACE
                            textAlign = android.graphics.Paint.Align.CENTER
                        }
                        onDrawBehind {
                            drawIntoCanvas { c ->
                                chars.forEachIndexed { k, ch ->
                                    val head = k == n - 1
                                    val alpha = ((k + 1f) / n)
                                    paint.color = (if (head) Color(0xFFD1FAE5) else Color(0xFF22C55E)).copy(alpha = alpha).toArgb()
                                    c.nativeCanvas.drawText(ch, size.width / 2, (k + 1) * glyphH, paint)
                                }
                            }
                        }
                    }
            )
        }
    }
}

@Composable
private fun SakuraBackdrop(fx: Boolean) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val sky = Brush.verticalGradient(listOf(Color(0xFF12081A), Color(0xFF2A1030), Color(0xFF1A0E1C)))
            onDrawBehind {
                drawRect(sky)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFBCFE8).copy(alpha = 0.18f), Color.Transparent), center = Offset(size.width * 0.82f, size.height * 0.10f), radius = size.width * 0.6f),
                    radius = size.width * 0.6f, center = Offset(size.width * 0.82f, size.height * 0.10f))
            }
        }
    )
    val petals = remember { val r = Random(3); List(9) { Triple(r.nextFloat(), 7000 + r.nextInt(6000), r.nextInt(6000)) } }
    val t = if (fx) rememberInfiniteTransition(label = "petals") else null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }
        petals.forEachIndexed { i, (x0, dur, delayMs) ->
            val a = t?.animateFloat(0f, 1f, infiniteRepeatable(tween(dur, easing = LinearEasing), initialStartOffset = StartOffset(delayMs)), label = "p$i")
            Spacer(
                Modifier.align(Alignment.TopStart).size(14.dp)
                    .graphicsLayer {
                        val p = a?.value ?: ((i * 0.11f) % 1f)
                        translationX = x0 * wPx + kotlin.math.sin(p * 6.28f * 2f) * 24f * density - p * 60f * density
                        translationY = -20f * density + p * (hPx + 40f * density)
                        rotationZ = p * 540f
                        alpha = 0.85f
                    }
                    .drawWithCache {
                        val path = Path().apply {
                            moveTo(size.width / 2, 0f)
                            cubicTo(size.width, size.height * 0.3f, size.width * 0.8f, size.height, size.width / 2, size.height)
                            cubicTo(size.width * 0.2f, size.height, 0f, size.height * 0.3f, size.width / 2, 0f)
                            close()
                        }
                        onDrawBehind { drawPath(path, Brush.verticalGradient(listOf(Color(0xFFFBCFE8), Color(0xFFF472B6)))) }
                    }
            )
        }
    }
}


/**
 * Purrsi 1.5: the obsidian + aurora canvas, moved here from PurrsiGridBackground so that CLASSIC goes through
 * the same [DexSkinBackdrop] entry point as the other twelve themes.
 *
 * The aurora is state-reactive but *static per state* (it animates on state change, not per frame) — the v13.4
 * measurement showed a drifting version cost ~2x slow frames at idle, so that lesson is preserved here.
 */
@Composable
private fun ClassicBackdrop(fx: Boolean, liveState: LiveState, focusActive: Boolean) {
    val p = DexSkin.CLASSIC.palette
    val glowTarget = when {
        liveState == LiveState.ERROR -> Color(0xFFEF4444).copy(alpha = 0.13f)
        liveState == LiveState.LISTENING -> Color(0xFF10B981).copy(alpha = 0.15f)
        liveState == LiveState.SPEAKING -> Color(0xFFA855F7).copy(alpha = 0.18f)
        focusActive -> Color(0xFFF59E0B).copy(alpha = 0.13f)
        else -> p.primaryBright.copy(alpha = 0.12f)
    }
    val glow by androidx.compose.animation.animateColorAsState(glowTarget, tween(700), label = "auroraGlow")
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val step = 46.dp.toPx()
            val c1 = Offset(size.width * 0.30f, size.height * 0.20f)
            val c2 = Offset(size.width * 0.80f, size.height * 0.48f)
            val r1 = size.width * 0.78f
            val r2 = size.width * 0.72f
            onDrawBehind {
                drawRect(p.bg)
                drawCircle(Brush.radialGradient(listOf(p.primary.copy(alpha = 0.16f), Color.Transparent), center = c1, radius = r1), radius = r1, center = c1)
                drawCircle(Brush.radialGradient(listOf(p.accent.copy(alpha = 0.085f), Color.Transparent), center = c2, radius = r2), radius = r2, center = c2)
                var x = step * 0.5f
                while (x < size.width) { drawLine(p.grid, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                var y = step * 0.5f
                while (y < size.height) { drawLine(p.grid, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                val top = Offset(size.width * 0.5f, size.height * 0.30f)
                val tr = size.width * 0.85f
                drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), center = top, radius = tr), radius = tr, center = top)
            }
        }
    )
    if (fx) com.purrsi.ui.DexStarfieldLayer()
}
