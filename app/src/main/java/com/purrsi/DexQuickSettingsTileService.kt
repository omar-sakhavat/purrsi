package com.purrsi

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.purrsi.data.PurrsiPreferences

/**
 * Android Quick Settings Tile ("Purrsi 3D" / "پرسی ۳بعدی") — v9.0 Upgrade!
 * Lets the user summon or dismiss 3D Purrsi from Android's pull-down notification shade in 1 tap.
 */
class DexQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        val ctx = applicationContext
        if (!Settings.canDrawOverlays(ctx)) {
            val launchIntent = Intent(ctx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    ctx,
                    901,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
            return
        }

        // v14.0.3: «on» only if the overlay is really running — after an update the saved switch stays on
        // while the service is gone, and the first tap used to turn it OFF instead of bringing Purrsi back
        val currentlyActive = PurrsiPreferences.isServiceEnabled(ctx) && NotchOverlayService.isRunning
        val nextActive = !currentlyActive
        PurrsiPreferences.setServiceEnabled(ctx, nextActive)

        if (nextActive) {
            val svc = Intent(ctx, NotchOverlayService::class.java)
            // M4 fix: Android 12+ can refuse a background FGS start (ForegroundServiceStartNotAllowedException;
            // Android 15 additionally requires a *visible* overlay for the SYSTEM_ALERT_WINDOW exemption).
            // Never crash the tile: roll the pref back and open the app, where the start is always allowed.
            val started = runCatching { ContextCompat.startForegroundService(ctx, svc) }.isSuccess
            if (!started) {
                PurrsiPreferences.setServiceEnabled(ctx, false)
                openAppAndCollapse(ctx)
                syncTileUi()
                return
            }
        } else {
            val stopIntent = Intent(ctx, NotchOverlayService::class.java).apply {
                action = NotchOverlayService.ACTION_STOP_PET
            }
            runCatching { ctx.startService(stopIntent) }
        }
        syncTileUi()
    }

    private fun openAppAndCollapse(ctx: android.content.Context) {
        val launchIntent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    ctx,
                    902,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        }
    }

    private fun syncTileUi() {
        val tile = qsTile ?: return
        val isFa = PurrsiPreferences.isPersian(applicationContext)
        val active = PurrsiPreferences.isServiceEnabled(applicationContext) &&
            Settings.canDrawOverlays(applicationContext) && NotchOverlayService.isRunning

        tile.label = if (isFa) "پرسی" else "Purrsi"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) {
                if (isFa) "فعال روی صفحه" else "On screen"
            } else {
                if (isFa) "غیرفعال" else "Off"
            }
        }
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
