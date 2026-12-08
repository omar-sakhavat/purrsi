package com.purrsi.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Low-latency authentic Purrsi voice & foley sound engine (v8.0).
 * Fixes first-summon async SoundPool decode race by queuing pending cues until sampleId finishes loading.
 */
object PurrsiSoundEngine {

    enum class Cue {
        HEY,
        OOF,
        WHOA,
        THUD,
        SIU,
        SIX_SEVEN,
        DONE,
        TOGGLE_ON,
        TOGGLE_OFF
    }

    private var soundPool: SoundPool? = null
    private val cueToPoolIds = ConcurrentHashMap<Cue, IntArray>()
    private val loadedPoolIds = ConcurrentHashMap.newKeySet<Int>()
    private val pendingPlayVolume = ConcurrentHashMap<Int, Float>()
    private var initialized = false

    private var lastVoiceMs = 0L
    private val lastCueMs = ConcurrentHashMap<Cue, Long>()
    private val lastVariantIdx = ConcurrentHashMap<Cue, Int>()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        initialized = true
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(5)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { sp, sampleId, status ->
                if (status == 0) {
                    loadedPoolIds.add(sampleId)
                    val queuedVol = pendingPlayVolume.remove(sampleId)
                    if (queuedVol != null) {
                        runCatching { sp.play(sampleId, queuedVol, queuedVol, 1, 0, 1.0f) }
                    }
                } else {
                    pendingPlayVolume.remove(sampleId)
                }
            }
            val appCtx = context.applicationContext
            cueToPoolIds[Cue.HEY] = intArrayOf(
                pool.load(appCtx, R.raw.sfx_hey_1, 1),
                pool.load(appCtx, R.raw.sfx_hey_2, 1)
            )
            cueToPoolIds[Cue.OOF] = intArrayOf(
                pool.load(appCtx, R.raw.sfx_oof_1, 1),
                pool.load(appCtx, R.raw.sfx_oof_2, 1)
            )
            cueToPoolIds[Cue.WHOA] = intArrayOf(
                pool.load(appCtx, R.raw.sfx_whoa_1, 1),
                pool.load(appCtx, R.raw.sfx_whoa_3, 1)
            )
            cueToPoolIds[Cue.THUD] = intArrayOf(pool.load(appCtx, R.raw.sfx_thud, 1))
            cueToPoolIds[Cue.SIU] = intArrayOf(pool.load(appCtx, R.raw.sfx_siu, 1))
            cueToPoolIds[Cue.SIX_SEVEN] = intArrayOf(pool.load(appCtx, R.raw.sfx_sixseven, 1))
            cueToPoolIds[Cue.DONE] = intArrayOf(pool.load(appCtx, R.raw.sfx_done, 1))
            cueToPoolIds[Cue.TOGGLE_ON] = intArrayOf(pool.load(appCtx, R.raw.sfx_toggle_on, 1))
            cueToPoolIds[Cue.TOGGLE_OFF] = intArrayOf(pool.load(appCtx, R.raw.sfx_toggle_off, 1))
            soundPool = pool
        }
    }

    fun play(context: Context, cue: Cue, volume: Float = 0.72f, force: Boolean = false) {
        if (!PurrsiPreferences.isSfxEnabled(context)) return
        ensureInitialized(context)
        val pool = soundPool ?: return
        val ids = cueToPoolIds[cue] ?: return
        if (ids.isEmpty()) return

        val now = SystemClock.uptimeMillis()
        val isVoiceReaction = cue == Cue.HEY || cue == Cue.OOF || cue == Cue.WHOA
        if (isVoiceReaction && !force) {
            if (now - lastVoiceMs < 950L) return
            val prevCue = lastCueMs[cue] ?: 0L
            if (now - prevCue < 1900L) return
        }

        val chosenIdx = if (ids.size == 1) {
            0
        } else {
            val prev = lastVariantIdx[cue] ?: -1
            var pick = Random.nextInt(ids.size)
            if (pick == prev) pick = (pick + 1) % ids.size
            lastVariantIdx[cue] = pick
            pick
        }

        val sampleId = ids[chosenIdx]
        val v = volume.coerceIn(0.05f, 1f)
        if (!loadedPoolIds.contains(sampleId)) {
            pendingPlayVolume[sampleId] = v
            if (isVoiceReaction) lastVoiceMs = now
            lastCueMs[cue] = now
            return
        }

        runCatching {
            pool.play(sampleId, v, v, 1, 0, 1.0f)
            if (isVoiceReaction) lastVoiceMs = now
            lastCueMs[cue] = now
        }
    }
}
