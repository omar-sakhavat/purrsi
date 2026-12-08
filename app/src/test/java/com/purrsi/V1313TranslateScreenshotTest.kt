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
import com.purrsi.feature.island.DexNav
import com.purrsi.feature.translate.CaptionLine
import com.purrsi.feature.translate.CaptionSource
import com.purrsi.feature.translate.CaptionState
import com.purrsi.feature.translate.DexCaptions
import com.purrsi.live.LiveState
import com.purrsi.ui.DexCaptionBubble
import com.purrsi.ui.DexLiveCaptionsCard
import com.purrsi.ui.DexTranslatorCard
import com.purrsi.ui.DynamicIslandNotchBar
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v13.13 — renders the wave-4 island states, caption bubbles and cards to build/skin-shots/wave4_*.png. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h1600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V1313TranslateScreenshotTest {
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
        File(dir, "wave4_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val now = System.currentTimeMillis()
    private val line = CaptionLine(1, "Excuse me, where is the nearest pharmacy?", "ببخشید، نزدیک‌ترین داروخانه کجاست؟", "en", now)
    private val faLine = CaptionLine(2, "امروز هوا خیلی خوب است، بریم بیرون.", "", "fa", now)

    @Composable
    private fun Island(
        captions: CaptionState? = null, nav: DexNav? = null, live: LiveState = LiveState.IDLE,
        interpreter: String? = null, event: IslandEvent? = null
    ) {
        DynamicIslandNotchBar(
            catInside = false, isExpanded = false, liveState = live, isLoadingChat = false, statusText = null,
            isFa = true, nav = nav, captions = captions, interpreterLabel = interpreter, islandEvent = event,
            onToggleExpand = {}, onCatDropOut = {}, onRecallCatInside = {}, onToggleVoice = {}, onOpenFullHud = {}
        )
    }

    @Test
    fun renderIslandsAndBubbles() {
        val cc = CaptionState(active = true, source = CaptionSource.MIC, lines = listOf(line), hearing = true, startedAt = now)
        val ccMedia = cc.copy(source = CaptionSource.MEDIA, hearing = false)
        val nav = DexNav("۲۰۰ متر", "به راست بپیچید", "۱۰:۴۵", "↱", null, null, now)
        val ev = IslandEvent(IslandEventKind.TRANSLATED, "Excuse me, where is the nearest pharmacy? I need some medicine.", "🌍 ترجمه به انگلیسی")
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(vertical = 8.dp)) {
                Island(captions = cc); Spacer(Modifier.height(10.dp))
                Island(captions = ccMedia, nav = nav); Spacer(Modifier.height(10.dp))
                Island(live = LiveState.LISTENING, interpreter = "🌍 انگلیسی"); Spacer(Modifier.height(10.dp))
                Island(live = LiveState.THINKING, interpreter = "🌍 انگلیسی"); Spacer(Modifier.height(10.dp))
                Island(event = ev); Spacer(Modifier.height(14.dp))
                Column(Modifier.padding(horizontal = 12.dp)) {
                    DexCaptionBubble(CaptionState(active = true, source = CaptionSource.MIC, hearing = true), isFa = true); Spacer(Modifier.height(10.dp))
                    DexCaptionBubble(cc, isFa = true); Spacer(Modifier.height(10.dp))
                    DexCaptionBubble(cc.copy(lines = listOf(faLine), source = CaptionSource.MEDIA), isFa = true); Spacer(Modifier.height(10.dp))
                    DexCaptionBubble(CaptionState(active = true, error = "سهمیهٔ رایگان امروز تمام شده؛ حدود ساعت ۱۱:۳۰ دوباره شارژ می‌شود."), isFa = true)
                }
            }
        }
        drawWindows("islands")
    }

    @Test
    fun renderCards() {
        DexCaptions.previewState(CaptionState(active = true, source = CaptionSource.MEDIA, lines = listOf(faLine, line), startedAt = now))
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexTranslatorCard(isFa = true, runningLang = null, lastLine = null, onStart = {}, onStop = {})
                Spacer(Modifier.height(12.dp))
                DexLiveCaptionsCard(isFa = true)
            }
        }
        drawWindows("cards")
        DexCaptions.previewState(CaptionState())
    }
}
