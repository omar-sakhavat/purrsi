package com.purrsi.diag

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Purrsi 1.1 — a problem report leaves the phone ONLY when the user picks an app and presses Send there.
 * (Replaces the old GitHub-issue upload; nothing is sent automatically.)
 */
object DexReportShare {
    private const val TELEGRAM = "org.telegram.messenger"

    fun copy(context: Context, text: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Purrsi report", text))
        }
    }

    /** System share sheet (any app). */
    fun share(context: Context, text: String) {
        copy(context, text)
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Purrsi problem report")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(send, "Purrsi").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun hasTelegram(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(TELEGRAM, 0); true }.getOrDefault(false)

    /** Opens official Telegram's chat picker with the report pre-filled; the user chooses the chat and presses Send. */
    fun shareTelegram(context: Context, text: String) {
        copy(context, text)
        val ok = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(TELEGRAM)
                    putExtra(Intent.EXTRA_TEXT, text.take(4000))
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            ); true
        }.getOrDefault(false)
        if (!ok) share(context, text)
    }

    /** Email app with subject + body filled in; the user adds the address and presses Send. */
    fun shareEmail(context: Context, text: String) {
        copy(context, text)
        val ok = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                    putExtra(Intent.EXTRA_SUBJECT, "Purrsi problem report")
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            ); true
        }.getOrDefault(false)
        if (!ok) share(context, text)
    }
}
