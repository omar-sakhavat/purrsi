package com.purrsi.ui.skin

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.live.LiveState
import com.purrsi.ui.DexBidi
import com.purrsi.ui.dexGlassSheen
import com.purrsi.ui.dexPress
import kotlinx.coroutines.delay
import java.util.Calendar

/*
 * v13.7 per-skin home stage: hero frame, vitality chip, quick tiles and the bottom dock.
 * Motion is layer-only (graphicsLayer rotation / translation), so nothing here re-records drawing per frame,
 * and every infinite animation is skipped when the user turns "animated effects" off.
 */

// ------------------------------------------------------------------------------------------------
// Shared shapes & surfaces
// ------------------------------------------------------------------------------------------------
internal val Ink = Color(0xFF111111)

val CyberCut: Shape = CutCornerShape(topStart = 0.dp, topEnd = 14.dp, bottomEnd = 0.dp, bottomStart = 14.dp)
internal val CyberSlant: Shape = GenericShape { size, _ ->
    moveTo(size.width * 0.06f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width * 0.94f, size.height)
    lineTo(0f, size.height)
    close()
}

/** Chunky 8-bit box: notched corners, black edge, light top bevel, dark bottom bevel. */
fun Modifier.pixelBox(fill: Color, edge: Color = Color.Black, px: Dp = 3.dp): Modifier = this.drawBehind {
    val p = px.toPx()
    val w = size.width
    val h = size.height
    drawRect(fill, topLeft = Offset(p, p), size = Size(w - 2 * p, h - 2 * p))
    drawRect(edge, topLeft = Offset(p, 0f), size = Size(w - 2 * p, p))
    drawRect(edge, topLeft = Offset(p, h - p), size = Size(w - 2 * p, p))
    drawRect(edge, topLeft = Offset(0f, p), size = Size(p, h - 2 * p))
    drawRect(edge, topLeft = Offset(w - p, p), size = Size(p, h - 2 * p))
    drawRect(Color.White.copy(alpha = 0.20f), topLeft = Offset(p, p), size = Size(w - 3 * p, p))
    drawRect(Color.Black.copy(alpha = 0.30f), topLeft = Offset(p, h - 2 * p), size = Size(w - 2 * p, p))
    drawRect(Color.Black.copy(alpha = 0.30f), topLeft = Offset(w - 2 * p, p), size = Size(p, h - 2 * p))
}

/** Neo-brutalist sticker: thick ink outline + flat offset shadow. */
fun Modifier.brutalBox(fill: Color, radius: Dp = 18.dp, shadow: Color = Ink, offset: Dp = 5.dp, stroke: Dp = 3.dp): Modifier =
    this.drawBehind {
        val r = CornerRadius(radius.toPx())
        val o = offset.toPx()
        val s = stroke.toPx()
        drawRoundRect(shadow, topLeft = Offset(o, o), size = size, cornerRadius = r)
        drawRoundRect(fill, size = size, cornerRadius = r)
        drawRoundRect(Ink, topLeft = Offset(s / 2, s / 2), size = Size(size.width - s, size.height - s), cornerRadius = r, style = Stroke(s))
    }

internal fun Modifier.glassBox(shape: Shape, strong: Boolean = false): Modifier = this
    .clip(shape)
    .background(
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = if (strong) 0.22f else 0.15f), Color.White.copy(alpha = 0.04f))
        )
    )
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.40f), Color.White.copy(alpha = 0.07f))), shape)
    .dexGlassSheen()

enum class SkinRole { TILE, BUTTON, PRIMARY, CHIP }

/** The surface (shape + fill + border) used by a control of [role] in [skin]. */
fun Modifier.skinSurface(skin: DexSkin, role: SkinRole, active: Boolean = false): Modifier {
    val p = skin.palette
    return when (skin) {
        DexSkin.CYBER -> when (role) {
            SkinRole.PRIMARY -> this.clip(CyberSlant).background(p.accent2)
            SkinRole.CHIP -> this.clip(CyberCut).background(p.accent2.copy(alpha = 0.08f)).border(1.dp, p.accent2.copy(alpha = 0.5f), CyberCut)
            SkinRole.BUTTON -> this.clip(CyberCut).background(p.primaryBright.copy(alpha = 0.10f)).border(1.dp, p.primaryBright, CyberCut)
            SkinRole.TILE -> this.clip(CyberCut)
                .background(Brush.linearGradient(listOf((if (active) p.accent2 else p.accent).copy(alpha = if (active) 0.22f else 0.12f), Color.Transparent)))
                .border(1.dp, (if (active) p.accent2 else p.accent).copy(alpha = 0.6f), CyberCut)
        }
        DexSkin.GLASS -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(26.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))))
                .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(26.dp))
            SkinRole.CHIP -> this.glassBox(RoundedCornerShape(50))
            SkinRole.BUTTON -> this.glassBox(CircleShape)
            SkinRole.TILE -> this.glassBox(RoundedCornerShape(22.dp), strong = active)
        }
        DexSkin.NOTHING -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(50)).background(Color.White)
            SkinRole.CHIP -> this.clip(RoundedCornerShape(50)).border(1.dp, p.border, RoundedCornerShape(50))
            SkinRole.BUTTON -> this.clip(CircleShape).background(Color(0xFF1A1A1A))
            SkinRole.TILE -> this.clip(RoundedCornerShape(50))
                .background(if (active) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                .border(1.dp, if (active) p.accent2 else Color(0xFF2C2C2C), RoundedCornerShape(50))
        }
        DexSkin.ARCADE -> when (role) {
            SkinRole.PRIMARY -> this.pixelBox(p.accent2)
            SkinRole.CHIP -> this.pixelBox(p.card)
            SkinRole.BUTTON -> this.pixelBox(p.primaryBright)
            SkinRole.TILE -> this.pixelBox(if (active) p.accent2 else p.card)
        }
        DexSkin.BRUTAL -> when (role) {
            SkinRole.PRIMARY -> this.brutalBox(Ink, radius = 20.dp, shadow = Color(0xFFFF5CA8))
            SkinRole.CHIP -> this.brutalBox(Color(0xFFB8FF3C), radius = 14.dp, offset = 3.dp, stroke = 2.5.dp)
            SkinRole.BUTTON -> this.brutalBox(Color(0xFFB8FF3C), radius = 18.dp)
            SkinRole.TILE -> this.brutalBox(if (active) Color(0xFFFF5CA8) else Color.White, radius = 18.dp)
        }
        DexSkin.HOLO -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(50))
                .background(Brush.radialGradient(listOf(Color(0xFF99F6E4), Color(0xFF14B8A6))))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(10.dp)).background(Color(0xFF020617).copy(alpha = 0.6f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            SkinRole.BUTTON -> this.clip(RoundedCornerShape(14.dp)).background(p.primaryBright.copy(alpha = 0.06f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            SkinRole.TILE -> this.clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(listOf(p.primaryBright.copy(alpha = if (active) 0.20f else 0.08f), Color.Transparent)))
                .border(1.dp, p.primaryBright.copy(alpha = if (active) 0.7f else 0.25f), RoundedCornerShape(16.dp))
        }
        DexSkin.SYNTHWAVE -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(16.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFFDB2777), Color(0xFFF97316))))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(50)).background(Color(0xFF1E0B2E).copy(alpha = 0.85f))
                .border(1.dp, Brush.horizontalGradient(listOf(Color(0xFFF472B6), Color(0xFF22D3EE))), RoundedCornerShape(50))
            SkinRole.BUTTON -> this.clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E0B2E))
                .border(1.5.dp, p.accent, RoundedCornerShape(16.dp))
            SkinRole.TILE -> this.clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFC026D3).copy(alpha = if (active) 0.45f else 0.22f), Color(0xFF1E0B2E).copy(alpha = 0.6f))))
                .border(1.dp, Brush.verticalGradient(listOf(Color(0xFFF472B6), Color(0xFFFB923C).copy(alpha = 0.5f))), RoundedCornerShape(14.dp))
        }
        DexSkin.MATRIX -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(4.dp)).background(p.primary.copy(alpha = 0.25f))
                .border(1.5.dp, p.primaryBright, RoundedCornerShape(4.dp))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(3.dp)).background(Color.Black).border(1.dp, p.border, RoundedCornerShape(3.dp))
            SkinRole.BUTTON -> this.clip(RoundedCornerShape(4.dp)).background(Color.Black).border(1.dp, p.primaryBright.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
            SkinRole.TILE -> this.clip(RoundedCornerShape(4.dp))
                .background(if (active) p.primary.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.6f))
                .border(1.dp, p.primaryBright.copy(alpha = if (active) 0.9f else 0.45f), RoundedCornerShape(4.dp))
        }
        DexSkin.SAKURA -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(Color(0xFFDB2777), Color(0xFFF472B6))))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(50)).background(Color(0xFF2E1833).copy(alpha = 0.85f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.45f), RoundedCornerShape(50))
            SkinRole.BUTTON -> this.clip(CircleShape).background(p.primaryBright.copy(alpha = 0.14f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.5f), CircleShape)
            SkinRole.TILE -> this.clip(RoundedCornerShape(22.dp))
                .background(p.primaryBright.copy(alpha = if (active) 0.26f else 0.10f))
                .border(1.dp, p.primaryBright.copy(alpha = if (active) 0.8f else 0.35f), RoundedCornerShape(22.dp))
        }
        DexSkin.EMBER -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(18.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFFC2410C), Color(0xFFEF4444))))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(50)).background(p.card.copy(alpha = 0.9f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.35f), RoundedCornerShape(50))
            SkinRole.BUTTON -> this.clip(RoundedCornerShape(16.dp)).background(p.primaryBright.copy(alpha = 0.10f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            SkinRole.TILE -> this.clip(RoundedCornerShape(18.dp))
                .background(Brush.verticalGradient(listOf(p.primaryBright.copy(alpha = if (active) 0.28f else 0.12f), Color.Transparent)))
                .border(1.dp, p.primaryBright.copy(alpha = if (active) 0.8f else 0.3f), RoundedCornerShape(18.dp))
        }
        DexSkin.OCEAN -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(Color(0xFF0E7490), Color(0xFF0EA5E9))))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(50)).background(p.card.copy(alpha = 0.9f))
                .border(1.dp, p.accent.copy(alpha = 0.4f), RoundedCornerShape(50))
            SkinRole.BUTTON -> this.clip(CircleShape).background(p.accent.copy(alpha = 0.12f))
                .border(1.dp, p.accent.copy(alpha = 0.45f), CircleShape)
            SkinRole.TILE -> this.clip(RoundedCornerShape(20.dp))
                .background(p.accent.copy(alpha = if (active) 0.24f else 0.10f))
                .border(1.dp, p.accent.copy(alpha = if (active) 0.85f else 0.35f), RoundedCornerShape(20.dp))
        }
        DexSkin.GOLD -> when (role) {
            SkinRole.PRIMARY -> this.clip(RoundedCornerShape(14.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF6B4F10), Color(0xFFA9822B))))
                .border(1.dp, p.primaryGlow.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            SkinRole.CHIP -> this.clip(RoundedCornerShape(12.dp)).background(p.card)
                .border(1.dp, p.primaryBright.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            SkinRole.BUTTON -> this.clip(RoundedCornerShape(12.dp)).background(p.primaryBright.copy(alpha = 0.08f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            SkinRole.TILE -> this.clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(listOf(p.primaryBright.copy(alpha = if (active) 0.26f else 0.10f), Color.Transparent)))
                .border(1.dp, p.primaryBright.copy(alpha = if (active) 0.9f else 0.4f), RoundedCornerShape(14.dp))
        }
        DexSkin.CLASSIC -> this.clip(RoundedCornerShape(16.dp)).background(p.card).border(1.dp, p.border, RoundedCornerShape(16.dp))
    }
}

/** Foreground (text / icon) colour on a [skinSurface]. */
fun skinContent(skin: DexSkin, role: SkinRole, active: Boolean = false): Color {
    val p = skin.palette
    return when (skin) {
        DexSkin.CYBER -> when (role) {
            SkinRole.PRIMARY -> Color.Black
            SkinRole.BUTTON -> p.primaryBright
            SkinRole.CHIP -> p.text
            SkinRole.TILE -> if (active) p.accent2 else p.text
        }
        DexSkin.NOTHING -> if (role == SkinRole.PRIMARY) Color.Black else Color.White
        DexSkin.ARCADE -> when (role) {
            SkinRole.PRIMARY -> Color.Black
            SkinRole.TILE -> if (active) Color.Black else Color.White
            else -> Color.White
        }
        DexSkin.BRUTAL -> when (role) {
            SkinRole.PRIMARY -> Color(0xFFFFD23F)
            else -> Ink
        }
        DexSkin.HOLO -> if (role == SkinRole.PRIMARY) Color(0xFF020617) else p.text
        DexSkin.MATRIX -> p.primaryGlow
        DexSkin.GOLD -> if (role == SkinRole.PRIMARY) Ink else p.text
        else -> Color.White
    }
}

/** Icon tint on tiles (accent-ish). */
fun skinIconTint(skin: DexSkin, index: Int, active: Boolean): Color {
    val p = skin.palette
    return when (skin) {
        DexSkin.CYBER -> listOf(p.accent, p.accent2, p.primaryBright, p.accent)[index % 4]
        DexSkin.NOTHING -> if (active) p.accent2 else Color.White
        DexSkin.ARCADE -> if (active) Color.Black else listOf(p.accent2, p.accent, p.primaryBright, Color(0xFF7DD3FC))[index % 4]
        DexSkin.BRUTAL -> Ink
        DexSkin.HOLO -> if (active) p.accent2 else p.primaryBright
        DexSkin.SYNTHWAVE -> listOf(p.accent, p.primaryGlow, p.primaryBright, p.accent2)[index % 4]
        DexSkin.MATRIX -> p.primaryGlow
        DexSkin.SAKURA -> listOf(p.primaryGlow, p.accent, p.accent2, p.primaryBright)[index % 4]
        DexSkin.GLASS -> listOf(Color(0xFF6EE7B7), Color(0xFFC4B5FD), Color(0xFFFCD34D), Color(0xFFF9A8D4))[index % 4]
        DexSkin.EMBER -> listOf(p.primaryBright, p.accent, p.accent2, p.primaryGlow)[index % 4]
        DexSkin.OCEAN -> listOf(p.accent, p.primaryBright, p.primaryGlow, p.accent2)[index % 4]
        DexSkin.GOLD -> listOf(p.primaryBright, p.primaryGlow, p.accent, p.primaryBright)[index % 4]
        DexSkin.CLASSIC -> p.primaryBright
    }
}

internal fun skinMono(skin: DexSkin): FontFamily? = when (skin) {
    DexSkin.NOTHING, DexSkin.MATRIX -> DexSkinFonts.mono
    DexSkin.ARCADE -> DexSkinFonts.pixel
    DexSkin.CYBER, DexSkin.HOLO, DexSkin.SYNTHWAVE, DexSkin.EMBER, DexSkin.GOLD -> DexSkinFonts.orbitron
    else -> null
}

@Composable
internal fun rememberSpin(enabled: Boolean, durationMs: Int, reverse: Boolean = false): () -> Float {
    if (!enabled) return { 0f }
    val t = rememberInfiniteTransition(label = "skinSpin")
    val v = t.animateFloat(0f, if (reverse) -360f else 360f, infiniteRepeatable(tween(durationMs, easing = LinearEasing)), label = "spin")
    return { v.value }
}

@Composable
internal fun rememberPulse(enabled: Boolean, durationMs: Int, from: Float = 0f, to: Float = 1f): () -> Float {
    if (!enabled) return { (from + to) / 2f }
    val t = rememberInfiniteTransition(label = "skinPulse")
    val v = t.animateFloat(from, to, infiniteRepeatable(tween(durationMs), RepeatMode.Reverse), label = "pulse")
    return { v.value }
}

// ------------------------------------------------------------------------------------------------
// Vitality chip
// ------------------------------------------------------------------------------------------------
@Composable
fun DexSkinVitalityChip(skin: DexSkin, mood: String, energy: Int, isFa: Boolean, focusActive: Boolean, onClick: () -> Unit) {
    val p = skin.palette
    val fg = skinContent(skin, SkinRole.CHIP)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .skinSurface(skin, SkinRole.CHIP)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Box(
            Modifier.size(7.dp).clip(if (skin == DexSkin.ARCADE || skin == DexSkin.MATRIX) RoundedCornerShape(0.dp) else CircleShape)
                .background(if (focusActive) Color(0xFFF59E0B) else if (skin == DexSkin.NOTHING) p.accent2 else p.accent)
        )
        Spacer(Modifier.width(7.dp))
        val label = when (skin) {
            DexSkin.CYBER -> if (isFa) "سینک عصبی" else "NEURAL SYNC"
            DexSkin.ARCADE -> if (isFa) "جان" else "HP"
            DexSkin.MATRIX -> "> " + mood
            else -> mood
        }
        Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        SkinSegments(skin, energy)
        Spacer(Modifier.width(7.dp))
        Text(
            if (isFa) DexBidi.num(energy, true) + "٪" else "$energy%",
            color = if (skin == DexSkin.CYBER) p.accent2 else fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            fontFamily = skinMono(skin)
        )
    }
}

@Composable
internal fun SkinSegments(skin: DexSkin, energy: Int) {
    val p = skin.palette
    val on = (energy.coerceIn(0, 100) + 9) / 10
    val (color, offColor) = when (skin) {
        DexSkin.CYBER -> p.accent2 to p.accent2.copy(alpha = 0.18f)
        DexSkin.ARCADE -> p.primaryBright to Color(0xFF333355)
        DexSkin.NOTHING -> Color.White to Color(0xFF262626)
        DexSkin.BRUTAL -> Ink to Ink.copy(alpha = 0.15f)
        DexSkin.MATRIX -> p.primaryBright to p.primary.copy(alpha = 0.25f)
        else -> p.primaryBright to Color.White.copy(alpha = 0.14f)
    }
    Canvas(Modifier.size(width = 62.dp, height = 9.dp)) {
        val gap = 1.5.dp.toPx()
        val w = (size.width - gap * 9) / 10f
        for (i in 0 until 10) {
            val x = i * (w + gap)
            val c = if (i < on) color else offColor
            if (skin == DexSkin.NOTHING) {
                drawCircle(c, radius = minOf(w, size.height) / 2.2f, center = Offset(x + w / 2, size.height / 2))
            } else if (skin == DexSkin.CYBER) {
                val path = Path().apply {
                    moveTo(x + w * 0.3f, 0f); lineTo(x + w, 0f); lineTo(x + w * 0.7f, size.height); lineTo(x, size.height); close()
                }
                drawPath(path, c)
            } else {
                drawRoundRect(c, topLeft = Offset(x, 0f), size = Size(w, size.height),
                    cornerRadius = CornerRadius(if (skin == DexSkin.ARCADE || skin == DexSkin.MATRIX) 0f else 2.dp.toPx()))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------
// Hero
// ------------------------------------------------------------------------------------------------
@Composable
fun DexSkinHero(
    skin: DexSkin,
    liveState: LiveState,
    focusActive: Boolean,
    mood: String,
    energy: Int,
    level: Int,
    isFa: Boolean,
    sprite: @Composable () -> Unit
) {
    val fx = DexSkinState.animatedEffects
    val live = liveState == LiveState.LISTENING || liveState == LiveState.SPEAKING || liveState == LiveState.THINKING
    // v1.7.0: one shared layer of life for every theme. The FX sit *behind* the sprite and the hero
    // chrome sits in front, so a theme's identity is untouched while it stops feeling like a screenshot.
    val p = skin.palette
    // v1.7.0 fix: the FX layer used `matchParentSize()`, which only works on a direct child of a Box
    // that already has its own size. On the adaptive home column it could resolve to zero height, so
    // the whole layer was drawn into nothing. The Box now owns a fixed, readable height.
    Box(Modifier.fillMaxWidth().height(262.dp)) {
        when (skin) {
            DexSkin.CYBER, DexSkin.MATRIX -> DexFxScanLine(
                if (skin == DexSkin.MATRIX) p.primaryGlow else p.accent2, fx, Modifier.matchParentSize()
            )
            DexSkin.GLASS, DexSkin.HOLO -> DexFxAurora(p.primaryBright, p.accent, fx, Modifier.matchParentSize())
            DexSkin.ARCADE, DexSkin.SYNTHWAVE -> DexFxStars(
                p.accent, fx, Modifier.matchParentSize(), count = 46, seed = if (skin == DexSkin.ARCADE) 11 else 23
            )
            DexSkin.EMBER -> DexFxDust(Color(0xFFFF9A3C), fx, Modifier.matchParentSize(), count = 22, seed = 41)
            DexSkin.OCEAN -> DexFxDust(Color(0xFF7FE3FF), fx, Modifier.matchParentSize(), count = 16, seed = 52)
            DexSkin.GOLD -> DexFxDust(Color(0xFFFFD98A), fx, Modifier.matchParentSize(), count = 20, seed = 63)
            DexSkin.SAKURA -> DexFxDust(Color(0xFFFFC0D8), fx, Modifier.matchParentSize(), count = 18, seed = 74)
            else -> Unit
        }
        HeroForSkin(skin, live, liveState, focusActive, mood, energy, level, isFa, sprite)
    }
}

@Composable
private fun HeroForSkin(
    skin: DexSkin,
    live: Boolean,
    liveState: LiveState,
    focusActive: Boolean,
    mood: String,
    energy: Int,
    level: Int,
    isFa: Boolean,
    sprite: @Composable () -> Unit
) {
    val fx = DexSkinState.animatedEffects
    when (skin) {
        DexSkin.CYBER -> CyberHero(fx, live, mood, energy, level, isFa, sprite)
        DexSkin.GLASS -> GlassHero(mood, energy, isFa, focusActive, sprite)
        DexSkin.NOTHING -> NothingHero(fx, sprite)
        DexSkin.ARCADE -> ArcadeHero(fx, energy, level, isFa, sprite)
        DexSkin.BRUTAL -> BrutalHero(fx, energy, level, isFa, sprite)
        DexSkin.HOLO -> HoloHero(fx, live, liveState, mood, energy, isFa, focusActive, sprite)
        DexSkin.SYNTHWAVE -> SynthHero(fx, sprite)
        DexSkin.MATRIX -> MatrixHero(fx, mood, energy, level, isFa, sprite)
        DexSkin.SAKURA -> SakuraHero(fx, sprite)
        DexSkin.EMBER -> EmberHero(fx, energy, level, isFa, sprite)
        DexSkin.OCEAN -> OceanHero(fx, energy, level, isFa, sprite)
        DexSkin.GOLD -> GoldHero(fx, energy, level, isFa, sprite)
        DexSkin.CLASSIC -> Box(contentAlignment = Alignment.Center) { sprite() }
    }
}

/**
 * v1.7.0 — the three "warm, deep and gold" themes used to share one glow ring, which is exactly the
 * copy-the-same-layout-with-other-colours problem the user rejected. Each one now has its own drawing:
 *
 *  - EMBER  = a campfire: heat shimmer, rising ember sparks, a heat-log ticker at the bottom.
 *  - OCEAN  = depth: layered caustic bands, a tide progress arc, a bubble column on the right.
 *  - GOLD   = a vault: engraved concentric plates, a rotating guilloche ring, ledger ticks.
 */
@Composable
private fun EmberHero(fx: Boolean, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val p = DexSkin.EMBER.palette
    val shimmer = rememberSpin(fx, 7000)
    val heat = rememberPulse(fx, 2200, 0.55f, 1f)
    HeroBox(height = 258.dp) {
        // heat bed
        Canvas(Modifier.fillMaxWidth().height(70.dp).align(Alignment.BottomCenter).graphicsLayer { alpha = heat() }) {
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0xFFFF7A18).copy(alpha = 0.28f), Color(0xFFFF4D00).copy(alpha = 0.42f))
                )
            )
        }
        // heat shimmer: three stacked sine bands
        Canvas(Modifier.fillMaxWidth().height(120.dp).align(Alignment.BottomCenter)) {
            repeat(3) { i ->
                val y0 = size.height * (0.35f + i * 0.16f)
                val path = androidx.compose.ui.graphics.Path()
                path.moveTo(0f, y0)
                var x = 0f
                while (x <= size.width) {
                    path.lineTo(x, y0 + kotlin.math.sin((x / size.width * 5.5f) + shimmer() * 6.2832f + i) * (4f + i * 2f))
                    x += size.width / 22f
                }
                drawPath(path, Color(0xFFFFB067).copy(alpha = 0.16f - i * 0.04f), style = Stroke(2.dp.toPx()))
            }
        }
        // embers rising
        DexFxDust(Color(0xFFFFC46B), fx, Modifier.matchParentSize(), count = 20, seed = 91, dotDp = 1.4.dp)
        Canvas(Modifier.size(206.dp).graphicsLayer { rotationZ = shimmer() * 0.35f }) {
            drawCircle(Color(0xFFFFB067).copy(alpha = 0.30f), style = Stroke(1.dp.toPx()))
        }
        sprite()
        TagLabel("HEAT ${level.coerceIn(0, 99)}", p.accent, Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 14.dp))
        TagLabel("${energy.coerceIn(0, 100)}%", Color(0xFFFFD9A3), Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 14.dp))
    }
}

@Composable
private fun OceanHero(fx: Boolean, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val p = DexSkin.OCEAN.palette
    val tide = rememberSpin(fx, 14000)
    HeroBox(height = 258.dp) {
        // caustic bands
        Canvas(Modifier.fillMaxSize()) {
            repeat(4) { i ->
                val y = size.height * (0.12f + i * 0.2f)
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color(0xFF7FE3FF).copy(alpha = 0.10f - i * 0.015f), Color.Transparent)
                    ),
                    topLeft = Offset(0f, y),
                    size = Size(size.width, 10.dp.toPx())
                )
            }
        }
        // tide arc: a real progress reading, not decoration
        Canvas(Modifier.size(214.dp).graphicsLayer { rotationZ = -90f }) {
            drawArc(Color(0xFF2A6E8F).copy(alpha = 0.55f), 0f, 360f, false, style = Stroke(3.dp.toPx()))
            drawArc(
                Brush.sweepGradient(listOf(Color(0xFF6FF0D0), Color(0xFF7FE3FF), Color(0xFF6FF0D0))),
                tide() * 360f, (energy.coerceIn(0, 100) / 100f) * 360f, false,
                style = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        // bubble column
        DexFxDust(Color(0xFFBFF3FF), fx, Modifier.matchParentSize(), count = 14, seed = 77, dotDp = 2.2.dp)
        sprite()
        TagLabel("TIDE ${energy.coerceIn(0, 100)}", p.primaryGlow, Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 14.dp))
        TagLabel("DEPTH $level", p.accent, Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 14.dp))
    }
}

@Composable
private fun GoldHero(fx: Boolean, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val p = DexSkin.GOLD.palette
    val guilloche = rememberSpin(fx, 20000)
    HeroBox(height = 258.dp) {
        // engraved plates
        Canvas(Modifier.size(224.dp)) {
            repeat(3) { i ->
                drawCircle(
                    Color(0xFFFFD98A).copy(alpha = 0.18f - i * 0.05f),
                    radius = size.minDimension * (0.5f - i * 0.11f),
                    style = Stroke(1.dp.toPx())
                )
            }
        }
        // guilloche: a rotating rosette drawn from 36 chords
        Canvas(Modifier.size(190.dp).graphicsLayer { rotationZ = guilloche() }) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            repeat(36) { i ->
                val a = i / 36f * 6.2832f
                val b = ((i * 7) % 36) / 36f * 6.2832f
                drawLine(
                    Color(0xFFFFE9A8).copy(alpha = 0.16f),
                    Offset(c.x + kotlin.math.cos(a) * r, c.y + kotlin.math.sin(a) * r),
                    Offset(c.x + kotlin.math.cos(b) * r, c.y + kotlin.math.sin(b) * r),
                    1f
                )
            }
        }
        DexFxDust(Color(0xFFFFE9A8), fx, Modifier.matchParentSize(), count = 16, seed = 19, dotDp = 1.2.dp)
        sprite()
        TagLabel("24K · $level", p.accent, Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 14.dp))
        TagLabel("VAULT ${energy.coerceIn(0, 100)}", Color(0xFFFFE9A8), Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 14.dp))
    }
}

/** Shared hero for the warm, deep and gold skins: soft glow, one thin ring and the sprite. */
@Composable
private fun GlowHero(skin: DexSkin, fx: Boolean, sprite: @Composable () -> Unit) {
    val p = skin.palette
    val ring = rememberSpin(fx, 22000, reverse = true)
    val pulse = rememberPulse(fx, 3200, 0.72f, 1f)
    HeroBox(height = 256.dp) {
        Canvas(Modifier.size(228.dp).graphicsLayer { alpha = pulse() }) {
            drawCircle(Brush.radialGradient(listOf(p.primaryBright.copy(alpha = 0.30f), Color.Transparent)))
        }
        Canvas(Modifier.size(200.dp).graphicsLayer { rotationZ = ring() }) {
            drawCircle(p.primaryBright.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 12f))))
            drawArc(p.accent.copy(alpha = 0.75f), 30f, 90f, false, style = Stroke(2.dp.toPx()))
        }
        sprite()
    }
}

@Composable
private fun HeroBox(height: Dp = 250.dp, content: @Composable BoxScope.() -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().height(height),
        content = content
    )
}

@Composable
internal fun TagLabel(text: String, color: Color, modifier: Modifier, bg: Color = color.copy(alpha = 0.10f)) {
    Row(modifier = modifier.background(bg), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = color, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        Box(Modifier.width(2.dp).height(16.dp).background(color))
    }
}

@Composable
private fun CyberHero(fx: Boolean, live: Boolean, mood: String, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val p = DexSkin.CYBER.palette
    val slow = rememberSpin(fx, if (live) 6000 else 18000)
    val fast = rememberSpin(fx, if (live) 1400 else 3200, reverse = true)
    HeroBox {
        // corner brackets
        Canvas(Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 4.dp)) {
            val l = 26.dp.toPx()
            val s = 2.dp.toPx()
            val c = p.accent
            drawLine(c, Offset(0f, 0f), Offset(l, 0f), s); drawLine(c, Offset(0f, 0f), Offset(0f, l), s)
            drawLine(c, Offset(size.width, 0f), Offset(size.width - l, 0f), s); drawLine(c, Offset(size.width, 0f), Offset(size.width, l), s)
            drawLine(c, Offset(0f, size.height), Offset(l, size.height), s); drawLine(c, Offset(0f, size.height), Offset(0f, size.height - l), s)
            drawLine(c, Offset(size.width, size.height), Offset(size.width - l, size.height), s)
            drawLine(c, Offset(size.width, size.height), Offset(size.width, size.height - l), s)
        }
        Canvas(Modifier.size(206.dp).graphicsLayer { rotationZ = slow() }) {
            drawCircle(p.primaryBright.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 9f))))
        }
        Canvas(Modifier.size(176.dp).graphicsLayer { rotationZ = fast() }) {
            drawArc(p.accent2, -90f, 150f, false, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Butt))
            drawArc(p.accent2.copy(alpha = 0.35f), 120f, 60f, false, style = Stroke(2.5.dp.toPx()))
        }
        Box(Modifier.graphicsLayer { shadowElevation = 0f }) { sprite() }
        TagLabel("LV.%02d".format(level.coerceIn(0, 99)), p.accent2, Modifier.align(Alignment.TopStart).padding(start = 40.dp, top = 30.dp))
        TagLabel("MOOD: " + mood, p.accent, Modifier.align(Alignment.TopEnd).padding(end = 40.dp, top = 30.dp))
        TagLabel("SYNC " + energy + "%", p.primaryBright, Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 26.dp))
    }
}

@Composable
private fun GlassHero(mood: String, energy: Int, isFa: Boolean, focusActive: Boolean, sprite: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(214.dp)
            .glassBox(RoundedCornerShape(30.dp), strong = true)
            .padding(horizontal = 14.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (isFa) "سرحالم!" else "Feeling great!", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                if (isFa) "$mood · انرژی ${DexBidi.num(energy, true)}٪" else "$mood · $energy% energy",
                color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 2
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                GlassChip(if (focusActive) (if (isFa) "تمرکز" else "Focus") else (if (isFa) "آماده" else "Ready"))
                GlassChip(if (isFa) "شاد" else "Happy")
            }
        }
        Box(Modifier.wrapContentSize(), contentAlignment = Alignment.Center) { sprite() }
    }
}

@Composable
private fun GlassChip(text: String) {
    Text(
        text, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

// 5×7 dot font
private val DotFont: Map<Char, Array<String>> = mapOf(
    '0' to arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
    '1' to arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
    '2' to arrayOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
    '3' to arrayOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
    '4' to arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
    '5' to arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
    '6' to arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
    '7' to arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
    '8' to arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
    '9' to arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
    ':' to arrayOf("0", "1", "0", "0", "0", "1", "0")
)

@Composable
fun DotMatrixText(text: String, dot: Dp, on: Color, off: Color, modifier: Modifier = Modifier) {
    val cols = text.sumOf { (DotFont[it]?.get(0)?.length ?: 3) + 1 } - 1
    Canvas(modifier.size(width = dot * cols, height = dot * 7)) {
        val d = dot.toPx()
        var x = 0
        for (ch in text) {
            val g = DotFont[ch] ?: arrayOf("000", "000", "000", "000", "000", "000", "000")
            for (r in 0 until 7) for (c in g[r].indices) {
                drawCircle(if (g[r][c] == '1') on else off, radius = d * 0.38f, center = Offset((x + c) * d + d / 2, r * d + d / 2))
            }
            x += g[0].length + 1
        }
    }
}

@Composable
internal fun rememberClockText(): String {
    val v by produceState(initialValue = clockNow()) {
        while (true) {
            val c = Calendar.getInstance()
            delay((60 - c.get(Calendar.SECOND)) * 1000L + 50L)
            value = clockNow()
        }
    }
    return v
}

private fun clockNow(): String {
    val c = Calendar.getInstance()
    return "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

@Composable
private fun NothingHero(fx: Boolean, sprite: @Composable () -> Unit) {
    val blink = rememberPulse(fx, 700, 0.15f, 1f)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DotMatrixText(rememberClockText(), 6.dp, Color.White, Color(0xFF1C1C1C))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(8.dp).graphicsLayer { alpha = blink() }.clip(CircleShape).background(Color(0xFFD71921)))
        }
        Spacer(Modifier.height(6.dp))
        Box(contentAlignment = Alignment.Center, modifier = Modifier.height(190.dp)) {
            Canvas(Modifier.size(180.dp)) {
                // dotted halo
                val step = 9.dp.toPx()
                val r0 = size.minDimension / 2
                var y = step / 2
                while (y < size.height) {
                    var x = step / 2
                    while (x < size.width) {
                        val d = kotlin.math.hypot(x - r0, y - r0)
                        if (d < r0) drawCircle(Color.White.copy(alpha = 0.10f * (1f - d / r0)), radius = 1.4.dp.toPx(), center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            sprite()
        }
    }
}

@Composable
private fun ArcadeHero(fx: Boolean, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val p = DexSkin.ARCADE.palette
    val twinkle = rememberPulse(fx, 900, 0.2f, 1f)
    Box(
        modifier = Modifier.fillMaxWidth().height(232.dp).pixelBox(Color(0xFF2B2A6B)).padding(3.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val groundTop = size.height * 0.72f
            drawRect(Brush.verticalGradient(listOf(Color(0xFF2B2A6B), Color(0xFF4B3A8F)), endY = groundTop), size = Size(size.width, groundTop))
            val tile = 16.dp.toPx()
            var x = 0f
            var k = 0
            while (x < size.width) {
                drawRect(if (k % 2 == 0) Color(0xFF3DDC97) else Color(0xFF2FB67C), topLeft = Offset(x, groundTop), size = Size(tile, size.height - groundTop))
                x += tile; k++
            }
            drawRect(Color.Black, topLeft = Offset(0f, groundTop), size = Size(size.width, 4.dp.toPx()))
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = twinkle() }) {
            val s = 3.dp.toPx()
            listOf(0.12f to 0.15f, 0.72f to 0.10f, 0.86f to 0.40f, 0.30f to 0.48f, 0.55f to 0.22f).forEach { (fxp, fy) ->
                drawRect(Color.White, topLeft = Offset(size.width * fxp, size.height * fy), size = Size(s, s))
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)) { sprite() }
        Text(
            if (isFa) "میو! بازی کنیم؟" else "MEOW! PLAY?",
            color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).pixelBox(Color.White).padding(horizontal = 10.dp, vertical = 6.dp)
        )
        Text(
            "LV" + level.coerceIn(0, 99), color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).pixelBox(p.accent2).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun BrutalHero(fx: Boolean, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val wob = rememberPulse(fx, 1200, -3f, 3f)
    Box(
        modifier = Modifier.fillMaxWidth().padding(end = 5.dp, bottom = 5.dp).height(250.dp)
            .brutalBox(Color(0xFF4D7CFE), radius = 28.dp, offset = 6.dp).clip(RoundedCornerShape(28.dp))
    ) {
        Canvas(Modifier.size(200.dp).align(Alignment.BottomCenter).offset(y = 40.dp)) {
            drawCircle(Color(0xFFFFD23F))
            drawCircle(Ink, style = Stroke(3.dp.toPx()))
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) { sprite() }
        Text(
            if (isFa) "امروز چی کار کنیم رفیق؟" else "What are we doing today?",
            color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).graphicsLayer { rotationZ = wob() }
                .brutalBox(Color.White, radius = 14.dp, offset = 3.dp, stroke = 2.5.dp).padding(horizontal = 11.dp, vertical = 7.dp)
        )
        Text(
            (if (isFa) "انرژی ${DexBidi.num(energy, true)}٪ " else "Energy $energy% "),
            color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(14.dp).graphicsLayer { rotationZ = -7f }
                .brutalBox(Color(0xFFB8FF3C), radius = 10.dp, offset = 3.dp, stroke = 2.5.dp).padding(horizontal = 8.dp, vertical = 3.dp)
        )
        Text(
            "LV $level", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterEnd).padding(14.dp).graphicsLayer { rotationZ = 9f }
                .brutalBox(Color(0xFFFF5CA8), radius = 10.dp, offset = 3.dp, stroke = 2.5.dp).padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
internal fun HoloPanel(title: String, value: String, valueColor: Color, modifier: Modifier) {
    val p = DexSkin.HOLO.palette
    Column(
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF020617).copy(alpha = 0.6f))
            .border(1.dp, p.primaryBright.copy(alpha = 0.28f), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(title, color = p.primaryBright.copy(alpha = 0.7f), fontSize = 9.sp)
        Text(value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HoloHero(
    fx: Boolean, live: Boolean, liveState: LiveState, mood: String, energy: Int, isFa: Boolean, focusActive: Boolean,
    sprite: @Composable () -> Unit
) {
    val p = DexSkin.HOLO.palette
    val r1 = rememberSpin(fx, if (live) 5000 else 14000)
    val r2 = rememberSpin(fx, 30000, reverse = true)
    val r3 = rememberSpin(fx, if (live) 1600 else 5000)
    HeroBox(height = 270.dp) {
        Canvas(Modifier.size(250.dp).graphicsLayer { rotationZ = r1() }) {
            drawCircle(p.primaryBright.copy(alpha = 0.18f), style = Stroke(1.dp.toPx()))
            drawArc(p.primaryBright, -60f, 70f, false, style = Stroke(1.6.dp.toPx()))
            drawArc(p.primaryBright, 120f, 70f, false, style = Stroke(1.6.dp.toPx()))
        }
        Canvas(Modifier.size(220.dp).graphicsLayer { rotationZ = r2() }) {
            val n = 48
            for (i in 0 until n) {
                rotate(i * 360f / n) {
                    drawCircle(p.accent.copy(alpha = 0.45f), radius = 2.6.dp.toPx(), center = Offset(size.width / 2, 4.dp.toPx()))
                }
            }
        }
        Canvas(Modifier.size(186.dp).graphicsLayer { rotationZ = r3() }) {
            drawArc(p.accent2, 200f, 60f, false, style = Stroke(2.dp.toPx()))
            drawArc(p.accent2.copy(alpha = 0.5f), 20f, 60f, false, style = Stroke(2.dp.toPx()))
        }
        Canvas(Modifier.size(168.dp)) {
            drawCircle(Brush.radialGradient(listOf(p.primaryBright.copy(alpha = 0.20f), Color.Transparent)))
        }
        sprite()
        val stateLabel = when (liveState) {
            LiveState.LISTENING -> if (isFa) "گوش می‌دم" else "Listening"
            LiveState.THINKING -> if (isFa) "پردازش" else "Thinking"
            LiveState.SPEAKING -> if (isFa) "صحبت" else "Speaking"
            LiveState.CONNECTING -> if (isFa) "اتصال" else "Linking"
            else -> if (isFa) "آماده" else "Ready"
        }
        HoloPanel(if (isFa) "وضعیت" else "STATUS", stateLabel, p.text, Modifier.align(Alignment.TopEnd).padding(end = 6.dp, top = 4.dp))
        HoloPanel(if (isFa) "انرژی" else "ENERGY", if (isFa) DexBidi.num(energy, true) + "٪" else "$energy%", p.text, Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 4.dp))
        HoloPanel(if (isFa) "حال" else "MOOD", mood, p.text, Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 4.dp))
        HoloPanel(
            if (isFa) "تمرکز" else "FOCUS", if (focusActive) (if (isFa) "فعال" else "ON") else (if (isFa) "خاموش" else "OFF"),
            p.accent2, Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 4.dp)
        )
    }
}

@Composable
private fun SynthHero(fx: Boolean, sprite: @Composable () -> Unit) {
    val glow = rememberPulse(fx, 2400, 0.55f, 1f)
    HeroBox(height = 250.dp) {
        Canvas(Modifier.size(230.dp).graphicsLayer { alpha = glow() }) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFFF472B6).copy(alpha = 0.45f), Color.Transparent)))
        }
        Canvas(Modifier.size(176.dp)) {
            drawCircle(Brush.verticalGradient(listOf(Color(0xFFFDE047), Color(0xFFFB923C), Color(0xFFDB2777))))
            // sun stripes
            val bg = Color(0xFF14061F)
            var y = size.height * 0.55f
            var h = 3.dp.toPx()
            while (y < size.height) {
                drawRect(bg, topLeft = Offset(0f, y), size = Size(size.width, h))
                y += h + 7.dp.toPx()
                h += 1.2.dp.toPx()
            }
        }
        Box(Modifier.padding(top = 30.dp)) { sprite() }
    }
}

@Composable
private fun MatrixHero(fx: Boolean, mood: String, energy: Int, level: Int, isFa: Boolean, sprite: @Composable () -> Unit) {
    val p = DexSkin.MATRIX.palette
    val cursor = rememberPulse(fx, 500, 0f, 1f)
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.72f))
            .border(1.dp, p.primaryBright.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(p.primary.copy(alpha = 0.22f)).padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            listOf(Color(0xFFEF4444), Color(0xFFF59E0B), p.primaryBright).forEach {
                Box(Modifier.size(8.dp).clip(CircleShape).background(it)); Spacer(Modifier.width(5.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("root@purrsi:~$ ./companion", color = p.primaryGlow, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
            Box(Modifier.size(width = 7.dp, height = 12.dp).graphicsLayer { alpha = if (cursor() > 0.5f) 1f else 0f }.background(p.primaryGlow))
        }
        Box(Modifier.fillMaxWidth().height(206.dp), contentAlignment = Alignment.Center) {
            sprite()
            Column(Modifier.align(Alignment.TopStart).padding(10.dp)) {
                Text("> mood: " + mood, color = p.primaryBright, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Text("> energy: $energy%", color = p.primaryBright, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Text("> level: $level", color = p.primaryBright, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun SakuraHero(fx: Boolean, sprite: @Composable () -> Unit) {
    val sway = rememberPulse(fx, 3000, -4f, 4f)
    HeroBox(height = 250.dp) {
        Canvas(Modifier.size(210.dp)) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFBCFE8).copy(alpha = 0.35f), Color.Transparent)))
            drawCircle(Color(0xFFFCE7F3).copy(alpha = 0.90f), radius = size.minDimension * 0.33f)
            drawCircle(Color(0xFFF9A8D4).copy(alpha = 0.35f), radius = size.minDimension * 0.07f, center = Offset(size.width * 0.40f, size.height * 0.40f))
            drawCircle(Color(0xFFF9A8D4).copy(alpha = 0.25f), radius = size.minDimension * 0.045f, center = Offset(size.width * 0.60f, size.height * 0.57f))
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = sway() }) {
            // a blossom branch across the top
            val path = Path().apply {
                moveTo(size.width * 0.02f, size.height * 0.10f)
                cubicTo(size.width * 0.30f, size.height * 0.02f, size.width * 0.55f, size.height * 0.20f, size.width * 0.85f, size.height * 0.08f)
            }
            drawPath(path, Color(0xFF3B1D2E), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            listOf(0.15f to 0.08f, 0.32f to 0.06f, 0.50f to 0.12f, 0.68f to 0.12f, 0.80f to 0.07f).forEach { (x, y) ->
                drawCircle(Color(0xFFF472B6), radius = 6.dp.toPx(), center = Offset(size.width * x, size.height * y))
                drawCircle(Color(0xFFFBCFE8), radius = 2.5.dp.toPx(), center = Offset(size.width * x, size.height * y))
            }
        }
        Box(Modifier.padding(top = 26.dp)) { sprite() }
    }
}

// ------------------------------------------------------------------------------------------------
// Quick tile & dock
// ------------------------------------------------------------------------------------------------
@Composable
fun DexSkinTile(
    skin: DexSkin,
    index: Int,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    // At enlarged accessibility text sizes, a four-column horizontal tile clips both labels and icons.
    // The caller switches to two columns; stack each tile's icon and label so the full label remains readable.
    val tall = skin == DexSkin.CYBER || skin == DexSkin.GLASS || skin == DexSkin.HOLO || skin == DexSkin.SYNTHWAVE || skin == DexSkin.SAKURA ||
        LocalDensity.current.fontScale >= 1.3f
    val fg = skinContent(skin, SkinRole.TILE, active)
    val tint = skinIconTint(skin, index, active)
    val tileHeight = when (skin) {
        DexSkin.ARCADE, DexSkin.BRUTAL -> 64.dp
        DexSkin.MATRIX -> 52.dp
        DexSkin.NOTHING -> 58.dp
        DexSkin.GLASS, DexSkin.HOLO -> 80.dp
        DexSkin.CYBER -> 74.dp
        else -> if (skin.palette.isLight) 68.dp else 72.dp
    }
    if (tall) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            // 1.8.1: tile height and corner treatment are the theme's, not one shared number. A pixel
            // theme gets a short hard box, a glass theme a taller pill; a 74dp block on every theme was
            // most of the reason thirteen themes still felt like one app with thirteen palettes.
            modifier = modifier.height(tileHeight).skinSurface(skin, SkinRole.TILE, active)
                .dexPress(accent = skin.palette.accent, role = Role.Button, onClick = onClick).padding(6.dp)
        ) {
            icon(tint)
            Spacer(Modifier.height(6.dp))
            Text(label, color = fg, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        // Row-style tiles also follow the theme: short and hard for the pixel themes, roomier for the
        // light ones where a 48dp row read as an afterthought.
        val h = when (skin) {
            DexSkin.ARCADE -> 56.dp
            DexSkin.BRUTAL -> 62.dp
            DexSkin.MATRIX -> 46.dp
            else -> if (skin.palette.isLight) 56.dp else 50.dp
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = modifier.height(h).skinSurface(skin, SkinRole.TILE, active)
                .dexPress(accent = skin.palette.accent, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp)
        ) {
            icon(tint)
            Spacer(Modifier.width(8.dp))
            Text(
                label, color = fg, fontSize = if (skin == DexSkin.BRUTAL) 14.sp else 12.5.sp,
                fontWeight = if (skin == DexSkin.BRUTAL || skin == DexSkin.ARCADE) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Two-column grid for skins whose tiles are wide rows, otherwise a single row of four. */
fun skinTilesInGrid(skin: DexSkin): Boolean =
    skin == DexSkin.NOTHING || skin == DexSkin.ARCADE || skin == DexSkin.BRUTAL || skin == DexSkin.MATRIX

@Composable
fun DexSkinTileRow(skin: DexSkin, content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(if (skin == DexSkin.BRUTAL) 12.dp else 8.dp), modifier = Modifier.fillMaxWidth(), content = content)
}

