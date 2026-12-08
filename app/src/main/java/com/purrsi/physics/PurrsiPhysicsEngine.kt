package com.purrsi.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Authentic 8-Spring Soft-Body 3D Physics, 7-Hit Temper/KO Escalation,
 * Comic Hit Particles & 3D Gyroscope Tilt Engine.
 * Modeled after Real Purrsi v3.5.2 (Qct + Uct + tdt) + Mobile Gyro/Shake extensions.
 */
class HookeSpring(val k: Float, val c: Float) {
    var x: Float = 0f
    var v: Float = 0f
    var target: Float = 0f

    fun step(dtSec: Float) {
        val force = -k * (x - target) - c * v
        v += force * dtSec
        x += v * dtSec
    }

    val isSettled: Boolean
        get() = target == 0f && abs(x) < 0.0012f && abs(v) < 0.012f

    fun reset() {
        x = 0f
        v = 0f
        target = 0f
    }
}

enum class ParticleKind {
    SPARK,
    INWARD_RING,
    DUST,
    SPEED_LINE
}

data class FxParticle(
    val kind: ParticleKind,
    val normX: Float,
    val normY: Float,
    val dirX: Float = 0f,
    val dirY: Float = 0f,
    val sizeNorm: Float = 0.07f,
    val rotationRad: Float = 0f,
    val bornMs: Long,
    val lifeMs: Long
)

data class SoftBodySnapshot(
    val rotDeg: Float = 0f,
    val txNorm: Float = 0f,
    val liftNorm: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val depthScale: Float = 1f,
    val gyroPitchDeg: Float = 0f,
    val gyroRollDeg: Float = 0f,
    val impactNormX: Float = 0.5f,
    val impactNormY: Float = 0.66f,
    val impactRadius: Float = 0.14f,
    val dentAmount: Float = 0f,
    val bulgeAmount: Float = 0f,
    val dizzyStarAlpha: Float = 0f,
    val dizzyOrbitRad: Float = 0f,
    val particles: List<FxParticle> = emptyList()
) {
    val hasMeshWarp: Boolean
        get() = abs(dentAmount) > 0.008f || abs(bulgeAmount) > 0.008f
}

enum class PokeReactionTier {
    PLAYFUL,
    ANNOYED_HEY,
    ANGRY_HEY,
    DIZZY_KO
}

enum class BodyTouchZone {
    HEAD_PAT,
    SHADES_ADJUST,
    BELLY_POKE,
    FEET_TICKLE
}

class PurrsiPhysicsEngine {

    private val rot = HookeSpring(420f, 13f)
    private val tx = HookeSpring(240f, 17f)
    private val sq = HookeSpring(900f, 26f)
    private val dep = HookeSpring(160f, 7f)
    private val lift = HookeSpring(170f, 13f)
    private val crunch = HookeSpring(520f, 20f)
    private val dent = HookeSpring(1100f, 16f)
    private val jig = HookeSpring(1500f, 8f)

    private val springs = arrayOf(rot, tx, sq, dep, lift, crunch, dent, jig)

    private var impactX = 0.5f
    private var impactY = 0.66f
    private var impactRad = 0.13f

    private var shakeUntilMs = 0L
    private var shakeDurationMs = 1L
    private var dizzyUntilMs = 0L
    private var dizzyAlpha = 0f
    private var dizzyOrbitPhase = 0f

    // 7-Hit Temper & KO Meter (exact Uct thresholds)
    private var pokeCount = 0
    private var lastPokeMs = 0L
    private var lastDrainMs = 0L

    // Smoothed 3D Gyroscope / Accelerometer Angles
    var targetGyroPitchDeg: Float = 0f
    var targetGyroRollDeg: Float = 0f
    private var smoothPitchDeg = 0f
    private var smoothRollDeg = 0f

    private val particles = ArrayList<FxParticle>(24)

    fun isActive(nowMs: Long): Boolean {
        if (nowMs < shakeUntilMs || nowMs < dizzyUntilMs || dizzyAlpha > 0.01f) return true
        if (particles.isNotEmpty()) return true
        if (abs(smoothPitchDeg - targetGyroPitchDeg) > 0.25f || abs(smoothRollDeg - targetGyroRollDeg) > 0.25f) return true
        return springs.any { !it.isSettled }
    }

    fun classifyTouchZone(normX: Float, normY: Float): BodyTouchZone {
        val ny = normY.coerceIn(0f, 1f)
        return when {
            ny < 0.30f -> BodyTouchZone.HEAD_PAT
            ny < 0.46f -> BodyTouchZone.SHADES_ADJUST
            ny < 0.80f -> BodyTouchZone.BELLY_POKE
            else -> BodyTouchZone.FEET_TICKLE
        }
    }

    /**
     * Gentle affectionate pat on Purrsi's head/ears: calms his temper down and gives a warm happy bounce.
     */
    fun clearDizzy() {
        dizzyUntilMs = 0L
        dizzyAlpha = 0f
    }

    fun onHeadPat(normX: Float, nowMs: Long) {
        pokeCount = max(0, pokeCount - 2)
        clearDizzy()
        lastDrainMs = nowMs
        sq.v += 2.4f
        lift.v -= 0.38f
        val dir = if (normX < 0.5f) -1f else 1f
        rot.v += dir * 42f
        particles.add(
            FxParticle(
                kind = ParticleKind.INWARD_RING,
                normX = normX.coerceIn(0.32f, 0.68f),
                normY = 0.20f,
                sizeNorm = 0.075f,
                bornMs = nowMs,
                lifeMs = 260L
            )
        )
    }

    fun onShadesTap(normX: Float, nowMs: Long) {
        val dir = if (normX < 0.5f) 1f else -1f
        rot.v += dir * 64f
        dep.v -= 0.9f
        particles.add(
            FxParticle(
                kind = ParticleKind.SPARK,
                normX = normX.coerceIn(0.35f, 0.65f),
                normY = 0.36f,
                sizeNorm = 0.06f,
                rotationRad = Random.nextFloat() * PI.toFloat(),
                bornMs = nowMs,
                lifeMs = 200L
            )
        )
    }

    fun onFootTickle(nowMs: Long) {
        lift.v -= 1.15f
        sq.v -= 2.2f
        rot.v += (Random.nextFloat() - 0.5f) * 90f
        spawnDustBurst(nowMs)
    }

    /**
     * Handles localized tap/poke on Purrsi's 3D body in normalized [0..1] coordinates.
     * Detects Belly vs Head/Side and escalates temper up to 7-hit KO with orbiting 3D stars!
     */
    fun onBodyPoke(normX: Float, normY: Float, nowMs: Long): PokeReactionTier {
        if (nowMs - lastPokeMs > 4200L) {
            pokeCount = max(0, pokeCount - 2)
        }
        pokeCount = min(7, pokeCount + 1)
        lastPokeMs = nowMs
        lastDrainMs = nowMs

        val tierIndex = when {
            pokeCount >= 7 -> 3
            pokeCount <= 2 -> 0
            pokeCount <= 4 -> 1
            else -> 2
        }

        val isBelly = abs(normX - 0.5f) <= 0.16f && normY in 0.50f..0.83f
        if (isBelly) {
            impactX = normX.coerceIn(0.32f, 0.68f)
            impactY = normY.coerceIn(0.55f, 0.78f)
            impactRad = floatArrayOf(0.12f, 0.14f, 0.16f, 0.18f)[tierIndex]
            crunch.v += floatArrayOf(24f, 32f, 40f, 48f)[tierIndex]
            dent.v += floatArrayOf(11f, 15f, 19f, 24f)[tierIndex]
            jig.v += floatArrayOf(1.2f, 1.6f, 2.0f, 2.4f)[tierIndex]
            lift.v -= floatArrayOf(0.45f, 0.75f, 1.0f, 1.25f)[tierIndex]
            dep.v -= floatArrayOf(1.3f, 1.8f, 2.2f, 2.6f)[tierIndex]
            rot.v += (Random.nextFloat() - 0.5f) * 32f
            if (tierIndex >= 2) triggerShake(nowMs, 180L)

            particles.add(
                FxParticle(
                    kind = ParticleKind.SPARK,
                    normX = impactX,
                    normY = impactY,
                    sizeNorm = floatArrayOf(0.055f, 0.068f, 0.082f, 0.098f)[tierIndex],
                    rotationRad = Random.nextFloat() * PI.toFloat(),
                    bornMs = nowMs,
                    lifeMs = 210L
                )
            )
            particles.add(
                FxParticle(
                    kind = ParticleKind.INWARD_RING,
                    normX = impactX,
                    normY = impactY,
                    sizeNorm = floatArrayOf(0.07f, 0.085f, 0.10f, 0.12f)[tierIndex],
                    bornMs = nowMs,
                    lifeMs = 240L
                )
            )
        } else {
            val dir = if (normX < 0.5f) 1f else -1f
            val headFactor = ((0.62f - normY) / 0.30f).coerceIn(0f, 1f)
            rot.v += dir * (95f + 110f * headFactor + tierIndex * 55f)
            tx.v += dir * (0.25f + tierIndex * 0.35f)
            sq.v += 1.8f + tierIndex * 0.65f
            particles.add(
                FxParticle(
                    kind = ParticleKind.SPARK,
                    normX = normX.coerceIn(0.18f, 0.82f),
                    normY = normY.coerceIn(0.18f, 0.80f),
                    sizeNorm = floatArrayOf(0.06f, 0.08f, 0.095f, 0.125f)[tierIndex],
                    rotationRad = Random.nextFloat() * PI.toFloat(),
                    bornMs = nowMs,
                    lifeMs = 240L
                )
            )
        }

        return when (tierIndex) {
            0 -> PokeReactionTier.PLAYFUL
            1 -> PokeReactionTier.ANNOYED_HEY
            2 -> PokeReactionTier.ANGRY_HEY
            else -> {
                pokeCount = 0
                triggerDizzyStars(nowMs, durationMs = 2800L)
                PokeReactionTier.DIZZY_KO
            }
        }
    }

    fun onLandImpact(strength: Float, nowMs: Long) {
        val s = strength.coerceIn(0.2f, 1.4f)
        crunch.target = 0f
        dent.target = 0f
        sq.v += 4.2f * s
        lift.v += 0.35f * s
        triggerShake(nowMs, (140L * s).toLong().coerceAtLeast(80L))
        spawnDustBurst(nowMs)
    }

    fun onWallBounce(hitLeftWall: Boolean, speedNorm: Float, nowMs: Long) {
        val s = speedNorm.coerceIn(0.25f, 1.2f)
        sq.v -= 1.8f + 2.4f * s
        rot.v += (if (hitLeftWall) 1f else -1f) * (85f * s)
        particles.add(
            FxParticle(
                kind = ParticleKind.SPARK,
                normX = if (hitLeftWall) 0.16f else 0.84f,
                normY = 0.52f,
                sizeNorm = 0.085f * s,
                rotationRad = Random.nextFloat() * PI.toFloat(),
                bornMs = nowMs,
                lifeMs = 230L
            )
        )
    }

    fun spawnDashSpeedLines(dirX: Float, dirY: Float, nowMs: Long) {
        val mag = hypot(dirX, dirY).coerceAtLeast(0.001f)
        val nx = dirX / mag
        val ny = dirY / mag
        for (i in 0..3) {
            val spread = (Random.nextFloat() - 0.5f) * 0.36f
            particles.add(
                FxParticle(
                    kind = ParticleKind.SPEED_LINE,
                    normX = 0.5f - ny * spread,
                    normY = 0.56f + nx * spread,
                    dirX = nx,
                    dirY = ny,
                    sizeNorm = 0.28f + Random.nextFloat() * 0.22f,
                    bornMs = nowMs + i * 16L,
                    lifeMs = 210L
                )
            )
        }
    }

    fun spawnDustBurst(nowMs: Long) {
        for (i in 0 until 6) {
            val dir = if (i < 3) -1f else 1f
            particles.add(
                FxParticle(
                    kind = ParticleKind.DUST,
                    normX = 0.5f,
                    normY = 0.86f,
                    dirX = dir * (0.10f + Random.nextFloat() * 0.12f),
                    dirY = -(0.03f + Random.nextFloat() * 0.05f),
                    sizeNorm = 0.022f + Random.nextFloat() * 0.016f,
                    bornMs = nowMs + i * 16L,
                    lifeMs = 310L
                )
            )
        }
    }

    fun triggerDizzyStars(nowMs: Long, durationMs: Long = 2600L) {
        dizzyUntilMs = nowMs + durationMs
        triggerShake(nowMs, 220L)
    }

    private fun triggerShake(nowMs: Long, durationMs: Long) {
        shakeUntilMs = nowMs + durationMs
        shakeDurationMs = max(1L, durationMs)
    }

    fun step(dtMs: Long, nowMs: Long, voiceAmp: Float = 0f, isSpeaking: Boolean = false): SoftBodySnapshot {
        val clampedMs = dtMs.coerceIn(1L, 48L)
        val subDt = (clampedMs / 1000f) / 3f

        for (sub in 0 until 3) {
            for (s in springs) {
                s.step(subDt)
            }
        }

        rot.x = rot.x.coerceIn(-28f, 28f)
        sq.x = sq.x.coerceIn(-0.24f, 0.30f)
        dep.x = dep.x.coerceIn(-0.24f, 0.14f)
        lift.x = lift.x.coerceIn(-0.14f, 0.06f)
        crunch.x = crunch.x.coerceIn(-0.4f, 1.8f)
        dent.x = dent.x.coerceIn(-0.3f, 0.78f)
        jig.x = jig.x.coerceIn(-0.14f, 0.14f)

        // Drain temper poke counter gradually when calm
        if (pokeCount in 1..6 && nowMs - lastPokeMs > 1200L && nowMs - lastDrainMs > 420L) {
            pokeCount--
            lastDrainMs = nowMs
        }

        // Smooth 3D gyro interpolation
        val gyroLerp = 1f - exp(-clampedMs / 95f)
        smoothPitchDeg += (targetGyroPitchDeg - smoothPitchDeg) * gyroLerp
        smoothRollDeg += (targetGyroRollDeg - smoothRollDeg) * gyroLerp

        // Dizzy stars fade & orbit
        val wantStars = if (nowMs < dizzyUntilMs) 1f else 0f
        dizzyAlpha += (wantStars - dizzyAlpha) * (1f - exp(-clampedMs / 140f))
        if (dizzyAlpha < 0.008f && wantStars == 0f) dizzyAlpha = 0f
        if (dizzyAlpha > 0f) {
            dizzyOrbitPhase = (dizzyOrbitPhase + (clampedMs / 1000f) * 4.8f) % (2f * PI.toFloat())
        }

        // Dual-harmonic organic breathing (from Real Purrsi rct(): 2300ms + 3700ms)
        val breathWave = if (isSpeaking) {
            0f
        } else {
            0.65f * sin((nowMs / 2300.0) * PI * 2.0).toFloat() +
                0.35f * sin((nowMs / 3700.0) * PI * 2.0).toFloat()
        }
        val breathBoost = 1f + 0.4f * voiceAmp.coerceIn(0f, 1f)
        val breathScaleY = 1f + breathWave * 0.012f * breathBoost
        val breathScaleX = 1f - breathWave * 0.007f * breathBoost

        var shakeX = 0f
        var shakeY = 0f
        if (nowMs < shakeUntilMs) {
            val rem = (shakeUntilMs - nowMs).toFloat() / shakeDurationMs.toFloat()
            shakeX = (Random.nextFloat() - 0.5f) * 0.032f * rem
            shakeY = (Random.nextFloat() - 0.5f) * 0.022f * rem
        }

        val dazeSwayDeg = dizzyAlpha * 5.2f * sin((nowMs / 1100.0) * PI * 2.0).toFloat()

        // Prune expired particles
        particles.removeAll { nowMs - it.bornMs >= it.lifeMs }

        return SoftBodySnapshot(
            rotDeg = rot.x + dazeSwayDeg,
            txNorm = tx.x * 0.06f + shakeX,
            liftNorm = lift.x + shakeY,
            scaleX = (breathScaleX + sq.x * 0.55f).coerceIn(0.72f, 1.32f),
            scaleY = (breathScaleY - sq.x).coerceIn(0.70f, 1.32f),
            depthScale = (1f + dep.x * 0.35f).coerceIn(0.84f, 1.16f),
            gyroPitchDeg = smoothPitchDeg,
            gyroRollDeg = smoothRollDeg,
            impactNormX = impactX,
            impactNormY = impactY,
            impactRadius = impactRad,
            dentAmount = dent.x * 0.32f + crunch.x * 0.06f,
            bulgeAmount = crunch.x * 0.10f + jig.x * 1.1f,
            dizzyStarAlpha = dizzyAlpha,
            dizzyOrbitRad = dizzyOrbitPhase,
            particles = if (particles.isEmpty()) emptyList() else ArrayList(particles)
        )
    }
}
