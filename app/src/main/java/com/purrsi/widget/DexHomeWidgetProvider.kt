package com.purrsi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.purrsi.MainActivity
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.ui.DexBidi

/**
 * 4x2 Home Screen Dark-Glass Widget (One UI Bixby / Siri Spotlight style).
 * Gives instant 1-tap access to Live Voice, Grounded AI Chat, 25m Deep Focus,
 * and Smart Daily Briefing right from the Android Home Screen.
 */
class DexHomeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val views = buildRemoteViews(context)
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    companion object {
        fun buildRemoteViews(context: Context): RemoteViews {
            val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
            val remSecs = PurrsiPreferences.getRemainingFocusSeconds(context)
            val openNotes = PurrsiPreferences.getQuickNotes(context).count { !it.done }
            val reminders = PurrsiPreferences.getSmartReminders(context).size

            val title = if (isFa) "پرسی · همراه هوشمند" else "Purrsi · AI Companion"
            val subtitle = when {
                remSecs > 0 -> {
                    val mins = (remSecs + 59) / 60
                    val topic = PurrsiPreferences.getFocusLabel(context)
                    if (isFa) {
                        "تمرکز فعال (${DexBidi.num(mins, true)} دقیقه باقی‌مانده) · $topic"
                    } else {
                        "Focus active (${mins}m left) · $topic"
                    }
                }
                openNotes > 0 || reminders > 0 -> {
                    if (isFa) {
                        "${DexBidi.num(openNotes, true)} یادداشت باز · ${DexBidi.num(reminders, true)} یادآور فعال"
                    } else {
                        val noteLbl = if (openNotes == 1) "1 open note" else "$openNotes open notes"
                        val remLbl = if (reminders == 1) "1 active reminder" else "$reminders active reminders"
                        "$noteLbl · $remLbl"
                    }
                }
                else -> {
                    if (isFa) "مکالمه صوتی، جستجوی زنده گوگل و کارهای روزانه"
                    else "Live voice, Google-grounded answers & focus"
                }
            }

            val views = RemoteViews(context.packageName, R.layout.dex_home_widget)
            views.setInt(R.id.widget_root, "setLayoutDirection", if (isFa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_subtitle, subtitle)
            views.setTextViewText(R.id.widget_lbl_voice, if (isFa) "مکالمه" else "Voice")
            views.setTextViewText(R.id.widget_lbl_ask, if (isFa) "پرسش" else "Ask AI")
            views.setTextViewText(R.id.widget_lbl_focus, if (isFa) "تمرکز ۲۵د" else "Focus 25m")
            views.setTextViewText(R.id.widget_lbl_brief, if (isFa) "مرور روز" else "Briefing")

            views.setOnClickPendingIntent(
                R.id.widget_header,
                makeLaunchPendingIntent(context, reqCode = 100, openTab = 2, openSubTab = 0, quickAction = null)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_voice,
                makeLaunchPendingIntent(context, reqCode = 101, openTab = 0, openSubTab = -1, quickAction = null)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_ask,
                makeLaunchPendingIntent(context, reqCode = 102, openTab = 1, openSubTab = -1, quickAction = null)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_focus,
                makeLaunchPendingIntent(context, reqCode = 103, openTab = 2, openSubTab = 1, quickAction = "focus25")
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_brief,
                makeLaunchPendingIntent(context, reqCode = 104, openTab = 2, openSubTab = 0, quickAction = "brief")
            )
            // v14.3.5: Gemini-Live-style camera + «کی پیام داده؟» (answered on the phone from the notification store)
            views.setTextViewText(R.id.widget_lbl_camera, if (isFa) "📷 دوربین زنده" else "📷 Live camera")
            views.setTextViewText(R.id.widget_lbl_msgs, if (isFa) "💬 کی پیام داده؟" else "💬 Who wrote?")
            views.setOnClickPendingIntent(
                R.id.widget_btn_camera,
                PendingIntent.getActivity(
                    context, 105,
                    Intent(context, com.purrsi.live.DexLiveCameraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
                )
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_msgs,
                PendingIntent.getActivity(
                    context, 106,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("open_tab", 1)
                        putExtra("prefill_prompt", if (isFa) "امروز کی پیام داده؟" else "who messaged me today")
                        com.purrsi.core.DexLaunchGuard.sign(context, this) // v14.3.6: our own button → may auto-send
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
                )
            )
            return views
        }

        private fun makeLaunchPendingIntent(
            context: Context,
            reqCode: Int,
            openTab: Int,
            openSubTab: Int,
            quickAction: String?
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", openTab)
                if (openSubTab >= 0) putExtra("open_sub_tab", openSubTab)
                if (!quickAction.isNullOrBlank()) putExtra("quick_action", quickAction)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
            return PendingIntent.getActivity(context, reqCode, intent, flags)
        }

        fun refreshAllWidgets(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, DexHomeWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    val views = buildRemoteViews(context)
                    for (id in ids) {
                        mgr.updateAppWidget(id, views)
                    }
                }
            }
        }
    }
}
