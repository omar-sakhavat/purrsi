package com.purrsi.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.cat.DexCatMood
import com.purrsi.ui.DexBidi
import com.purrsi.ui.Purrsi3DAtlasEngine
import java.util.concurrent.atomic.AtomicInteger

/**
 * Purrsi 1.2 — Live cat widget with mood frame and a "talk to Purrsi" button.
 *
 * Real (but battery-friendly) animation: every few seconds the launcher is nudged via an inexact
 * alarm and we push the next atlas frame, so Purrsi visibly animate (blink / ear / idle) without
 * a running animation loop draining the battery. Tapping the cat pets him; the talk button opens
 * the voice tab.
 */
class DexCatLiveWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val views = build(context, 0)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
        scheduleFrame(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_FRAME) {
            onFrame(context)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onDisabled(context: Context) {
        runCatching {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(frameIntent(context))
        }
    }

    private fun onFrame(context: Context) {
        val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
        val ids = mgr.getAppWidgetIds(ComponentName(context, DexCatLiveWidgetProvider::class.java))
        if (ids.isEmpty()) {
            cancelFrame(context)
            return
        }
        val idx = FRAME_INDEX.incrementAndGet()
        val views = build(context, idx)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
        scheduleFrame(context)
    }

    private fun scheduleFrame(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val whenMs = SystemClock.elapsedRealtime() + FRAME_INTERVAL_MS
            am.set(AlarmManager.ELAPSED_REALTIME, whenMs, frameIntent(context))
        }.onFailure { DexDiagLog.record("WIDGET", "catlive schedule failed: ${it.javaClass.simpleName}") }
    }

    private fun cancelFrame(context: Context) {
        runCatching { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(frameIntent(context)) }
    }

    companion object {
        const val ACTION_FRAME = "app.purrsi.CATLIVE_FRAME"
        private const val REQ_FRAME = 47410
        private const val FRAME_INTERVAL_MS = 2_600L
        private val FRAME_INDEX = AtomicInteger(0)

        fun refreshAll(context: Context) = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexCatLiveWidgetProvider::class.java))
            if (ids != null && ids.isNotEmpty()) {
                val v = build(context, FRAME_INDEX.get())
                ids.forEach { mgr.updateAppWidget(it, v) }
            }
        }

        private fun build(context: Context, frameOffset: Int): RemoteViews {
            val isFa = runCatching { PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA }.getOrDefault(true)
            val mood = DexCatMood.current(context)
            val v = RemoteViews(context.packageName, R.layout.dex_catlive_widget)
            v.setInt(R.id.catlive_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)

            frame(context, mood, frameOffset)?.let { v.setImageViewBitmap(R.id.catlive_img, it) }

            val text = when (mood) {
                DexCatMood.Mood.LOW_BATTERY -> {
                    val pct = DexCatMood.battery(context).pct
                    if (isFa) "باتری ${DexBidi.num(pct, true)}٪… شارژم کن 🔋" else "Battery $pct%… charge me 🔋"
                }
                else -> if (isFa) mood.fa else mood.en
            }
            v.setTextViewText(R.id.catlive_mood, text)
            val pets = DexCatMood.petsToday(context)
            v.setTextViewText(
                R.id.catlive_sub,
                when {
                    pets > 0 && isFa -> "امروز ${DexBidi.num(pets, true)} بار نوازشم کردی 💜"
                    pets > 0 -> "Petted $pets× today 💜"
                    isFa -> "برای نوازش بزن 🐾"
                    else -> "Tap to pet me 🐾"
                }
            )
            v.setTextViewText(R.id.catlive_talk_lbl, if (isFa) "با پرسی بگو" else "Talk to Purrsi")
            v.setOnClickPendingIntent(R.id.catlive_talk, DexWidgetKit.openIntent(context, 47405, tab = 0, subTab = -1))
            // Tapping the cat itself pets him (same as the classic cat widget)
            v.setOnClickPendingIntent(
                R.id.catlive_img,
                PendingIntent.getBroadcast(
                    context, 4712,
                    Intent(context, DexCatWidgetProvider::class.java).setAction(DexCatWidgetProvider.ACTION_PET),
                    DexWidgetKit.immutableFlags()
                )
            )
            return v
        }

        /**
         * One 192 px cell of the pose atlas, advanced by [frameOffset] so the launcher shows a
         * sequence of frames (animation). Frames wrap around within the atlas.
         */
        private fun frame(context: Context, mood: DexCatMood.Mood, frameOffset: Int): Bitmap? = runCatching {
            val atlas = Purrsi3DAtlasEngine.getAtlasBitmap(context, mood.atlas) ?: return null
            val cell = 192
            val cols = (atlas.width / cell).coerceAtLeast(1)
            val rows = (atlas.height / cell).coerceAtLeast(1)
            val total = cols * rows
            val base = mood.frame.coerceIn(0, total - 1)
            val f = (base + frameOffset) % total
            Bitmap.createBitmap(atlas, (f % cols) * cell, (f / cols) * cell, cell, cell)
        }.getOrNull()

        private fun frameIntent(c: Context): PendingIntent =
            PendingIntent.getBroadcast(
                c, REQ_FRAME,
                Intent(c, DexCatLiveWidgetProvider::class.java).setAction(ACTION_FRAME),
                DexWidgetKit.immutableFlags()
            )
    }
}
