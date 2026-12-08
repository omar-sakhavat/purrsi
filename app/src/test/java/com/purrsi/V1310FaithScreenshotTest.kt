package com.purrsi

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.today.DexCities
import com.purrsi.feature.today.DexTasbih
import com.purrsi.ui.DexHijriOccasionBlock
import com.purrsi.ui.DexQiblaDialog
import com.purrsi.ui.DexRamadanBlock
import com.purrsi.ui.DexTasbihCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** v13.10 — renders the new faith UI to app/build/skin-shots/faith_*.png for visual review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V1310FaithScreenshotTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** Release-variant unit tests have no ui-test-manifest, so register a bare ComponentActivity by hand. */
    private fun show(content: @Composable () -> Unit): ActivityScenario<ComponentActivity> {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val ai = android.content.pm.ActivityInfo().apply {
            name = ComponentActivity::class.java.name
            packageName = app.packageName
            theme = android.R.style.Theme_Material_NoActionBar
        }
        shadowOf(app.packageManager).addOrUpdateActivity(ai)
        val sc = ActivityScenario.launch(ComponentActivity::class.java)
        sc.onActivity { it.setContent { content() } }
        compose.waitForIdle()
        return sc
    }

    /** captureToImage() can't force a redraw under Robolectric — draw the window views ourselves (as V137 does). */
    @Suppress("UNCHECKED_CAST")
    private fun drawWindows(name: String) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val views = runCatching {
            val c = Class.forName("android.view.WindowManagerGlobal")
            val inst = c.getMethod("getInstance").invoke(null)
            val f = c.getDeclaredField("mViews").apply { isAccessible = true }
            (f.get(inst) as List<android.view.View>).toList().filter { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
        }.getOrDefault(emptyList())
        if (views.isEmpty()) return
        val w = views.maxOf { it.width }
        val h = views.maxOf { it.height }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(0xFF0B0D14.toInt())
        views.forEach { v ->
            val loc = IntArray(2).also { v.getLocationOnScreen(it) }
            canvas.save(); canvas.translate(loc[0].toFloat(), loc[1].toFloat()); v.draw(canvas); canvas.restore()
        }
        save(name, bmp)
    }

    private fun save(name: String, bmp: Bitmap) {
        val dir = File(System.getProperty("user.dir") ?: ".", "build/skin-shots").apply { mkdirs() }
        File(dir, "faith_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w392dp-h1500dp-xhdpi")
    fun renderFaithCards() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        repeat(12) { DexTasbih.tap(app) }
        val herat = DexCities.byId("herat")!!
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexHijriOccasionBlock(isFa = true, city = herat, date = LocalDate.of(2026, 12, 4))
                DexRamadanBlock(isFa = true, city = herat, date = LocalDate.of(2027, 2, 20))
                DexTasbihCard(isFa = true)
            }
        }
        drawWindows("cards")
    }

    @Test
    fun renderTodayWidget() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.purrsi.data.PurrsiPreferences.setUiLanguage(app, com.purrsi.data.UiLanguage.FA)
        com.purrsi.feature.today.DexDayPrefs.setCity(app, "herat")
        val (views, _) = com.purrsi.widget.DexTodayWidgetProvider.build(app)
        val v = views.apply(app, android.widget.FrameLayout(app))
        val d = app.resources.displayMetrics.density
        val w = (360 * d).toInt(); val h = (176 * d).toInt()
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(0xFF3A4A6B.toInt()) // wallpaper-ish backdrop
        v.draw(c)
        save("widget", bmp)
    }

    @Test
    fun renderQibla() {
        val herat = DexCities.byId("herat")!!
        show { DexQiblaDialog(isFa = true, city = herat, onDismiss = {}) }
        drawWindows("qibla")
    }
}
