package com.purrsi.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.purrsi.data.PurrsiPreferences
import com.purrsi.ui.skin.DexSkinState

/**
 * Purrsi 1.1 (s2) — battery saver: below 20 % (not charging) or when Android's power-saving mode is on,
 * the moving theme effects (aurora, rings, rain…) freeze on a still frame. Turns itself off again on the charger.
 * Also nudges the live cat widget when charging / low battery changes (phone reactions).
 */
object DexPowerSaver {
    const val LOW_PCT = 20
    private const val K_AUTO = "purr_power_saver_auto"
    @Volatile private var lastPct = 100
    @Volatile private var lastCharging = false
    @Volatile private var registered = false

    fun isAuto(c: Context) = PurrsiPreferences.getPrefs(c).getBoolean(K_AUTO, true)
    fun setAuto(c: Context, on: Boolean) {
        PurrsiPreferences.getPrefs(c).edit().putBoolean(K_AUTO, on).apply()
        recompute(c)
    }

    /** Pure rule (unit-tested). */
    fun shouldSave(auto: Boolean, pct: Int, charging: Boolean, systemSaver: Boolean): Boolean =
        auto && (systemSaver || (pct in 0 until LOW_PCT && !charging))

    fun install(c: Context) {
        if (registered) return
        registered = true
        val app = c.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, i: Intent) {
                if (i.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
                    val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                    val changed = charging != lastCharging || (pct <= 15) != (lastPct <= 15)
                    lastPct = pct; lastCharging = charging
                    if (changed) runCatching { com.purrsi.widget.DexCatWidgetProvider.refreshAll(app) }
                }
                recompute(app)
            }
        }
        runCatching {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            androidx.core.content.ContextCompat.registerReceiver(app, r, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    fun recompute(c: Context) {
        val pm = c.getSystemService(PowerManager::class.java)
        val sys = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
        val next = shouldSave(isAuto(c), lastPct, lastCharging, sys)
        if (DexSkinState.powerSave != next) {
            DexSkinState.powerSave = next
            runCatching { com.purrsi.diag.DexDiagLog.record("POWER", if (next) "saver on ($lastPct%, system=$sys)" else "saver off") }
        }
    }
}
