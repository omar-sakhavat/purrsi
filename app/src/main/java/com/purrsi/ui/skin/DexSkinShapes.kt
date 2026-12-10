package com.purrsi.ui.skin

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * v13.7.1: the skin's "shape language" applied to every generic card / chip / field in the app
 * (chat, hub, settings, studio, clipboard, spotlight). Colours already follow DexSkinState.palette;
 * these make the geometry follow it too. CLASSIC returns exactly the old shapes.
 */

/** Skin-aware replacement for RoundedCornerShape(r). */
fun dexShape(r: Dp): Shape = when (DexSkinState.skin) {
    DexSkin.CLASSIC, DexSkin.SYNTHWAVE -> RoundedCornerShape(r)
    DexSkin.CYBER -> (r * 0.7f).coerceIn(4.dp, 14.dp).let { c -> CutCornerShape(topEnd = c, bottomStart = c) }
    DexSkin.GLASS -> RoundedCornerShape(r * 1.4f)
    DexSkin.NOTHING -> RoundedCornerShape(r * 1.35f)
    DexSkin.ARCADE -> CutCornerShape(3.dp)
    DexSkin.BRUTAL -> RoundedCornerShape(r.coerceAtLeast(10.dp))
    DexSkin.HOLO -> RoundedCornerShape(r.coerceAtMost(12.dp))
    DexSkin.MATRIX -> RoundedCornerShape(2.dp)
    DexSkin.SAKURA -> RoundedCornerShape(r * 1.5f)
    DexSkin.EMBER -> RoundedCornerShape(r * 1.2f)
    DexSkin.OCEAN -> RoundedCornerShape(r * 1.6f)
    DexSkin.GOLD -> RoundedCornerShape(r * 0.8f)
}

/** Skin-aware replacement for RoundedCornerShape(50) / percent pills. */
fun dexPill(): Shape = when (DexSkinState.skin) {
    DexSkin.CYBER -> CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp)
    DexSkin.ARCADE -> CutCornerShape(3.dp)
    DexSkin.MATRIX -> RoundedCornerShape(2.dp)
    DexSkin.HOLO -> RoundedCornerShape(10.dp)
    else -> RoundedCornerShape(50)
}

/** Skin-aware outline width for cards (Brutal/Arcade use thick ink lines). */
fun dexStroke(): Dp = when (DexSkinState.skin) {
    DexSkin.BRUTAL -> 2.5.dp
    DexSkin.ARCADE -> 2.dp
    DexSkin.CYBER, DexSkin.HOLO -> 1.2.dp
    else -> 1.dp
}

/** v13.7.1: chat bubble surface per skin (mockup language). */
fun androidx.compose.ui.Modifier.skinBubble(isUser: Boolean, isError: Boolean): androidx.compose.ui.Modifier {
    val skin = DexSkinState.skin
    val p = skin.palette
    val err = androidx.compose.ui.graphics.Color(0xFFEF4444)
    val r = 16.dp
    fun tail(user: Boolean): Shape =
        if (user) RoundedCornerShape(topStart = r, topEnd = r, bottomStart = r, bottomEnd = 4.dp)
        else RoundedCornerShape(topStart = r, topEnd = r, bottomStart = 4.dp, bottomEnd = r)
    return when (skin) {
        DexSkin.CYBER -> {
            val s = if (isUser) CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp) else CutCornerShape(topEnd = 12.dp, bottomStart = 12.dp)
            this.clip(s)
                .background(if (isUser) p.accent2 else p.card)
                .border(1.2.dp, if (isError) err else if (isUser) p.accent2 else p.accent, s)
        }
        DexSkin.GLASS -> if (isUser) this.clip(tail(true)).background(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF8B5CF6), androidx.compose.ui.graphics.Color(0xFFEC4899)))
        ) else this.glassBox(tail(false))
        DexSkin.NOTHING -> {
            val s = RoundedCornerShape(20.dp)
            if (isUser) this.clip(s).background(androidx.compose.ui.graphics.Color.White)
            else this.clip(s).background(androidx.compose.ui.graphics.Color.Black).border(1.dp, if (isError) p.accent2 else androidx.compose.ui.graphics.Color(0xFF3A3A3A), s)
        }
        DexSkin.ARCADE -> this.pixelBox(if (isError) androidx.compose.ui.graphics.Color(0xFF5A1630) else if (isUser) p.accent2 else androidx.compose.ui.graphics.Color(0xFF2B2A6B))
        DexSkin.BRUTAL -> this.padding(end = 4.dp, bottom = 4.dp)
            .brutalBox(if (isError) androidx.compose.ui.graphics.Color(0xFFFF8A8A) else if (isUser) androidx.compose.ui.graphics.Color(0xFFFF5CA8) else androidx.compose.ui.graphics.Color.White, radius = 16.dp, offset = 4.dp)
        DexSkin.HOLO -> {
            val s = RoundedCornerShape(12.dp)
            this.clip(s).background(p.primaryBright.copy(alpha = if (isUser) 0.20f else 0.05f))
                .border(1.dp, if (isError) err else p.primaryBright.copy(alpha = if (isUser) 0.9f else 0.4f), s)
        }
        DexSkin.MATRIX -> {
            val s = RoundedCornerShape(2.dp)
            this.clip(s).background(if (isUser) p.primary.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Black)
                .border(1.dp, if (isError) err else p.primaryBright.copy(alpha = 0.7f), s)
        }
        else -> {
            val s = tail(isUser)
            this.clip(s).background(if (isUser) p.primary else p.surface)
                .border(1.dp, if (isError) err else if (isUser) p.primaryBright else p.border, s)
        }
    }
}

fun skinBubbleText(isUser: Boolean): androidx.compose.ui.graphics.Color {
    val skin = DexSkinState.skin
    val p = skin.palette
    return when (skin) {
        DexSkin.CYBER, DexSkin.NOTHING, DexSkin.ARCADE -> if (isUser) androidx.compose.ui.graphics.Color.Black else p.text
        DexSkin.BRUTAL -> Ink
        DexSkin.MATRIX -> p.primaryGlow
        DexSkin.GLASS, DexSkin.SYNTHWAVE, DexSkin.SAKURA -> if (isUser) androidx.compose.ui.graphics.Color.White else p.text
        else -> if (isUser && p.isLight) androidx.compose.ui.graphics.Color.White else p.text
    }
}
