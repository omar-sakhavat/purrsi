package com.purrsi.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.mutableStateOf
import com.purrsi.data.AmbientSoundscape
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural Focus Soundscape Synthesizer (v12.0).
 * Generates warm, seamless loop-free Soft Rain, Deep Brown Noise, and Night Zen
 * directly in DSP PCM16 at 22.05 kHz with zero audio file bloat and 100% offline operation.
 */
object FocusSoundscapeEngine {

    private const val SAMPLE_RATE = 22050
    private const val CHUNK_SAMPLES = 2048

    val activeSoundscape = mutableStateOf(AmbientSoundscape.OFF)

    @Volatile
    private var targetMode: AmbientSoundscape = AmbientSoundscape.OFF

    @Volatile
    private var workerThread: Thread? = null

    @Synchronized
    fun setSoundscape(mode: AmbientSoundscape) {
        targetMode = mode
        activeSoundscape.value = mode
        if (mode == AmbientSoundscape.OFF) {
            workerThread?.interrupt()
            workerThread = null
            return
        }
        val existing = workerThread
        if (existing != null && existing.isAlive) {
            return
        }
        val thread = Thread({ runSynthesisLoop() }, "DexSoundscapeDSP").apply {
            isDaemon = true
            start()
        }
        workerThread = thread
    }

    @Synchronized
    fun stop() {
        setSoundscape(AmbientSoundscape.OFF)
    }

    val isPlaying: Boolean
        get() = targetMode != AmbientSoundscape.OFF

    fun fillBufferForTest(pcm: ShortArray, mode: AmbientSoundscape) {
        var brownState = 0f
        var pinkB0 = 0f
        var pinkB1 = 0f
        var pinkB2 = 0f
        var dropEnv = 0f
        var phase1 = 0.0
        var phase2 = 0.0
        var phase3 = 0.0
        var lfoPhase = 0.0
        val rng = Random(42L)
        for (i in pcm.indices) {
            val white = rng.nextFloat() * 2f - 1f
            val sampleFloat = when (mode) {
                AmbientSoundscape.BROWN_NOISE -> {
                    brownState = (brownState + 0.024f * white) / 1.024f
                    (brownState * 3.1f).coerceIn(-0.9f, 0.9f) * 0.30f
                }
                AmbientSoundscape.SOFT_RAIN -> {
                    pinkB0 = 0.99765f * pinkB0 + white * 0.0990460f
                    pinkB1 = 0.96300f * pinkB1 + white * 0.2965164f
                    pinkB2 = 0.57000f * pinkB2 + white * 1.0526913f
                    val pink = (pinkB0 + pinkB1 + pinkB2 + white * 0.1848f) * 0.09f
                    if (rng.nextFloat() < 0.0014f) dropEnv = 0.22f
                    dropEnv *= 0.988f
                    (pink + white * dropEnv).coerceIn(-0.9f, 0.9f) * 0.34f
                }
                AmbientSoundscape.NIGHT_ZEN -> {
                    phase1 = (phase1 + 2.0 * PI * 110.0 / SAMPLE_RATE) % (2.0 * PI)
                    phase2 = (phase2 + 2.0 * PI * 164.81 / SAMPLE_RATE) % (2.0 * PI)
                    phase3 = (phase3 + 2.0 * PI * 220.0 / SAMPLE_RATE) % (2.0 * PI)
                    lfoPhase = (lfoPhase + 2.0 * PI * 0.14 / SAMPLE_RATE) % (2.0 * PI)
                    val breath = (0.72 + 0.28 * sin(lfoPhase)).toFloat()
                    brownState = (brownState + 0.015f * white) / 1.015f
                    val chord = (0.50 * sin(phase1) + 0.30 * sin(phase2) + 0.20 * sin(phase3)).toFloat()
                    (chord * 0.14f * breath + brownState * 0.16f).coerceIn(-0.9f, 0.9f)
                }
                AmbientSoundscape.OFF -> 0f
            }
            pcm[i] = (sampleFloat * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun runSynthesisLoop() {
        var track: AudioTrack? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(CHUNK_SAMPLES * 2)

            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            track.play()

            val pcm = ShortArray(CHUNK_SAMPLES)
            var brownState = 0f
            var pinkB0 = 0f
            var pinkB1 = 0f
            var pinkB2 = 0f
            var dropEnv = 0f
            var phase1 = 0.0
            var phase2 = 0.0
            var phase3 = 0.0
            var lfoPhase = 0.0
            var fadeGain = 0f
            val rng = Random(System.nanoTime())

            while (!Thread.currentThread().isInterrupted) {
                val mode = targetMode
                if (mode == AmbientSoundscape.OFF) break

                for (i in 0 until CHUNK_SAMPLES) {
                    if (fadeGain < 1f) fadeGain = (fadeGain + 0.00008f).coerceAtMost(1f)
                    val white = rng.nextFloat() * 2f - 1f

                    val sampleFloat = when (mode) {
                        AmbientSoundscape.BROWN_NOISE -> {
                            brownState = (brownState + 0.024f * white) / 1.024f
                            (brownState * 3.1f).coerceIn(-0.9f, 0.9f) * 0.30f
                        }

                        AmbientSoundscape.SOFT_RAIN -> {
                            pinkB0 = 0.99765f * pinkB0 + white * 0.0990460f
                            pinkB1 = 0.96300f * pinkB1 + white * 0.2965164f
                            pinkB2 = 0.57000f * pinkB2 + white * 1.0526913f
                            val pink = (pinkB0 + pinkB1 + pinkB2 + white * 0.1848f) * 0.09f
                            if (rng.nextFloat() < 0.0014f) {
                                dropEnv = 0.18f + rng.nextFloat() * 0.16f
                            }
                            dropEnv *= 0.988f
                            val patter = white * dropEnv
                            (pink + patter).coerceIn(-0.9f, 0.9f) * 0.34f
                        }

                        AmbientSoundscape.NIGHT_ZEN -> {
                            phase1 = (phase1 + 2.0 * PI * 110.0 / SAMPLE_RATE) % (2.0 * PI)
                            phase2 = (phase2 + 2.0 * PI * 164.81 / SAMPLE_RATE) % (2.0 * PI)
                            phase3 = (phase3 + 2.0 * PI * 220.0 / SAMPLE_RATE) % (2.0 * PI)
                            lfoPhase = (lfoPhase + 2.0 * PI * 0.14 / SAMPLE_RATE) % (2.0 * PI)
                            val breath = (0.72 + 0.28 * sin(lfoPhase)).toFloat()
                            brownState = (brownState + 0.015f * white) / 1.015f
                            val chord = (0.50 * sin(phase1) + 0.30 * sin(phase2) + 0.20 * sin(phase3)).toFloat()
                            (chord * 0.14f * breath + brownState * 0.16f).coerceIn(-0.9f, 0.9f)
                        }

                        AmbientSoundscape.OFF -> 0f
                    }

                    val scaled = (sampleFloat * fadeGain * 32767f).toInt().coerceIn(-32767, 32767)
                    pcm[i] = scaled.toShort()
                }

                val written = track.write(pcm, 0, CHUNK_SAMPLES)
                if (written < 0) break
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Throwable) {
            // Safe fallback on headless JVM / restricted audio devices
        } finally {
            runCatching {
                track?.pause()
                track?.flush()
                track?.release()
            }
            track = null
        }
    }
}
