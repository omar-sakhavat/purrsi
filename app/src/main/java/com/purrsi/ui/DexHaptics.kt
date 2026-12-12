package com.purrsi.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * v1.8.0 — haptics that mean something.
 *
 * Android's own design guidance is blunt about this: use action-oriented constants so the platform
 * can fall back gracefully, keep key-click-length effects at 10–20 ms, and fire the vibration on the
 * same frame as the visual change or the "physicality" illusion breaks. It also says effects that
 * happen very often (scrolling, dragging) must be *subtle*, and that a user must be able to turn all
 * of this off — [HapticKind.NONE] exists for exactly that.
 */
enum class HapticKind {
    NONE,
    /** Extremely light tick: tile press, chip select, tab change. */
    TICK,
    /** A light click: the accessory "snap" in the wardrobe. */
    CLICK,
    /** Confirm: timers started, message sent, purchase done. */
    CONFIRM,
    /** Soft double: the cat was petted. */
    PET,
    /** Error / rejected action: single short buzz with a harsher shape. */
    REJECT,
    /** Celebration: completed focus session, new stage. */
    CELEBRATE
}

/**
 * A tiny, allocation-free haptic player. One instance per screen is fine — it only holds a flag and
 * two ints pointing at the right View, so it never leaks a Context.
 */
class DexHaptics(
    private val view: View?,
    private val vibrator: Vibrator?,
    private val enabled: Boolean
) {
    fun play(kind: HapticKind) {
        if (!enabled || kind == HapticKind.NONE) return
        // Prefer the view's HapticFeedbackConstants: it respects the user's system setting and lets
        // the OEM map the effect to its own actuator. Fall back to a timed waveform only for the
        // two multi-tick effects, which have no constant.
        val constant = when (kind) {
            HapticKind.TICK -> HapticFeedbackConstants.KEYBOARD_TAP
            HapticKind.CLICK -> HapticFeedbackConstants.CLOCK_TICK
            HapticKind.CONFIRM -> HapticFeedbackConstants.CONFIRM
            HapticKind.PET -> HapticFeedbackConstants.CONTEXT_CLICK
            HapticKind.REJECT -> HapticFeedbackConstants.REJECT
            HapticKind.CELEBRATE -> HapticFeedbackConstants.LONG_PRESS
            HapticKind.NONE -> return
        }
        val handled = runCatching { view?.performHapticFeedback(constant) == true }.getOrDefault(false)
        if (kind == HapticKind.CELEBRATE || kind == HapticKind.PET) waveform(kind)
        if (!handled && kind != HapticKind.CELEBRATE && kind != HapticKind.PET) waveform(kind)
    }

    private fun waveform(kind: HapticKind) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            val (timings, amps) = when (kind) {
                HapticKind.PET -> longArrayOf(0, 12, 40, 12) to intArrayOf(0, 90, 0, 60)
                HapticKind.CELEBRATE -> longArrayOf(0, 18, 60, 18, 60, 26) to intArrayOf(0, 120, 0, 90, 0, 160)
                HapticKind.REJECT -> longArrayOf(0, 24) to intArrayOf(0, 200)
                HapticKind.CLICK -> longArrayOf(0, 10) to intArrayOf(0, 70)
                HapticKind.CONFIRM -> longArrayOf(0, 14) to intArrayOf(0, 110)
                HapticKind.TICK -> longArrayOf(0, 8) to intArrayOf(0, 45)
                HapticKind.NONE -> return@runCatching
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // The system scales amplitudes by the user's haptics setting, so this is still safe
                // when someone has turned touch haptics down: the effect just gets weaker.
                v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(timings, -1)
            }
        }
    }

    companion object {
        fun forContext(context: Context, view: View?, enabled: Boolean): DexHaptics {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            return DexHaptics(view, vibrator, enabled)
        }
    }
}

/** Compose entry point. Remembers one player for the screen so no object churn per tap. */
@Composable
fun rememberDexHaptics(enabled: Boolean = true): DexHaptics {
    val view = LocalView.current
    val context = androidx.compose.ui.platform.LocalContext.current
    // `enabled` is the user preference; the key keeps the player in sync if it flips mid-session.
    return remember(enabled) { DexHaptics.forContext(context, view, enabled) }
}
