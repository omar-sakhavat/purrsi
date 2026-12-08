package com.purrsi.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.ui.DexBidi

/**
 * Purrsi 1.2 — Live focus-timer widget. While a focus session runs, a Chronometer counts down
 * (the launcher ticks it, so no battery drain); tapping opens the focus tab to start/stop.
 */
class DexFocusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val views = build(context)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
    }

    companion object {
        fun refreshAll(context: Context) = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexFocusWidgetProvider::class.java))
            if (ids != null && ids.isNotEmpty()) {
                val v = build(context)
                ids.forEach { mgr.updateAppWidget(it, v) }
            }
        }

        private fun build(context: Context): RemoteViews {
            val isFa = runCatching { PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA }.getOrDefault(true)
            val v = RemoteViews(context.packageName, R.layout.dex_focus_widget)
            v.setInt(R.id.focus_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            v.setTextViewText(R.id.focus_title, if (isFa) "تمرکز" else "Focus")

            val remSecs = runCatching { PurrsiPreferences.getRemainingFocusSeconds(context) }.getOrDefault(0)
            if (remSecs > 0) {
                val mins = (remSecs + 59) / 60
                val label = runCatching { PurrsiPreferences.getFocusLabel(context) }.getOrDefault("Focus")
                val base = SystemClock.elapsedRealtime() + (remSecs * 1000L)
                v.setChronometerCountDown(R.id.focus_chrono, true)
                v.setChronometer(R.id.focus_chrono, base, null, true)
                v.setTextViewText(
                    R.id.focus_sub,
                    if (isFa) "${DexBidi.num(mins, true)} دقیقه باقی — $label" else "$mins min left · $label"
                )
            } else {
                v.setChronometerCountDown(R.id.focus_chrono, false)
                v.setChronometer(R.id.focus_chrono, SystemClock.elapsedRealtime(), null, false)
                v.setTextViewText(
                    R.id.focus_chrono,
                    if (isFa) "۲۵د" else "25m"
                )
                v.setTextViewText(
                    R.id.focus_sub,
                    if (isFa) "برای تمرکز بزن" else "Tap to focus"
                )
            }
            v.setOnClickPendingIntent(R.id.focus_root, DexWidgetKit.openIntent(context, 47404, tab = 2, subTab = 1))
            return v
        }
    }
}
