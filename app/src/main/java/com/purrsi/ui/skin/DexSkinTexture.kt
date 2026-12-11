package com.purrsi.ui.skin

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/**
 * Purrsi 1.5: surface textures.
 *
 * Before this, a theme only changed three things: the backdrop, the home hero and the palette. Every card,
 * chip, field and sheet is painted from DexSurface / DexCard, so the workspace, settings, studio and theme
 * screens looked identical in all 13 skins apart from colour.
 *
 * [skinTexture] paints a skin's own texture *inside* a tinted surface, sampled from that skin's palette, at a
 * low enough alpha that text contrast is unaffected. It is static (no animation) so it costs nothing per frame
 * and stays compatible with the idle-calm and power-save rules in DexSkinState.
 *
 * The texture is a no-op for FLAT, for the calm/power-save state, and when effects are disabled by the user.
 */
fun Modifier.skinTexture(skin: DexSkin = DexSkinState.skin, alphaScale: Float = 1f): Modifier =
    this.drawWithCache {
        val texture = skin.surfaceTexture
        if (texture == SkinSurface.FLAT || alphaScale <= 0f) return@drawWithCache onDrawBehind { }
        val p = skin.palette
        // Light themes need their texture drawn in ink, dark themes in their accent.
        val ink = if (p.isLight) p.text else p.accent
        val a = (if (p.isLight) 0.55f else 0.62f) * alphaScale.coerceIn(0f, 1f)
        onDrawBehind { drawSurfaceTexture(texture, ink, dimensions = this@drawWithCache.size, a) }
    }

/** The raw drawing, exposed so previews and the theme picker can reuse it. */
fun DrawScope.drawSurfaceTexture(texture: SkinSurface, ink: Color, dimensions: Size = size, strength: Float = 0.6f) {
    when (texture) {
        SkinSurface.FLAT -> Unit

        SkinSurface.DOTS -> {
            val step = 11f * density
            val r = 0.9f * density
            var y = step / 2
            while (y < dimensions.height) {
                var x = step / 2
                while (x < dimensions.width) {
                    drawCircle(ink.copy(alpha = 0.055f * strength), r, Offset(x, y))
                    x += step
                }
                y += step
            }
        }

        SkinSurface.GRID -> {
            val step = 18f * density
            var x = 0f
            while (x < dimensions.width) {
                drawLine(ink.copy(alpha = 0.045f * strength), Offset(x, 0f), Offset(x, dimensions.height), 1f)
                x += step
            }
            var y = 0f
            while (y < dimensions.height) {
                drawLine(ink.copy(alpha = 0.045f * strength), Offset(0f, y), Offset(dimensions.width, y), 1f)
                y += step
            }
        }

        SkinSurface.SCANLINES -> {
            val step = 3f * density
            var y = 0f
            while (y < dimensions.height) {
                drawRect(ink.copy(alpha = 0.035f * strength), Offset(0f, y), Size(dimensions.width, 1f * density))
                y += step
            }
        }

        SkinSurface.SHEEN -> drawRect(
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.Transparent,
                    0.45f to ink.copy(alpha = 0.05f * strength),
                    0.55f to ink.copy(alpha = 0.08f * strength),
                    1.00f to Color.Transparent
                ),
                start = Offset(0f, 0f),
                end = Offset(dimensions.width, dimensions.height)
            )
        )

        SkinSurface.HAIRLINE -> {
            drawLine(
                ink.copy(alpha = 0.16f * strength),
                Offset(0f, 0.5f * density),
                Offset(dimensions.width, 0.5f * density),
                strokeWidth = 1f * density
            )
        }

        SkinSurface.STRIPES -> {
            val step = 10f * density
            var x = -dimensions.height
            while (x < dimensions.width) {
                drawLine(
                    ink.copy(alpha = 0.04f * strength),
                    Offset(x, 0f),
                    Offset(x + dimensions.height, dimensions.height),
                    strokeWidth = 4f * density
                )
                x += step
            }
        }
    }
}
