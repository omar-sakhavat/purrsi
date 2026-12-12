package com.purrsi

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.ui.skin.DexSkin
import com.purrsi.ui.skin.DexSkinState
import com.purrsi.ui.skin.DexUiTestHooks
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.time.Duration

/**
 * v13.7.1 — renders every skin × every screen to PNG (app/build/skin-shots) so the themes can be
 * compared against the approved mockups. CI uploads the folder as an artifact.
 *
 * v13.7.1b: driven by the Compose test clock (the plain Robolectric looper never delivered the
 * recomposition, so every shot was the first frame) and captures *all* windows, so bottom-sheet
 * dialogs (settings / studio / themes) are included.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V137SkinScreenshotTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private fun settle(ms: Long = 900) {
        Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            compose.mainClock.advanceTimeBy(100)
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(16))
            left -= 100
        }
        compose.waitForIdle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun rootViews(fallback: View): List<View> = runCatching {
        val c = Class.forName("android.view.WindowManagerGlobal")
        val inst = c.getMethod("getInstance").invoke(null)
        val f = c.getDeclaredField("mViews").apply { isAccessible = true }
        (f.get(inst) as List<View>).toList().filter { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: listOf(fallback)

    @Test
    fun renderAllSkins() = renderMatrix("", fontScale = 1f, screens = ALL_SCREENS, strict = true)

    /** v13.7.1: a typical 20:9 phone (1080×2400 @ 420dpi ≈ 411×914dp) — the user's device class. */
    @Test
    @Config(qualifiers = "w411dp-h914dp-xxhdpi")
    fun renderPhone411() = renderMatrix("p411_", fontScale = 1f, screens = listOf(Triple("home", 0, ""), Triple("chat", 1, ""), Triple("settings", 0, "settings")), strict = false)

    /** v13.7.1: small screen + large system font (accessibility) — catches clipped / overlapping text. */
    @Test
    @Config(qualifiers = "w360dp-h760dp-xhdpi")
    fun renderSmallLargeFont() = renderMatrix("s360f13_", fontScale = 1.3f, screens = listOf(Triple("home", 0, ""), Triple("hub", 2, ""), Triple("settings", 0, "settings")), strict = false)

    /** Large text should remain usable on compact phones, including the settings sheet and overlays. */
    @Test
    @Config(qualifiers = "w360dp-h760dp-xhdpi")
    fun renderSmallExtraLargeFont() = renderMatrix("s360f18_", fontScale = 1.8f, screens = listOf(Triple("home", 0, ""), Triple("settings", 0, "settings"), Triple("studio", 0, "studio")), strict = false)

    private fun renderMatrix(prefix: String, fontScale: Float, screens: List<Triple<String, Int, String>>, strict: Boolean) {
        if (fontScale != 1f) org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)
        PurrsiPreferences.setApiKey(app, "AIzaTEST_screenshot_only_000000000000000")
        DexSkinState.setEffects(app, true)
        DexSkinState.apply(app, DexSkin.CLASSIC)

        val outDir = File(System.getProperty("user.dir") ?: ".", "build/skin-shots").apply { mkdirs() }
        compose.mainClock.autoAdvance = false
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var decor: View? = null
        scenario.onActivity { decor = it.window.decorView }
        settle(1200)

        fun shot(name: String): Long {
            settle()
            val roots = rootViews(decor!!)
            val base = roots.first()
            val w = base.width.coerceAtLeast(1)
            val h = base.height.coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val loc = IntArray(2)
            roots.forEach { v ->
                v.getLocationOnScreen(loc)
                val save = canvas.save()
                canvas.translate(loc[0].toFloat(), loc[1].toFloat())
                v.draw(canvas)
                canvas.restoreToCount(save)
            }
            File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            var acc = 1469598103934665603L
            for (y in 0 until h step 17) for (x in 0 until w step 29) {
                acc = (acc xor (bmp.getPixel(x, y).toLong() and 0xFFFFFF)) * 1099511628211L
            }
            bmp.recycle()
            return acc
        }

        val homeSigs = mutableSetOf<Long>()
        val allSigs = mutableSetOf<Long>()
        for (skin in DexSkin.entries) {
            DexSkinState.apply(app, skin)
            settle(300)
            for ((name, tab, sheet) in screens) {
                DexUiTestHooks.request(tab = tab, sheet = sheet)
                val sig = shot(prefix + "${skin.ordinal.toString().padStart(2, '0')}_${skin.id}_$name")
                if (fontScale >= 1.3f && name == "home") {
                    val descriptions = if (skin == DexSkin.CLASSIC) {
                        listOf("جستجو", "کپی هوشمند", "تنظیمات")
                    } else {
                        listOf("تنظیمات", "استودیو", "جستجو", "کلیپ‌بورد")
                    }
                    val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
                    for (description in descriptions) {
                        val matchingNodes = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes()
                        assertTrue("$description must remain visible at fontScale=$fontScale; root=$root; matches=${matchingNodes.map { it.boundsInRoot }}", matchingNodes.any { node ->
                            val bounds = node.boundsInRoot
                            bounds.width > 0f && bounds.height > 0f &&
                                bounds.left >= root.left && bounds.right <= root.right &&
                                bounds.top >= root.top && bounds.bottom <= root.bottom
                        })
                    }
                    // 1.9.2: the themed Voice tab no longer repeats the three-tab switcher above a dock
                    // (it was duplicated navigation and it pushed the dock off a short screen). On those
                    // themes the switcher legitimately is not on the Voice screen, so this check is about
                    // *no clipped duplicates*: if any label is present it must be fully inside the root.
                    for (label in listOf("صدا", "گفتگو", "میز کار")) {
                        val nodes = compose.onAllNodesWithText(label).fetchSemanticsNodes()
                        assertTrue("$label must not be clipped at fontScale=$fontScale", nodes.all {
                            val bounds = it.boundsInRoot
                            bounds.left >= root.left && bounds.right <= root.right && bounds.top >= root.top && bounds.bottom <= root.bottom
                        })
                    }
                }
                if (name == "home") homeSigs += sig
                allSigs += sig
            }
            DexUiTestHooks.request(tab = 0, sheet = "")
            settle(400)
        }
        DexSkinState.apply(app, DexSkin.CLASSIC)
        scenario.close()
        println("[SHOTS] wrote ${outDir.listFiles()?.size} files to $outDir; home=${homeSigs.size} all=${allSigs.size}")
        assertTrue("skins must look different (${homeSigs.size})", homeSigs.size >= DexSkin.entries.size - 1)
        if (strict) assertTrue("screens must look different (${allSigs.size})", allSigs.size >= DexSkin.entries.size * 3)
    }

    private companion object {
        val ALL_SCREENS = listOf(
            Triple("home", 0, ""),
            Triple("chat", 1, ""),
            Triple("hub", 2, ""),
            Triple("studio", 0, "studio"),
            Triple("settings", 0, "settings"),
            Triple("themes", 0, "themes")
        )
    }
}
