package com.purrsi.feature.control

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.widget.Toast
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog

/** v14.1 — Purrsi never sends an SMS silently: it asks with a notification («ارسال» / «لغو»). */
object DexSmsConfirm {
    private const val CHANNEL = "purr_sms_confirm"
    private const val NOTIF_ID = 47120
    const val ACTION_SEND = "app.purrsi.SMS_SEND"
    const val ACTION_CANCEL = "app.purrsi.SMS_CANCEL"
    const val EXTRA_NUMBER = "n"
    const val EXTRA_BODY = "b"
    const val EXTRA_NAME = "who"

    private fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    fun ask(c: Context, name: String, number: String, body: String) {
        val fa = isFa(c)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, if (fa) "تأیید پیامک" else "SMS confirmation", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        fun pi(action: String, req: Int) = PendingIntent.getBroadcast(
            c, req,
            Intent(c, DexSmsReceiver::class.java).setAction(action)
                .putExtra(EXTRA_NUMBER, number).putExtra(EXTRA_BODY, body).putExtra(EXTRA_NAME, name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(c)
        val n = b.setSmallIcon(R.drawable.ic_qs_purrsi)
            .setContentTitle(if (fa) "✉️ پیامک به $name بفرستم؟" else "✉️ Send a text to $name?")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setTimeoutAfterCompat(5 * 60_000L)
            .addAction(Notification.Action.Builder(null, if (fa) "ارسال" else "Send", pi(ACTION_SEND, 47121)).build())
            .addAction(Notification.Action.Builder(null, if (fa) "لغو" else "Cancel", pi(ACTION_CANCEL, 47122)).build())
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    private fun Notification.Builder.setTimeoutAfterCompat(ms: Long): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) setTimeoutAfter(ms) else this

    internal fun cancel(c: Context) = runCatching {
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_ID)
    }

    @Suppress("DEPRECATION")
    internal fun send(c: Context, number: String, body: String): Boolean = runCatching {
        if (!DexPhoneControl.has(c, Manifest.permission.SEND_SMS)) return false
        val sm: SmsManager = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        val parts = sm.divideMessage(body)
        if (parts.size > 1) sm.sendMultipartTextMessage(number, null, parts, null, null)
        else sm.sendTextMessage(number, null, body, null, null)
        true
    }.getOrDefault(false)
}

class DexSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val c = context.applicationContext
        DexSmsConfirm.cancel(c)
        if (intent?.action != DexSmsConfirm.ACTION_SEND) return
        val number = intent.getStringExtra(DexSmsConfirm.EXTRA_NUMBER).orEmpty()
        val body = intent.getStringExtra(DexSmsConfirm.EXTRA_BODY).orEmpty()
        val name = intent.getStringExtra(DexSmsConfirm.EXTRA_NAME).orEmpty()
        if (number.isBlank() || body.isBlank()) return
        val ok = DexSmsConfirm.send(c, number, body)
        DexDiagLog.record("PHONE", "sms sent=$ok (${body.length}ch)")
        val fa = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA
        val msg = if (ok) (if (fa) "✉️ پیامک به $name فرستاده شد" else "✉️ Text sent to $name")
        else (if (fa) "پیامک فرستاده نشد" else "The text wasn't sent")
        runCatching { Toast.makeText(c, msg, Toast.LENGTH_SHORT).show() }
    }
}
