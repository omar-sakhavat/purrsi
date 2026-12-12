package com.purrsi.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.annotation.DrawableRes
import com.purrsi.R
import com.purrsi.data.PurrsiPose
import com.purrsi.live.LiveState
import com.purrsi.physics.FxParticle
import com.purrsi.physics.ParticleKind
import com.purrsi.physics.SoftBodySnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

enum class ClipPlayMode {
    LOOP,
    ONCE,
    ONCE_REVERSE,
    PING_PONG
}

/**
 * Organic, non-repeating idle micro-habits for Purrsi.
 * Default state (`CALM_STAND`) holds frame 0 of `atlas_waiting` (arms relaxed at sides) with smooth
 * 60fps breathing/sway, punctuated every 9–16s by a brief natural glance, ear scratch, or shades wipe.
 */
enum class IdleMicroAct(val durationMs: Long) {
    CALM_STAND(10500L),
    CURIOUS_GLANCE(1150L),
    EAR_SCRATCH(1300L),
    PAW_SHIFT(950L),
    CLEAN_SHADES(2100L),
    RARE_WATCH_PEEK(1650L),
    // v1.8.0 — the acts the living pet needs. They reuse existing atlas clips, so nothing new is
    // downloaded and the APK does not grow: a yawn is the tail of the "waiting" clip, a hop is a
    // single thumbs-up, a nap is the slow sleep loop.
    YAWN(2_600L),
    HOP(1_400L),
    NAP(9_000L),
    GROOM(2_400L),
    WANDER(3_200L)
}

data class AtlasClipSpec(
    @DrawableRes val resId: Int,
    val totalFrames: Int,
    val cols: Int = 8,
    val cellPx: Int = 192,
    val fromFrame: Int = 0,
    val toFrame: Int = totalFrames - 1,
    val fps: Int = 12,
    val mode: ClipPlayMode = ClipPlayMode.LOOP
) {
    fun frameAtStep(step: Int): Int {
        val count = (toFrame - fromFrame + 1).coerceAtLeast(1)
        if (count == 1) return fromFrame
        val s = step.coerceAtLeast(0)
        return when (mode) {
            ClipPlayMode.LOOP -> fromFrame + (s % count)
            ClipPlayMode.ONCE -> fromFrame + s.coerceAtMost(count - 1)
            ClipPlayMode.ONCE_REVERSE -> toFrame - s.coerceAtMost(count - 1)
            ClipPlayMode.PING_PONG -> {
                val period = count * 2 - 2
                val m = s % period
                fromFrame + if (m < count) m else (period - m)
            }
        }
    }
}

/**
 * Memory-safe LRU Volumetric 3D Sprite-Sheet Atlas Manager + Soft-Body Mesh Warper.
 * Keeps peak bitmap RAM under ~10 MB while delivering 26 multi-frame 3D animations!
 */
object Purrsi3DAtlasEngine {

    private const val CELL_PX = 192
    private const val MESH_DIVS = 8

    // LRU cache holding at most 6 decoded WebP sprite atlases at once
    // v13.6: 9 atlases (≈25 MB worst case) so walk/hop/landing/idle sheets stay hot and never re-decode mid-motion
    private val atlasCache = object : LruCache<Int, Bitmap>(9) {}

    /** v13.6: decode the locomotion atlases off the main thread so the first walk/hop never hitches. */
    fun prewarm(context: Context, ids: IntArray) {
        for (id in ids) runCatching { getAtlasBitmap(context, id) }
    }

    // Reusable zero-GC drawing primitives for main UI thread
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val fxPath = AndroidPath()

    private var meshScratchBitmap: Bitmap? = null
    private var meshScratchCanvas: AndroidCanvas? = null
    private val meshVerts = FloatArray((MESH_DIVS + 1) * (MESH_DIVS + 1) * 2)

    /** v14.0.3 — atlas → its left-facing copy with readable shirt text (made by tools/mirror_atlases.py). */
    val MIRRORED_ATLAS: Map<Int, Int> by lazy {
        mapOf(
            R.drawable.atlas_angry to R.drawable.atlas_angry_m,
            R.drawable.atlas_clipboard to R.drawable.atlas_clipboard_m,
            R.drawable.atlas_coffee to R.drawable.atlas_coffee_m,
            R.drawable.atlas_confused to R.drawable.atlas_confused_m,
            R.drawable.atlas_drop to R.drawable.atlas_drop_m,
            R.drawable.atlas_glasses to R.drawable.atlas_glasses_m,
            R.drawable.atlas_hero_land to R.drawable.atlas_hero_land_m,
            R.drawable.atlas_idea to R.drawable.atlas_idea_m,
            R.drawable.atlas_jutsu to R.drawable.atlas_jutsu_m,
            R.drawable.atlas_laptop to R.drawable.atlas_laptop_m,
            R.drawable.atlas_listen to R.drawable.atlas_listen_m,
            R.drawable.atlas_phone to R.drawable.atlas_phone_m,
            R.drawable.atlas_portal_in to R.drawable.atlas_portal_in_m,
            R.drawable.atlas_portal_out to R.drawable.atlas_portal_out_m,
            R.drawable.atlas_reading to R.drawable.atlas_reading_m,
            R.drawable.atlas_sad to R.drawable.atlas_sad_m,
            R.drawable.atlas_sit to R.drawable.atlas_sit_m,
            R.drawable.atlas_siu to R.drawable.atlas_siu_m,
            R.drawable.atlas_six_seven to R.drawable.atlas_six_seven_m,
            R.drawable.atlas_sleep to R.drawable.atlas_sleep_m,
            R.drawable.atlas_thumbs_up to R.drawable.atlas_thumbs_up_m,
            R.drawable.atlas_waiting to R.drawable.atlas_waiting_m
        )
    }

    fun getAtlasBitmap(context: Context, @DrawableRes resId: Int): Bitmap? {
        synchronized(atlasCache) {
            atlasCache.get(resId)?.let { cached ->
                if (!cached.isRecycled) return cached
            }
        }
        val decoded = runCatching {
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, resId, opts)
        }.getOrNull() ?: return null

        synchronized(atlasCache) {
            atlasCache.put(resId, decoded)
        }
        return decoded
    }

    fun pickNextIdleMicroAct(previous: IdleMicroAct): IdleMicroAct {
        val candidates = listOf(
            IdleMicroAct.CURIOUS_GLANCE to 34,
            IdleMicroAct.EAR_SCRATCH to 26,
            IdleMicroAct.PAW_SHIFT to 22,
            IdleMicroAct.CLEAN_SHADES to 11,
            IdleMicroAct.RARE_WATCH_PEEK to 7,
            IdleMicroAct.YAWN to 12,
            IdleMicroAct.HOP to 5,
            IdleMicroAct.NAP to 8,
            IdleMicroAct.GROOM to 9,
            IdleMicroAct.WANDER to 7
        ).filter { it.first != previous }

        val totalWeight = candidates.sumOf { it.second }.coerceAtLeast(1)
        var roll = kotlin.random.Random.nextInt(totalWeight)
        for ((act, w) in candidates) {
            if (roll < w) return act
            roll -= w
        }
        return IdleMicroAct.CURIOUS_GLANCE
    }

    /**
     * v1.8.0 — the mind's act wins over the pose. The sprite used to be told "IDLE" and nothing else, so
     * every autonomous behaviour the pet picked was thrown away. Returning a clip directly here keeps the
     * decision in one place and works for every caller (home, overlay pet, chat stage).
     */
    fun specForAct(act: com.purrsi.feature.pet.PetAct, facingLeft: Boolean): AtlasClipSpec = when (act) {
        com.purrsi.feature.pet.PetAct.NAP -> AtlasClipSpec(
            resId = R.drawable.atlas_sleep, totalFrames = 13, fromFrame = 7, toFrame = 10, fps = 3, mode = ClipPlayMode.LOOP
        )
        com.purrsi.feature.pet.PetAct.YAWN -> AtlasClipSpec(
            resId = R.drawable.atlas_waiting, totalFrames = 15, fromFrame = 8, toFrame = 14, fps = 5, mode = ClipPlayMode.ONCE
        )
        com.purrsi.feature.pet.PetAct.HOP -> AtlasClipSpec(
            resId = R.drawable.atlas_thumbs_up, totalFrames = 11, fromFrame = 0, toFrame = 5, fps = 13, mode = ClipPlayMode.ONCE
        )
        com.purrsi.feature.pet.PetAct.GROOM -> AtlasClipSpec(
            resId = R.drawable.atlas_glasses, totalFrames = 21, fromFrame = 0, toFrame = 12, fps = 9, mode = ClipPlayMode.PING_PONG
        )
        com.purrsi.feature.pet.PetAct.PLAY -> AtlasClipSpec(
            resId = R.drawable.atlas_six_seven, totalFrames = 11, fps = 9, mode = ClipPlayMode.PING_PONG
        )
        com.purrsi.feature.pet.PetAct.WANDER -> AtlasClipSpec(
            resId = if (facingLeft) R.drawable.atlas_walk_left else R.drawable.atlas_walk_right,
            totalFrames = 12, fps = 9, mode = ClipPlayMode.PING_PONG
        )
        com.purrsi.feature.pet.PetAct.WAKE -> AtlasClipSpec(
            resId = R.drawable.atlas_sit, totalFrames = 10, fromFrame = 0, toFrame = 6, fps = 8, mode = ClipPlayMode.ONCE
        )
        com.purrsi.feature.pet.PetAct.WATCH -> AtlasClipSpec(
            resId = R.drawable.atlas_listen, totalFrames = 11, fromFrame = 0, toFrame = 5, fps = 8, mode = ClipPlayMode.PING_PONG
        )
        else -> AtlasClipSpec(
            resId = R.drawable.atlas_waiting, totalFrames = 15, fromFrame = 8, toFrame = 14, fps = 4, mode = ClipPlayMode.PING_PONG
        )
    }

    fun specForPose(
        pose: PurrsiPose,
        liveState: LiveState,
        isLoadingChat: Boolean,
        facingLeft: Boolean,
        sustainPhase: Boolean = true,
        idleMicroAct: IdleMicroAct = IdleMicroAct.CALM_STAND
    ): AtlasClipSpec {
        // Priority Live / Thinking overrides when Purrsi is otherwise calm
        if (pose == PurrsiPose.IDLE || pose == PurrsiPose.TALK) {
            when {
                isLoadingChat || liveState == LiveState.THINKING || liveState == LiveState.CONNECTING -> {
                    return AtlasClipSpec(
                        resId = R.drawable.atlas_laptop,
                        totalFrames = 15,
                        fromFrame = if (sustainPhase) 7 else 0,
                        toFrame = if (sustainPhase) 10 else 6,
                        fps = 10,
                        mode = ClipPlayMode.LOOP
                    )
                }
                liveState == LiveState.LISTENING -> {
                    return AtlasClipSpec(
                        resId = R.drawable.atlas_listen,
                        totalFrames = 11,
                        fromFrame = 0,
                        toFrame = 5,
                        fps = 12,
                        mode = ClipPlayMode.ONCE
                    )
                }
                liveState == LiveState.SPEAKING || pose == PurrsiPose.TALK -> {
                    return AtlasClipSpec(
                        resId = R.drawable.atlas_thumbs_up,
                        totalFrames = 11,
                        fromFrame = 0,
                        toFrame = 6,
                        fps = 10,
                        mode = ClipPlayMode.PING_PONG
                    )
                }
                liveState == LiveState.ERROR -> {
                    return AtlasClipSpec(
                        resId = R.drawable.atlas_confused,
                        totalFrames = 13,
                        fromFrame = 4,
                        toFrame = 12,
                        fps = 9,
                        mode = ClipPlayMode.PING_PONG
                    )
                }
                else -> {}
            }
        }

        return when (pose) {
            PurrsiPose.IDLE -> when (idleMicroAct) {
                IdleMicroAct.CALM_STAND -> AtlasClipSpec(
                    resId = R.drawable.atlas_waiting,
                    totalFrames = 15,
                    fromFrame = 0,
                    toFrame = 0,
                    fps = 4,
                    mode = ClipPlayMode.ONCE
                )
                IdleMicroAct.CURIOUS_GLANCE -> AtlasClipSpec(
                    resId = R.drawable.atlas_listen,
                    totalFrames = 11,
                    fromFrame = 0,
                    toFrame = 2,
                    fps = 7,
                    mode = ClipPlayMode.PING_PONG
                )
                IdleMicroAct.EAR_SCRATCH -> AtlasClipSpec(
                    resId = R.drawable.atlas_confused,
                    totalFrames = 13,
                    fromFrame = 5,
                    toFrame = 10,
                    fps = 8,
                    mode = ClipPlayMode.ONCE
                )
                IdleMicroAct.PAW_SHIFT -> AtlasClipSpec(
                    resId = R.drawable.atlas_thumbs_up,
                    totalFrames = 11,
                    fromFrame = 0,
                    toFrame = 2,
                    fps = 7,
                    mode = ClipPlayMode.PING_PONG
                )
                IdleMicroAct.CLEAN_SHADES -> AtlasClipSpec(
                    resId = R.drawable.atlas_glasses,
                    totalFrames = 21,
                    fromFrame = 0,
                    toFrame = 20,
                    fps = 11,
                    mode = ClipPlayMode.ONCE
                )
                IdleMicroAct.RARE_WATCH_PEEK -> AtlasClipSpec(
                    resId = R.drawable.atlas_waiting,
                    totalFrames = 15,
                    fromFrame = 0,
                    toFrame = 14,
                    fps = 10,
                    mode = ClipPlayMode.ONCE
                )
                // v1.8.0: the tail head-tilt of the waiting clip reads as a yawn at half speed.
                IdleMicroAct.YAWN -> AtlasClipSpec(
                    resId = R.drawable.atlas_waiting,
                    totalFrames = 15,
                    fromFrame = 8,
                    toFrame = 14,
                    fps = 5,
                    mode = ClipPlayMode.ONCE
                )
                // one clap of the thumbs-up clip = a hop of joy
                IdleMicroAct.HOP -> AtlasClipSpec(
                    resId = R.drawable.atlas_thumbs_up,
                    totalFrames = 11,
                    fromFrame = 0,
                    toFrame = 5,
                    fps = 13,
                    mode = ClipPlayMode.ONCE
                )
                // the 3 fps sustain frames of the sleep clip = a light nap
                IdleMicroAct.NAP -> AtlasClipSpec(
                    resId = R.drawable.atlas_sleep,
                    totalFrames = 13,
                    fromFrame = 7,
                    toFrame = 10,
                    fps = 3,
                    mode = ClipPlayMode.LOOP
                )
                // paw over the face = grooming
                IdleMicroAct.GROOM -> AtlasClipSpec(
                    resId = R.drawable.atlas_glasses,
                    totalFrames = 21,
                    fromFrame = 0,
                    toFrame = 12,
                    fps = 9,
                    mode = ClipPlayMode.PING_PONG
                )
                // a short walk away and back (the clip is symmetric, so ping-pong needs no return leg)
                IdleMicroAct.WANDER -> AtlasClipSpec(
                    resId = R.drawable.atlas_walk_right,
                    totalFrames = 12,
                    fps = 9,
                    mode = ClipPlayMode.PING_PONG
                )
            }
            PurrsiPose.WALK, PurrsiPose.LASER -> AtlasClipSpec(
                resId = if (facingLeft) R.drawable.atlas_walk_left else R.drawable.atlas_walk_right,
                totalFrames = 12,
                fps = if (pose == PurrsiPose.LASER) 16 else 12,
                mode = ClipPlayMode.LOOP
            )
            PurrsiPose.CLIMB -> AtlasClipSpec(
                resId = if (facingLeft) R.drawable.atlas_walk_left else R.drawable.atlas_walk_right,
                totalFrames = 12,
                fps = 13,
                mode = ClipPlayMode.LOOP
            )
            PurrsiPose.SIT -> AtlasClipSpec(
                resId = R.drawable.atlas_sit,
                totalFrames = 10,
                fromFrame = if (sustainPhase) 9 else 0,
                toFrame = 9,
                fps = 9,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.SLEEP -> AtlasClipSpec(
                resId = R.drawable.atlas_sleep,
                totalFrames = 13,
                fromFrame = if (sustainPhase) 7 else 0,
                toFrame = if (sustainPhase) 10 else 9,
                fps = if (sustainPhase) 3 else 8,
                mode = if (sustainPhase) ClipPlayMode.LOOP else ClipPlayMode.ONCE
            )
            PurrsiPose.TALK -> AtlasClipSpec(
                resId = R.drawable.atlas_thumbs_up,
                totalFrames = 11,
                fromFrame = 0,
                toFrame = 6,
                fps = 10,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.DANCE -> AtlasClipSpec(
                resId = R.drawable.atlas_six_seven,
                totalFrames = 11,
                fps = 9,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.BACKFLIP -> AtlasClipSpec(
                resId = R.drawable.atlas_siu,
                totalFrames = 29,
                fromFrame = 4,
                toFrame = 28,
                fps = 18,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.WAVE -> AtlasClipSpec(
                resId = R.drawable.atlas_thumbs_up,
                totalFrames = 11,
                fps = 12,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.POINTER -> AtlasClipSpec(
                resId = R.drawable.atlas_thumbs_up,
                totalFrames = 11,
                fromFrame = 0,
                toFrame = 2,
                fps = 10,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.LAPTOP -> AtlasClipSpec(
                resId = R.drawable.atlas_laptop,
                totalFrames = 15,
                fromFrame = if (sustainPhase) 7 else 0,
                toFrame = if (sustainPhase) 10 else 10,
                fps = 10,
                mode = if (sustainPhase) ClipPlayMode.LOOP else ClipPlayMode.ONCE
            )
            PurrsiPose.COFFEE -> AtlasClipSpec(
                resId = R.drawable.atlas_coffee,
                totalFrames = 22,
                fromFrame = 0,
                toFrame = 21,
                fps = 10,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.SIP -> AtlasClipSpec(
                resId = R.drawable.atlas_coffee,
                totalFrames = 22,
                fromFrame = 11,
                toFrame = 16,
                fps = 7,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.PHONE -> AtlasClipSpec(
                resId = R.drawable.atlas_phone,
                totalFrames = 15,
                fromFrame = if (sustainPhase) 4 else 0,
                toFrame = 10,
                fps = 9,
                mode = if (sustainPhase) ClipPlayMode.LOOP else ClipPlayMode.ONCE
            )
            PurrsiPose.GLASSES -> AtlasClipSpec(
                resId = R.drawable.atlas_glasses,
                totalFrames = 21,
                fromFrame = 0,
                toFrame = 20,
                fps = 11,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.CLIPBOARD -> AtlasClipSpec(
                resId = R.drawable.atlas_clipboard,
                totalFrames = 15,
                fromFrame = if (sustainPhase) 4 else 0,
                toFrame = 11,
                fps = 9,
                mode = if (sustainPhase) ClipPlayMode.LOOP else ClipPlayMode.ONCE
            )
            PurrsiPose.READING -> AtlasClipSpec(
                resId = R.drawable.atlas_reading,
                totalFrames = 13,
                fromFrame = 0,
                toFrame = 12,
                fps = 8,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.IDEA -> AtlasClipSpec(
                resId = R.drawable.atlas_idea,
                totalFrames = 15,
                fps = 11,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.CONFUSED -> AtlasClipSpec(
                resId = R.drawable.atlas_confused,
                totalFrames = 13,
                fromFrame = 4,
                toFrame = 12,
                fps = 9,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.SAD -> AtlasClipSpec(
                resId = R.drawable.atlas_sad,
                totalFrames = 16,
                fps = 10,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.ANGRY -> AtlasClipSpec(
                resId = R.drawable.atlas_angry,
                totalFrames = 15,
                fps = 11,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.DRAG_LEFT -> AtlasClipSpec(
                resId = R.drawable.atlas_drag_left,
                totalFrames = 11,
                fromFrame = 3,
                toFrame = 7,
                fps = 10,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.DRAG_RIGHT -> AtlasClipSpec(
                resId = R.drawable.atlas_drag_right,
                totalFrames = 11,
                fromFrame = 3,
                toFrame = 7,
                fps = 10,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.DROP -> AtlasClipSpec(
                resId = R.drawable.atlas_drop,
                totalFrames = 8,
                fromFrame = 3,
                toFrame = 7,
                fps = 11,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.PORTAL_IN -> AtlasClipSpec(
                resId = R.drawable.atlas_portal_in,
                totalFrames = 12,
                fps = 13,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.SIU -> AtlasClipSpec(
                resId = R.drawable.atlas_siu,
                totalFrames = 29,
                fps = 16,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.JUTSU -> AtlasClipSpec(
                resId = R.drawable.atlas_jutsu,
                totalFrames = 15,
                fps = 11,
                mode = ClipPlayMode.PING_PONG
            )
            PurrsiPose.LANDING -> AtlasClipSpec(
                resId = R.drawable.atlas_hero_land,
                totalFrames = 26,
                fps = 16,
                mode = ClipPlayMode.ONCE
            )
            PurrsiPose.PORTAL_OUT -> AtlasClipSpec(
                resId = R.drawable.atlas_portal_out,
                totalFrames = 12,
                fps = 13,
                mode = ClipPlayMode.ONCE
            )
        }
    }

    /**
     * Draws a single 3D Volumetric Purrsi frame onto [canvas], optionally applying
     * 8x8 soft-body vertex deformation when [softBody.hasMeshWarp] is active!
     */
    fun drawAtlasFrame(
        context: Context,
        canvas: AndroidCanvas,
        spec: AtlasClipSpec,
        frameIndex: Int,
        canvasWidth: Float,
        canvasHeight: Float,
        softBody: SoftBodySnapshot? = null,
        mirrorHorizontally: Boolean = false
    ) {
        if (canvasWidth <= 1f || canvasHeight <= 1f) return
        val wantsMirror = mirrorHorizontally &&
                spec.resId != R.drawable.atlas_walk_left &&
                spec.resId != R.drawable.atlas_walk_right &&
                spec.resId != R.drawable.atlas_drag_left &&
                spec.resId != R.drawable.atlas_drag_right
        // v14.0.3: left-facing poses use pre-mirrored atlases (Purrsi 1.0: the shirt carries a symmetric paw; a canvas flip
        // turned it into mirror writing); the canvas flip is only a fallback for an atlas without a copy.
        val mirroredRes = if (wantsMirror) MIRRORED_ATLAS[spec.resId] else null
        val atlas = getAtlasBitmap(context, mirroredRes ?: spec.resId) ?: return
        val clampedFrame = frameIndex.coerceIn(0, spec.totalFrames - 1)
        val col = clampedFrame % spec.cols
        val row = clampedFrame / spec.cols

        srcRect.set(
            col * spec.cellPx,
            row * spec.cellPx,
            (col + 1) * spec.cellPx,
            (row + 1) * spec.cellPx
        )

        val needsMirror = wantsMirror && mirroredRes == null

        val inset = canvasWidth * 0.055f
        val drawW = (canvasWidth - inset * 2f).coerceAtLeast(8f)
        val drawH = (canvasHeight - inset * 2f).coerceAtLeast(8f)

        canvas.save()
        if (needsMirror) {
            canvas.scale(-1f, 1f, canvasWidth * 0.5f, canvasHeight * 0.5f)
        }

        if (softBody != null && softBody.hasMeshWarp) {
            var scratch = meshScratchBitmap
            if (scratch == null || scratch.isRecycled) {
                scratch = Bitmap.createBitmap(CELL_PX, CELL_PX, Bitmap.Config.ARGB_8888)
                meshScratchBitmap = scratch
                meshScratchCanvas = AndroidCanvas(scratch)
            }
            val sc = meshScratchCanvas!!
            scratch.eraseColor(0)
            dstRect.set(0f, 0f, CELL_PX.toFloat(), CELL_PX.toFloat())
            sc.drawBitmap(atlas, srcRect, dstRect, bitmapPaint)

            val impX = inset + (if (needsMirror) (1f - softBody.impactNormX) else softBody.impactNormX) * drawW // screen space
            val impY = inset + softBody.impactNormY * drawH
            val radPx = (softBody.impactRadius * drawW).coerceAtLeast(8f)
            val dentStr = softBody.dentAmount
            val bulgeStr = softBody.bulgeAmount

            var idx = 0
            for (iy in 0..MESH_DIVS) {
                val ny = iy.toFloat() / MESH_DIVS
                val baseY = inset + ny * drawH
                for (ix in 0..MESH_DIVS) {
                    val nx = ix.toFloat() / MESH_DIVS
                    val baseX = inset + nx * drawW
                    val dx = baseX - impX
                    val dy = baseY - impY
                    val dist = hypot(dx, dy)
                    val falloff = exp(-(dist * dist) / (2f * radPx * radPx))
                    val pull = dentStr * falloff
                    val vx = baseX - dx * pull + (nx - 0.5f) * drawW * bulgeStr * falloff
                    val vy = baseY - dy * pull * 0.75f + drawH * 0.03f * dentStr * falloff
                    meshVerts[idx++] = vx
                    meshVerts[idx++] = vy
                }
            }
            canvas.drawBitmapMesh(scratch, MESH_DIVS, MESH_DIVS, meshVerts, 0, null, 0, bitmapPaint)
        } else {
            dstRect.set(inset, inset, inset + drawW, inset + drawH)
            canvas.drawBitmap(atlas, srcRect, dstRect, bitmapPaint)
        }
        canvas.restore()
    }

    /**
     * Draws Purrsi's 3D head+ears+glasses portrait inside the Top Camera Dynamic Island Notch!
     * Uses exact Real Purrsi NotchPage head-crop box: x=[78..252]/360, y=[59..196]/360.
     */
    fun drawNotchHeadPortrait(
        context: Context,
        canvas: AndroidCanvas,
        isListening: Boolean,
        listenStep: Int,
        width: Float,
        height: Float
    ) {
        if (width <= 1f || height <= 1f) return
        val resId = if (isListening) R.drawable.atlas_listen else R.drawable.atlas_waiting
        val atlas = getAtlasBitmap(context, resId) ?: return
        val frame = if (isListening) listenStep.coerceIn(0, 5) else 0
        val col = frame % 8
        val row = frame / 8
        val cellLeft = col * CELL_PX
        val cellTop = row * CELL_PX

        // Exact proportional crop of Purrsi's head, ears & round sunglasses
        val x0 = cellLeft + (CELL_PX * 72) / 360
        val x1 = cellLeft + (CELL_PX * 288) / 360
        val y0 = cellTop + (CELL_PX * 46) / 360
        val y1 = cellTop + (CELL_PX * 214) / 360

        srcRect.set(x0, y0, x1, y1)
        dstRect.set(0f, 0f, width, height)
        canvas.drawBitmap(atlas, srcRect, dstRect, bitmapPaint)
    }

    /**
     * Renders comic hit sparks, inward belly shockwaves, landing dust puffs,
     * dash speed-lines, wooden pointer stick, and 3D orbiting golden KO dizzy stars!
     */
    fun drawPhysicsParticlesAndStars(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        nowMs: Long,
        softBody: SoftBodySnapshot,
        showPointerStick: Boolean = false,
        facingLeft: Boolean = false
    ) {
        if (width <= 1f || height <= 1f) return

        // 1. Wooden Screen Pointer Stick (safe inside window bounds so tip + pulsing target ring never clip!)
        if (showPointerStick) {
            val pawX = if (facingLeft) width * 0.34f else width * 0.66f
            val pawY = height * 0.55f
            val stickLen = width * 0.27f
            val angleRad = if (facingLeft) (-152f * PI / 180f).toFloat() else (-28f * PI / 180f).toFloat()

            canvas.save()
            canvas.translate(pawX, pawY)
            canvas.rotate((angleRad * 180f / PI.toFloat()))
            fxPath.reset()
            fxPath.moveTo(-6f, -3.5f)
            fxPath.lineTo(stickLen, -2f)
            fxPath.lineTo(stickLen + 3f, 0f)
            fxPath.lineTo(stickLen, 2f)
            fxPath.lineTo(-6f, 3.5f)
            fxPath.close()

            fxFillPaint.shader = LinearGradient(
                0f, -3.5f, 0f, 3.5f,
                intArrayOf(0xFFE8B878.toInt(), 0xFFC98F52.toInt(), 0xFFA06C37.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(fxPath, fxFillPaint)
            fxFillPaint.shader = null

            // Crisp dark tip + pulsing golden highlight ring at tip
            fxStrokePaint.color = 0xFF0D0D0D.toInt()
            fxStrokePaint.strokeWidth = 2.2f
            canvas.drawPath(fxPath, fxStrokePaint)
            canvas.restore()

            val tipX = (pawX + cos(angleRad) * (stickLen + 5f)).coerceIn(width * 0.08f, width * 0.92f)
            val tipY = (pawY + sin(angleRad) * (stickLen + 5f)).coerceIn(height * 0.08f, height * 0.92f)
            val pulse = 1f + 0.22f * sin((nowMs / 180.0)).toFloat()
            fxStrokePaint.color = 0xFFFFD23F.toInt()
            fxStrokePaint.strokeWidth = 3.2f
            canvas.drawCircle(tipX, tipY, width * 0.052f * pulse, fxStrokePaint)
        }

        // 2. Active FX Particles (Sparks, Inward Shockwaves, Dust Puffs, Speed Lines)
        for (p in softBody.particles) {
            val age = nowMs - p.bornMs
            if (age < 0L || age >= p.lifeMs) continue
            val t = (age.toFloat() / p.lifeMs.toFloat()).coerceIn(0f, 1f)
            val alphaInt = ((1f - t) * 255f).toInt().coerceIn(0, 255)

            when (p.kind) {
                ParticleKind.SPARK -> {
                    val cx = p.normX * width
                    val cy = p.normY * height
                    val rad = p.sizeNorm * width * (0.65f + 0.55f * (1f - (1f - t) * (1f - t)))
                    drawComicBurstStar(canvas, cx, cy, rad, spikes = 6, rotRad = p.rotationRad, alpha = alphaInt)
                }
                ParticleKind.INWARD_RING -> {
                    val cx = p.normX * width
                    val cy = p.normY * height
                    val rad = p.sizeNorm * width * (1.35f - 0.65f * t)
                    fxStrokePaint.color = (alphaInt shl 24) or 0xFFFFFF
                    fxStrokePaint.strokeWidth = 2.6f
                    canvas.drawCircle(cx, cy, rad, fxStrokePaint)
                }
                ParticleKind.DUST -> {
                    val ease = 1f - (1f - t) * (1f - t)
                    val cx = (p.normX + p.dirX * ease) * width
                    val cy = (p.normY + p.dirY * ease) * height
                    val r = p.sizeNorm * width * (0.65f + 0.8f * ease)
                    fxFillPaint.color = (alphaInt shl 24) or 0xFFFFFF
                    canvas.drawCircle(cx, cy, r, fxFillPaint)
                    fxStrokePaint.color = (alphaInt shl 24) or 0x111111
                    fxStrokePaint.strokeWidth = 1.6f
                    canvas.drawCircle(cx, cy, r, fxStrokePaint)
                }
                ParticleKind.SPEED_LINE -> {
                    val sx = p.normX * width
                    val sy = p.normY * height
                    val len = p.sizeNorm * width * (1f - 0.45f * t)
                    fxStrokePaint.color = (alphaInt shl 24) or 0xFFFFFF
                    fxStrokePaint.strokeWidth = 2.4f
                    canvas.drawLine(sx, sy, sx - p.dirX * len, sy - p.dirY * len, fxStrokePaint)
                }
            }
        }

        // 3. 3D Orbiting Golden Dizzy Stars (#FFD84D, exact Real Purrsi edt() 5-point stars!)
        if (softBody.dizzyStarAlpha > 0.02f) {
            val aInt = (softBody.dizzyStarAlpha.coerceIn(0f, 1f) * 255f).toInt()
            val centerX = width * 0.50f
            val centerY = height * 0.20f
            val rx = width * 0.24f
            val ry = height * 0.065f
            for (i in 0 until 3) {
                val ang = softBody.dizzyOrbitRad + i * (2f * PI.toFloat() / 3f)
                val sx = centerX + cos(ang) * rx
                val sy = centerY + sin(ang) * ry
                val depthScale = 0.82f + 0.26f * ((sin(ang) + 1f) * 0.5f)
                drawFivePointStar(
                    canvas = canvas,
                    cx = sx,
                    cy = sy,
                    outerR = width * 0.048f * depthScale,
                    rotRad = ang * 0.6f,
                    alpha = aInt
                )
            }
        }
    }

    /**
     * v9.0 3D Skins & Accessories Renderer!
     * Renders Cyber Visor, Royal Crown, Super Saiyan Aura, Space Helmet, or RGB Gamer Headset
     * directly in Purrsi's 3D perspective coordinate space.
     */
    fun draw3DAccessory(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        nowMs: Long,
        accessory: com.purrsi.data.PurrsiAccessory,
        facingLeft: Boolean = false
    ) {
        if (accessory == com.purrsi.data.PurrsiAccessory.NONE || width <= 4f || height <= 4f) return
        val cx = width * 0.50f
        val pulse = (sin(nowMs / 210.0).toFloat() + 1f) * 0.5f

        when (accessory) {
            com.purrsi.data.PurrsiAccessory.CYBER_VISOR -> {
                val vy = height * 0.335f
                val vw = width * 0.38f
                val vh = height * 0.088f
                fxPath.reset()
                fxPath.moveTo(cx - vw * 0.5f, vy - vh * 0.42f)
                fxPath.lineTo(cx + vw * 0.5f, vy - vh * 0.42f)
                fxPath.lineTo(cx + vw * 0.44f, vy + vh * 0.48f)
                fxPath.lineTo(cx + vw * 0.07f, vy + vh * 0.26f)
                fxPath.lineTo(cx - vw * 0.07f, vy + vh * 0.26f)
                fxPath.lineTo(cx - vw * 0.44f, vy + vh * 0.48f)
                fxPath.close()

                fxFillPaint.shader = LinearGradient(
                    cx - vw * 0.5f, vy, cx + vw * 0.5f, vy,
                    intArrayOf(0xE600F5FF.toInt(), 0xE69850C2.toInt(), 0xE6FF2E93.toInt()),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(fxPath, fxFillPaint)
                fxFillPaint.shader = null

                fxStrokePaint.color = 0xFF7DF9FF.toInt()
                fxStrokePaint.strokeWidth = (width * 0.016f).coerceAtLeast(1.8f)
                canvas.drawPath(fxPath, fxStrokePaint)
            }

            com.purrsi.data.PurrsiAccessory.ROYAL_CROWN -> {
                val baseY = height * 0.185f
                val cw = width * 0.24f
                val ch = height * 0.105f
                fxPath.reset()
                fxPath.moveTo(cx - cw * 0.5f, baseY)
                fxPath.lineTo(cx - cw * 0.56f, baseY - ch * 0.85f)
                fxPath.lineTo(cx - cw * 0.22f, baseY - ch * 0.38f)
                fxPath.lineTo(cx, baseY - ch)
                fxPath.lineTo(cx + cw * 0.22f, baseY - ch * 0.38f)
                fxPath.lineTo(cx + cw * 0.56f, baseY - ch * 0.85f)
                fxPath.lineTo(cx + cw * 0.5f, baseY)
                fxPath.close()

                fxFillPaint.shader = LinearGradient(
                    cx, baseY - ch, cx, baseY,
                    intArrayOf(0xFFFFE566.toInt(), 0xFFF59E0B.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(fxPath, fxFillPaint)
                fxFillPaint.shader = null

                fxStrokePaint.color = 0xFF78350F.toInt()
                fxStrokePaint.strokeWidth = 2f
                canvas.drawPath(fxPath, fxStrokePaint)

                // Ruby & Teal Crown Jewels
                fxFillPaint.color = 0xFFEF4444.toInt()
                canvas.drawCircle(cx, baseY - ch * 0.30f, width * 0.018f, fxFillPaint)
                fxFillPaint.color = 0xFF10B981.toInt()
                canvas.drawCircle(cx - cw * 0.27f, baseY - ch * 0.24f, width * 0.013f, fxFillPaint)
                canvas.drawCircle(cx + cw * 0.27f, baseY - ch * 0.24f, width * 0.013f, fxFillPaint)
            }

            com.purrsi.data.PurrsiAccessory.SUPER_AURA -> {
                val auraR = width * (0.41f + pulse * 0.04f)
                val cy = height * 0.52f
                fxStrokePaint.color = (((140 + (pulse * 85).toInt()).coerceIn(0, 255)) shl 24) or 0xFACC15
                fxStrokePaint.strokeWidth = (width * 0.024f).coerceAtLeast(2.2f)
                canvas.drawOval(cx - auraR * 0.86f, cy - auraR, cx + auraR * 0.86f, cy + auraR * 0.85f, fxStrokePaint)

                // 5 rising golden plasma sparks around Purrsi
                for (i in 0 until 5) {
                    val phase = ((nowMs / 650.0 + i * 0.21) % 1.0).toFloat()
                    val sx = cx + sin((i * 1.7 + nowMs / 240.0)).toFloat() * width * 0.32f
                    val sy = height * (0.82f - phase * 0.66f)
                    val a = ((1f - phase) * 235f).toInt().coerceIn(20, 240)
                    drawComicBurstStar(canvas, sx, sy, width * 0.028f, spikes = 4, rotRad = phase * 3f, alpha = a)
                }
            }

            com.purrsi.data.PurrsiAccessory.SPACE_HELMET -> {
                val hCy = height * 0.33f
                val hr = width * 0.30f
                fxFillPaint.color = 0x267DD3FC
                canvas.drawCircle(cx, hCy, hr, fxFillPaint)
                fxStrokePaint.color = 0xCCBAE6FD.toInt()
                fxStrokePaint.strokeWidth = (width * 0.020f).coerceAtLeast(2f)
                canvas.drawCircle(cx, hCy, hr, fxStrokePaint)
                // Specular glass highlight arc
                fxStrokePaint.color = 0xBBFFFFFF.toInt()
                fxStrokePaint.strokeWidth = (width * 0.014f).coerceAtLeast(1.5f)
                canvas.drawArc(
                    cx - hr * 0.76f, hCy - hr * 0.76f, cx + hr * 0.76f, hCy + hr * 0.76f,
                    205f, 55f, false, fxStrokePaint
                )
            }

            com.purrsi.data.PurrsiAccessory.DEV_HEADSET -> {
                val bandCy = height * 0.30f
                val bandRx = width * 0.255f
                val bandRy = height * 0.175f
                fxStrokePaint.color = 0xFFB469E6.toInt()
                fxStrokePaint.strokeWidth = (width * 0.028f).coerceAtLeast(2.6f)
                canvas.drawArc(
                    cx - bandRx, bandCy - bandRy, cx + bandRx, bandCy + bandRy,
                    188f, 164f, false, fxStrokePaint
                )
                // Left & Right RGB Ear Cups
                val cupW = width * 0.065f
                val cupH = height * 0.115f
                fxFillPaint.color = 0xFF1E1B2E.toInt()
                canvas.drawOval(cx - bandRx - cupW * 0.5f, bandCy - cupH * 0.3f, cx - bandRx + cupW * 0.5f, bandCy + cupH * 0.7f, fxFillPaint)
                canvas.drawOval(cx + bandRx - cupW * 0.5f, bandCy - cupH * 0.3f, cx + bandRx + cupW * 0.5f, bandCy + cupH * 0.7f, fxFillPaint)
                fxStrokePaint.color = if (pulse > 0.5f) 0xFF2DD4BF.toInt() else 0xFFCF8BFF.toInt()
                fxStrokePaint.strokeWidth = 2.2f
                canvas.drawOval(cx - bandRx - cupW * 0.5f, bandCy - cupH * 0.3f, cx - bandRx + cupW * 0.5f, bandCy + cupH * 0.7f, fxStrokePaint)
                canvas.drawOval(cx + bandRx - cupW * 0.5f, bandCy - cupH * 0.3f, cx + bandRx + cupW * 0.5f, bandCy + cupH * 0.7f, fxStrokePaint)
            }

            // v1.8.0 shop items. Drawn from primitives so they cost no assets and still move:
            // the scarf flutters, the bow bobs, the collar's crescent shimmers.
            com.purrsi.data.PurrsiAccessory.STAR_SCARF -> {
                val ny = height * 0.50f
                val w = width * 0.34f
                fxFillPaint.color = 0xFF2DD4BF.toInt()
                fxPath.reset()
                fxPath.moveTo(cx - w, ny)
                fxPath.quadTo(cx, ny + height * 0.03f, cx + w, ny)
                fxPath.lineTo(cx + w * 0.86f, ny + height * 0.055f)
                fxPath.quadTo(cx, ny + height * 0.09f, cx - w * 0.86f, ny + height * 0.055f)
                fxPath.close()
                canvas.drawPath(fxPath, fxFillPaint)
                // the loose end, waving with sin()
                val wave = sin(nowMs / 280.0).toFloat()
                fxPath.reset()
                fxPath.moveTo(cx + w * 0.8f, ny + height * 0.02f)
                fxPath.quadTo(
                    cx + w * 1.25f + wave * width * 0.03f, ny + height * 0.10f,
                    cx + w * 1.5f + wave * width * 0.05f, ny - height * 0.02f
                )
                fxPath.lineTo(cx + w * 1.42f, ny + height * 0.03f)
                fxPath.quadTo(cx + w * 1.2f, ny + height * 0.10f, cx + w * 0.86f, ny + height * 0.05f)
                fxPath.close()
                canvas.drawPath(fxPath, fxFillPaint)
                // two small stars on the band
                drawFivePointStar(canvas, cx - w * 0.4f, ny + height * 0.028f, width * 0.022f, 0f, 235)
                drawFivePointStar(canvas, cx + w * 0.36f, ny + height * 0.03f, width * 0.018f, 0.4f, 210)
            }

            com.purrsi.data.PurrsiAccessory.MINT_BOW -> {
                val by = height * 0.245f
                val bob = sin(nowMs / 340.0).toFloat() * height * 0.008f
                val bw = width * 0.10f
                fxFillPaint.color = 0xFF6EE7B7.toInt()
                fxPath.reset()
                fxPath.moveTo(cx, by + bob)
                fxPath.lineTo(cx - bw, by - bw * 0.62f + bob)
                fxPath.quadTo(cx - bw * 1.18f, by + bob, cx - bw, by + bw * 0.62f + bob)
                fxPath.close()
                canvas.drawPath(fxPath, fxFillPaint)
                fxPath.reset()
                fxPath.moveTo(cx, by + bob)
                fxPath.lineTo(cx + bw, by - bw * 0.62f + bob)
                fxPath.quadTo(cx + bw * 1.18f, by + bob, cx + bw, by + bw * 0.62f + bob)
                fxPath.close()
                canvas.drawPath(fxPath, fxFillPaint)
                fxFillPaint.color = 0xFF34D399.toInt()
                canvas.drawCircle(cx, by + bob, width * 0.026f, fxFillPaint)
            }

            com.purrsi.data.PurrsiAccessory.MOON_COLLAR -> {
                val cy2 = height * 0.545f
                fxStrokePaint.color = 0xFFFDE68A.toInt()
                fxStrokePaint.strokeWidth = (width * 0.018f).coerceAtLeast(2f)
                canvas.drawOval(cx - width * 0.20f, cy2 - height * 0.028f, cx + width * 0.20f, cy2 + height * 0.028f, fxStrokePaint)
                // crescent pendant, slowly shimmering
                val glow = (150 + (pulse * 105).toInt()).coerceIn(90, 255)
                fxFillPaint.color = (glow shl 24) or 0xFDE68A
                canvas.drawCircle(cx, cy2 + height * 0.045f, width * 0.035f, fxFillPaint)
                fxFillPaint.color = 0x00000000
                fxStrokePaint.color = 0xFF1A1A20.toInt()
                fxStrokePaint.strokeWidth = (width * 0.012f).coerceAtLeast(1.5f)
                canvas.drawCircle(cx + width * 0.014f, cy2 + height * 0.038f, width * 0.031f, fxStrokePaint)
            }

            com.purrsi.data.PurrsiAccessory.NONE -> {}
        }
    }

    private fun drawComicBurstStar(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        outerR: Float,
        spikes: Int,
        rotRad: Float,
        alpha: Int
    ) {
        fxPath.reset()
        val total = spikes * 2
        for (i in 0 until total) {
            val r = if (i % 2 == 1) outerR * 0.46f else outerR
            val a = rotRad + i * PI.toFloat() / spikes
            val px = cx + cos(a) * r
            val py = cy + sin(a) * r
            if (i == 0) fxPath.moveTo(px, py) else fxPath.lineTo(px, py)
        }
        fxPath.close()
        fxFillPaint.color = (alpha shl 24) or 0xFFD84D
        canvas.drawPath(fxPath, fxFillPaint)
        fxStrokePaint.color = (alpha shl 24) or 0x111111
        fxStrokePaint.strokeWidth = 1.8f
        canvas.drawPath(fxPath, fxStrokePaint)
    }

    private fun drawFivePointStar(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        outerR: Float,
        rotRad: Float,
        alpha: Int
    ) {
        fxPath.reset()
        for (i in 0 until 10) {
            val r = if (i % 2 == 1) outerR * 0.46f else outerR
            val a = rotRad + i * PI.toFloat() / 5f - (PI.toFloat() / 2f)
            val px = cx + cos(a) * r
            val py = cy + sin(a) * r
            if (i == 0) fxPath.moveTo(px, py) else fxPath.lineTo(px, py)
        }
        fxPath.close()
        fxFillPaint.color = (alpha shl 24) or 0xFFD84D
        canvas.drawPath(fxPath, fxFillPaint)
        fxStrokePaint.color = (alpha shl 24) or 0x111111
        fxStrokePaint.strokeWidth = 1.8f
        canvas.drawPath(fxPath, fxStrokePaint)
    }
}
