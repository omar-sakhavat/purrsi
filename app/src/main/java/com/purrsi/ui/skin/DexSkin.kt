package com.purrsi.ui.skin

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.purrsi.data.PurrsiPreferences

/**
 * v13.7 "Purrsi Skins": whole-app themes.
 *
 * Every screen already paints itself with the shared Dex* colour tokens (DexBgBlack, DexSurface, DexPurple…),
 * which are now getters over [DexSkinState]. Switching a skin re-colours chat, workspace and settings
 * instantly, while the home stage, dock and backdrop get a hand-built look per skin (see DexSkinStage.kt).
 */
data class DexPalette(
    val bg: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val grid: Color,
    /** Filled buttons; white text must stay readable on it. */
    val primary: Color,
    val primaryBright: Color,
    val primaryGlow: Color,
    /** Secondary accent (was the teal dot). */
    val accent: Color,
    /** Third accent for decorations (yellow in Cyber, red in Nothing…). */
    val accent2: Color,
    val text: Color,
    val muted: Color,
    val isLight: Boolean = false
)

enum class DexSkin(
    val id: String,
    val labelFa: String,
    val labelEn: String,
    val taglineFa: String,
    val taglineEn: String,
    val palette: DexPalette
) {
    CLASSIC(
        "classic", "کلاسیک پرسی", "Purrsi Classic",
        "بنفش نئونی و ستاره‌ها — همون ظاهر همیشگی", "The original neon violet HUD",
        DexPalette(
            bg = Color(0xFF0E0E0E), surface = Color(0xFF151519), card = Color(0xFF1A1A20),
            border = Color(0xFF282832), grid = Color(0xFF17171C),
            primary = Color(0xFF9850C2), primaryBright = Color(0xFFB469E6), primaryGlow = Color(0xFFCF8BFF),
            accent = Color(0xFF2DD4BF), accent2 = Color(0xFFF59E0B),
            text = Color(0xFFF5F5F7), muted = Color(0xFF8E8E9A)
        )
    ),
    CYBER(
        "cyber", "سایبرپانک", "Cyberpunk",
        "زرد نئونی، گلیچ و قاب HUD — Night City", "Neon yellow, glitch & HUD frames",
        DexPalette(
            bg = Color(0xFF0A0A12), surface = Color(0xFF10111C), card = Color(0xFF151726),
            border = Color(0xFF1E5A66), grid = Color(0xFF0F1A24),
            primary = Color(0xFFE0245E), primaryBright = Color(0xFFFF2A6D), primaryGlow = Color(0xFF00F0FF),
            accent = Color(0xFF00F0FF), accent2 = Color(0xFFFCEE0A),
            text = Color(0xFFE6F7FF), muted = Color(0xFF7F95A8)
        )
    ),
    GLASS(
        "glass", "شیشه‌ای مایع", "Liquid Glass",
        "شفق رنگی پشت شیشهٔ مات — حس iOS", "Aurora behind frosted glass",
        DexPalette(
            bg = Color(0xFF0B0B1E), surface = Color(0xFF17163A), card = Color(0xFF1E1C47),
            border = Color(0xFF3A3870), grid = Color(0xFF15143A),
            primary = Color(0xFF7C3AED), primaryBright = Color(0xFFA78BFA), primaryGlow = Color(0xFFF0ABFC),
            accent = Color(0xFF60A5FA), accent2 = Color(0xFFF472B6),
            text = Color(0xFFFFFFFF), muted = Color(0xFFB4B2D6)
        )
    ),
    NOTHING(
        "nothing", "دات‌ماتریکس", "Dot Matrix",
        "سیاه، سفید و یک نقطهٔ قرمز — سبک‌ترین", "Black, white & one red dot",
        DexPalette(
            bg = Color(0xFF000000), surface = Color(0xFF0E0E0E), card = Color(0xFF141414),
            border = Color(0xFF2C2C2C), grid = Color(0xFF111111),
            primary = Color(0xFFD71921), primaryBright = Color(0xFFFFFFFF), primaryGlow = Color(0xFFFFFFFF),
            accent = Color(0xFFFFFFFF), accent2 = Color(0xFFD71921),
            text = Color(0xFFFFFFFF), muted = Color(0xFF8A8A8A)
        )
    ),
    ARCADE(
        "arcade", "آرکید ۸-بیتی", "8-bit Arcade",
        "پرسی مثل یه بازی قدیمی — جان، XP و سکه", "Retro game: HP, XP & coins",
        DexPalette(
            bg = Color(0xFF1B1A3A), surface = Color(0xFF24234D), card = Color(0xFF2B2A6B),
            border = Color(0xFF000000), grid = Color(0xFF222150),
            primary = Color(0xFFD63A63), primaryBright = Color(0xFFFF4F79), primaryGlow = Color(0xFFFFD23F),
            accent = Color(0xFF3DDC97), accent2 = Color(0xFFFFD23F),
            text = Color(0xFFFFFFFF), muted = Color(0xFFA9A6D9)
        )
    ),
    BRUTAL(
        "brutal", "نئوبروتال پاپ", "Neo-Brutal Pop",
        "روشن، شاد و جسور با حاشیهٔ کلفت", "Bright, bold, thick outlines",
        DexPalette(
            bg = Color(0xFFFFF4E0), surface = Color(0xFFFFFFFF), card = Color(0xFFFFFBF2),
            border = Color(0xFF111111), grid = Color(0xFFEADFC8),
            primary = Color(0xFF2F5FE8), primaryBright = Color(0xFFE83E8C), primaryGlow = Color(0xFF7A3EF0),
            accent = Color(0xFF0E8F4F), accent2 = Color(0xFFFFD23F),
            text = Color(0xFF111111), muted = Color(0xFF55524B), isLight = true
        )
    ),
    HOLO(
        "holo", "هولوگرام JARVIS", "Holo JARVIS",
        "حلقه‌های هولوگرامی چرخان — دستیار آینده", "Spinning holo rings, future AI",
        DexPalette(
            bg = Color(0xFF020617), surface = Color(0xFF071425), card = Color(0xFF0A1C30),
            border = Color(0xFF14404A), grid = Color(0xFF0A1A26),
            primary = Color(0xFF0B7280), primaryBright = Color(0xFF5EEAD4), primaryGlow = Color(0xFF99F6E4),
            accent = Color(0xFF38BDF8), accent2 = Color(0xFFF59E0B),
            text = Color(0xFFE0FFFA), muted = Color(0xFF7FA7A9)
        )
    ),
    SYNTHWAVE(
        "synthwave", "سینت‌ویو ۸۰", "Synthwave 80s",
        "غروب نئونی، خورشید راه‌راه و جادهٔ بی‌انتها", "Neon sunset & endless grid",
        DexPalette(
            bg = Color(0xFF14061F), surface = Color(0xFF1E0B2E), card = Color(0xFF261038),
            border = Color(0xFF4A1F63), grid = Color(0xFF2A0F3D),
            primary = Color(0xFFC026D3), primaryBright = Color(0xFFF472B6), primaryGlow = Color(0xFFFDBA74),
            accent = Color(0xFF22D3EE), accent2 = Color(0xFFFB923C),
            text = Color(0xFFFFF1F9), muted = Color(0xFFB79AC8)
        )
    ),
    MATRIX(
        "matrix", "ماتریکس", "Matrix",
        "بارون کد سبز — ترمینال هکری", "Green code rain terminal",
        DexPalette(
            bg = Color(0xFF010A04), surface = Color(0xFF041409), card = Color(0xFF061A0C),
            border = Color(0xFF0F3D1E), grid = Color(0xFF05140A),
            primary = Color(0xFF15803D), primaryBright = Color(0xFF22C55E), primaryGlow = Color(0xFF86EFAC),
            accent = Color(0xFF4ADE80), accent2 = Color(0xFFBBF7D0),
            text = Color(0xFFD1FAE5), muted = Color(0xFF6B9C7C)
        )
    ),
    SAKURA(
        "sakura", "ساکورا شب", "Sakura Night",
        "شکوفه‌های صورتی زیر ماه — حس انیمه", "Pink blossoms under the moon",
        DexPalette(
            bg = Color(0xFF1A0E1C), surface = Color(0xFF241328), card = Color(0xFF2E1833),
            border = Color(0xFF4F2A55), grid = Color(0xFF231226),
            primary = Color(0xFFDB2777), primaryBright = Color(0xFFF472B6), primaryGlow = Color(0xFFFBCFE8),
            accent = Color(0xFFC4B5FD), accent2 = Color(0xFFFDE68A),
            text = Color(0xFFFFF0F6), muted = Color(0xFFC09AB8)
        )
    ),
    EMBER(
        "ember", "اخگر", "Ember",
        "زغال گرم، جرقه و نور نارنجی — گرم و آرام", "Warm embers, sparks & orange light",
        DexPalette(
            bg = Color(0xFF120A07), surface = Color(0xFF1C100B), card = Color(0xFF24150E),
            border = Color(0xFF46241A), grid = Color(0xFF1A0E09),
            primary = Color(0xFFB03A17), primaryBright = Color(0xFFF97316), primaryGlow = Color(0xFFFDBA74),
            accent = Color(0xFFF59E0B), accent2 = Color(0xFFEF4444),
            text = Color(0xFFFFF4EA), muted = Color(0xFFC0A08C)
        )
    ),
    OCEAN(
        "ocean", "اقیانوس", "Ocean",
        "آبی عمیق، موج آرام و فسفر دریا", "Deep water, calm waves & sea glow",
        DexPalette(
            bg = Color(0xFF03101A), surface = Color(0xFF061C2B), card = Color(0xFF082435),
            border = Color(0xFF0F3D54), grid = Color(0xFF051724),
            primary = Color(0xFF0E7490), primaryBright = Color(0xFF22D3EE), primaryGlow = Color(0xFFA5F3FC),
            accent = Color(0xFF38BDF8), accent2 = Color(0xFFFDE047),
            text = Color(0xFFE8FAFF), muted = Color(0xFF8FB6C6)
        )
    ),
    GOLD(
        "gold", "طلایی لوکس", "Gold Luxe",
        "مشکی و طلایی — آرام، گران و براق", "Black & gold — quiet luxury",
        DexPalette(
            bg = Color(0xFF0A0803), surface = Color(0xFF14100A), card = Color(0xFF1B150C),
            border = Color(0xFF4A3A1C), grid = Color(0xFF120E07),
            primary = Color(0xFF7A5C14), primaryBright = Color(0xFFE9C46A), primaryGlow = Color(0xFFF4D58D),
            accent = Color(0xFFD4A373), accent2 = Color(0xFFE9C46A),
            text = Color(0xFFFFF9EE), muted = Color(0xFFB9A98F)
        )
    );

    companion object {
        fun fromId(id: String?): DexSkin = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/** How the island border is painted. */
enum class IslandBorderStyle { NONE, ACCENT, SOLID, RAINBOW, GOLD }

/** Shape language of the island. */
enum class IslandShapeStyle { ROUND, CUT, PIXEL }

/** Extra texture drawn inside the island. */
enum class IslandTexture {
    NONE, SCANLINES, DOTS, SHIMMER, GRID,
    /** Blooming light behind the pill — the soft, expensive-looking glow. */
    AURA,
    /** Diagonal light sweep, like light through glass. */
    SHEEN,
    /** Fine hairline contour, quiet luxury. */
    HAIRLINE,
    /** Diagonal hazard stripes. */
    STRIPES
}

data class IslandSkinSpec(
    val body: Color,
    /** Main highlight used for shared selection, focus and progress affordances. */
    val accent: Color,
    val green: Color,
    val purple: Color,
    val violet: Color,
    val amber: Color,
    val blue: Color,
    val red: Color,
    val muted: Color,
    val border: IslandBorderStyle = IslandBorderStyle.ACCENT,
    val borderColor: Color = Color.White,
    val borderWidthDp: Float = 1f,
    val shape: IslandShapeStyle = IslandShapeStyle.ROUND,
    val texture: IslandTexture = IslandTexture.NONE,
    val monoText: Boolean = false
)

enum class IslandSkin(val id: String, val labelFa: String, val labelEn: String, val spec: IslandSkinSpec?) {
    MATCH_APP("match", "هماهنگ با تم اپ", "Match app theme", null),
    CLASSIC(
        "classic", "کلاسیک", "Classic",
        IslandSkinSpec(
            body = Color(0xFF020205), accent = DexSkin.CLASSIC.palette.accent,
            green = Color(0xFF34D399), purple = Color(0xFFA78BFA), violet = Color(0xFF8B5CF6),
            amber = Color(0xFFFBBF24), blue = Color(0xFF38BDF8), red = Color(0xFFF87171), muted = Color(0xFF9CA3AF)
        )
    ),
    STEALTH(
        "stealth", "مخفی (مثل آیفون)", "Stealth (true iPhone)",
        IslandSkinSpec(
            body = Color(0xFF000000), accent = Color(0xFF30D158),
            green = Color(0xFF30D158), purple = Color(0xFFBF5AF2), violet = Color(0xFF5E5CE6),
            amber = Color(0xFFFFD60A), blue = Color(0xFF0A84FF), red = Color(0xFFFF453A), muted = Color(0xFF98989D),
            border = IslandBorderStyle.NONE
        )
    ),
    CYBER(
        "cyber", "سایبرپانک", "Cyberpunk",
        IslandSkinSpec(
            body = Color(0xFF05060C), accent = DexSkin.CYBER.palette.accent,
            green = Color(0xFF00F0FF), purple = Color(0xFFFF2A6D), violet = Color(0xFFFCEE0A),
            amber = Color(0xFFFCEE0A), blue = Color(0xFF00F0FF), red = Color(0xFFFF3B3B), muted = Color(0xFF7F95A8),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFF00F0FF), shape = IslandShapeStyle.CUT,
            texture = IslandTexture.SCANLINES, monoText = true
        )
    ),
    GLASS(
        "glass", "شفق شیشه‌ای", "Aurora Glass",
        IslandSkinSpec(
            body = Color(0xFF0A0A1A), accent = DexSkin.GLASS.palette.accent,
            green = Color(0xFF6EE7B7), purple = Color(0xFFC4B5FD), violet = Color(0xFFA78BFA),
            amber = Color(0xFFFCD34D), blue = Color(0xFF93C5FD), red = Color(0xFFFCA5A5), muted = Color(0xFFB4B2D6),
            border = IslandBorderStyle.RAINBOW, texture = IslandTexture.SHIMMER
        )
    ),
    NOTHING(
        "nothing", "دات‌ماتریکس", "Dot Matrix",
        IslandSkinSpec(
            body = Color(0xFF000000), accent = DexSkin.NOTHING.palette.accent,
            green = Color(0xFFFFFFFF), purple = Color(0xFFFFFFFF), violet = Color(0xFFD71921),
            amber = Color(0xFFFFFFFF), blue = Color(0xFFFFFFFF), red = Color(0xFFD71921), muted = Color(0xFF8A8A8A),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFF2C2C2C), texture = IslandTexture.DOTS, monoText = true
        )
    ),
    ARCADE(
        "arcade", "آرکید", "Arcade",
        IslandSkinSpec(
            body = Color(0xFF12112A), accent = DexSkin.ARCADE.palette.accent,
            green = Color(0xFF3DDC97), purple = Color(0xFFFF4F79), violet = Color(0xFFFFD23F),
            amber = Color(0xFFFFD23F), blue = Color(0xFF7DD3FC), red = Color(0xFFFF4F79), muted = Color(0xFFA9A6D9),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFFFFD23F), borderWidthDp = 2f,
            shape = IslandShapeStyle.PIXEL, monoText = true
        )
    ),
    HOLO(
        "holo", "هولوگرام", "Hologram",
        IslandSkinSpec(
            body = Color(0xFF02080F), accent = DexSkin.HOLO.palette.accent,
            green = Color(0xFF5EEAD4), purple = Color(0xFF99F6E4), violet = Color(0xFF38BDF8),
            amber = Color(0xFFF59E0B), blue = Color(0xFF38BDF8), red = Color(0xFFFB7185), muted = Color(0xFF7FA7A9),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFF5EEAD4), texture = IslandTexture.GRID
        )
    ),
    SYNTHWAVE(
        "synthwave", "سینت‌ویو", "Synthwave",
        IslandSkinSpec(
            body = Color(0xFF0E0418), accent = DexSkin.SYNTHWAVE.palette.accent,
            green = Color(0xFF22D3EE), purple = Color(0xFFF472B6), violet = Color(0xFFE879F9),
            amber = Color(0xFFFB923C), blue = Color(0xFF22D3EE), red = Color(0xFFFB7185), muted = Color(0xFFB79AC8),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFFF472B6), texture = IslandTexture.SCANLINES
        )
    ),
    MATRIX(
        "matrix", "ماتریکس", "Matrix",
        IslandSkinSpec(
            body = Color(0xFF000500), accent = DexSkin.MATRIX.palette.accent,
            green = Color(0xFF22C55E), purple = Color(0xFF4ADE80), violet = Color(0xFF86EFAC),
            amber = Color(0xFFBBF7D0), blue = Color(0xFF4ADE80), red = Color(0xFFF87171), muted = Color(0xFF6B9C7C),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFF15803D), texture = IslandTexture.SCANLINES, monoText = true
        )
    ),
    SAKURA(
        "sakura", "ساکورا", "Sakura",
        IslandSkinSpec(
            body = Color(0xFF12070F), accent = DexSkin.SAKURA.palette.accent,
            green = Color(0xFFF9A8D4), purple = Color(0xFFF472B6), violet = Color(0xFFC4B5FD),
            amber = Color(0xFFFDE68A), blue = Color(0xFFC4B5FD), red = Color(0xFFFB7185), muted = Color(0xFFC09AB8),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFFF472B6)
        )
    ),
    BRUTAL(
        "brutal", "پاپ", "Pop",
        IslandSkinSpec(
            body = Color(0xFF111111), accent = DexSkin.BRUTAL.palette.accent,
            green = Color(0xFFB8FF3C), purple = Color(0xFFFF5CA8), violet = Color(0xFFFFD23F),
            amber = Color(0xFFFFD23F), blue = Color(0xFF7FA6FF), red = Color(0xFFFF5C5C), muted = Color(0xFFBDBDBD),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFFFFD23F), borderWidthDp = 2f
        )
    ),
    EMBER(
        "ember", "اخگر", "Ember",
        IslandSkinSpec(
            body = Color(0xFF0B0503), accent = DexSkin.EMBER.palette.accent,
            green = Color(0xFFFDBA74), purple = Color(0xFFF97316), violet = Color(0xFFEF4444),
            amber = Color(0xFFF59E0B), blue = Color(0xFFFDBA74), red = Color(0xFFEF4444), muted = Color(0xFFC0A08C),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFFF97316), texture = IslandTexture.SHIMMER
        )
    ),
    OCEAN(
        "ocean", "اقیانوس", "Ocean",
        IslandSkinSpec(
            body = Color(0xFF02090F), accent = DexSkin.OCEAN.palette.accent,
            green = Color(0xFF38BDF8), purple = Color(0xFFA5F3FC), violet = Color(0xFF0EA5E9),
            amber = Color(0xFFFDE047), blue = Color(0xFF22D3EE), red = Color(0xFFFB7185), muted = Color(0xFF8FB6C6),
            border = IslandBorderStyle.SOLID, borderColor = Color(0xFF22D3EE), texture = IslandTexture.GRID
        )
    ),
    RGB(
        "rgb", "گیمینگ RGB", "Gaming RGB",
        IslandSkinSpec(
            body = Color(0xFF040404), accent = Color(0xFF38BDF8),
            green = Color(0xFF34D399), purple = Color(0xFFA78BFA), violet = Color(0xFF8B5CF6),
            amber = Color(0xFFFBBF24), blue = Color(0xFF38BDF8), red = Color(0xFFF87171), muted = Color(0xFF9CA3AF),
            border = IslandBorderStyle.RAINBOW, borderWidthDp = 1.6f
        )
    ),
    GOLD(
        "gold", "طلایی لوکس", "Gold Luxe",
        IslandSkinSpec(
            body = Color(0xFF070604), accent = Color(0xFFE9C46A),
            green = Color(0xFFE9C46A), purple = Color(0xFFF4D58D), violet = Color(0xFFD4A373),
            amber = Color(0xFFF4D58D), blue = Color(0xFFE9C46A), red = Color(0xFFE76F51), muted = Color(0xFFA89F91),
            border = IslandBorderStyle.GOLD, borderWidthDp = 1.2f
        )
    );

    companion object {
        fun fromId(id: String?): IslandSkin = entries.firstOrNull { it.id == id } ?: MATCH_APP

        /** The island look used for "match app theme". */
        fun forApp(skin: DexSkin): IslandSkin = when (skin) {
            DexSkin.CLASSIC -> CLASSIC
            DexSkin.CYBER -> CYBER
            DexSkin.GLASS -> GLASS
            DexSkin.NOTHING -> NOTHING
            DexSkin.ARCADE -> ARCADE
            DexSkin.BRUTAL -> BRUTAL
            DexSkin.HOLO -> HOLO
            DexSkin.SYNTHWAVE -> SYNTHWAVE
            DexSkin.MATRIX -> MATRIX
            DexSkin.SAKURA -> SAKURA
            DexSkin.EMBER -> EMBER
            DexSkin.OCEAN -> OCEAN
            DexSkin.GOLD -> GOLD
        }

        fun resolve(island: IslandSkin, app: DexSkin): IslandSkinSpec =
            if (island == MATCH_APP) derived(app) else (island.spec ?: CLASSIC.spec!!)

        /**
         * Purrsi 1.5: "match app theme" used to pick a *different, hand-written* island skin that merely
         * resembled the app skin — so the island could drift out of sync with the palette, and a themed
         * app could wear an island that contradicted it.
         *
         * Now the island is derived from the active palette: body, semantics, shape and texture all come
         * from [DexSkin]. Changing a palette instantly restyles the island with it.
         */
        fun derived(skin: DexSkin): IslandSkinSpec {
            val p = skin.palette
            return IslandSkinSpec(
                body = if (p.isLight) Color(0xFF111111) else p.bg,
                accent = p.accent,
                green = p.accent,
                purple = p.primaryGlow,
                violet = p.primaryBright,
                amber = p.accent2,
                blue = if (skin == DexSkin.OCEAN || skin == DexSkin.HOLO) p.primaryBright else p.primaryGlow,
                red = if (p.isLight) Color(0xFFD71921) else Color(0xFFF87171),
                muted = p.muted,
                border = when {
                    p.isLight -> IslandBorderStyle.SOLID
                    skin == DexSkin.GLASS -> IslandBorderStyle.RAINBOW
                    skin == DexSkin.GOLD -> IslandBorderStyle.GOLD
                    else -> IslandBorderStyle.SOLID
                },
                borderColor = if (p.isLight) p.text else p.accent,
                borderWidthDp = if (p.isLight) 2f else 1f,
                shape = when (skin) {
                    DexSkin.CYBER -> IslandShapeStyle.CUT
                    DexSkin.ARCADE -> IslandShapeStyle.PIXEL
                    else -> IslandShapeStyle.ROUND
                },
                texture = skin.islandTexture,
                monoText = skin == DexSkin.MATRIX || skin == DexSkin.NOTHING || skin == DexSkin.CYBER
            )
        }
    }
}

/** Process-wide skin state. Snapshot-backed, so every composable reading a Dex* colour recomposes on change. */
object DexSkinState {
    var skin: DexSkin by mutableStateOf(DexSkin.CLASSIC)
    var islandSkin: IslandSkin by mutableStateOf(IslandSkin.MATCH_APP)
    /** The user's «animated effects» switch. */
    var userEffects: Boolean by mutableStateOf(true)

    /**
     * v14.3.5 idle calm: after [CALM_AFTER_MS] without a touch (and no voice session) the ambient skin animations
     * (rings, aurora, scan lines, pulses) freeze on a still frame, so an untouched screen stops redrawing.
     * Any touch brings them back instantly.
     *
     * Purrsi 1.2: shortened from 45 s → 20 s. The 45 s window let the glass aurora redraw at ~60 fps for
     * nearly a minute after the last interaction (measured as the MainActivity idle 56 fps). 20 s still feels
     * alive when you're watching, but stops the wasteful redraws much sooner when the app is truly idle.
     */
    var calm: Boolean by mutableStateOf(false)
        private set
    const val CALM_AFTER_MS = 20_000L
    @Volatile private var lastTouchMs = android.os.SystemClock.uptimeMillis()

    /** Purrsi 1.1: battery saver (core/DexPowerSaver) — low battery or Android power-saving mode. */
    var powerSave: Boolean by mutableStateOf(false)

    /**
     * v1.7.0: idle calm used to start 20 s after the last touch even while the user was staring at the
     * screen, which froze every ambient animation (and, before the still-frame fix, blanked the whole FX
     * layer). The app can now say "the user is actually here" and the calm clock restarts. The battery
     * saving intent is unchanged: only a real interaction keeps it awake, and only for [CALM_AFTER_MS].
     */
    fun keepAwake() = poke()

    val animatedEffects: Boolean get() = userEffects && !powerSave

    fun poke() {
        lastTouchMs = android.os.SystemClock.uptimeMillis()
        if (calm) {
            calm = false
            runCatching { com.purrsi.diag.DexDiagLog.record("SKIN", "idle calm off (touch)") }
        }
    }

    /** Called every few seconds while the app is visible. Pure decision in [shouldCalm]. */
    fun tickCalm(busy: Boolean) {
        val next = shouldCalm(android.os.SystemClock.uptimeMillis() - lastTouchMs, busy)
        if (next != calm) {
            calm = next
            runCatching { com.purrsi.diag.DexDiagLog.record("SKIN", if (next) "idle calm on" else "idle calm off") }
        }
    }

    fun shouldCalm(idleMs: Long, busy: Boolean): Boolean = !busy && idleMs >= CALM_AFTER_MS

    val palette: DexPalette get() = skin.palette
    val island: IslandSkinSpec get() = IslandSkin.resolve(islandSkin, skin)

    private var loaded = false

    fun load(context: Context) {
        runCatching {
            skin = DexSkin.fromId(PurrsiPreferences.getAppSkinId(context))
            islandSkin = IslandSkin.fromId(PurrsiPreferences.getIslandSkinId(context))
            userEffects = PurrsiPreferences.isSkinEffectsEnabled(context)
            loaded = true
        }
    }

    fun ensureLoaded(context: Context) {
        if (!loaded) load(context)
    }

    fun apply(context: Context, next: DexSkin) {
        skin = next
        PurrsiPreferences.setAppSkinId(context, next.id)
    }

    fun applyIsland(context: Context, next: IslandSkin) {
        islandSkin = next
        PurrsiPreferences.setIslandSkinId(context, next.id)
    }

    fun setEffects(context: Context, enabled: Boolean) {
        userEffects = enabled
        poke()
        PurrsiPreferences.setSkinEffectsEnabled(context, enabled)
    }
}

/** WCAG relative-luminance contrast, used by tests and to pick readable text on accents. */
object DexContrast {
    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }

    fun luminance(c: Color): Double = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** Black or white, whichever reads better on [bg]. */
    fun onColor(bg: Color): Color = if (ratio(Color.Black, bg) >= ratio(Color.White, bg)) Color(0xFF0A0A0A) else Color.White
}


/**
 * Purrsi 1.5: the texture a skin wears on its *tinted* surfaces (cards, chips, tiles), not just the island.
 *
 * Before this, a skin only changed the backdrop and the home hero: the workspace, settings and studio sheets
 * are painted from DexSurface / DexCard, so every theme looked identical once you scrolled past the hero.
 * Sampling a skin's surface texture from the palette makes all themes concrete in those screens too.
 */
enum class SkinSurface { FLAT, DOTS, GRID, SCANLINES, SHEEN, HAIRLINE, STRIPES }

/** Which surface texture each skin wears on its tinted surfaces. */
val DexSkin.surfaceTexture: SkinSurface
    get() = when (this) {
        DexSkin.CLASSIC -> SkinSurface.FLAT
        DexSkin.CYBER -> SkinSurface.SCANLINES
        DexSkin.GLASS -> SkinSurface.SHEEN
        DexSkin.NOTHING -> SkinSurface.DOTS
        DexSkin.ARCADE -> SkinSurface.DOTS
        DexSkin.BRUTAL -> SkinSurface.FLAT
        DexSkin.HOLO -> SkinSurface.GRID
        DexSkin.SYNTHWAVE -> SkinSurface.SCANLINES
        DexSkin.MATRIX -> SkinSurface.GRID
        DexSkin.SAKURA -> SkinSurface.SHEEN
        DexSkin.EMBER -> SkinSurface.SHEEN
        DexSkin.OCEAN -> SkinSurface.GRID
        DexSkin.GOLD -> SkinSurface.HAIRLINE
    }

/** The island texture each skin wears when the island is set to "match app theme". */
val DexSkin.islandTexture: IslandTexture
    get() = when (this) {
        DexSkin.CLASSIC -> IslandTexture.AURA
        DexSkin.CYBER -> IslandTexture.SCANLINES
        DexSkin.GLASS -> IslandTexture.SHEEN
        DexSkin.NOTHING -> IslandTexture.DOTS
        DexSkin.ARCADE -> IslandTexture.STRIPES
        DexSkin.BRUTAL -> IslandTexture.NONE
        DexSkin.HOLO -> IslandTexture.GRID
        DexSkin.SYNTHWAVE -> IslandTexture.SCANLINES
        DexSkin.MATRIX -> IslandTexture.SCANLINES
        DexSkin.SAKURA -> IslandTexture.AURA
        DexSkin.EMBER -> IslandTexture.AURA
        DexSkin.OCEAN -> IslandTexture.GRID
        DexSkin.GOLD -> IslandTexture.HAIRLINE
    }
