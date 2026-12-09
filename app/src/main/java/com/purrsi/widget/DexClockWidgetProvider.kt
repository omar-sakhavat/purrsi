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
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.feature.today.DexHijri
import com.purrsi.ui.DexBidi
import java.time.ZonedDateTime
import java.util.Calendar

/**
 * Purrsi 1.2 — Big clock widget: live time (TextClock, no battery drain), Shamsi + Hijri date,
 * and the cached weather. Refreshes the date/weather on a slow cadence; the clock itself ticks
 * in the launcher via TextClock.
 */
class DexClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val views = build(context)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
    }

    companion object {
        fun refreshAll(context: Context) = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexClockWidgetProvider::class.java))
            if (ids != null && ids.isNotEmpty()) {
                val v = build(context)
                ids.forEach { mgr.updateAppWidget(it, v) }
            }
        }

        private fun fa(s: String, isFa: Boolean): String =
            if (isFa) s.map { c -> if (c in '0'..'9') '۰' + (c - '0') else c }.joinToString("") else s

        private fun build(context: Context): RemoteViews {
            val isFa = runCatching { PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA }.getOrDefault(true)
            val city = DexDayPrefs.city(context)
            val v = RemoteViews(context.packageName, R.layout.dex_clock_widget)
            v.setInt(R.id.clock_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)

            // Weather (cached, offline-first)
            val w = runCatching { DexDayPrefs.cachedWeather(context, city) }.getOrNull()
            v.setTextViewText(R.id.clock_wx, w?.let { "${fa(it.tempC.toInt().toString(), isFa)}° ${it.label(isFa)}" } ?: "")

            // Shamsi date + Hijri
            val cal = Calendar.getInstance()
            val hijri = DexHijri.of(java.time.LocalDate.now(), DexFaithPrefs.hijriOffset(context))
            val dateLine = if (isFa) com.purrsi.feature.today.DexCalendar.fullDate(cal, DexDayPrefs.isAfghanCalendar(context))
            else java.text.SimpleDateFormat("EEE, d MMM yyyy", java.util.Locale.US).format(cal.time)
            v.setTextViewText(R.id.clock_date, dateLine)
            v.setTextViewText(R.id.clock_hijri, DexHijri.format(hijri, isFa))

            v.setOnClickPendingIntent(R.id.clock_root, DexWidgetKit.openIntent(context, 47401, tab = 2, subTab = 0))
            return v
        }
    }
}
