package com.purrsi.feature.pet

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.random.Random

/** One star on the island playfield. x / y are 0..1 fractions of the island pill. */
data class GameStar(val id: Int, val x: Float, val y: Float, val bornAt: Long, val lifeMs: Long, val golden: Boolean) {
    fun ageFraction(now: Long): Float = ((now - bornAt).toFloat() / lifeMs).coerceIn(0f, 1f)
}

data class StarGameState(
    val active: Boolean = false,
    val startedAt: Long = 0L,
    val endsAt: Long = 0L,
    val now: Long = 0L,
    val score: Int = 0,
    val best: Int = 0,
    val combo: Int = 0,
    val stars: List<GameStar> = emptyList(),
    val nextId: Int = 1,
    /** Last catch for the little "+1" pop: (x, y, points, at). */
    val pop: Triple<Float, Float, Int>? = null,
    val popAt: Long = 0L
) {
    val secondsLeft: Int get() = if (!active) 0 else (((endsAt - now).coerceAtLeast(0L) + 999L) / 1000L).toInt()
}

data class GameOver(val id: Long, val score: Int, val best: Int, val newBest: Boolean)

/**
 * v14.0 (wave 7) — «ستاره بگیر»: stars blink on the Purrsi Island for 30 seconds; tap them before they fade.
 * Golden stars are worth 3; catching in quick succession builds a combo (+1 bonus every 3rd catch).
 * Pure rules live in the companion-free functions below (unit-tested); [DexStarGame] runs the clock.
 */
object StarGameRules {
    const val ROUND_MS = 30_000L
    /** The island pill while playing (DexIslandModel.sizeFor(GAME)). */
    const val FIELD_W_DP = 336f
    const val FIELD_H_DP = 68f
    /** Generous finger radius in dp. */
    const val HIT_RADIUS_DP = 24f
    /** Left / right strips hold score + time; stars live between them. */
    const val MIN_X = 0.22f
    const val MAX_X = 0.80f
    const val COMBO_WINDOW_MS = 1_400L

    fun lifeFor(elapsedMs: Long): Long = (1_700L - elapsedMs / 30L).coerceIn(850L, 1_700L)

    fun maxStarsFor(elapsedMs: Long): Int = when {
        elapsedMs < 8_000L -> 1
        elapsedMs < 19_000L -> 2
        else -> 3
    }

    fun spawn(rng: Random, id: Int, now: Long, elapsedMs: Long, existing: List<GameStar>): GameStar {
        var best: Pair<Float, Float>? = null
        // try a few spots, keep the first that doesn't overlap another star
        repeat(8) {
            val x = MIN_X + rng.nextFloat() * (MAX_X - MIN_X)
            val y = 0.28f + rng.nextFloat() * 0.44f
            val free = existing.none { distDp(it.x, it.y, x, y) < HIT_RADIUS_DP * 1.6f }
            if (best == null || free) best = x to y
            if (free) return GameStar(id, x, y, now, lifeFor(elapsedMs), rng.nextFloat() < 0.12f)
        }
        val (x, y) = best!!
        return GameStar(id, x, y, now, lifeFor(elapsedMs), rng.nextFloat() < 0.12f)
    }

    fun distDp(x1: Float, y1: Float, x2: Float, y2: Float): Float =
        hypot((x1 - x2) * FIELD_W_DP, (y1 - y2) * FIELD_H_DP)

    /** The star under a tap at (fx, fy), nearest first, or null. */
    fun hit(stars: List<GameStar>, fx: Float, fy: Float): GameStar? =
        stars.filter { distDp(it.x, it.y, fx, fy) <= HIT_RADIUS_DP }.minByOrNull { distDp(it.x, it.y, fx, fy) }

    fun points(star: GameStar, comboAfter: Int): Int = (if (star.golden) 3 else 1) + if (comboAfter > 0 && comboAfter % 3 == 0) 1 else 0

    /** Advances the clock: drops faded stars, spawns new ones. Ends nothing — see [isOver]. */
    fun tick(s: StarGameState, now: Long, rng: Random): StarGameState {
        if (!s.active) return s
        val elapsed = now - s.startedAt
        var stars = s.stars.filter { now - it.bornAt < it.lifeMs }
        val missed = stars.size < s.stars.size
        var id = s.nextId
        while (stars.size < maxStarsFor(elapsed) && now < s.endsAt - 400L) {
            stars = stars + spawn(rng, id++, now, elapsed, stars)
        }
        return s.copy(now = now, stars = stars, nextId = id, combo = if (missed) 0 else s.combo)
    }

    fun tap(s: StarGameState, fx: Float, fy: Float, now: Long): StarGameState {
        if (!s.active) return s
        val star = hit(s.stars, fx, fy) ?: return s.copy(combo = 0)
        val combo = if (now - s.popAt <= COMBO_WINDOW_MS) s.combo + 1 else 1
        val pts = points(star, combo)
        return s.copy(
            score = s.score + pts, combo = combo, stars = s.stars - star,
            pop = Triple(star.x, star.y, pts), popAt = now, now = now
        )
    }

    fun isOver(s: StarGameState, now: Long): Boolean = s.active && now >= s.endsAt
}

object DexStarGame {
    private const val PREFS = "purr_pet"
    private const val KEY_BEST = "star_best"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(StarGameState())
    val state: StateFlow<StarGameState> = _state
    private val _over = MutableStateFlow<GameOver?>(null)
    val over: StateFlow<GameOver?> = _over
    private var job: Job? = null
    private var overId = 0L
    private val rng = Random(System.nanoTime())

    fun best(c: Context): Int = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_BEST, 0)

    fun isPlaying() = _state.value.active

    fun start(c: Context) {
        if (isPlaying()) return
        if (!DexPetLife.settings(c).game) return // wave 7: switched off in Purrsi's pet settings
        runCatching { com.purrsi.diag.DexDiagLog.record("GAME", "start") }
        val app = c.applicationContext
        val now = System.currentTimeMillis()
        _state.value = StarGameState(active = true, startedAt = now + 900L, endsAt = now + 900L + StarGameRules.ROUND_MS, now = now, best = best(app))
        job?.cancel()
        job = scope.launch {
            delay(900L) // "۳، ۲، ۱" breathing room
            while (isActive) {
                val t = System.currentTimeMillis()
                val s = _state.value
                if (!s.active) break
                if (StarGameRules.isOver(s, t)) { finish(app); break }
                _state.value = StarGameRules.tick(s, t, rng)
                delay(50L)
            }
        }
    }

    /** Tap at fractions of the island pill. */
    fun tap(fx: Float, fy: Float) {
        val s = _state.value
        if (!s.active || System.currentTimeMillis() < s.startedAt) return
        _state.value = StarGameRules.tap(s, fx, fy, System.currentTimeMillis())
    }

    /** Long-press / overlay hidden: ends the round now (score still counts). */
    fun stop(c: Context) {
        if (!isPlaying()) return
        job?.cancel()
        finish(c.applicationContext)
    }

    private fun finish(c: Context) {
        val s = _state.value
        val prev = best(c)
        val newBest = s.score > prev
        if (newBest) c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_BEST, s.score).apply()
        _state.value = StarGameState(best = maxOf(prev, s.score))
        _over.value = GameOver(++overId, s.score, maxOf(prev, s.score), newBest && s.score > 0)
        runCatching { com.purrsi.diag.DexDiagLog.record("GAME", "over score=${s.score} best=${maxOf(prev, s.score)}") }
    }
}
