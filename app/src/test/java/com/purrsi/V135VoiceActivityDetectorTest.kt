package com.purrsi

import com.purrsi.live.DexVoiceActivityDetector
import com.purrsi.live.DexVoiceActivityDetector.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * v13.5 — the user's real bug: "every time it goes to processing even though I didn't speak".
 * Synthetic 16 kHz signals; each 50 ms frame (800 samples) is fed exactly like the voice loop does.
 */
class V135VoiceActivityDetectorTest {

    private val sr = 16_000
    private val frame = 800

    private fun toPcm(samples: DoubleArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        samples.forEachIndexed { i, d ->
            val v = d.toInt().coerceIn(-32768, 32767)
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun scaleToRms(x: DoubleArray, rms: Double): DoubleArray {
        val cur = sqrt(x.sumOf { it * it } / x.size).coerceAtLeast(1e-9)
        return DoubleArray(x.size) { x[it] * rms / cur }
    }

    private fun whiteNoise(seconds: Double, rms: Double, seed: Int = 1): DoubleArray {
        val r = java.util.Random(seed.toLong())
        return scaleToRms(DoubleArray((seconds * sr).toInt()) { r.nextGaussian() }, rms)
    }

    /** Fan / AC rumble: low-passed (brown-ish) noise. */
    private fun rumble(seconds: Double, rms: Double, seed: Int = 2): DoubleArray {
        val r = java.util.Random(seed.toLong())
        var y = 0.0
        return scaleToRms(DoubleArray((seconds * sr).toInt()) { y = 0.985 * y + r.nextGaussian(); y }, rms)
    }

    /** Voiced speech-like signal: f0 ~130 Hz harmonics shaped by formants, 4 Hz syllable envelope. */
    private fun speech(seconds: Double, rms: Double): DoubleArray {
        val n = (seconds * sr).toInt()
        val formants = doubleArrayOf(700.0, 1200.0, 2600.0)
        val gains = DoubleArray(25) { k ->
            if (k == 0) 0.0 else {
                val fk = 130.0 * k
                var g = 0.0
                for (f in formants) g += exp(-((fk - f) * (fk - f)) / (2 * 160.0 * 160.0))
                (0.15 + g) / k
            }
        }
        var phase = 0.0
        val x = DoubleArray(n) { i ->
            val t = i.toDouble() / sr
            val f0 = 130.0 + 12.0 * sin(2 * PI * 3.0 * t)
            phase += 2 * PI * f0 / sr
            var s = 0.0
            for (k in 1..24) s += gains[k] * sin(k * phase)
            val env = 0.25 + 0.75 * (0.5 - 0.5 * kotlin.math.cos(2 * PI * 4.0 * t))
            s * env
        }
        return scaleToRms(x, rms)
    }

    private fun mix(a: DoubleArray, b: DoubleArray, offset: Int = 0): DoubleArray {
        val out = a.copyOf()
        for (i in b.indices) if (i + offset < out.size) out[i + offset] += b[i]
        return out
    }

    private fun run(signal: DoubleArray): List<Decision> {
        val vad = DexVoiceActivityDetector(sr)
        vad.reset(full = true)
        val pcm = toPcm(signal)
        val out = ArrayList<Decision>()
        var i = 0
        while (i + frame * 2 <= pcm.size) {
            val chunk = pcm.copyOfRange(i, i + frame * 2)
            val d = vad.offer(chunk, chunk.size)
            out += d
            if (d == Decision.SUBMIT) { vad.takeUtterance() }
            i += frame * 2
        }
        return out
    }

    @Test
    fun quietRoom_neverSubmits() {
        val d = run(whiteNoise(12.0, 250.0))
        assertEquals(0, d.count { it == Decision.SUBMIT })
    }

    @Test
    fun loudFanOrHum_neverSubmits() {
        assertEquals(0, run(rumble(12.0, 2200.0)).count { it == Decision.SUBMIT })
        assertEquals(0, run(whiteNoise(12.0, 1800.0, seed = 7)).count { it == Decision.SUBMIT })
    }

    @Test
    fun noiseThatRisesSuddenly_doesNotKeepTriggering() {
        // TV/AGC lifts the room noise 6x after 3 s — the old VAD (floor could only go down) fired forever.
        val sig = whiteNoise(3.0, 300.0) + whiteNoise(10.0, 1800.0, seed = 9)
        assertTrue(run(sig).count { it == Decision.SUBMIT } == 0)
    }

    @Test
    fun tapsAndClicks_neverSubmit() {
        val base = whiteNoise(10.0, 250.0)
        val rnd = Random(3)
        // a tap/knock every ~0.6 s: 4 ms impulse with fast decay
        var pos = sr / 2
        while (pos < base.size - 400) {
            for (k in 0 until 300) base[pos + k] += 14000.0 * exp(-k / 40.0) * (if (k % 2 == 0) 1 else -1)
            pos += (sr * (0.45 + rnd.nextDouble() * 0.3)).toInt()
        }
        assertEquals(0, run(base).count { it == Decision.SUBMIT })
    }

    @Test
    fun normalSpeech_isSubmittedOnce() {
        val sig = mix(whiteNoise(5.0, 250.0), speech(1.6, 2600.0), offset = sr * 1)
        val d = run(sig)
        assertTrue("speech must start", d.contains(Decision.SPEECH_STARTED))
        assertEquals(1, d.count { it == Decision.SUBMIT })
    }

    @Test
    fun quietShortWord_isSubmitted() {
        // a short "salam" (~0.6 s) spoken softly at arm's length
        val sig = mix(whiteNoise(4.0, 180.0), speech(0.6, 1100.0), offset = sr * 1)
        assertEquals(1, run(sig).count { it == Decision.SUBMIT })
    }

    @Test
    fun speechInNoisyRoom_isSubmitted() {
        val sig = mix(rumble(6.0, 900.0), speech(1.8, 4200.0), offset = sr * 2)
        assertEquals(1, run(sig).count { it == Decision.SUBMIT })
    }
}

