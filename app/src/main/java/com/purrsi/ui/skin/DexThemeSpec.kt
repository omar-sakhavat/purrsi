package com.purrsi.ui.skin

import androidx.compose.ui.graphics.Color

/**
 * Purrsi 1.5: the contract every theme has to satisfy.
 *
 * Today a theme is a [DexPalette] plus a pile of `when (skin)` branches scattered across the backdrop, hero,
 * header, surface and island code. That works, but it means nothing in the codebase states what a theme *is*,
 * so a new theme can be added that silently misses a screen.
 *
 * [ThemeSpec] makes the contract explicit: every skin answers the same eight questions, and
 * [themeSpecFor] is an exhaustive `when`, so adding a skin to [DexSkin] fails to compile until it has been
 * described. The theme picker, the audit and the screenshot matrix all read from here.
 */
data class ThemeSpec(
    /** Short Persian display name shown in the picker. */
    val nameFa: String,
    /** Short English display name shown in the picker. */
    val nameEn: String,
    /** The one-line promise the theme makes. */
    val promiseFa: String,
    /** Surface family: how cards, chips, fields and sheets of this theme are shaped. */
    val shape: ThemeShape,
    /** The texture painted inside tinted surfaces. */
    val surface: SkinSurface,
    /** The texture painted inside the Dynamic Island. */
    val island: IslandTexture,
    /** Dynamic Island silhouette. */
    val islandShape: IslandShapeStyle,
    /** How the island outline is painted. */
    val islandBorder: IslandBorderStyle,
    /** Whether the theme paints in a monospace face (terminal / HUD themes). */
    val mono: Boolean,
    /** Whether this is a light theme — drives contrast decisions and the island's inverted body. */
    val light: Boolean = false
)

/** Surface geometry families. Colours differ per theme; these describe the form language. */
enum class ThemeShape {
    /** Generous rounding, soft and ambient. */
    ROUND,

    /** Very large rounding — floating glass. */
    PILL,

    /** Cut corners, technical / military HUD. */
    CUT,

    /** Hard pixel steps. */
    PIXEL,

    /** Thick outlines and hard shadows, no blur. */
    HARD,

    /** Tight radii, thin strokes, restrained. */
    TIGHT
}

/**
 * The explicit description of every theme. Exhaustive on purpose: adding a skin to [DexSkin]
 * breaks compilation here until the theme is actually designed.
 */
fun themeSpecFor(skin: DexSkin): ThemeSpec = when (skin) {
    DexSkin.CLASSIC -> ThemeSpec(
        "شفق بنفش", "Violet Aurora",
        "ستاره و مدار؛ آرام و همیشه زنده",
        ThemeShape.ROUND, SkinSurface.FLAT, IslandTexture.AURA,
        IslandShapeStyle.ROUND, IslandBorderStyle.ACCENT, mono = false
    )
    DexSkin.CYBER -> ThemeSpec(
        "شهر شب", "Night City HUD",
        "گوشهٔ بریده، اسکن‌لاین و گلیچ",
        ThemeShape.CUT, SkinSurface.SCANLINES, IslandTexture.SCANLINES,
        IslandShapeStyle.CUT, IslandBorderStyle.SOLID, mono = true
    )
    DexSkin.GLASS -> ThemeSpec(
        "شیشهٔ مایع", "Liquid Glass",
        "لایه‌های شیشه‌ای شناور با لبهٔ رنگین‌کمانی",
        ThemeShape.PILL, SkinSurface.SHEEN, IslandTexture.SHEEN,
        IslandShapeStyle.ROUND, IslandBorderStyle.RAINBOW, mono = false
    )
    DexSkin.NOTHING -> ThemeSpec(
        "ماتریس نقطه", "Dot Matrix",
        "سیاه، سفید و یک نقطهٔ قرمز",
        ThemeShape.ROUND, SkinSurface.DOTS, IslandTexture.DOTS,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = true
    )
    DexSkin.ARCADE -> ThemeSpec(
        "آرکید ۸-بیتی", "8-bit Quest",
        "نوار جان، XP و Press Start",
        ThemeShape.PIXEL, SkinSurface.DOTS, IslandTexture.STRIPES,
        IslandShapeStyle.PIXEL, IslandBorderStyle.SOLID, mono = true
    )
    DexSkin.BRUTAL -> ThemeSpec(
        "پاپ بروتال", "Neo-Brutal Pop",
        "حاشیهٔ کلفت، سایهٔ سخت، رنگ شاد",
        ThemeShape.HARD, SkinSurface.FLAT, IslandTexture.NONE,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = false, light = true
    )
    DexSkin.HOLO -> ThemeSpec(
        "هولوگرام", "Holo Deck",
        "حلقه‌های چرخان و رتیکل هدف‌گیری",
        ThemeShape.TIGHT, SkinSurface.GRID, IslandTexture.GRID,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = false
    )
    DexSkin.SYNTHWAVE -> ThemeSpec(
        "غروب نئون", "Neon Sunset 86",
        "خورشید راه‌راه و شبکهٔ بی‌انتها",
        ThemeShape.ROUND, SkinSurface.SCANLINES, IslandTexture.SCANLINES,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = false
    )
    DexSkin.MATRIX -> ThemeSpec(
        "ترمینال", "Matrix Terminal",
        "باران کد سبز و prompt ترمینال",
        ThemeShape.TIGHT, SkinSurface.GRID, IslandTexture.SCANLINES,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = true
    )
    DexSkin.SAKURA -> ThemeSpec(
        "ساکورای شب", "Sakura Night",
        "گلبرگ‌های شناور زیر ماه",
        ThemeShape.PILL, SkinSurface.SHEEN, IslandTexture.AURA,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = false
    )
    DexSkin.EMBER -> ThemeSpec(
        "اخگر", "Ember Forge",
        "ذغال گرم و جرقه‌های بالارونده",
        ThemeShape.ROUND, SkinSurface.SHEEN, IslandTexture.AURA,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = false
    )
    DexSkin.OCEAN -> ThemeSpec(
        "اقیانوس", "Deep Sea",
        "لایه‌های موج و نور پخش‌شده در آب",
        ThemeShape.PILL, SkinSurface.GRID, IslandTexture.GRID,
        IslandShapeStyle.ROUND, IslandBorderStyle.SOLID, mono = false
    )
    DexSkin.GOLD -> ThemeSpec(
        "لوکس طلایی", "Gold Luxe",
        "طلای نازک روی سیاه، بدون شلوغی",
        ThemeShape.TIGHT, SkinSurface.HAIRLINE, IslandTexture.HAIRLINE,
        IslandShapeStyle.ROUND, IslandBorderStyle.GOLD, mono = false
    )
}

/** Every theme, described. */
val allThemeSpecs: List<Pair<DexSkin, ThemeSpec>> get() = DexSkin.entries.map { it to themeSpecFor(it) }

/**
 * A theme only *feels* real if its own surfaces show it. These two are the cases where the description and the
 * drawing code disagreed and the screens stayed generic.
 */
val ThemeSpec.paintsItsOwnSurfaces: Boolean
    get() = surface != SkinSurface.FLAT

/**
 * Purrsi 1.5 contrast audit.
 *
 * The picker must never be able to show a theme whose body text is unreadable. Rather than eyeball 13 palettes
 * by hand, [contrastProblems] checks every palette against WCAG AA for the three text roles the app actually
 * uses and reports the ones that fail. It is a pure function, so it is unit-testable and runs in CI.
 */
data class ContrastIssue(val skin: DexSkin, val pair: String, val ratio: Float)

const val WCAG_AA_NORMAL = 4.5f
const val WCAG_AA_LARGE = 3.0f

fun contrastProblems(threshold: Float = WCAG_AA_NORMAL): List<ContrastIssue> {
    val out = mutableListOf<ContrastIssue>()
    for (skin in DexSkin.entries) {
        val p = skin.palette
        fun check(label: String, fg: Color, bg: Color, min: Float) {
            val r = contrastRatio(fg, bg)
            if (r < min) out += ContrastIssue(skin, label, r)
        }
        // body text on the page background and on a card
        check("text/bg", p.text, p.bg, threshold)
        check("text/card", p.text, p.card, threshold)
        check("text/surface", p.text, p.surface, threshold)
        // muted text is used for secondary labels — large-text threshold is the honest bar
        check("muted/card", p.muted, p.card, WCAG_AA_LARGE)
        // the island text sits on the island body
        val islandBody = if (p.isLight) Color(0xFF111111) else p.bg
        val islandText = if (themeSpecFor(skin).light) Color(0xFFFFF9EE) else p.text
        check("islandText/islandBody", islandText, islandBody, threshold)
    }
    return out
}

/** WCAG 2.1 relative luminance contrast ratio, 1..21. */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.relativeLuminance()
    val lb = b.relativeLuminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun Color.relativeLuminance(): Float {
    fun channel(c: Float): Float = if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).let { it * it * 2.4f }
    return 0.2126f * channel(red) + 0.7152f * channel(green) + 0.0722f * channel(blue)
}
