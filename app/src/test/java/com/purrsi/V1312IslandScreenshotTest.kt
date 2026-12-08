package com.purrsi

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.NowPlayingInfo
import com.purrsi.feature.island.ClockState
import com.purrsi.feature.island.DexDownload
import com.purrsi.feature.island.DexNav
import com.purrsi.feature.island.DexTimers
import com.purrsi.feature.island.StopwatchState
import com.purrsi.live.LiveState
import com.purrsi.ui.DexIslandToolsCard
import com.purrsi.ui.DynamicIslandNotchBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v13.12 — renders the wave-3 island activities + the island tools card to build/skin-shots/wave3_*.png. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h1500dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V1312IslandScreenshotTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun show(content: @Composable () -> Unit): ActivityScenario<ComponentActivity> {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val ai = android.content.pm.ActivityInfo().apply {
            name = ComponentActivity::class.java.name
            packageName = app.packageName
            theme = android.R.style.Theme_Material_NoActionBar
        }
        shadowOf(app.packageManager).addOrUpdateActivity(ai)
        compose.mainClock.autoAdvance = false
        val sc = ActivityScenario.launch(ComponentActivity::class.java)
        sc.onActivity { it.setContent { content() } }
        return sc
    }

    @Suppress("UNCHECKED_CAST")
    private fun drawWindows(name: String) {
        repeat(40) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeBy(50)
            org.robolectric.shadows.ShadowLooper.shadowMainLooper().idleFor(java.time.Duration.ofMillis(1))
        }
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
        val dir = File(System.getProperty("user.dir") ?: ".", "build/skin-shots").apply { mkdirs() }
        File(dir, "wave3_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A Maps-like white turn-right arrow on a transparent background. */
    private fun arrowBitmap(): Bitmap {
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 12f; strokeJoin = Paint.Join.ROUND }
        c.drawPath(Path().apply { moveTo(34f, 88f); lineTo(34f, 44f); lineTo(70f, 44f) }, p)
        val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        c.drawPath(Path().apply { moveTo(66f, 24f); lineTo(90f, 44f); lineTo(66f, 64f); close() }, f)
        return b
    }

    @Composable
    private fun Island(
        clock: ClockState? = null, nav: DexNav? = null, download: DexDownload? = null, downloads: Int = 0,
        media: NowPlayingInfo? = null, live: LiveState = LiveState.IDLE
    ) {
        DynamicIslandNotchBar(
            catInside = false, isExpanded = false, liveState = live, isLoadingChat = false, statusText = null,
            nowPlaying = media, isFa = true, clock = clock, nav = nav, download = download, downloadCount = downloads,
            onToggleExpand = {}, onCatDropOut = {}, onRecallCatInside = {}, onToggleVoice = {}, onOpenFullHud = {}
        )
    }

    @Test
    fun renderIslandActivities() {
        val now = System.currentTimeMillis()
        val timer = ClockState(DexTimers.startTimer(9 * 60_000L + 41_000L, "چای", now))
        val paused = ClockState(DexTimers.pause(DexTimers.startTimer(25 * 60_000L, "", now - 60_000L), now))
        val sw = ClockState(stopwatch = StopwatchState(startAtMs = now - 83_400L, running = true, laps = listOf(40_000L)))
        val navTxt = DexNav("۲۰۰ متر", "به راست بپیچید، جادهٔ مخابرات", "۱۰:۴۵", "↱", arrowBitmap(), null, now)
        val navGlyph = DexNav("350 m", "Keep left toward Kabul Road", "18:02", "↖", null, null, now)
        val dl = DexDownload("k", "Chrome", "Purrsi-v13.12.0-Signed.apk", 45, now)
        val media = NowPlayingInfo(isPlaying = true, title = "Blinding Lights", artist = "The Weeknd", appName = "Spotify", updatedAtMs = 0L)
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(vertical = 8.dp)) {
                Island(clock = timer); Spacer(Modifier.height(10.dp))
                Island(clock = paused); Spacer(Modifier.height(10.dp))
                Island(clock = sw); Spacer(Modifier.height(10.dp))
                Island(nav = navTxt, clock = timer); Spacer(Modifier.height(10.dp))
                Island(nav = navGlyph); Spacer(Modifier.height(10.dp))
                Island(download = dl, downloads = 2, media = media); Spacer(Modifier.height(10.dp))
                Island(nav = navTxt, live = LiveState.LISTENING)
            }
        }
        drawWindows("islands")
    }

    @Test
    fun renderIslandToolsCard() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        DexTimers.ensureLoaded(app)
        DexTimers.start(app, 9 * 60_000L + 41_000L, "چای")
        DexTimers.toggleStopwatch(app)
        DexTimers.lap(app)
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexIslandToolsCard(isFa = true)
            }
        }
        drawWindows("tools_card")
    }
}
