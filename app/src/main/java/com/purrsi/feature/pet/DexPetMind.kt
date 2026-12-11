package com.purrsi.feature.pet

import com.purrsi.data.PurrsiPose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * v1.7.0 — the running mind. One instance for the whole process (the home screen, the floating pet
 * and the chat stage all read the same [state]), so Purrsi is *one* animal and not three copies.
 *
 * Battery contract: nothing here starts a coroutine or a timer. The UI already redraws for the
 * breathing loop; it calls [tick] from that loop and this object does a few integer comparisons.
 * If the screen is off / the app is not visible, nobody calls [tick] and the pet simply waits.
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

    private var rnd = Random.Default
    private var lastUserAtMs = 0L
    private var nextAtMs = 0L
    private var actStartedMs = 0L
    private var previous: PetAct? = null

    /** Test seam: pin the randomness so a unit test can assert a sequence. */
    fun seedForTest(seed: Long) { rnd = Random(seed) }

    fun now(): Long = android.os.SystemClock.elapsedRealtime()

    /** The user did something (tap, pet, voice turn). Resets the quiet clock; the pet answers. */
    fun onUserTouch(nowMs: Long = now()): Snapshot {
        lastUserAtMs = nowMs
        val act = PetMindRules.onPetted(rnd)
        return start(act, nowMs, fromTouch = true)
    }

    /** A notification or a loud sound reached the phone. */
    fun onSound(nowMs: Long = now()) {
        val act = PetMindRules.onSound(_state.value.act, rnd) ?: return
        // A sound never overrides the user's own interaction for the first few seconds.
        if (nowMs - lastUserAtMs < 4_000L) return
        start(act, nowMs, fromTouch = false)
    }

    /**
     * Called from the UI's existing redraw loop. Returns true when the snapshot changed, so the caller
     * can skip a recomposition.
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
        val facing = if (act == PetAct.LOOK_AROUND || act == PetAct.WANDER) rnd.nextBoolean() else _state.value.facingLeft
        val snap = Snapshot(act = resolved, startedAtMs = nowMs, facingLeft = facing, fromTouch = fromTouch)
        previous = resolved
        actStartedMs = nowMs
        nextAtMs = nowMs + PetMindRules.nextGapMs(resolved, rnd)
        _state.value = snap
        return snap
    }

    /**
     * The pose the sprite should play for an act. Only poses that exist in [PurrsiPose] are used:
     * GAIT acts map to WALK, grooming to GLASSES (paw over the face) and napping to SLEEP.
     */
    fun poseFor(act: PetAct): PurrsiPose = when (act) {
        PetAct.WATCH -> PurrsiPose.IDLE
        PetAct.LOOK_AROUND -> PurrsiPose.IDLE
        PetAct.YAWN -> PurrsiPose.TALK
        PetAct.GROOM -> PurrsiPose.IDLE
        PetAct.PLAY -> PurrsiPose.DANCE
        PetAct.NAP -> PurrsiPose.SLEEP
        PetAct.WAKE -> PurrsiPose.SIT
        PetAct.WANDER -> PurrsiPose.WALK
        PetAct.HOP -> PurrsiPose.WAVE
        PetAct.ALERT -> PurrsiPose.IDLE
    }

    /** Pose used while the pet is grooming itself (paw over the face reads as grooming). */
    fun groomingPose(): PurrsiPose = PurrsiPose.GLASSES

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
