package com.purrsi.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.purrsi.MainActivity

/**
 * Shared helpers for Purrsi 1.2 widgets: a consistent "open the app on this tab" launch intent
 * and a safe RTL root direction setter.
 */
internal object DexWidgetKit {

    fun openIntent(c: Context, reqCode: Int, tab: Int = 0, subTab: Int = -1): PendingIntent {
        val i = Intent(c, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", tab)
            if (subTab >= 0) putExtra("open_sub_tab", subTab)
        }
        return PendingIntent.getActivity(
            c, reqCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun immutableFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
}
