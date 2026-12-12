package com.purrsi

import android.graphics.Bitmap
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
import com.purrsi.feature.island.ClockState
import com.purrsi.feature.island.DexTimers
import com.purrsi.live.LiveState
import com.purrsi.ui.DynamicIslandNotchBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.1 — the expanded island, rendered.
 *
 * The regression this exists for: the expanded island was a black box with only its header. Nobody
 * could see that in a unit test of state or sizes, because every size was correct and the *measurement*
 * was wrong (a weighted row inside an unbounded height resolves to zero). Only a picture shows it, so
 * the expanded state now produces a picture on every CI run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h1500dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V190ExpandedIslandScreenshotTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun show(content: @Composable () -> Unit) {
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
    }

    @Suppress("UNCHECKED_CAST")
    private fun draw(name: String) {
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
        File(dir, "island_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Island(expanded: Boolean, clock: ClockState? = null, live: LiveState = LiveState.IDLE) {
        DynamicIslandNotchBar(
            catInside = false, isExpanded = expanded, liveState = live, isLoadingChat = false, statusText = null,
            nowPlaying = null, isFa = true, clock = clock, nav = null, download = null, downloadCount = 0,
            onToggleExpand = {}, onCatDropOut = {}, onRecallCatInside = {}, onToggleVoice = {}, onOpenFullHud = {}
        )
    }

    @Test
    fun renderExpandedIsland() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        DexTimers.ensureLoaded(app)
        val timer = ClockState(DexTimers.startTimer(18 * 60_000L, "تمرکز", System.currentTimeMillis()))
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(vertical = 8.dp)) {
                Island(expanded = true); Spacer(Modifier.height(10.dp))
                Island(expanded = true, clock = timer); Spacer(Modifier.height(10.dp))
                Island(expanded = true, live = LiveState.LISTENING)
            }
        }
        draw("expanded")
    }
}
