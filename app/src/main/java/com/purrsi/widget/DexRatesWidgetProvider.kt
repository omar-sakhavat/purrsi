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
import com.purrsi.feature.today.DexRates
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.feature.today.OccRegion

/**
 * Purrsi 1.2 — Exchange-rates widget: USD / EUR / GBP shown in AFN and (for the region) Toman.
 * Uses the cached [DexRates]; offline-first, refreshed on the same cadence as the Today widget.
 */
class DexRatesWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val views = build(context)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
    }

    companion object {
        fun refreshAll(context: Context) = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexRatesWidgetProvider::class.java))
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
            val v = RemoteViews(context.packageName, R.layout.dex_rates_widget)
            v.setInt(R.id.rates_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)

            v.setTextViewText(R.id.rates_title, if (isFa) "💱 نرخ ارز" else "💱 Exchange rates")

            val r = DexRatesRepo.cached(context)
            val region = OccRegion.of(city)
            val showToman = region == OccRegion.IR

            val afn = r?.afnPer ?: emptyMap()
            val usdAfn = afn["USD"] ?: 0.0
            val eurAfn = afn["EUR"] ?: 0.0
            val gbpAfn = afn["GBP"] ?: 0.0

            v.setTextViewText(R.id.rates_afn_usd, fa(DexRatesRepo.fmt(usdAfn, isFa), isFa))
            v.setTextViewText(R.id.rates_afn_eur, fa(DexRatesRepo.fmt(eurAfn, isFa), isFa))
            v.setTextViewText(R.id.rates_afn_gbp, fa(DexRatesRepo.fmt(gbpAfn, isFa), isFa))

            // Toman column: USD from free market (tgju) or official, others cross-rate via USD
            val tomanPerUsd = r?.irtMarketPerUsd ?: r?.irtOfficialPerUsd ?: 0.0
            v.setTextViewText(R.id.rates_tom_usd, if (tomanPerUsd > 0) fa(tomanPerUsd.toInt().toString(), isFa) else "—")
            if (tomanPerUsd > 0 && usdAfn > 0) {
                val eurTom = eurAfn / usdAfn * tomanPerUsd
                val gbpTom = gbpAfn / usdAfn * tomanPerUsd
                v.setTextViewText(R.id.rates_tom_eur, fa(eurTom.toInt().toString(), isFa))
                v.setTextViewText(R.id.rates_tom_gbp, fa(gbpTom.toInt().toString(), isFa))
            } else {
                v.setTextViewText(R.id.rates_tom_eur, "—")
                v.setTextViewText(R.id.rates_tom_gbp, "—")
            }

            val foot = when {
                !showToman -> if (isFa) "هر واحد در افغانی" else "per unit in AFN"
                r?.dabDate != null -> if (isFa) "همراه با قیمت DAB" else "with DAB rates"
                else -> if (isFa) "هر واحد در افغانی / تومان" else "per unit in AFN / Toman"
            }
            v.setTextViewText(R.id.rates_foot, foot)

            v.setOnClickPendingIntent(R.id.rates_root, DexWidgetKit.openIntent(context, 47402, tab = 2, subTab = 0))
            return v
        }
    }
}
