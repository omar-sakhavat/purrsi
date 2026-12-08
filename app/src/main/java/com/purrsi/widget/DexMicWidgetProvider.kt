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

/**
 * Purrsi 1.2 — 1×1 "Talk to Purrsi" mic button. One tap opens the app straight into live voice.
 */
class DexMicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val views = build(context)
        ids.forEach { runCatching { mgr.updateAppWidget(it, views) } }
    }

    companion object {
        fun refreshAll(context: Context) = runCatching {
            val mgr = AppWidgetManager.getInstance(context) ?: return@runCatching
            val ids = mgr.getAppWidgetIds(ComponentName(context, DexMicWidgetProvider::class.java))
            if (ids != null && ids.isNotEmpty()) {
                val v = build(context)
                ids.forEach { mgr.updateAppWidget(it, v) }
            }
        }

        private fun build(context: Context): RemoteViews {
            val isFa = runCatching { PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA }.getOrDefault(true)
            val v = RemoteViews(context.packageName, R.layout.dex_mic_widget)
            v.setInt(R.id.mic_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            v.setTextViewText(R.id.mic_lbl, if (isFa) "با پرسی بگو" else "Talk to Purrsi")
            // Open straight into the voice tab
            v.setOnClickPendingIntent(R.id.mic_root, DexWidgetKit.openIntent(context, 47403, tab = 0, subTab = -1))
            return v
        }
    }
}
