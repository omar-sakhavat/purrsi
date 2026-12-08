package com.purrsi.live

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * v13.5 — robust voice activity detector for the cloaked voice loop (pure Kotlin, unit-tested).
 *
 * Fixes the real-device bug "it goes to processing by itself even when I say nothing":
 * the old VAD used a fixed RMS threshold (760..1320), triggered on just 100 ms of energy, and its noise floor
 * could only move DOWN — so a fan, TV hum, a tap on the phone or Samsung's AGC lifting room noise sent
 * silence to Gemini again and again (and burned free-tier quota).
 *
 * Now:
 *  - adaptive noise floor = 15th percentile of the last 2 s of non-speech frames (tracks rising noise too)
 *  - onset needs >= 3 consecutive (150 ms) SPEECH-LIKE frames: energy >= 3x floor (+9.5 dB), a voice-like
 *    zero-crossing rate (rejects hiss & hum) and a sane crest factor (rejects clicks/taps)
 *  - an utterance is only submitted with >= 300 ms of voiced audio; otherwise it is discarded locally
 *  - the first 200 ms after every (re)start are ignored (mic-button tap, TTS echo tail)
 */
class DexVoiceActivityDetector(private val sampleRate: Int = 16_000) {

    enum class Decision { CONTINUE, SPEECH_STARTED, SUBMIT, DISCARDED }

    // tunables (internal for tests)
    internal val skipFramesAfterReset = 4
    internal val onsetFrames = 3
    internal val endSilenceFrames = 14
    internal val minVoicedFrames = 6
    internal val minSpeechLikeFrames = 4
    internal val maxFrames = 300
    internal val preRollFrames = 8

    var noiseFloor = 300f; private set
    var uiLevel = 0f; private set
    var isInSpeech = false; private set
    var lastDiscardReason = ""; private set
    val onsetThreshold get() = maxOf(noiseFloor * 3.0f, 650f)
    val continueThreshold get() = maxOf(noiseFloor * 1.9f, 420f)

    private val noiseRing = FloatArray(40)
    private var noiseCount = 0
    private var noiseIdx = 0
    private var skip = skipFramesAfterReset
    private var calibrated = false

    private val preRoll = ArrayDeque<ByteArray>(preRollFrames + 1)
    private val preRollSpeechLike = ArrayDeque<Boolean>(preRollFrames + 1)
    private var consecutiveSpeechLike = 0
    private val utterance = ByteArrayOutputStream(96_000)
    private var voicedFrames = 0
    private var speechLikeFrames = 0
    private var silenceFrames = 0
    private var totalFrames = 0

    /** Call when (re)starting capture. Keeps the learned noise floor unless [full]. */
    fun reset(full: Boolean = false) {
        skip = skipFramesAfterReset
        if (full) {
            calibrated = false
            noiseCount = 0
            noiseIdx = 0
            noiseFloor = 300f
        }
        clearUtterance()
        preRoll.clear()
        preRollSpeechLike.clear()
        consecutiveSpeechLike = 0
        uiLevel = 0f
    }

    private fun clearUtterance() {
        isInSpeech = false
        utterance.reset()
        voicedFrames = 0
        speechLikeFrames = 0
        silenceFrames = 0
        totalFrames = 0
    }

    fun takeUtterance(): ByteArray {
        val out = utterance.toByteArray()
        clearUtterance()
        return out
    }

    data class Features(val rms: Float, val zcr: Float, val crest: Float)

    fun features(pcm: ByteArray, len: Int): Features {
        var sum = 0.0
        var peak = 0
        var crossings = 0
        var prev = 0
        var n = 0
        var i = 0
        while (i + 1 < len) {
            val s = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            sum += s.toDouble() * s
            val a = abs(s)
            if (a > peak) peak = a
            if (n > 0 && ((s >= 0) != (prev >= 0))) crossings++
            prev = s
            n++
            i += 2
        }
        if (n == 0) return Features(0f, 0f, 0f)
        val rms = sqrt(sum / n).toFloat()
        return Features(rms, crossings.toFloat() / n, if (rms > 1f) peak / rms else 0f)
    }

    private fun isSpeechLike(f: Features): Boolean =
        f.rms >= onsetThreshold && f.zcr in 0.015f..0.30f && f.crest <= 9f

    private fun pushNoise(rms: Float) {
        noiseRing[noiseIdx] = rms
        noiseIdx = (noiseIdx + 1) % noiseRing.size
        if (noiseCount < noiseRing.size) noiseCount++
        if (noiseCount >= 4) {
            val sorted = noiseRing.copyOf(noiseCount).also { it.sort() }
            noiseFloor = sorted[(noiseCount * 0.15f).toInt().coerceAtMost(noiseCount - 1)].coerceIn(40f, 8000f)
            calibrated = true
        }
    }

    fun offer(pcm: ByteArray, len: Int, forceSubmit: Boolean = false): Decision {
        if (len <= 0) return Decision.CONTINUE
        val f = features(pcm, len)
        if (skip > 0) {
            skip--
            uiLevel = 0f
            return Decision.CONTINUE
        }
        if (!calibrated) {
            pushNoise(f.rms)
            uiLevel = 0f
            return Decision.CONTINUE
        }
        val frame = pcm.copyOf(len)
        val speechLike = isSpeechLike(f)
        uiLevel = ((f.rms - noiseFloor) / (onsetThreshold * 2.5f - noiseFloor).coerceAtLeast(1f)).coerceIn(0f, 1f)
            .let { if (speechLike || isInSpeech) it else it * 0.35f }

        if (!isInSpeech) {
            preRoll.addLast(frame); preRollSpeechLike.addLast(speechLike)
            while (preRoll.size > preRollFrames) { preRoll.removeFirst(); preRollSpeechLike.removeFirst() }
            if (speechLike) consecutiveSpeechLike++ else {
                consecutiveSpeechLike = 0
                pushNoise(f.rms)
            }
            val manual = forceSubmit && preRollSpeechLike.count { it } >= 2
            if (consecutiveSpeechLike >= onsetFrames || manual) {
                isInSpeech = true
                preRoll.forEach { utterance.write(it) }
                speechLikeFrames = preRollSpeechLike.count { it }
                voicedFrames = speechLikeFrames
                totalFrames = preRoll.size
                silenceFrames = 0
                preRoll.clear(); preRollSpeechLike.clear()
                consecutiveSpeechLike = 0
                if (manual) return finish(force = true)
                return Decision.SPEECH_STARTED
            }
            return Decision.CONTINUE
        }

        utterance.write(frame)
        totalFrames++
        if (speechLike) speechLikeFrames++
        if (f.rms >= continueThreshold) {
            voicedFrames++
            silenceFrames = 0
        } else {
            silenceFrames++
        }
        if ((forceSubmit && totalFrames >= 5) || silenceFrames >= endSilenceFrames || totalFrames >= maxFrames) {
            return finish(force = forceSubmit || totalFrames >= maxFrames)
        }
        return Decision.CONTINUE
    }

    private fun finish(force: Boolean): Decision {
        val ok = voicedFrames >= minVoicedFrames && speechLikeFrames >= minSpeechLikeFrames
        if (ok || (force && speechLikeFrames >= 2)) return Decision.SUBMIT
        lastDiscardReason = "voiced=$voicedFrames speechLike=$speechLikeFrames floor=${noiseFloor.toInt()}"
        clearUtterance()
        return Decision.DISCARDED
    }

    @Suppress("unused")
    val sampleRateHz get() = sampleRate
}
