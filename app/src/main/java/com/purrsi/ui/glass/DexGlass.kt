package com.purrsi.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary

/**
 * Fluid Glass UI System — v13.0.0
 *
 * Layered translucent surfaces with depth, subtle borders, and smooth gradients.
 * Each glass surface reads as a floating layer over the dark base, giving the
 * interface a calm, premium, uncluttered feel.
 */

// ── Color Palette ─────────────────────────────────────────────────────────────

/** Deep base black with a hint of blue-purple warmth. */
val GlassBase = Color(0xFF0A0A0F)

/** Primary glass fill — dark translucent with purple tint. */
val GlassFill: Color get() = com.purrsi.ui.skin.DexSkinState.let { st ->
    when {
        st.palette.isLight -> Color.White.copy(alpha = 0.88f)
        st.skin == com.purrsi.ui.skin.DexSkin.CLASSIC -> Color(0xFF1A1A2E).copy(alpha = 0.55f)
        else -> st.palette.card.copy(alpha = 0.62f)
    }
}

/** Elevated glass fill — slightly lighter, used for prominent cards. */
val GlassFillElevated: Color get() = com.purrsi.ui.skin.DexSkinState.let { st ->
    when {
        st.palette.isLight -> Color.White
        st.skin == com.purrsi.ui.skin.DexSkin.CLASSIC -> Color(0xFF1E1F35).copy(alpha = 0.68f)
        else -> st.palette.surface.copy(alpha = 0.78f)
    }
}

/** Subtle glass highlight at the top edge. */
val GlassHighlight = Color(0x55FFFFFF)

/** Bottom shadow edge for depth. */
val GlassShadowEdge = Color(0x33000000)

/** Accent glow color for interactive elements. */
val GlassAccentGlow: Color get() = DexPurpleBright.copy(alpha = 0.18f)

/** Muted text on glass. */
val GlassTextMuted: Color get() = DexTextMuted.copy(alpha = 0.85f)

/** Primary text on glass. */
val GlassTextPrimary: Color get() = DexTextPrimary

// ── Core Glass Surface ────────────────────────────────────────────────────────

/**
 * The fundamental Fluid Glass surface.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    elevation: Dp = 1.dp,
    accentGlow: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (elevation > 1.dp) GlassFillElevated else GlassFill, shape)
            .glassBorder(shape, elevation, accentGlow)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.TopStart
        ) {
            content()
        }
    }
}

/**
 * A compact, pill-shaped glass chip for quick actions and tags.
 */
@Composable
fun GlassChip(
    text: String,
    modifier: Modifier = Modifier,
    isFa: Boolean = false,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) GlassFillElevated else GlassFill, shape)
            .glassBorder(shape, if (selected) 2.dp else 0.5.dp, selected)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                } else Modifier
            )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) DexPurpleBright else GlassTextMuted,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

/**
 * A floating glass card — used for primary content panels.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable () -> Unit
) {
    GlassSurface(
        modifier = modifier,
        shape = shape,
        elevation = 2.dp,
        accentGlow = false,
        contentPadding = contentPadding,
        content = content
    )
}

/**
 * A circular glass button — ideal for primary actions and floating pills.
 */
@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    icon: @Composable () -> Unit,
    accentGlow: Boolean = true
) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(GlassFillElevated, shape)
            .glassBorder(shape, 2.5.dp, accentGlow)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            icon()
        }
    }
}

// ── Internal Draw Helpers ─────────────────────────────────────────────────────

private fun Modifier.glassBorder(
    shape: androidx.compose.foundation.shape.RoundedCornerShape,
    elevation: Dp,
    accentGlow: Boolean
): Modifier = this.then(
    if (accentGlow) {
        Modifier.border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(GlassHighlight, DexPurple.copy(alpha = 0.15f), GlassShadowEdge)
            ),
            shape = shape
        )
    } else {
        Modifier.border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(GlassHighlight.copy(alpha = 0.4f), GlassShadowEdge)
            ),
            shape = shape
        )
    }
)

// ── Glass Gradient Background ──────────────────────────────────────────────────

/**
 * A soft ambient gradient used behind full-screen glass surfaces.
 */
@Composable
fun GlassAmbientBackground(
    modifier: Modifier = Modifier,
    isFa: Boolean = false
) {
    val gradient = Brush.radialGradient(
        colors = listOf(
            DexPurple.copy(alpha = 0.08f),
            Color.Transparent,
            Color(0xFF0A0A0F)
        ),
        center = Offset(if (isFa) 0.3f else 0.7f, 0.1f),
        radius = 800f
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(gradient)
    )
}

/**
 * A thin separator line rendered as a glass-style divider.
 */
@Composable
fun GlassDivider(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0x22FFFFFF))
    )
}
