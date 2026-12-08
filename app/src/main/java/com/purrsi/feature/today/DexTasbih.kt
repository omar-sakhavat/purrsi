package com.purrsi.feature.today

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * v13.10 — Tasbih counter shared by the Hub card and the Dynamic Island (same process → one StateFlow).
 * Presets 0..2 form the after-prayer chain (33 · 33 · 34) and auto-advance; the last preset is user-defined.
 */
data class DexDhikr(val id: String, val fa: String, val en: String, val arabic: String, val target: Int)

data class TasbihState(
    val index: Int = 0,
    val count: Int = 0,
    val rounds: Int = 0,
    val todayTotal: Int = 0,
    val todayKey: String = "",
    val onIsland: Boolean = false,
    val customText: String = "",
    val customTarget: Int = 100
)

data class TasbihTap(val state: TasbihState, val roundDone: Boolean, val chainDone: Boolean)

object DexTasbih {
    val presets = listOf(
        DexDhikr("subhan", "سبحان‌الله", "SubhanAllah", "سُبْحَانَ اللّٰه", 33),
        DexDhikr("hamd", "الحمدلله", "Alhamdulillah", "اَلْحَمْدُ لِلّٰه", 33),
        DexDhikr("akbar", "الله‌اکبر", "Allahu Akbar", "اَللّٰهُ أَكْبَر", 34),
        DexDhikr("tahlil", "لا اله الا الله", "La ilaha illallah", "لَا إِلٰهَ إِلَّا اللّٰه", 100),
        DexDhikr("istighfar", "استغفرالله", "Astaghfirullah", "أَسْتَغْفِرُ اللّٰه", 100),
        DexDhikr("salawat", "صلوات", "Salawat", "اَللّٰهُمَّ صَلِّ عَلىٰ مُحَمَّدٍ وَآلِ مُحَمَّد", 100),
        DexDhikr("custom", "ذکر دلخواه", "Custom", "", 100)
    )
    const val CUSTOM = 6
    val CHAIN = 0..2
    val CUSTOM_TARGETS = listOf(33, 100, 313, 1000)

    private const val FILE = "purr_tasbih"
    private val _state = MutableStateFlow(TasbihState())
    val state: StateFlow<TasbihState> = _state.asStateFlow()
    @Volatile private var loaded = false

    fun dhikr(s: TasbihState): DexDhikr {
        val d = presets[s.index.coerceIn(presets.indices)]
        return if (s.index == CUSTOM) d.copy(
            fa = s.customText.ifBlank { d.fa }, en = s.customText.ifBlank { d.en },
            arabic = s.customText, target = s.customTarget
        ) else d
    }

    /** Pure step: one tap. */
    fun advance(s: TasbihState, today: String): TasbihTap {
        val base = if (s.todayKey == today) s else s.copy(todayTotal = 0, todayKey = today)
        val target = dhikr(base).target
        val c = base.count + 1
        if (c < target) return TasbihTap(base.copy(count = c, todayTotal = base.todayTotal + 1), roundDone = false, chainDone = false)
        // round complete
        return if (base.index in CHAIN && base.index < CHAIN.last) {
            TasbihTap(base.copy(index = base.index + 1, count = 0, todayTotal = base.todayTotal + 1), roundDone = true, chainDone = false)
        } else {
            val nextIndex = if (base.index in CHAIN) CHAIN.first else base.index
            TasbihTap(
                base.copy(index = nextIndex, count = 0, rounds = base.rounds + 1, todayTotal = base.todayTotal + 1),
                roundDone = true, chainDone = true
            )
        }
    }

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun ensureLoaded(c: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val pr = p(c)
            _state.value = TasbihState(
                index = pr.getInt("index", 0).coerceIn(presets.indices),
                count = pr.getInt("count", 0),
                rounds = pr.getInt("rounds", 0),
                todayTotal = pr.getInt("today_total", 0),
                todayKey = pr.getString("today_key", "") ?: "",
                onIsland = pr.getBoolean("island", false),
                customText = pr.getString("custom_text", "") ?: "",
                customTarget = pr.getInt("custom_target", 100)
            )
            loaded = true
        }
    }

    private fun commit(c: Context, s: TasbihState) {
        _state.value = s
        p(c).edit()
            .putInt("index", s.index).putInt("count", s.count).putInt("rounds", s.rounds)
            .putInt("today_total", s.todayTotal).putString("today_key", s.todayKey)
            .putBoolean("island", s.onIsland).putString("custom_text", s.customText).putInt("custom_target", s.customTarget)
            .apply()
    }

    fun tap(c: Context): TasbihTap {
        ensureLoaded(c)
        val r = advance(_state.value, LocalDate.now().toString())
        commit(c, r.state)
        haptic(c, if (r.chainDone) 2 else if (r.roundDone) 1 else 0)
        return r
    }

    fun select(c: Context, index: Int) { ensureLoaded(c); commit(c, _state.value.copy(index = index.coerceIn(presets.indices), count = 0)) }
    fun reset(c: Context) { ensureLoaded(c); commit(c, _state.value.copy(count = 0)) }
    fun setIsland(c: Context, on: Boolean) { ensureLoaded(c); commit(c, _state.value.copy(onIsland = on)) }
    fun setCustom(c: Context, text: String, target: Int) {
        ensureLoaded(c)
        commit(c, _state.value.copy(customText = text.take(60), customTarget = target.coerceIn(1, 100_000)))
    }

    /** 0 = tick, 1 = round done, 2 = whole chain done. */
    private fun haptic(c: Context, level: Int) {
        runCatching {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            val effect = when (level) {
                0 -> if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                     else VibrationEffect.createOneShot(12, 80)
                1 -> VibrationEffect.createWaveform(longArrayOf(0, 60, 70, 60), -1)
                else -> VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 120, 80, 220), -1)
            }
            v.vibrate(effect)
        }
    }
}
