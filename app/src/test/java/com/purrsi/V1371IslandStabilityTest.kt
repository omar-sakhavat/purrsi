package com.purrsi

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.NowPlayingInfo
import com.purrsi.data.UiLanguage
import com.purrsi.live.LiveState
import com.purrsi.ui.DynamicIslandNotchBar
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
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
import kotlin.math.abs

/**
 * v13.7.1 — regression test for "the Dynamic Island jerks to the left when I tap it or a message arrives".
 * Renders the island (with a split bubble: music + focus running) through event / expand / collapse
 * transitions and checks, frame by frame, that the pill stays horizontally centred.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V1371IslandStabilityTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var expanded by mutableStateOf(false)
    private var event by mutableStateOf<IslandEvent?>(null)

    private fun step(ms: Long) {
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(ms)
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(1))
    }

    @Test
    fun pillNeverShiftsSideways() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)
        compose.mainClock.autoAdvance = false
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var host: FrameLayout? = null
        var island: ComposeView? = null
        val media = NowPlayingInfo(isPlaying = true, title = "Blinding Lights", artist = "The Weeknd", appName = "Spotify", updatedAtMs = 0L)
        scenario.onActivity { act ->
            val frame = FrameLayout(act)
            val cv = ComposeView(act).apply {
                setContent {
                    DynamicIslandNotchBar(
                        catInside = false,
                        isExpanded = expanded,
                        liveState = LiveState.IDLE,
                        isLoadingChat = false,
                        statusText = null,
                        focusRemainingSecs = 600,
                        nowPlaying = media,
                        isFa = true,
                        islandEvent = event,
                        onToggleExpand = {},
                        onCatDropOut = {},
                        onRecallCatInside = {},
                        onToggleVoice = {},
                        onOpenFullHud = {}
                    )
                }
            }
            frame.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            (act.window.decorView as ViewGroup).addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            host = frame
            island = cv
        }
        repeat(30) { step(32) }

        val outDir = File(System.getProperty("user.dir") ?: ".", "build/skin-shots").apply { mkdirs() }
        val density = app.resources.displayMetrics.density
        val probeY = (14 * density).toInt()
        var worst = 0f
        var frames = 0
        var saved = 0

        // Emulates the compositor lag seen on One UI: the window is centred by the WM, but a freshly drawn
        // (re-sized) buffer is shown at the PREVIOUS frame's window position for a frame.
        var prevLeft = -1
        val widths = HashSet<Int>()
        fun sample(tag: String) {
            val v = host!!
            val cv = island!!
            val w = v.width
            val h = (420 * density).toInt().coerceAtMost(v.height)
            widths += cv.width
            val centredLeft = (w - cv.width) / 2
            val drawLeft = if (prevLeft < 0) centredLeft else prevLeft
            prevLeft = centredLeft
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(android.graphics.Color.MAGENTA)
            c.save(); c.translate(drawLeft.toFloat(), 0f); cv.draw(c); c.restore()
            // longest non-magenta run on the probe row = the pill (the bubble is a separate, shorter run)
            var bestL = -1; var bestR = -1; var runL = -1
            for (x in 0..w) {
                val inside = x < w && bmp.getPixel(x, probeY) != android.graphics.Color.MAGENTA
                if (inside && runL < 0) runL = x
                if (!inside && runL >= 0) {
                    if (x - runL > bestR - bestL) { bestL = runL; bestR = x }
                    runL = -1
                }
            }
            if (bestL >= 0) {
                val centre = (bestL + bestR) / 2f
                val off = abs(centre - w / 2f) / density
                if (off > worst) worst = off
                frames++
                if (off > 2f && saved < 6) {
                    File(outDir, "island_offcentre_${tag}_$saved.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    saved++
                }
            }
            if (tag.endsWith("_end")) File(outDir, "island_$tag.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        fun phase(tag: String, change: () -> Unit) {
            change()
            repeat(90) { step(16); sample(tag) }
            sample("${tag}_end")
        }

        phase("baseline") { }
        phase("event") { event = IslandEvent(IslandEventKind.NOTIFICATION, "Telegram", "سلام رفیق!") }
        phase("eventGone") { event = null }
        phase("expand") { expanded = true }
        phase("collapse") { expanded = false }

        scenario.close()
        println("[ISLAND] frames=$frames worstOffCentre=${"%.2f".format(worst)}dp")
        assertTrue("island never sampled ($frames)", frames > 200)
        println("[ISLAND] window widths seen: $widths")
        // v13.7.4: the island's window must NEVER change width (that is what made it shake on real devices)
        assertTrue("island window width changed: $widths", widths.size == 1)
        assertTrue("island pill shifted sideways by ${"%.1f".format(worst)}dp", worst <= 2f)
    }
}
