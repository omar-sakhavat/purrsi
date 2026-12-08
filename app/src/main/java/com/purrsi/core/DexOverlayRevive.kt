package com.purrsi.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat
import com.purrsi.DexNotificationListenerService
import com.purrsi.NotchOverlayService
import com.purrsi.data.PurrsiPreferences
import com.purrsi.diag.DexDiagLog

/**
 * v14.0.3 — installing an update (or rebooting) kills the overlay service, but the «on» switch stays saved.
 * Purrsi / the island then stayed gone, and the first tap on the toggle or tile turned the saved switch
 * OFF, so it took several taps to come back. This brings the service back by itself after an update,
 * a reboot, or when the app is opened, and asks Android to re-bind the notification listener (Samsung
 * sometimes leaves it unbound after an update).
 */
object DexOverlayRevive {

    /** Whether the overlay should be on screen: the saved switch + the overlay permission. */
    fun wanted(c: Context): Boolean = PurrsiPreferences.isServiceEnabled(c) && Settings.canDrawOverlays(c)

    /** Overlay really running right now (the saved switch alone can be stale after an update). */
    fun running(): Boolean = NotchOverlayService.isRunning

    /** Starts the overlay if it should be on but isn't. Returns true when a start was requested. */
    fun reviveIfWanted(c: Context, reason: String): Boolean {
        val app = c.applicationContext
        rebindListener(app)
        if (!wanted(app) || running()) return false
        val ok = runCatching {
            ContextCompat.startForegroundService(app, Intent(app, NotchOverlayService::class.java))
        }.onFailure { DexDiagLog.record("REVIVE", "start failed ($reason): ${it.javaClass.simpleName}") }.isSuccess
        if (ok) DexDiagLog.record("REVIVE", "overlay restarted after $reason")
        return ok
    }

    private fun rebindListener(c: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val cn = ComponentName(c, DexNotificationListenerService::class.java)
        val enabled = runCatching {
            Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().contains(cn.flattenToString())
        }.getOrDefault(false)
        if (enabled) runCatching { NotificationListenerService.requestRebind(cn) }
    }
}
