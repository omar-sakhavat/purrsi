package com.purrsi.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.purrsi.R
import kotlinx.coroutines.launch

/**
 * Pure Compose Canvas Press Indication (v9.3.0 Android 11 Crash Shield).
 *
 * Replaces Material3's `RippleHostView` + `RenderNodeAnimator`, which crashes Android 11 (`SDK 30`,
 * e.g. Samsung Galaxy A80) with `IllegalStateException: Cannot start this animator on a detached view!`
 * whenever a click synchronously swaps a Compose subtree or detaches an overlay `ComposeView`.
 * Draws directly onto the Compose Canvas with zero Android View/RenderNode allocations.
 */
private data object DexCanvasPressIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return DexCanvasPressNode(interactionSource)
    }
}

private class DexCanvasPressNode(
    private val interactionSource: InteractionSource
) : Modifier.Node(), DrawModifierNode {
    private var isPressed = false

    override fun onAttach() {
        coroutineScope.launch {
            var pressCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        pressCount = (pressCount - 1).coerceAtLeast(0)
                    }
                }
                val nowPressed = pressCount > 0
                if (isPressed != nowPressed) {
                    isPressed = nowPressed
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (isPressed) {
            drawRect(color = Color.White.copy(alpha = 0.11f), size = size)
        }
    }
}

/**
 * Bundled authentic Vazirmatn Persian UI Font Family + Zero-Clipping Material3 Theme (v9.0).
 * Eliminates ugly fallback system Arabic Naskh rendering and vertical pill clipping on Persian text.
 */
val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_regular, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold)
)

fun dexFontFamily(isFa: Boolean): FontFamily =
    if (isFa) VazirmatnFontFamily else FontFamily.SansSerif

private val CleanPlatformTextStyle = PlatformTextStyle(includeFontPadding = false)
private val CleanLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

fun buildDexTypography(isFa: Boolean): Typography {
    val family = dexFontFamily(isFa)
    fun s(sizeSp: Int, lineSp: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = sizeSp.sp,
        lineHeight = lineSp.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle
    )
    return Typography(
        displayLarge = s(28, 36, FontWeight.Bold),
        displayMedium = s(24, 32, FontWeight.Bold),
        displaySmall = s(20, 28, FontWeight.Bold),
        headlineLarge = s(20, 28, FontWeight.Bold),
        headlineMedium = s(18, 25, FontWeight.Bold),
        headlineSmall = s(16, 23, FontWeight.SemiBold),
        titleLarge = s(17, 24, FontWeight.Bold),
        titleMedium = s(14, 21, FontWeight.SemiBold),
        titleSmall = s(12, 18, FontWeight.SemiBold),
        bodyLarge = s(14, 22, FontWeight.Normal),
        bodyMedium = s(13, 20, FontWeight.Normal),
        bodySmall = s(11, 17, FontWeight.Normal),
        labelLarge = s(12, 17, FontWeight.SemiBold),
        labelMedium = s(11, 16, FontWeight.Medium),
        labelSmall = s(10, 14, FontWeight.Medium)
    )
}

private fun dexColorScheme(skin: com.purrsi.ui.skin.DexSkin): androidx.compose.material3.ColorScheme {
    val p = skin.palette
    return if (p.isLight) {
        androidx.compose.material3.lightColorScheme(
            primary = p.primary, secondary = p.accent, background = p.bg, surface = p.surface,
            onPrimary = Color.White, onBackground = p.text, onSurface = p.text
        )
    } else {
        darkColorScheme(
            primary = p.primary, secondary = p.accent, background = p.bg, surface = p.surface,
            onPrimary = Color.White, onBackground = p.text, onSurface = p.text
        )
    }
}

@Composable
fun DexTheme(
    isFa: Boolean,
    applyLayoutDirection: Boolean = true,
    content: @Composable () -> Unit
) {
    val typography = remember(isFa) { buildDexTypography(isFa) }
    val skin = com.purrsi.ui.skin.DexSkinState.skin
    val DexDarkColorScheme = remember(skin) { dexColorScheme(skin) }
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    // Respect Android's accessibility text size. The previous near-1.0 clamp made the app ignore
    // system font scaling; cap only at an extreme value that still fits the island's measured layout.
    val safeDensity = remember(baseDensity.density, baseDensity.fontScale) {
        androidx.compose.ui.unit.Density(
            density = baseDensity.density,
            fontScale = baseDensity.fontScale.coerceIn(0.85f, 1.6f)
        )
    }
    if (applyLayoutDirection) {
        val dir = if (isFa) LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(
            LocalLayoutDirection provides dir,
            androidx.compose.ui.platform.LocalDensity provides safeDensity
        ) {
            MaterialTheme(
                colorScheme = DexDarkColorScheme,
                typography = typography
            ) {
                CompositionLocalProvider(LocalIndication provides DexCanvasPressIndication) {
                    // v13.7: rebuild UI-local caches (remembered brushes etc.) when the skin changes
                    androidx.compose.runtime.key(skin) { content() }
                }
            }
        }
    } else {
        CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides safeDensity
        ) {
            MaterialTheme(
                colorScheme = DexDarkColorScheme,
                typography = typography
            ) {
                CompositionLocalProvider(LocalIndication provides DexCanvasPressIndication) {
                    // v13.7: rebuild UI-local caches (remembered brushes etc.) when the skin changes
                    androidx.compose.runtime.key(skin) { content() }
                }
            }
        }
    }
}

/**
 * Bidirectional (BiDi) & Persian Numeral Utilities so mixed Persian + English strings
 * never scramble parentheses, dots, model versions, or timers!
 */
object DexBidi {
    private const val LRI = '\u2066'
    private const val PDI = '\u2069'

    /** Isolates an English/Latin token (like AIzaSy..., VPN, v9.0, 05:00) inside an RTL Persian sentence. */
    fun ltr(token: String): String = "$LRI$token$PDI"

    /** Converts ASCII digits 0-9 into crisp Persian digits ۰-۹ when [isFa] is true. */
    fun num(value: Int, isFa: Boolean): String = if (isFa) toPersianDigits(value.toString()) else value.toString()

    fun clock(mins: Int, secs: Int, isFa: Boolean): String {
        val raw = "%02d:%02d".format(mins.coerceAtLeast(0), secs.coerceIn(0, 59))
        return if (isFa) ltr(toPersianDigits(raw)) else raw
    }

    fun toPersianDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '0'..'9') {
                sb.append(('۰'.code + (ch.code - '0'.code)).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** v14.3.6: Persian / Arabic-Indic digits → ASCII (for parsing). */
    fun toLatinDigits(input: String): String = buildString(input.length) {
        for (ch in input) append(
            when (ch) {
                in '۰'..'۹' -> '0' + (ch - '۰')
                in '٠'..'٩' -> '0' + (ch - '٠')
                else -> ch
            }
        )
    }
}
