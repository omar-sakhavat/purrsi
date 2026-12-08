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
import com.purrsi.feature.memory.DexMemory
import com.purrsi.feature.memory.MemCat
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.ui.DexMemoryCard
import com.purrsi.ui.DexMorningBriefCard
import com.purrsi.ui.DexNotifDigestCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v13.15 — renders the wave-5 hub cards (morning brief, notification summary, memory) to build/skin-shots/wave5_*.png. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class, qualifiers = "w392dp-h1600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V1315Wave5ScreenshotTest {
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
        File(dir, "wave5_$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seed() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        android.provider.Settings.Secure.putString(
            app.contentResolver, "enabled_notification_listeners",
            android.content.ComponentName(app, DexNotificationListenerService::class.java).flattenToString()
        )
        DexMemory.clear(app)
        DexMemory.add(app, "اسم کاربر عمر است", MemCat.NAME, notify = false)
        DexMemory.add(app, "تولد مادرش ۱۲ حمل است", MemCat.DATES, notify = false)
        DexMemory.add(app, "پسرش احمد ۸ ساله است", MemCat.FAMILY, notify = false)
        DexMemory.add(app, "عاشق چای سبز و کتاب‌های تاریخی است", MemCat.LIKES, notify = false)
        DexMemory.add(app, "در هرات زندگی می‌کند", MemCat.PLACES, notify = false)
        DexNotifDigest.clear(app, wipe = true)
        val now = System.currentTimeMillis() - 60_000L
        DexNotifDigest.record(app, "org.telegram.messenger", "تلگرام", "علی", "سلام، فردا میای؟", "t1", now)
        DexNotifDigest.record(app, "org.telegram.messenger", "تلگرام", "مریم", "عکس‌ها رسید", "t2", now + 1000)
        DexNotifDigest.record(app, "org.telegram.messenger", "تلگرام", "علی", "منتظرم", "t1", now + 2000)
        DexNotifDigest.record(app, "com.whatsapp", "واتساپ", "احمد", "زنگ بزن", "w1", now + 3000)
        DexNotifDigest.record(app, "com.google.android.youtube", "یوتیوب", "ویدیوی تازه", "…", "y1", now + 4000)
    }

    @Test
    fun renderWave5CardsFa() {
        seed()
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexMorningBriefCard(isFa = true)
                Spacer(Modifier.height(14.dp))
                DexNotifDigestCard(isFa = true)
                Spacer(Modifier.height(14.dp))
                DexMemoryCard(isFa = true)
            }
        }
        drawWindows("fa")
    }

    @Test
    fun renderWave5CardsEn() {
        seed()
        show {
            Column(Modifier.background(Color(0xFF0B0D14)).width(392.dp).padding(12.dp)) {
                DexMemoryCard(isFa = false)
                Spacer(Modifier.height(14.dp))
                DexNotifDigestCard(isFa = false)
                Spacer(Modifier.height(14.dp))
                DexMorningBriefCard(isFa = false)
            }
        }
        drawWindows("en")
    }
}
