package com.purrsi.feature.control

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.widget.DexTodayWidgetProvider
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** What the lock-screen card shows — public information only (pure, unit-tested). */
data class LockCard(val title: String, val text: String, val countdownToMs: Long, val refreshAtMs: Long)

/**
 * v14.1 — a live Purrsi card on the lock screen: countdown to the next prayer (ticks by itself), the weather,
 * the time of the next reminder (never its text) and a «🎙 با پرسی حرف بزن» button. No private data, and it
 * never unlocks the phone.
 */
object DexLockScreen {
    private const val CHANNEL = "purr_lock_live"
    const val NOTIF_ID = 47110
    const val ACTION_TICK = "app.purrsi.LOCK_TICK"
    private const val REQ_TICK = 47111
    private const val REQ_TALK = 47112

    private fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    private fun digits(s: String, isFa: Boolean) = if (isFa) s.map { ch -> if (ch in '0'..'9') '۰' + (ch - '0') else ch }.joinToString("") else s

    fun card(c: Context, now: ZonedDateTime = ZonedDateTime.now()): LockCard {
        val fa = isFa(c)
        val city = DexDayPrefs.city(c)
        val st = DexTodayWidgetProvider.computeState(
            city, now, fa, DexDayPrefs.isAfghanCalendar(c), DexFaithPrefs.hijriOffset(c), DexFaithPrefs.ramadan(c).auto
        )
        val wx = DexDayPrefs.cachedWeather(c, city)?.let { "${it.emoji()} ${digits(it.tempC.roundToInt().toString(), fa)}° ${it.label(fa)}" }
        val nowMs = now.toInstant().toEpochMilli()
        val nextRem = runCatching {
            PurrsiPreferences.getSmartReminders(c).filter { !it.fired && it.triggerAtMs > nowMs }.minOfOrNull { it.triggerAtMs }
        }.getOrNull()
        return compose(fa, st.nextLabel, st.nextAtMs, wx, nextRem, nowMs, st.refreshAtMs)
    }

    /** Pure: builds the card text. [nextReminderAtMs] is only shown as a time. */
    fun compose(fa: Boolean, nextLabel: String, nextAtMs: Long, weather: String?, nextReminderAtMs: Long?, nowMs: Long, prayerRefreshAtMs: Long): LockCard {
        val tf = SimpleDateFormat("HH:mm", Locale.US)
        val parts = ArrayList<String>()
        weather?.takeIf { it.isNotBlank() }?.let { parts += it }
        nextReminderAtMs?.let { parts += (if (fa) "⏰ یادآور بعدی " else "⏰ Next reminder ") + digits(tf.format(Date(it)), fa) }
        val text = parts.joinToString(if (fa) "  ،  " else "  ·  ").ifBlank { if (fa) "پرسی آماده است" else "Purrsi is ready" }
        val refresh = minOf(prayerRefreshAtMs, nowMs + 30 * 60_000L, (nextReminderAtMs ?: Long.MAX_VALUE) + 2_000L)
        return LockCard("🕌 $nextLabel", text, nextAtMs, refresh)
    }

    /** Posts / refreshes the card when the switch is on, removes it when off. Safe from anywhere. */
    fun sync(c0: Context) {
        val c = c0.applicationContext
        runCatching {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!DexPhoneControl.enabled(c, PhoneGroup.LOCK)) {
                nm.cancel(NOTIF_ID)
                (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(tickIntent(c))
                return
            }
            val fa = isFa(c)
            if (Build.VERSION.SDK_INT >= 26) {
                val ch = NotificationChannel(CHANNEL, if (fa) "پرسی روی صفحهٔ قفل" else "Purrsi on the lock screen", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(ch)
            }
            val card = card(c)
            val talk = PendingIntent.getActivity(
                c, REQ_TALK,
                Intent(c, DexAssistActivity::class.java).setAction(DexAssistActivity.ACTION_TALK)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(c)
            val n = b.setSmallIcon(R.drawable.ic_qs_purrsi)
                .setContentTitle(card.title)
                .setContentText(card.text)
                .setWhen(card.countdownToMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(talk)
                .addAction(Notification.Action.Builder(null, if (fa) "🎙 با پرسی حرف بزن" else "🎙 Talk to Purrsi", talk).build())
                .build()
            nm.notify(NOTIF_ID, n)
            schedule(c, card.refreshAtMs)
        }.onFailure { DexDiagLog.record("LOCK", "sync failed: ${it.javaClass.simpleName}") }
    }

    private fun tickIntent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, REQ_TICK, Intent(c, DexLockScreenReceiver::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun schedule(c: Context, at: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = tickIntent(c)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, pi) else am.setWindow(AlarmManager.RTC, at, 60_000L, pi)
        }
    }
}

class DexLockScreenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DexLockScreen.sync(context)
    }
}
