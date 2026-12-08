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
import com.purrsi.feature.pet.GameStar
import com.purrsi.feature.pet.StarGameState
import com.purrsi.feature.vision.DexScreenSee
import com.purrsi.feature.voicenotes.DexVoiceNotes
import com.purrsi.feature.voicenotes.RecState
import com.purrsi.live.LiveState
import com.purrsi.ui.DexCameraTranslateCard
import com.purrsi.ui.DexPetCard
import com.purrsi.ui.DexScreenSeeCard
import com.purrsi.ui.DexVoiceNotesCard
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

/** v14.0 — renders the wave-6 hub cards + the new island modes to build/skin-shots/wave6_*.png. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h1600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V140Wave6ScreenshotTest {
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
        File(dir, "wave6_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seed() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val now = System.currentTimeMillis()
        DexVoiceNotes.clearAll(app)
        DexVoiceNotes.addForTest(app, "فردا ساعت ده با احمد جلسه دارم؛ باید گزارش ماهانه را هم ببرم و بعدش بروم بانک.", "جلسهٔ ساعت ده با احمد و بردن گزارش ماهانه", 42_000, now - 3 * 86_400_000L)
        DexVoiceNotes.addForTest(app, "نان، شیر، تخم مرغ و چای سبز بخرم.", "خرید نان، شیر، تخم مرغ و چای", 9_000, now - 2 * 3_600_000L)
        DexVoiceNotes.addForTest(app, "Call the landlord about the water heater before Friday.", "Call the landlord about the water heater", 6_000, now - 20 * 60_000L, "en")
        DexScreenSee.previewDone(
            "این صفحهٔ تنظیمات وای‌فای است و پیام «رمز اشتباه است» نشان می‌دهد. روی نام شبکه بزنید، «فراموش کردن» را انتخاب کنید و دوباره با رمز درست وصل شوید.",
            "Gemini"
        )
    }

    private val sample = Triple(
        "PHARMACY\nOPEN 24 HOURS\nPlease ring the bell",
        "en",
        "داروخانه\nشبانه‌روزی باز است\nلطفاً زنگ را بزنید"
    )

    @Test
    fun renderWave6CardsFa() {
        seed()
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexVoiceNotesCard(isFa = true)
                Spacer(Modifier.height(14.dp))
                DexCameraTranslateCard(isFa = true, preview = sample)
                Spacer(Modifier.height(14.dp))
                DexScreenSeeCard(isFa = true)
            }
        }
        drawWindows("fa")
    }

    @Test
    fun renderWave6CardsEn() {
        seed()
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexCameraTranslateCard(isFa = false)
                Spacer(Modifier.height(14.dp))
                DexScreenSeeCard(isFa = false)
                Spacer(Modifier.height(14.dp))
                DexVoiceNotesCard(isFa = false)
            }
        }
        drawWindows("en")
    }

    @Test
    fun renderPetCard() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        app.getSharedPreferences("purr_pet", android.content.Context.MODE_PRIVATE).edit().clear().putInt("star_best", 27).commit()
        com.purrsi.feature.pet.DexPetLife.resetForTest()
        com.purrsi.feature.pet.DexPetLife.update(app) { it.copy(edgeWalk = false) }
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexPetCard(isFa = true)
                Spacer(Modifier.height(14.dp))
                DexPetCard(isFa = false)
            }
        }
        drawWindows("pet")
    }

    @Composable
    private fun Island(rec: RecState? = null, game: StarGameState? = null, event: IslandEvent? = null, fa: Boolean = true) {
        DynamicIslandNotchBar(
            catInside = false, isExpanded = false, liveState = LiveState.IDLE, isLoadingChat = false, statusText = null,
            isFa = fa, recording = rec, game = game, islandEvent = event,
            onToggleExpand = {}, onCatDropOut = {}, onRecallCatInside = {}, onToggleVoice = {}, onOpenFullHud = {}
        )
    }

    @Test
    fun renderWave6Islands() {
        val now = System.currentTimeMillis()
        val rec = RecState(recording = true, startedAt = now, elapsedMs = 83_000L)
        val game = StarGameState(
            active = true, startedAt = now - 9_000L, endsAt = now + 21_000L, now = now, score = 12, best = 27, combo = 2,
            stars = listOf(
                GameStar(1, 0.38f, 0.42f, now - 200L, 1_400L, golden = false),
                GameStar(2, 0.62f, 0.62f, now - 900L, 1_400L, golden = true)
            ),
            pop = Triple(0.5f, 0.5f, 3), popAt = now - 150L
        )
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(vertical = 8.dp)) {
                Island(rec = rec); Spacer(Modifier.height(10.dp))
                Island(rec = rec, fa = false); Spacer(Modifier.height(10.dp))
                Island(game = game); Spacer(Modifier.height(10.dp))
                Island(event = IslandEvent(IslandEventKind.VOICE_NOTE, "یادداشت صوتی ذخیره شد", "خرید نان، شیر، تخم مرغ و چای")); Spacer(Modifier.height(10.dp))
                Island(event = IslandEvent(IslandEventKind.SCREEN, "این صفحهٔ تنظیمات وای‌فای است و پیام «رمز اشتباه است» نشان می‌دهد.", "👁 جواب کامل در اعلان")); Spacer(Modifier.height(10.dp))
                Island(event = IslandEvent(IslandEventKind.GAME_OVER, "امتیاز: ۱۸", "🏆 رکورد تازه!"))
            }
        }
        drawWindows("islands")
    }
}
