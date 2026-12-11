package com.purrsi.feature.pet

import com.purrsi.data.PurrsiPose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * v1.7.0 — Purrsi's autonomous mind.
 *
 * Research behind this file:
 * - A virtual pet is a *state machine of loops*, not one image. Idle is where 90% of the budget goes;
 *   people stop caring when the idle loop feels dead (DEV, "The 9 Animation States of a Pixel Pet").
 * - Tamagotchi owners keep asking for the same thing: the pet does something while you are NOT
 *   touching it — plays with a toy, naps, yawns, looks around (r/tamagotchi idle-animation threads).
 * - Talking Tom feels alive because it reacts: it looks at you, follows your finger, yawns when bored,
 *   and mumbles back when you poke it.
 *
 * Everything here is pure and deterministic for a given [Random] seed, so it is unit testable and it
 * can never burn the battery: nothing starts a coroutine, no timer is created. The UI already redraws
 * for the breathing loop and calls [DexPetMind.tick] from there; this file only does integer maths.
 */
enum class PetAct(val fa: String, val en: String, val minMs: Long, val maxMs: Long) {
    /** Looking at the user (Talking Tom's eye contact), then back to what it was doing. */
    WATCH("داره نگاهت می‌کنه", "Watching you", 2_600, 4_200),
    /** Slow look around the room. */
    LOOK_AROUND("داره اطراف رو نگاه می‌کنه", "Looking around", 3_000, 4_600),
    /** Stretch + yawn. */
    YAWN("داره خمیازه می‌کشه", "Yawning", 2_800, 3_600),
    /** Sits and grooms a paw. */
    GROOM("داره خودشو تمیز می‌کنه", "Grooming", 3_600, 5_400),
    /** Chases a paw / toy. */
    PLAY("داره بازی می‌کنه", "Playing", 4_000, 6_500),
    /** Naps with the slow breathing loop. */
    NAP("چرت می‌زنه", "Napping", 8_000, 15_000),
    /** Washes its face after waking. */
    WAKE("تازه بیدار شد", "Just woke up", 2_400, 3_400),
    /** Wanders a few steps and comes back. */
    WANDER("داره قدم می‌زنه", "Wandering", 4_500, 7_000),
    /** Hops in place — the treat reaction. */
    HOP("ذوق کرده", "Hopping with joy", 1_600, 2_400),
    /** Turns its head to a notification / a sound. */
    ALERT("یه چیزی شنید", "Perking up", 1_800, 2_600);

    fun label(isFa: Boolean) = if (isFa) fa else en
}

/**
 * Rhythm rules. All times are "time since the user last interacted with Purrsi", which is the only
 * signal that matters: a pet that acts while you are using it is noise, a pet that acts while you are
 * away is life.
 */
object PetMindRules {
    /** Do not start a self-initiated act sooner than this after the last touch / voice turn. */
    const val BUSY_QUIET_MS = 20_000L

    /** Nap after this much quiet, unless it is night (night naps sooner). */
    const val NAP_AFTER_MS = 6 * 60_000L
    const val NAP_AFTER_NIGHT_MS = 90_000L

    /** How long the current act lasts before the mind picks the next one — jittered so it never loops. */
    fun nextGapMs(act: PetAct, rnd: Random): Long = when (act) {
        PetAct.NAP -> rnd.nextLong(20_000, 40_000)
        PetAct.WAKE -> rnd.nextLong(6_000, 11_000)
        PetAct.PLAY -> rnd.nextLong(9_000, 16_000)
        else -> rnd.nextLong(11_000, 22_000)
    }

    /**
     * How likely each act is right now: weights, not a schedule, so the same quiet evening never
     * replays the same four animations in the same order.
     */
    fun weights(
        hour: Int,
        quietMs: Long,
        energy: Int,
        charged: Boolean,
        batteryPct: Int,
        previous: PetAct?
    ): List<Pair<PetAct, Int>> {
        val night = hour >= 22 || hour <= 5
        val napWeight = when {
            quietMs >= NAP_AFTER_MS -> 34
            night && quietMs >= NAP_AFTER_NIGHT_MS -> 40
            else -> 6
        }
        return listOf(
            PetAct.WATCH to if (quietMs > BUSY_QUIET_MS) 16 else 10,
            PetAct.LOOK_AROUND to 13,
            PetAct.YAWN to if (energy < 40 || night) 16 else 7,
            PetAct.GROOM to 12,
            PetAct.PLAY to if (charged && energy > 55) 18 else 6,
            PetAct.NAP to napWeight,
            PetAct.WANDER to if (energy > 30 && batteryPct > 20) 11 else 3,
            PetAct.ALERT to 4
        ).filter { it.first != previous }
    }

    /** Weighted pick. Deterministic for a given [rnd], so a test can pin it. */
    fun pick(weights: List<Pair<PetAct, Int>>, rnd: Random): PetAct {
        val total = weights.sumOf { it.second }.coerceAtLeast(1)
        var roll = rnd.nextInt(total)
        for ((act, w) in weights) {
            if (roll < w) return act
            roll -= w
        }
        return weights.firstOrNull()?.first ?: PetAct.LOOK_AROUND
    }

    /** The mind may act only when the user is quiet, nothing is busy and calm mode is off. */
    fun mayAct(quietMs: Long, busy: Boolean, calmMode: Boolean): Boolean =
        !busy && !calmMode && quietMs >= BUSY_QUIET_MS

    /** A tap means "you have my attention": the pet answers with a hop, then a watch. */
    fun onPetted(rnd: Random): PetAct = if (rnd.nextInt(100) < 65) PetAct.HOP else PetAct.WATCH

    /** A notification / a loud sound perks it up, but never from a nap or mid-play. */
    fun onSound(current: PetAct?, rnd: Random): PetAct? = when (current) {
        PetAct.NAP, PetAct.PLAY, PetAct.HOP -> null
        else -> if (rnd.nextInt(100) < 70) PetAct.ALERT else null
    }
}

/**
 * The running mind. One instance for the whole process (home screen, floating pet and chat stage all
 * read the same [state]), so Purrsi is *one* animal and not three copies.
 */
object DexPetMind {
    data class Snapshot(
        val act: PetAct = PetAct.LOOK_AROUND,
        val startedAtMs: Long = 0L,
        val facingLeft: Boolean = false,
        /** The act was started because the user touched Purrsi (gets a bubble, not just an animation). */
        val fromTouch: Boolean = false
    ) {
        val isNapping: Boolean get() = act == PetAct.NAP
        val isPlaying: Boolean get() = act == PetAct.PLAY || act == PetAct.HOP
    }

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    private var rnd: Random = Random.Default
    private var lastUserAtMs = 0L
    private var nextAtMs = 0L
    private var previous: PetAct? = null

    /** Test seam: pin the randomness so a unit test can assert a sequence. */
    fun seedForTest(seed: Long) { rnd = Random(seed) }

    fun now(): Long = android.os.SystemClock.elapsedRealtime()

    /** The user did something (tap, pet, voice turn). Resets the quiet clock; the pet answers. */
    fun onUserTouch(nowMs: Long = now()): Snapshot {
        lastUserAtMs = nowMs
        return start(PetMindRules.onPetted(rnd), nowMs, fromTouch = true)
    }

    /** A notification or a loud sound reached the phone. */
    fun onSound(nowMs: Long = now()) {
        val act = PetMindRules.onSound(_state.value.act, rnd) ?: return
        // A sound never overrides the user's own interaction for the first few seconds.
        if (nowMs - lastUserAtMs < 4_000L) return
        start(act, nowMs, fromTouch = false)
    }

    /**
     * Called from the UI's existing slow clock. Returns true when the snapshot changed, so a caller
     * could skip work; the state flow already de-duplicates identical values.
     */
    fun tick(
        nowMs: Long = now(),
        hour: Int,
        energy: Int,
        charged: Boolean,
        batteryPct: Int,
        busy: Boolean,
        calmMode: Boolean
    ): Boolean {
        val quiet = nowMs - lastUserAtMs
        if (nextAtMs == 0L) nextAtMs = nowMs + PetMindRules.BUSY_QUIET_MS
        if (!PetMindRules.mayAct(quiet, busy, calmMode)) return false
        if (nowMs < nextAtMs) return false
        val act = PetMindRules.pick(
            PetMindRules.weights(hour, quiet, energy, charged, batteryPct, previous), rnd
        )
        start(act, nowMs, fromTouch = false)
        return true
    }

    private fun start(act: PetAct, nowMs: Long, fromTouch: Boolean): Snapshot {
        // Nap -> wake is a real transition: the cat must not teleport from sleeping to hopping.
        val resolved = if (previous == PetAct.NAP && act != PetAct.NAP && !fromTouch) PetAct.WAKE else act
        val facing = if (resolved == PetAct.LOOK_AROUND || resolved == PetAct.WANDER) rnd.nextBoolean() else _state.value.facingLeft
        val snap = Snapshot(act = resolved, startedAtMs = nowMs, facingLeft = facing, fromTouch = fromTouch)
        previous = resolved
        nextAtMs = nowMs + PetMindRules.nextGapMs(resolved, rnd)
        _state.value = snap
        return snap
    }

    /** The pose the atlas should play for an act (only poses that exist in [PurrsiPose]). */
    fun poseFor(act: PetAct): PurrsiPose = when (act) {
        PetAct.WATCH -> PurrsiPose.IDLE
        PetAct.LOOK_AROUND -> PurrsiPose.IDLE
        PetAct.YAWN -> PurrsiPose.TALK
        PetAct.GROOM -> PurrsiPose.GLASSES
        PetAct.PLAY -> PurrsiPose.DANCE
        PetAct.NAP -> PurrsiPose.SLEEP
        PetAct.WAKE -> PurrsiPose.SIT
        PetAct.WANDER -> PurrsiPose.WALK
        PetAct.HOP -> PurrsiPose.WAVE
        PetAct.ALERT -> PurrsiPose.IDLE
    }

    /** Short first-person line for the bubble that follows a touch — Talking Tom's mumble. */
    fun touchLine(isFa: Boolean, act: PetAct): String {
        if (isFa) {
            return when (act) {
                PetAct.HOP -> "هی! نازم کردی"
                PetAct.WATCH -> "چشمم به توئه"
                PetAct.YAWN -> "هاااای… خوابم میاد"
                PetAct.PLAY -> "بازی؟ آره!"
                PetAct.NAP -> "بذار یه چرت بزنم"
                PetAct.GROOM -> "خودم رو مرتب می‌کنم"
                PetAct.WANDER -> "یه دور می‌زنم"
                PetAct.ALERT -> "چی بود؟ برم ببینم"
                PetAct.WAKE -> "بیدار شدم!"
                PetAct.LOOK_AROUND -> "دور و برم رو می‌بینم"
            }
        }
        return when (act) {
            PetAct.HOP -> "Hey! That's the spot"
            PetAct.WATCH -> "I'm looking at you"
            PetAct.YAWN -> "Yaaawn… sleepy"
            PetAct.PLAY -> "Play? Yes!"
            PetAct.NAP -> "Let me nap a little"
            PetAct.GROOM -> "Tidying up"
            PetAct.WANDER -> "Going for a stroll"
            PetAct.ALERT -> "What was that? Checking"
            PetAct.WAKE -> "I'm up!"
            PetAct.LOOK_AROUND -> "Just looking around"
        }
    }
}
