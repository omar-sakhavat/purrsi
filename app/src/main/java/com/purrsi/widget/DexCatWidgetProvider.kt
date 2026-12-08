package com.purrsi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.feature.cat.DexCatMood
import com.purrsi.ui.DexBidi
import com.purrsi.ui.Purrsi3DAtlasEngine

/**
 * Purrsi 1.1 (s4) — live cat widget: shows Purrsi in his current mood ([DexCatMood]); a tap pets him
 * (he purrs for a few seconds, then shows he's happy — and remembers it for the in-app cat too).
 */
class DexCatWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val v = build(context, null)
        for (id in appWidgetIds) runCatching { appWidgetManager.updateAppWidget(id, v) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PET) {
            DexCatMood.notePlay(context)
            pushAll(context, DexCatMood.Mood.PURRING)
            runCatching { com.purrsi.audio.PurrsiSoundEngine.play(context, com.purrsi.audio.PurrsiSoundEngine.Cue.TOGGLE_ON, volume = 0.35f) }
            val pending = goAsync()
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { pushAll(context, null) }
                pending.finish()
            }, 3_500L)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_PET = "app.purrsi.widget.PET"

        fun refreshAll(context: Context) = runCatching { pushAll(context, null) }

        private fun pushAll(context: Context, override: DexCatMood.Mood?) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexCatWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val v = build(context, override)
            for (id in ids) runCatching { mgr.updateAppWidget(id, v) }
        }

        private fun build(context: Context, override: DexCatMood.Mood?): RemoteViews {
            val isFa = runCatching { PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA }.getOrDefault(true)
            val mood = override ?: DexCatMood.current(context)
            val v = RemoteViews(context.packageName, R.layout.dex_cat_widget)
            v.setInt(R.id.cat_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            frame(context, mood)?.let { v.setImageViewBitmap(R.id.cat_img, it) }
            val text = when (mood) {
                DexCatMood.Mood.LOW_BATTERY -> {
                    val pct = DexCatMood.battery(context).pct
                    if (isFa) "باتری ${DexBidi.num(pct, true)}٪… شارژم کن 🔋" else "Battery $pct%… charge me 🔋"
                }
                else -> if (isFa) mood.fa else mood.en
            }
            v.setTextViewText(R.id.cat_mood, text)
            val pets = DexCatMood.petsToday(context)
            v.setTextViewText(
                R.id.cat_sub,
                when {
                    pets > 0 && isFa -> "امروز ${DexBidi.num(pets, true)} بار نوازشم کردی 💜"
                    pets > 0 -> "Petted $pets× today 💜"
                    isFa -> "برای نوازش بزن 🐾"
                    else -> "Tap to pet me 🐾"
                }
            )
            val pet = PendingIntent.getBroadcast(
                context, 4711,
                Intent(context, DexCatWidgetProvider::class.java).setAction(ACTION_PET),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.cat_root, pet)
            return v
        }

        /** One 192 px cell of the pose atlas (cols = 8). */
        private fun frame(context: Context, mood: DexCatMood.Mood): Bitmap? = runCatching {
            val atlas = Purrsi3DAtlasEngine.getAtlasBitmap(context, mood.atlas) ?: return null
            val cell = 192
            val cols = (atlas.width / cell).coerceAtLeast(1)
            val f = mood.frame.coerceIn(0, cols * (atlas.height / cell) - 1)
            Bitmap.createBitmap(atlas, (f % cols) * cell, (f / cols) * cell, cell, cell)
        }.getOrNull()
    }
}
