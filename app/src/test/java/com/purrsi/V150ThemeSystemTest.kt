package com.purrsi

import com.purrsi.ui.skin.DexSkin
import com.purrsi.ui.skin.IslandSkin
import com.purrsi.ui.skin.IslandSkinSpec
import com.purrsi.ui.skin.IslandShapeStyle
import com.purrsi.ui.skin.SkinSurface
import com.purrsi.ui.skin.ThemeShape
import com.purrsi.ui.skin.WCAG_AA_LARGE
import com.purrsi.ui.skin.WCAG_AA_NORMAL
import com.purrsi.ui.skin.allThemeSpecs
import com.purrsi.ui.skin.contrastProblems
import com.purrsi.ui.skin.contrastRatio
import com.purrsi.ui.skin.islandTexture
import com.purrsi.ui.skin.surfaceTexture
import com.purrsi.ui.skin.themeSpecFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Purrsi 1.5 theme system.
 *
 * These are the tests that make "every theme is real" a build-time promise instead of a review checklist:
 *
 *  - every skin has a complete ThemeSpec (exhaustive, so a new skin cannot ship undescribed);
 *  - no theme ships unreadable body text (WCAG AA over all three text roles);
 *  - "match app theme" derives the island from the palette instead of a lookalike table;
 *  - themes are actually distinguishable from each other on their surfaces, not just their accent colour.
 */
class V150ThemeSystemTest {

    @Test
    fun everySkinHasAThemeSpec() {
        assertEquals(DexSkin.entries.size, allThemeSpecs.size)
        for (skin in DexSkin.entries) {
            val spec = themeSpecFor(skin)
            assertTrue("${skin.id} needs a Persian name", spec.nameFa.isNotBlank())
            assertTrue("${skin.id} needs an English name", spec.nameEn.isNotBlank())
            assertTrue("${skin.id} needs a promise line", spec.promiseFa.isNotBlank())
        }
    }

    @Test
    fun themeNamesAreUnique() {
        val fa = allThemeSpecs.map { it.second.nameFa }
        val en = allThemeSpecs.map { it.second.nameEn }
        assertEquals("Persian names must be unique", fa.size, fa.toSet().size)
        assertEquals("English names must be unique", en.size, en.toSet().size)
    }

    /**
     * The audit that matters most: a theme the user can select must never render body text below WCAG AA.
     * If this fails, fix the palette — do not relax the threshold.
     */
    @Test
    fun everyThemeIsReadable() {
        val issues = contrastProblems(WCAG_AA_NORMAL)
        assertTrue(
            "Themes with unreadable text:\n" + issues.joinToString("\n") {
                "  ${it.skin.id}: ${it.pair} = ${"%.2f".format(it.ratio)} (needs %.2f)".format(
                    if (it.pair.startsWith("muted")) WCAG_AA_LARGE else WCAG_AA_NORMAL
                )
            },
            issues.isEmpty()
        )
    }

    /** Secondary (muted) labels only need the large-text bar, but they still must clear it. */
    @Test
    fun mutedLabelsClearLargeTextThreshold() {
        for (skin in DexSkin.entries) {
            val p = skin.palette
            assertTrue(
                "${skin.id}: muted text on card is ${contrastRatio(p.muted, p.card)}",
                contrastRatio(p.muted, p.card) >= WCAG_AA_LARGE
            )
        }
    }

    /**
     * Before 1.5, "match app theme" resolved to a *different*, hand-written IslandSkin that only resembled the
     * app skin. The island must now be a pure function of the palette.
     */
    @Test
    fun matchAppThemeDerivesTheIslandFromThePalette() {
        for (skin in DexSkin.entries) {
            val spec = IslandSkin.resolve(IslandSkin.MATCH_APP, skin)
            val p = skin.palette
            assertEquals("${skin.id}: island accent must be the palette accent", p.accent, spec.accent)
            assertEquals("${skin.id}: island body must come from the palette", derivedBody(skin), spec.body)
            assertEquals("${skin.id}: island texture must come from the skin", skin.islandTexture, spec.texture)
            assertEquals("${skin.id}: island shape must come from the skin", derivedShape(skin), spec.shape)
        }
    }

    /** Changing the app skin must change the derived island — otherwise "match app theme" is a lie. */
    @Test
    fun switchingThemeChangesTheIsland() {
        val specs = DexSkin.entries.map { IslandSkin.resolve(IslandSkin.MATCH_APP, it) }
        assertTrue("accents must differ across themes", specs.map { it.accent }.toSet().size > 1)
        assertTrue("shapes must differ across themes", specs.map { it.shape }.toSet().size > 1)
        assertTrue("textures must differ across themes", specs.map { it.texture }.toSet().size > 1)
    }

    /** An explicitly chosen island skin must still be honoured — derivation only applies to MATCH_APP. */
    @Test
    fun explicitIslandChoiceIsNotOverridden() {
        val stealth = IslandSkin.resolve(IslandSkin.STEALTH, DexSkin.CYBER)
        assertEquals(IslandSkin.STEALTH.spec!!.body, stealth.body)
    }

    /** A theme is only "real" if its surfaces carry it too, not just its accent colour. */
    @Test
    fun themesCarryTheirOwnSurfaceLanguage() {
        val textured = DexSkin.entries.count { it.surfaceTexture != SkinSurface.FLAT }
        assertTrue("at least 9 themes should paint a surface texture, got $textured", textured >= 9)
        val shapes = allThemeSpecs.map { it.second.shape }.toSet()
        assertTrue("themes should not all share one shape family, got $shapes", shapes.size >= 4)
        val islandTextures = DexSkin.entries.map { it.islandTexture }.toSet()
        assertTrue("island textures should vary, got $islandTextures", islandTextures.size >= 5)
    }

    /** No two themes may present an identical description — that would be a reskin, not a theme. */
    @Test
    fun noThemeIsACloneOfAnother() {
        for (a in DexSkin.entries) for (b in DexSkin.entries) {
            if (a == b) continue
            val sa = themeSpecFor(a)
            val sb = themeSpecFor(b)
            val identical = sa.shape == sb.shape && sa.surface == sb.surface &&
                sa.island == sb.island && sa.islandShape == sb.islandShape &&
                a.palette.bg == b.palette.bg && a.palette.accent == b.palette.accent
            assertTrue("${a.id} and ${b.id} are visually identical", !identical)
        }
    }

    // --- mirrors of the derivation rule, kept explicit so the test fails if the rule silently changes ---
    private fun derivedBody(skin: DexSkin) =
        if (skin.palette.isLight) androidx.compose.ui.graphics.Color(0xFF111111) else skin.palette.bg

    private fun derivedShape(skin: DexSkin): IslandShapeStyle = when (skin) {
        DexSkin.CYBER -> IslandShapeStyle.CUT
        DexSkin.ARCADE -> IslandShapeStyle.PIXEL
        else -> IslandShapeStyle.ROUND
    }

    @Suppress("unused")
    private val unusedGuard = listOf(ThemeShape.ROUND, IslandSkinSpec::class)
}
