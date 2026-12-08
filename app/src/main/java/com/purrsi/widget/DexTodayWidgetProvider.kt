package com.purrsi.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.purrsi.MainActivity
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.today.DexCalendar
import com.purrsi.feature.today.DexCity
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.feature.today.DexHijri
import com.purrsi.feature.today.DexOccasions
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexRamadan
import com.purrsi.feature.today.DexRates
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.feature.today.DexWeather
import com.purrsi.feature.today.OccRegion
import com.purrsi.feature.today.PrayerSlot
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/** Pure, testable widget model. */
data class TodayWidgetState(
    val date: String,
    val sub: String,
    val nextLabel: String,
    val nextAtMs: Long,
    val highlight: Int,
    val labels: List<String>,
    val times: List<String>,
    val footer: String,
    val refreshAtMs: Long
)

/**
 * v13.11 — 4×2 "Today" home-screen widget. The countdown is a RemoteViews Chronometer, so it ticks live without
 * waking the app; one alarm refreshes the widget when the next prayer (or midnight) passes.
 */
class DexTodayWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        update(context, appWidgetManager, appWidgetIds)
        backgroundRefreshIfStale(context.applicationContext)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TICK) refreshAll(context)
    }

    override fun onDisabled(context: Context) {
        runCatching { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(tickIntent(context)) }
    }

    private fun backgroundRefreshIfStale(app: Context) {
        val city = DexDayPrefs.city(app)
        val wxStale = !DexDayPrefs.isFresh(DexDayPrefs.cachedWeather(app, city))
        val ratesStale = !DexRatesRepo.isFresh(DexRatesRepo.cached(app))
        if (!wxStale && !ratesStale) return
        val pending = goAsync()
        Thread {
            try {
                if (wxStale) runCatching { DexDayPrefs.fetchWeather(app, city) }
                if (ratesStale) runCatching { DexRatesRepo.fetch(app) }
                refreshAll(app)
            } finally {
                runCatching { pending.finish() }
            }
        }.apply { name = "purr-today-widget"; isDaemon = true }.start()
    }

    companion object {
        const val ACTION_TICK = "app.purrsi.TODAY_WIDGET_TICK"
        private const val REQ_TICK = 47_330
        private const val REQ_OPEN = 47_331
        private val SLOTS = PrayerSlot.entries.toList()

        private fun fa(s: String, isFa: Boolean): String =
            if (isFa) s.map { c -> if (c in '0'..'9') '۰' + (c - '0') else c }.joinToString("") else s

        fun computeState(
            city: DexCity,
            now: ZonedDateTime,
            isFa: Boolean,
            afghan: Boolean,
            hijriOffset: Int,
            ramadanAuto: Boolean,
            cal: Calendar = Calendar.getInstance()
        ): TodayWidgetState {
            val zone = ZoneId.of(city.tz)
            val local = now.withZoneSameInstant(zone)
            val date = local.toLocalDate()
            val day = DexPrayerTimes.compute(city, date)
            val nowMin = local.hour * 60 + local.minute
            val nextToday = day.next(nowMin)
            val (slot, nextAt) = if (nextToday != null) {
                nextToday to date.atStartOfDay(zone).plusMinutes((day.minutes[nextToday] ?: 0).toLong())
            } else {
                val tmr = date.plusDays(1)
                PrayerSlot.FAJR to tmr.atStartOfDay(zone).plusMinutes((DexPrayerTimes.compute(city, tmr).minutes[PrayerSlot.FAJR] ?: 0).toLong())
            }
            val nextAtMs = nextAt.toInstant().toEpochMilli()
            val midnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

            val hijri = DexHijri.of(date, hijriOffset)
            val dateLine = if (isFa) DexCalendar.fullDate(cal, afghan)
            else java.text.SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(cal.time)
            val sub = if (isFa) "${DexCalendar.weekdays[cal.get(Calendar.DAY_OF_WEEK) - 1]}، ${DexHijri.format(hijri, true)}"
            else "${DexCalendar.fullDate(cal, afghan)} · ${DexHijri.format(hijri, false)}"

            val nextLabel = when {
                slot == PrayerSlot.SUNRISE -> if (isFa) "تا طلوع آفتاب" else "Sunrise in"
                isFa -> "تا اذان ${slot.label(true, afghan)}"
                else -> "${slot.label(false, afghan)} in"
            }

            val region = OccRegion.of(city)
            val todays = DexOccasions.on(date, region, hijriOffset)
            val footer = when {
                todays.isNotEmpty() -> (if (isFa) "امروز: " else "Today: ") + todays.joinToString(" · ") { it.emoji + " " + it.name(isFa) }
                ramadanAuto && DexRamadan.isRamadan(date, hijriOffset) -> {
                    val d = DexRamadan.dayOf(date, hijriOffset)
                    if (isFa) "🌙 رمضان، روز ${fa(d.toString(), true)}، افطار ${fa(day.hhmm(PrayerSlot.MAGHRIB), true)}"
                    else "🌙 Ramadan day $d · Iftar ${day.hhmm(PrayerSlot.MAGHRIB)}"
                }
                else -> DexOccasions.next(date, region, hijriOffset, 45)?.let { (nd, o) ->
                    val days = (nd.toEpochDay() - date.toEpochDay()).toInt()
                    val w = if (isFa) (if (days == 1) "فردا" else "${fa(days.toString(), true)} روز دیگر") else (if (days == 1) "Tomorrow" else "In $days days")
                    "📅 $w: " + o.joinToString(" · ") { it.emoji + " " + it.name(isFa) }
                } ?: ""
            }

            return TodayWidgetState(
                date = dateLine,
                sub = sub,
                nextLabel = nextLabel,
                nextAtMs = nextAtMs,
                highlight = if (nextToday != null) SLOTS.indexOf(slot) else SLOTS.indexOf(PrayerSlot.FAJR),
                labels = SLOTS.map { it.label(isFa, afghan) },
                times = SLOTS.map { fa(day.hhmm(it), isFa) },
                footer = footer,
                refreshAtMs = minOf(nextAtMs + 1_500L, midnight + 1_000L)
            )
        }

        private fun rateLine(r: DexRates?, city: DexCity, isFa: Boolean): String {
            if (r == null) return ""
            val base = if (OccRegion.of(city) == OccRegion.IR) "IRT" else "AFN"
            val v = r.convert(1.0, "USD", base) ?: return ""
            return if (isFa) "💵 ${DexRatesRepo.fmt(v, true)}" else "💵 ${DexRatesRepo.fmt(v, false)} $base"
        }

        private fun weatherLine(w: DexWeather?, isFa: Boolean): String =
            w?.let { "${it.emoji()} ${fa(it.tempC.roundToInt().toString(), isFa)}°" } ?: ""

        fun build(context: Context, now: ZonedDateTime = ZonedDateTime.now()): Pair<RemoteViews, TodayWidgetState> {
            val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
            val city = DexDayPrefs.city(context)
            val st = computeState(
                city, now, isFa, DexDayPrefs.isAfghanCalendar(context),
                DexFaithPrefs.hijriOffset(context), DexFaithPrefs.ramadan(context).auto
            )
            val v = RemoteViews(context.packageName, R.layout.dex_today_widget)
            v.setInt(R.id.today_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            v.setTextViewText(R.id.today_date, st.date)
            v.setTextViewText(R.id.today_sub, st.sub)
            v.setTextViewText(R.id.today_wx, weatherLine(DexDayPrefs.cachedWeather(context, city), isFa))
            v.setTextViewText(R.id.today_next_label, st.nextLabel)
            val base = SystemClock.elapsedRealtime() + (st.nextAtMs - System.currentTimeMillis())
            v.setChronometerCountDown(R.id.today_next_chrono, true)
            v.setChronometer(R.id.today_next_chrono, base, null, true)
            val cellIds = intArrayOf(R.id.today_cell_0, R.id.today_cell_1, R.id.today_cell_2, R.id.today_cell_3, R.id.today_cell_4, R.id.today_cell_5)
            val lblIds = intArrayOf(R.id.today_lbl_0, R.id.today_lbl_1, R.id.today_lbl_2, R.id.today_lbl_3, R.id.today_lbl_4, R.id.today_lbl_5)
            val timeIds = intArrayOf(R.id.today_time_0, R.id.today_time_1, R.id.today_time_2, R.id.today_time_3, R.id.today_time_4, R.id.today_time_5)
            for (i in 0 until 6) {
                v.setTextViewText(lblIds[i], st.labels[i])
                v.setTextViewText(timeIds[i], st.times[i])
                val next = i == st.highlight
                v.setInt(cellIds[i], "setBackgroundResource", if (next) R.drawable.dex_widget_tile_next else R.drawable.dex_widget_tile_bg)
                v.setTextColor(lblIds[i], if (next) 0xFF2DD4BF.toInt() else 0xFF9CA3AF.toInt())
            }
            v.setTextViewText(R.id.today_footer, st.footer)
            v.setTextViewText(R.id.today_rate, rateLine(DexRatesRepo.cached(context), city, isFa))
            v.setOnClickPendingIntent(R.id.today_root, openIntent(context))
            return v to st
        }

        private fun openIntent(c: Context): PendingIntent {
            val i = Intent(c, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", 2)
                putExtra("open_sub_tab", 0)
            }
            return PendingIntent.getActivity(c, REQ_OPEN, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun tickIntent(c: Context): PendingIntent =
            PendingIntent.getBroadcast(
                c, REQ_TICK, Intent(c, DexTodayWidgetProvider::class.java).setAction(ACTION_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        private fun update(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            runCatching {
                val (views, st) = build(context)
                ids.forEach { mgr.updateAppWidget(it, views) }
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val pi = tickIntent(context)
                val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC, st.refreshAtMs, pi)
                else am.setWindow(AlarmManager.RTC, st.refreshAtMs, 60_000L, pi)
            }.onFailure { DexDiagLog.record("WIDGET", "today update failed: ${it.javaClass.simpleName}: ${it.message}") }
        }

        /** Safe to call from anywhere (no-op when no widget is placed). */
        fun refreshAll(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, DexTodayWidgetProvider::class.java)) ?: return
                update(context, mgr, ids)
            }
        }
    }
}
