package com.purrsi

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.ui.skin.DexContrast
import com.purrsi.ui.skin.DexSkin
import com.purrsi.ui.skin.DexSkinState
import com.purrsi.ui.skin.IslandSkin
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v13.7 "Purrsi Skins": ids, fallbacks, readability and persistence of app + island themes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V137SkinTest {

    @Test
    fun ids_areUnique_andFromIdFallsBack() {
        assertEquals(DexSkin.entries.size, DexSkin.entries.map { it.id }.toSet().size)
        assertEquals(IslandSkin.entries.size, IslandSkin.entries.map { it.id }.toSet().size)
        assertEquals(DexSkin.CLASSIC, DexSkin.fromId(null))
        assertEquals(DexSkin.CLASSIC, DexSkin.fromId("does-not-exist"))
        assertEquals(IslandSkin.MATCH_APP, IslandSkin.fromId(null))
        assertEquals(IslandSkin.MATCH_APP, IslandSkin.fromId("nope"))
        DexSkin.entries.forEach { assertEquals(it, DexSkin.fromId(it.id)) }
        IslandSkin.entries.forEach { assertEquals(it, IslandSkin.fromId(it.id)) }
        assertTrue("at least 10 app skins", DexSkin.entries.size >= 10)
        assertTrue("at least 12 island skins", IslandSkin.entries.size >= 12)
    }

    @Test
    fun everySkin_isReadable() {
        DexSkin.entries.forEach { skin ->
            val p = skin.palette
            assertTrue("${skin.id}: white on primary must meet AA contrast", DexContrast.ratio(Color.White, p.primary) >= 4.5)
            assertTrue("${skin.id}: text on bg too weak", DexContrast.ratio(p.text, p.bg) >= 7.0)
            assertTrue("${skin.id}: text on card too weak", DexContrast.ratio(p.text, p.card) >= 7.0)
            assertTrue("${skin.id}: muted on bg too weak", DexContrast.ratio(p.muted, p.bg) >= 4.5)
            assertTrue(skin.labelFa.isNotBlank() && skin.labelEn.isNotBlank())
        }
        assertEquals(listOf(DexSkin.BRUTAL), DexSkin.entries.filter { it.palette.isLight })
    }

    @Test
    fun everyAppSkin_resolvesToAnIslandSpec_withDarkBody() {
        DexSkin.entries.forEach { app ->
            IslandSkin.entries.forEach { isl ->
                val spec = IslandSkin.resolve(isl, app)
                assertNotNull(spec)
                // island text is white → body must stay dark for every combination
                assertTrue("${isl.id}/${app.id} body too light", DexContrast.ratio(Color.White, spec.body) >= 12.0)
                assertTrue(spec.borderWidthDp in 0f..3f)
            }
            // 1.5.0: MATCH_APP derives the island straight from the app palette instead of
            // snapping to a hand-written lookalike, so it is no longer equal to the explicit
            // "closest" island. It must still be deterministic and palette-driven.
            val match = IslandSkin.resolve(IslandSkin.MATCH_APP, app)
            assertEquals(IslandSkin.derived(app), match)
            assertEquals(match, IslandSkin.resolve(IslandSkin.MATCH_APP, app))
        }
    }

    @Test
    fun prefs_roundTrip_andStateApply() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("classic", PurrsiPreferences.getAppSkinId(app))
        assertEquals("match", PurrsiPreferences.getIslandSkinId(app))
        assertTrue(PurrsiPreferences.isSkinEffectsEnabled(app))

        DexSkinState.apply(app, DexSkin.SYNTHWAVE)
        DexSkinState.applyIsland(app, IslandSkin.GOLD)
        DexSkinState.setEffects(app, false)
        assertEquals("synthwave", PurrsiPreferences.getAppSkinId(app))
        assertEquals("gold", PurrsiPreferences.getIslandSkinId(app))
        assertFalse(PurrsiPreferences.isSkinEffectsEnabled(app))

        // reset in-memory state, reload from prefs
        DexSkinState.skin = DexSkin.CLASSIC
        DexSkinState.islandSkin = IslandSkin.MATCH_APP
        DexSkinState.userEffects = true
        DexSkinState.load(app)
        assertEquals(DexSkin.SYNTHWAVE, DexSkinState.skin)
        assertEquals(IslandSkin.GOLD, DexSkinState.islandSkin)
        assertFalse(DexSkinState.animatedEffects)
        assertEquals(DexSkin.SYNTHWAVE.palette, DexSkinState.palette)

        // restore defaults for other tests in the same JVM
        DexSkinState.apply(app, DexSkin.CLASSIC)
        DexSkinState.applyIsland(app, IslandSkin.MATCH_APP)
        DexSkinState.setEffects(app, true)
    }
}
