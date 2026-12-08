package com.purrsi

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.data.SmartReminderItem
import com.purrsi.data.UiLanguage

/**
 * Smart Scheduled Reminder Receiver & Scheduler (v12.0).
 * Uses AlarmManager.setAndAllowWhileIdle so reminders work reliably across Android 11..15
 * without requiring special exact-alarm exemption screens, waking both System Notification
 * and Purrsi's live overlay speech bubble.
 */
class DexReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        // H1 fix: AlarmManager drops every alarm on reboot (and on force-stop). Re-arm all pending reminders.
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_EXACT_ALARM_PERMISSION_CHANGED -> {
                if (intent?.action != ACTION_EXACT_ALARM_PERMISSION_CHANGED) {
                    // v14.0.3: bring Purrsi / the island back after an update or reboot
                    com.purrsi.core.DexOverlayRevive.reviveIfWanted(
                        context, if (intent?.action == Intent.ACTION_BOOT_COMPLETED) "reboot" else "update"
                    )
                }
                rescheduleAllPending(context)
                com.purrsi.feature.control.DexLockScreen.sync(context) // v14.1: lock-screen card after reboot / update
                runCatching { com.purrsi.feature.control.DexLife.rearmGeo(context) } // v14.2: place reminders
                return
            }
        }
        val id = intent?.getLongExtra(EXTRA_REMINDER_ID, -1L) ?: -1L
        val title = intent?.getStringExtra(EXTRA_REMINDER_TITLE)?.trim().orEmpty()
        if (title.isBlank()) return

        if (id > 0L) {
            PurrsiPreferences.markSmartReminderFired(context, id)
        }
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val alertText = if (isFa) "یادآور: $title" else "Reminder: $title"

        // Notify live overlay Purrsi immediately
        PurrsiPreferences.pushReminderOverlayAlert(context, alertText)
        PurrsiPreferences.triggerPoseFromApp(context, PurrsiPose.IDEA)

        postReminderNotification(context, id, title, isFa)
    }

    private fun postReminderNotification(context: Context, id: Long, title: String, isFa: Boolean) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    if (isFa) "یادآورهای پرسی" else "Purrsi Reminders",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = if (isFa) "اعلان یادآورهای زمان‌بندی‌شده پرسی" else "Scheduled Purrsi reminders"
                }
                nm.createNotificationChannel(ch)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", 2)
            }
            val contentPi = PendingIntent.getActivity(
                context,
                (id % 100_000L).toInt().coerceAtLeast(1),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(if (isFa) "یادآور پرسی" else "Purrsi Reminder")
                .setContentText(title)
                .setStyle(NotificationCompat.BigTextStyle().bigText(title))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .build()

            nm.notify(NOTIF_BASE_ID + (id % 5000L).toInt().coerceAtLeast(1), notif)
        }
    }

    companion object {
        private const val CHANNEL_ID = "purr_smart_reminders_v12"
        private const val NOTIF_BASE_ID = 42000
        const val EXTRA_REMINDER_ID = "reminder_id"
        const val EXTRA_REMINDER_TITLE = "reminder_title"

        fun scheduleInMinutes(context: Context, minutesFromNow: Int, title: String): SmartReminderItem? {
            val safeMins = minutesFromNow.coerceIn(1, 7 * 24 * 60)
            val triggerAt = System.currentTimeMillis() + safeMins * 60_000L
            return scheduleAtEpochMs(context, triggerAt, title)
        }

        fun scheduleAtEpochMs(context: Context, triggerAtMs: Long, title: String): SmartReminderItem? {
            val item = PurrsiPreferences.addSmartReminder(context, title, triggerAtMs) ?: return null
            armAlarm(context, item.id, item.title, item.triggerAtMs)
            return item
        }

        /** Mirrors AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED (API 31+). */
        private const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        /**
         * H1 fix: exact delivery when the OS allows it (Doze-safe, on the minute), otherwise the previous
         * inexact-while-idle behaviour (can drift ~10-15 min in deep Doze) instead of crashing with
         * SecurityException. On API 33+ SCHEDULE_EXACT_ALARM is denied by default, so the check is required.
         */
        private fun armAlarm(context: Context, id: Long, title: String, triggerAtMs: Long) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val pi = buildPendingIntent(context, id, title)
                val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
                if (exactAllowed) {
                    runCatching {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                    }.onFailure {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                    }
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                }
            }.onFailure { com.purrsi.diag.DexDiagLog.fail("REMINDER", "arm", it) }
        }

        /**
         * Re-arms every not-yet-fired reminder. Reminders whose time passed while the phone was off fire
         * shortly after boot (staggered by 5 s) so the user still sees them instead of losing them silently.
         * Re-arming is idempotent: the PendingIntent (same request code + action) replaces any existing alarm.
         */
        fun rescheduleAllPending(context: Context): Int {
            val now = System.currentTimeMillis()
            var overdueSlot = 0
            // Stored flag, not the display heuristic: a reminder missed while the phone was off is NOT fired.
            val pending = PurrsiPreferences.getStoredUnfiredSmartReminders(context)
            pending.sortedBy { it.triggerAtMs }.forEach { item ->
                val at = if (item.triggerAtMs > now + 1_000L) {
                    item.triggerAtMs
                } else {
                    overdueSlot++
                    now + 10_000L + overdueSlot * 5_000L
                }
                armAlarm(context, item.id, item.title, at)
            }
            return pending.size
        }

        fun cancelScheduled(context: Context, reminderId: Long, title: String = "") {
            PurrsiPreferences.removeSmartReminder(context, reminderId)
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val pi = buildPendingIntent(context, reminderId, title)
                am.cancel(pi)
            }
        }

        private fun buildPendingIntent(context: Context, id: Long, title: String): PendingIntent {
            val intent = Intent(context, DexReminderReceiver::class.java).apply {
                action = "app.purrsi.ACTION_SMART_REMINDER_$id"
                putExtra(EXTRA_REMINDER_ID, id)
                putExtra(EXTRA_REMINDER_TITLE, title)
            }
            return PendingIntent.getBroadcast(
                context,
                (id % 1_000_000L).toInt().coerceAtLeast(1),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
