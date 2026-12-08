package com.purrsi.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.feature.control.DexLife
import com.purrsi.ui.DexBidi

/**
 * Purrsi 1.2 — Today's steps widget with a progress ring ([android.widget.ProgressBar] ring).
 * Reads the cached step total from [DexLife]. Requires the ACTIVITY_RECOGNITION permission,
 * which is already declared in the manifest; if it is not granted the widget shows a hint that
 * tapping opens the app to grant it. Offline-first — no network.
 */
class DexStepsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val views = build(context)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
    }

    companion object {
        private const val DEFAULT_GOAL = 6000

        fun refreshAll(context: Context) = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexStepsWidgetProvider::class.java))
            if (ids != null && ids.isNotEmpty()) {
                val v = build(context)
                ids.forEach { mgr.updateAppWidget(it, v) }
            }
        }

        private fun build(context: Context): RemoteViews {
            val isFa = runCatching { PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA }.getOrDefault(true)
            val v = RemoteViews(context.packageName, R.layout.dex_steps_widget)
            v.setInt(R.id.steps_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)

            val hasSensor = runCatching { DexLife.hasStepSensor(context) }.getOrDefault(false)
            val permOk = runCatching { DexLife.stepPermOk(context) }.getOrDefault(false)

            val steps = if (hasSensor && permOk) runCatching { DexLife.stepsToday(context) }.getOrNull() else null

            if (steps == null) {
                v.setTextViewText(R.id.steps_count, "—")
                v.setTextViewText(R.id.steps_sub, if (isFa) "برای شمارش قدم بزن" else "Tap to count steps")
                v.setInt(R.id.steps_ring, "setProgress", 0)
            } else {
                val goal = DEFAULT_GOAL
                val pct = ((steps.toFloat() / goal) * 100f).coerceIn(0f, 100f).toInt()
                v.setTextViewText(R.id.steps_count, DexBidi.num(steps, isFa))
                v.setInt(R.id.steps_ring, "setProgress", pct)
                val km = (steps * 0.75 / 1000.0)
                val kcal = (steps * 0.04).toInt()
                val kmS = java.lang.String.format(java.util.Locale.US, "%.1f", km).replace('.', '٫')
                v.setTextViewText(
                    R.id.steps_sub,
                    if (isFa) "$kmS کیلومتر · ${DexBidi.num(kcal, true)} کالری"
                    else "$kmS km · $kcal kcal"
                )
            }
            v.setTextViewText(R.id.steps_lbl, if (isFa) "قدم امروز" else "Steps today")
            // Tap opens the life tab to grant the permission / start counting
            v.setOnClickPendingIntent(R.id.steps_root, DexWidgetKit.openIntent(context, 47406, tab = 1, subTab = -1))
            return v
        }
    }
}
