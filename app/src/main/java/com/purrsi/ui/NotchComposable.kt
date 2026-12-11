package com.purrsi.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.roundToInt
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.live.LiveState
import com.purrsi.physics.SoftBodySnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

// Official Purrsi PC Palette
// v13.7: these tokens follow the active skin (snapshot state → reading them in composition recomposes on change)
val DexBgBlack: Color get() = com.purrsi.ui.skin.DexSkinState.palette.bg
val DexSurface: Color get() = com.purrsi.ui.skin.DexSkinState.palette.surface
val DexCard: Color get() = com.purrsi.ui.skin.DexSkinState.palette.card
val DexBorder: Color get() = com.purrsi.ui.skin.DexSkinState.palette.border
val DexGridLine: Color get() = com.purrsi.ui.skin.DexSkinState.palette.grid
val DexPurple: Color get() = com.purrsi.ui.skin.DexSkinState.palette.primary
val DexPurpleBright: Color get() = com.purrsi.ui.skin.DexSkinState.palette.primaryBright
val DexPurpleGlow: Color get() = com.purrsi.ui.skin.DexSkinState.palette.primaryGlow
val DexTealDot: Color get() = com.purrsi.ui.skin.DexSkinState.palette.accent
val DexTextPrimary: Color get() = com.purrsi.ui.skin.DexSkinState.palette.text
val DexTextMuted: Color get() = com.purrsi.ui.skin.DexSkinState.palette.muted

/** v13.7: a legacy hard-coded dark surface. CLASSIC keeps the exact original colour; other skins use their card colour. */
fun dexSurf(classic: Color): Color =
    if (com.purrsi.ui.skin.DexSkinState.skin == com.purrsi.ui.skin.DexSkin.CLASSIC) classic else DexCard

/** v13.7: legacy hard-coded white ink. CLASSIC keeps pure white; other skins use their text colour (dark on light skins). */
fun dexInk(): Color =
    if (com.purrsi.ui.skin.DexSkinState.skin == com.purrsi.ui.skin.DexSkin.CLASSIC) Color.White else DexTextPrimary

private val StaticArrowCells = setOf(
    5 to 1, 5 to 2, 5 to 3, 5 to 4, 5 to 5, 5 to 6, 5 to 7, 5 to 9, 5 to 8,
    2 to 6, 3 to 6, 3 to 7, 4 to 6, 4 to 7, 4 to 8,
    6 to 6, 6 to 7, 6 to 8, 7 to 6, 7 to 7, 8 to 6,
    3 to 1, 4 to 1, 4 to 2, 6 to 1, 6 to 2, 7 to 1
)

/** Lowest opaque row of any pet atlas frame (166 / 192 px) mapped through the 5.5 % canvas inset of drawAtlasFrame. */
private const val FEET_FRACTION = 0.055f + (166f / 192f) * 0.89f

/**
 * Official Pixel Purrsi Logo Mark
 */
@Composable
fun PixelPurrsiMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tintWhite: Color = Color.White,
    tongueColor: Color = DexPurpleBright
) {
    Canvas(modifier = modifier.size(width = size * 1.17f, height = size)) {
        val cw = this.size.width / 7f
        val ch = this.size.height / 6f

        fun block(col: Int, row: Int, wCols: Int = 1, color: Color = tintWhite) {
            drawRect(
                color = color,
                topLeft = Offset(col * cw, row * ch),
                size = Size(cw * wCols + 0.5f, ch + 0.5f)
            )
        }

        block(1, 0)
        block(0, 1)
        block(2, 1)

        block(5, 0)
        block(4, 1)
        block(6, 1)

        block(1, 4)
        block(2, 4, wCols = 3)
        block(5, 4)
        block(2, 5, wCols = 3)
        block(3, 5, wCols = 1, color = tongueColor)
    }
}

/**
 * Flagship Obsidian & State-Reactive Aurora Backdrop (v11.0).
 * Combines deep obsidian canvas, precision architectural grid, and subtle radial aurora light pools.
 */
@Composable
fun PurrsiGridBackground(
    modifier: Modifier = Modifier,
    cellSizeDp: Dp = 46.dp,
    liveState: LiveState = LiveState.IDLE,
    isFocusActive: Boolean = false
) {
    val topGlowColor = when {
        liveState == LiveState.ERROR -> Color(0xFFEF4444).copy(alpha = 0.13f)
        liveState == LiveState.LISTENING -> Color(0xFF10B981).copy(alpha = 0.15f)
        liveState == LiveState.SPEAKING -> Color(0xFFA855F7).copy(alpha = 0.18f)
        isFocusActive -> Color(0xFFF59E0B).copy(alpha = 0.13f)
        else -> Color(0xFF8B5CF6).copy(alpha = 0.12f)
    }

    // v13.4 perf: the aurora is now STATIC. The v13.3 drifting version forced a full-screen redraw
    // (grid + 4 radial gradients) on every frame; emulator A/B showed 2x slow frames at idle.
    val glow by androidx.compose.animation.animateColorAsState(topGlowColor, tween(700), label = "auroraGlow")

    Canvas(modifier = modifier.fillMaxSize().background(Color(0xFF0A0A0F))) {
        val a = 0.7f
        // Two soft colour pools behind everything
        val c1 = Offset(size.width * (0.25f + 0.10f * kotlin.math.cos(a)), size.height * (0.18f + 0.05f * kotlin.math.sin(a)))
        val c2 = Offset(size.width * (0.78f + 0.08f * kotlin.math.sin(a * 1.3f)), size.height * (0.46f + 0.06f * kotlin.math.cos(a)))
        val r1 = size.width * 0.75f
        val r2 = size.width * 0.70f
        drawCircle(
            brush = Brush.radialGradient(listOf(Color(0xFF7C3AED).copy(alpha = 0.16f), Color.Transparent), center = c1, radius = r1),
            radius = r1, center = c1
        )
        drawCircle(
            brush = Brush.radialGradient(listOf(Color(0xFF14B8A6).copy(alpha = 0.085f), Color.Transparent), center = c2, radius = r2),
            radius = r2, center = c2
        )
        val step = cellSizeDp.toPx()
        var x = step * 0.5f
        while (x < size.width) {
            drawLine(
                color = Color(0xFF14141C),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f
            )
            x += step
        }
        var y = step * 0.5f
        while (y < size.height) {
            drawLine(
                color = Color(0xFF14141C),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
            y += step
        }

        // Upper-stage radial aurora pool (state-reactive colour, smoothly animated)
        val topRadius = size.width * 0.85f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glow, Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 0.30f),
                radius = topRadius
            ),
            radius = topRadius,
            center = Offset(size.width * 0.5f, size.height * 0.30f)
        )

        // Subtle lower-dock ambient violet reflection
        val bottomRadius = size.width * 0.65f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF6D28D9).copy(alpha = 0.08f), Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 0.94f),
                radius = bottomRadius
            ),
            radius = bottomRadius,
            center = Offset(size.width * 0.5f, size.height * 0.94f)
        )
    }
}

/**
 * Grounded 3D Stage Halo & Orbital Pedestal behind Purrsi on the Home Companion Stage.
 */
@Composable
fun PurrsiStagePedestalHalo(
    liveState: LiveState,
    isFocusActive: Boolean,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 186.dp
) {
    val accent = when {
        liveState == LiveState.ERROR -> Color(0xFFEF4444)
        liveState == LiveState.LISTENING -> DexTealDot
        liveState == LiveState.SPEAKING -> DexPurpleGlow
        isFocusActive -> Color(0xFFF59E0B)
        else -> DexPurpleBright
    }

    // v13.3 UI: rotating conic energy ring — faster & brighter while listening / speaking (draw-phase only)
    val active = liveState == LiveState.LISTENING || liveState == LiveState.SPEAKING || liveState == LiveState.THINKING
    val ringAlpha by animateFloatAsState(if (active) 0.95f else 0.38f, tween(500), label = "ringAlpha")
    // v13.4 perf: the ring only spins while a voice session is active; at idle it is a static ring,
    // so the home screen renders zero frames when nothing is happening.
    val angle = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            while (isActive) {
                angle.animateTo(
                    angle.value + 360f,
                    androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)
                )
                if (angle.value > 36_000f) angle.snapTo(angle.value % 360f)
            }
        }
    }

    Canvas(modifier = modifier.size(sizeDp)) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.52f
        val ringR = size.width * 0.42f
        rotate(angle.value, pivot = Offset(cx, cy)) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color.Transparent,
                        accent.copy(alpha = 0.10f * ringAlpha),
                        accent.copy(alpha = 0.85f * ringAlpha),
                        DexTealDot.copy(alpha = 0.55f * ringAlpha),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy)
                ),
                radius = ringR,
                center = Offset(cx, cy),
                style = Stroke(width = 2.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            )
        }
        // Soft backdrop halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(cx, cy),
                radius = size.width * 0.48f
            ),
            radius = size.width * 0.48f,
            center = Offset(cx, cy)
        )
        // Subtle outer orbital ring
        drawCircle(
            color = accent.copy(alpha = 0.16f),
            radius = size.width * 0.42f,
            center = Offset(cx, cy),
            style = Stroke(width = 1.2f)
        )
        // Grounded floor shadow & rim under Purrsi's feet
        val pedW = size.width * 0.54f
        val pedH = size.height * 0.13f
        val pedTop = size.height * 0.80f
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(cx, pedTop + pedH * 0.5f),
                radius = pedW * 0.6f
            ),
            topLeft = Offset(cx - pedW * 0.5f, pedTop),
            size = Size(pedW, pedH)
        )
    }
}

/**
 * Featherlight 1:1 PC Purrsi 11x11 Purple Dot-Matrix Co-Pilot Visualizer.
 */
@Composable
fun PurrsiDotMatrixVisualizer(
    liveState: LiveState,
    amplitude: Float,
    modifier: Modifier = Modifier,
    matrixSize: Dp = 216.dp
) {
    val isVoiceAnimating = liveState == LiveState.CONNECTING ||
            liveState == LiveState.LISTENING ||
            liveState == LiveState.THINKING ||
            liveState == LiveState.SPEAKING

    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isVoiceAnimating) {
        if (!isVoiceAnimating) {
            phase = 0f
            return@LaunchedEffect
        }
        var startNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                val elapsedSec = (frameNanos - startNanos) / 1_000_000_000f
                phase = ((elapsedSec / 2.4f) % 1f) * (2f * PI).toFloat()
            }
        }
    }

    val smoothAmp by animateFloatAsState(
        targetValue = if (isVoiceAnimating) amplitude.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f),
        label = "smoothAmp"
    )

    Canvas(modifier = modifier.size(matrixSize)) {
        val n = 11
        val gap = size.width / n
        val baseR = gap * 0.21f
        val cxMid = (n - 1) / 2f
        val cyMid = (n - 1) / 2f

        for (row in 0 until n) {
            for (col in 0 until n) {
                val cx = col * gap + gap / 2f
                val cy = row * gap + gap / 2f
                val dist = sqrt((col - cxMid) * (col - cxMid) + (row - cyMid) * (row - cyMid))

                val intensity: Float = when (liveState) {
                    LiveState.SPEAKING -> {
                        val wave = (sin(dist * 1.35f - phase * 3.2f) + 1f) * 0.5f
                        val barBoost = if (abs(row - cyMid) <= 1.5f + smoothAmp * 4.2f) 0.55f + smoothAmp * 0.45f else 0.1f
                        (wave * 0.65f + barBoost * 0.7f).coerceIn(0f, 1f)
                    }
                    LiveState.LISTENING -> {
                        val ringRadius = 1.6f + smoothAmp * 3.8f + sin(phase * 2f) * 0.45f
                        val ring = (1f - abs(dist - ringRadius) * 0.72f).coerceIn(0f, 1f)
                        val core = if (dist < 1.5f) 0.65f + smoothAmp * 0.35f else 0f
                        maxOf(ring, core)
                    }
                    LiveState.CONNECTING, LiveState.THINKING -> {
                        val angle = kotlin.math.atan2(row - cyMid, col - cxMid)
                        val spinner = (sin(angle * 2f - phase * 3f) + 1f) * 0.5f
                        if (dist in 1.8f..4.2f) spinner else 0.08f
                    }
                    LiveState.ERROR -> {
                        val onDiag = abs(row - col) <= 1 || abs((row + col) - (n - 1)) <= 1
                        if (onDiag && row in 2..8 && col in 2..8) 0.85f else 0.05f
                    }
                    LiveState.IDLE -> {
                        if ((row to col) in StaticArrowCells) {
                            (0.88f - dist * 0.04f).coerceIn(0.62f, 0.94f)
                        } else {
                            0.0f
                        }
                    }
                }

                if (intensity > 0.12f) {
                    val activeColor = if (liveState == LiveState.ERROR) {
                        Color(0xFFEF4444)
                    } else {
                        Color(
                            red = 0.58f + 0.23f * intensity,
                            green = 0.30f + 0.24f * intensity,
                            blue = 0.76f * 1f + 0.24f * intensity,
                            alpha = (0.35f + 0.65f * intensity).coerceIn(0f, 1f)
                        )
                    }
                    if (intensity > 0.58f) {
                        drawCircle(
                            color = activeColor.copy(alpha = 0.20f * intensity),
                            radius = baseR * (1.75f + intensity * 0.45f),
                            center = Offset(cx, cy)
                        )
                    }
                    drawCircle(
                        color = activeColor,
                        radius = baseR * (0.95f + 0.30f * intensity),
                        center = Offset(cx, cy)
                    )
                } else {
                    drawCircle(
                        color = Color(0xFF2A2A32),
                        radius = baseR * 0.88f,
                        center = Offset(cx, cy)
                    )
                }
            }
        }
    }
}

/**
 * Volumetric 3D Living Purrsi Engine (v8.0):
 * - Renders 26 authentic 3D WebP sprite-sheet atlases via Purrsi3DAtlasEngine
 * - Directional horizontal mirroring for left-facing tricks & wooden pointer stick
 * - 8-Spring Soft-Body Belly Mesh Deformation (drawBitmapMesh)
 * - 3D Gyroscope Perspective Tilt + Orbiting Golden KO Dizzy Stars
 */
@Composable
fun RealPurrsiSprite(
    pose: PurrsiPose,
    liveState: LiveState,
    amplitude: Float,
    isLoadingChat: Boolean,
    sizeDp: Dp,
    facingLeft: Boolean = false,
    walkStepPhase: Int = 0,
    laserDotNormX: Float? = null,
    softBody: SoftBodySnapshot? = null,
    showPointerStick: Boolean = false,
    accessory: PurrsiAccessory = PurrsiAccessory.NONE,
    beatSyncActive: Boolean = false,
    gaitFps: Int = 0,
    modifier: Modifier = Modifier,
    /** v14.3.5: in-app sprites stand perfectly still while the screen is untouched (DexSkinState.calm). Not the pet. */
    freezeWhenCalm: Boolean = false
) {
    val context = LocalContext.current
    val freezeNow by rememberUpdatedState(freezeWhenCalm)
    fun frozen() = freezeNow && com.purrsi.ui.skin.DexSkinState.calm

    var sustainPhase by remember(pose) { mutableStateOf(false) }
    var frameStep by remember(pose, liveState, isLoadingChat) { mutableIntStateOf(0) }
    // v1.8.0 — the living pet drives the idle clips. Before this, the mind picked a behaviour
    // (yawn / play / nap / groom / wander) but the sprite could not play it: the atlas ignored the
    // act, so the cat looked frozen no matter what the state machine did. Now the act comes from
    // DexPetMind and the engine maps it to a real clip.
    val petSnap = if (freezeWhenCalm) com.purrsi.feature.pet.DexPetMind.state.collectAsState().value else null
    var idleMicroAct by remember(pose, liveState, isLoadingChat, petSnap?.act) {
        val mapped = when (petSnap?.act) {
            com.purrsi.feature.pet.PetAct.YAWN -> IdleMicroAct.YAWN
            com.purrsi.feature.pet.PetAct.HOP -> IdleMicroAct.HOP
            com.purrsi.feature.pet.PetAct.NAP -> IdleMicroAct.NAP
            com.purrsi.feature.pet.PetAct.GROOM -> IdleMicroAct.GROOM
            com.purrsi.feature.pet.PetAct.WANDER -> IdleMicroAct.WANDER
            else -> IdleMicroAct.CALM_STAND
        }
        if (mapped != IdleMicroAct.CALM_STAND) mapped else IdleMicroAct.CALM_STAND
    }
    var lastPerformedMicroAct by remember { mutableStateOf(IdleMicroAct.PAW_SHIFT) }
    var breathPhaseRad by remember { mutableFloatStateOf(0f) }

    val isPureIdle = pose == PurrsiPose.IDLE && liveState == LiveState.IDLE && !isLoadingChat
    // v14.2.9 idle saver: when nothing has happened for 2 minutes, the resting animations run at a few frames a second
    val calmSinceMs = remember(pose, liveState, isLoadingChat) { android.os.SystemClock.uptimeMillis() }
    val restingPose = liveState == LiveState.IDLE && !isLoadingChat && DexIdleSaver.isResting(pose)
    val restingNow by rememberUpdatedState(restingPose)
    val calmSinceNow by rememberUpdatedState(calmSinceMs)

    // Continuous lightweight organic breathing & weight-shift (zero object allocations)
    LaunchedEffect(isPureIdle, pose) {
        if (isPureIdle || pose == PurrsiPose.SIT || pose == PurrsiPose.SLEEP) {
            while (isActive) {
                // v13.5 perf: 12.5 Hz instead of ~21 Hz — same breathing speed, ~40% fewer idle redraws
                // v14.2.9: 5 Hz after 2 calm minutes (same breathing speed, bigger steps)
                // v14.3.5: an untouched screen (skin idle calm, 45 s) slows the breathing too
                if (frozen()) { delay(400); continue } // v14.3.5: untouched screen → no redraws at all
                val calmFor = android.os.SystemClock.uptimeMillis() - calmSinceNow
                val tick = DexIdleSaver.frameDelayMs(80L, restingNow, calmFor)
                delay(tick)
                breathPhaseRad = (breathPhaseRad + 0.183f * tick / 80f) % (2f * PI.toFloat())
            }
        } else {
            breathPhaseRad = 0f
        }
    }

    // Natural non-repeating micro-habits while standing idle (never loops wristwatch!)
    LaunchedEffect(isPureIdle) {
        if (!isPureIdle) {
            idleMicroAct = IdleMicroAct.CALM_STAND
            return@LaunchedEffect
        }
        idleMicroAct = IdleMicroAct.CALM_STAND
        while (isActive) {
            val restMs = kotlin.random.Random.nextLong(9200L, 15200L)
            delay(restMs)
            if (!isActive) break
            if (frozen()) continue
            // When the mind is driving, the sprite keeps its act; it only self-picks when the mind is quiet.
            if (petSnap?.act != null && petSnap.act != com.purrsi.feature.pet.PetAct.WATCH &&
                petSnap.act != com.purrsi.feature.pet.PetAct.LOOK_AROUND &&
                petSnap.act != com.purrsi.feature.pet.PetAct.ALERT
            ) { delay(600); continue }
            val nextAct = Purrsi3DAtlasEngine.pickNextIdleMicroAct(lastPerformedMicroAct)
            lastPerformedMicroAct = nextAct
            idleMicroAct = nextAct
            delay(nextAct.durationMs)
            idleMicroAct = IdleMicroAct.CALM_STAND
        }
    }

    val clipSpec = remember(pose, liveState, isLoadingChat, facingLeft, sustainPhase, idleMicroAct, gaitFps, petSnap?.act) {
        // v1.8.0: a real autonomous act (nap / yawn / hop / groom / play / wander) takes the whole
        // sprite. It is only allowed while Purrsi is otherwise idle, so it can never interrupt a turn.
        val mindAct = petSnap?.act
        if (mindAct != null && pose == PurrsiPose.IDLE && liveState == LiveState.IDLE && !isLoadingChat) {
            return@remember Purrsi3DAtlasEngine.specForAct(mindAct, facingLeft)
        }
        val base = Purrsi3DAtlasEngine.specForPose(
            pose = pose,
            liveState = liveState,
            isLoadingChat = isLoadingChat,
            facingLeft = facingLeft,
            sustainPhase = sustainPhase,
            idleMicroAct = idleMicroAct
        )
        // v13.6: gait cadence follows the real ground speed so paws never "skate" or run in place
        val isGait = pose == PurrsiPose.WALK || pose == PurrsiPose.LASER || pose == PurrsiPose.CLIMB
        if (isGait && gaitFps > 0) base.copy(fps = gaitFps) else base
    }
    val latestSpec by rememberUpdatedState(clipSpec)

    LaunchedEffect(pose, liveState, isLoadingChat, sustainPhase, idleMicroAct) {
        frameStep = 0
        val totalSpan = (clipSpec.toFrame - clipSpec.fromFrame + 1).coerceAtLeast(1)
        if (totalSpan <= 1) return@LaunchedEffect
        while (isActive) {
            // read the fps every frame: a sprint speeds the stride up without restarting the cycle
            delay(DexIdleSaver.frameDelayMs((1000L / latestSpec.fps.coerceIn(2, 30)).coerceAtLeast(33L), restingNow,
                android.os.SystemClock.uptimeMillis() - calmSinceNow))
            if (frozen() && restingNow) continue
            frameStep = (frameStep + 1) and 0x7FFF
            if (!sustainPhase && frameStep >= totalSpan && (
                    pose == PurrsiPose.SIT ||
                        pose == PurrsiPose.SLEEP ||
                        pose == PurrsiPose.LAPTOP ||
                        pose == PurrsiPose.PHONE ||
                        pose == PurrsiPose.CLIPBOARD
                    )
            ) {
                sustainPhase = true
                break
            }
            if (clipSpec.mode == ClipPlayMode.ONCE && frameStep >= totalSpan + 2) {
                break
            }
        }
    }

    val flipRotation = remember { Animatable(0f) }
    LaunchedEffect(pose) {
        if (pose == PurrsiPose.BACKFLIP) {
            flipRotation.snapTo(0f)
            flipRotation.animateTo(
                targetValue = if (facingLeft) -360f else 360f,
                animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing)
            )
        } else if (flipRotation.value != 0f) {
            flipRotation.snapTo(0f)
        }
    }

    val showPortalRing = pose == PurrsiPose.PORTAL_OUT || pose == PurrsiPose.PORTAL_IN || pose == PurrsiPose.LANDING
    val portalRotation = remember { Animatable(0f) }
    LaunchedEffect(showPortalRing, pose) {
        if (showPortalRing) {
            portalRotation.snapTo(0f)
            portalRotation.animateTo(
                targetValue = 360f,
                animationSpec = tween(durationMillis = 880, easing = LinearEasing)
            )
        } else if (portalRotation.value != 0f) {
            portalRotation.snapTo(0f)
        }
    }

    // v13.6: wall-climb = body turns 90° onto the wall (feet on the wall, head up) instead of walking sideways
    val climbRotation by animateFloatAsState(
        targetValue = if (pose == PurrsiPose.CLIMB) (if (facingLeft) 90f else -90f) else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
        label = "climbRot"
    )
    // v13.6: lean into the walk direction (eased, so starting/stopping looks natural)
    val isGaitPose = pose == PurrsiPose.WALK || pose == PurrsiPose.LASER
    val leanDeg by animateFloatAsState(
        targetValue = when {
            !isGaitPose -> 0f
            facingLeft -> if (pose == PurrsiPose.LASER) -6f else -3f
            else -> if (pose == PurrsiPose.LASER) 6f else 3f
        },
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 260f),
        label = "lean"
    )
    // v13.6: squash-and-stretch "pop" on every pose change — masks sprite-sheet swaps and feels alive
    val posePop = remember { Animatable(1f) }
    LaunchedEffect(pose) {
        if (pose != PurrsiPose.WALK && pose != PurrsiPose.CLIMB && pose != PurrsiPose.LASER) {
            posePop.snapTo(0.90f)
            posePop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 520f))
        } else if (posePop.value != 1f) {
            posePop.snapTo(1f)
        }
    }

    val jumpTargetDp = when (pose) {
        PurrsiPose.SIU -> -12f
        PurrsiPose.BACKFLIP -> -22f
        else -> 0f
    }
    val jumpY by animateFloatAsState(
        targetValue = jumpTargetDp,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 430f),
        label = "jumpY3D"
    )

    val isVoiceActive = liveState == LiveState.LISTENING || liveState == LiveState.SPEAKING
    val activeFrame = if (liveState == LiveState.SPEAKING) {
        val amp = amplitude.coerceIn(0f, 1f)
        when {
            amp > 0.36f -> 4 + (frameStep % 3) // Open-mouth lively speaking frames 4..6
            amp > 0.14f -> 1 + (frameStep % 3) // Natural paw gesture frames 1..3
            else -> clipSpec.frameAtStep(frameStep)
        }
    } else {
        clipSpec.frameAtStep(frameStep)
    }
    val sb = softBody ?: SoftBodySnapshot()

    Box(
        modifier = modifier.requiredSize(sizeDp),
        contentAlignment = Alignment.Center
    ) {
        // 1. Ground Volumetric Contact Shadow + Aura Rings + Laser Dot
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val cx = size.width / 2f + sb.txNorm * size.width * 0.4f
            val cy = size.height * 0.89f

            val liftFactor = (1f - (abs(jumpY) / 38f) + sb.liftNorm).coerceIn(0.48f, 1.15f)
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.42f * liftFactor),
                        Color.Black.copy(alpha = 0.12f * liftFactor),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = size.width * 0.32f * liftFactor
                ),
                topLeft = Offset(cx - size.width * 0.30f * liftFactor, cy - size.height * 0.052f),
                size = Size(size.width * 0.60f * liftFactor, size.height * 0.104f)
            )

            if (pose == PurrsiPose.JUTSU) {
                drawOval(
                    color = Color(0xFF38BDF8).copy(alpha = 0.42f),
                    topLeft = Offset(cx - size.width * 0.34f, cy - size.height * 0.06f),
                    size = Size(size.width * 0.68f, size.height * 0.12f),
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }

                if (beatSyncActive) {
                    val beatPulse = 1f + 0.28f * ((sin(SystemClock.uptimeMillis() / 135.0).toFloat() + 1f) * 0.5f)
                    drawOval(
                        color = Color(0xFFEC4899).copy(alpha = 0.42f),
                        topLeft = Offset(cx - size.width * 0.34f * beatPulse, cy - size.height * 0.062f * beatPulse),
                        size = Size(size.width * 0.68f * beatPulse, size.height * 0.124f * beatPulse),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                if (isVoiceActive) {
                val pulse = 1f + amplitude.coerceIn(0f, 1f) * 0.34f
                val ringColor = if (liveState == LiveState.SPEAKING) DexPurpleGlow else DexTealDot
                drawOval(
                    color = ringColor.copy(alpha = 0.26f),
                    topLeft = Offset(cx - size.width * 0.33f * pulse, cy - size.height * 0.06f * pulse),
                    size = Size(size.width * 0.66f * pulse, size.height * 0.12f * pulse)
                )
                drawOval(
                    color = ringColor.copy(alpha = 0.85f),
                    topLeft = Offset(cx - size.width * 0.28f * pulse, cy - size.height * 0.05f * pulse),
                    size = Size(size.width * 0.56f * pulse, size.height * 0.10f * pulse),
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            if (showPortalRing) {
                rotate(portalRotation.value, pivot = Offset(cx, size.height * 0.52f)) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            listOf(
                                Color.Transparent,
                                DexPurple,
                                DexPurpleGlow,
                                Color(0xFF10B981),
                                Color.Transparent
                            ),
                            center = Offset(cx, size.height * 0.52f)
                        ),
                        radius = size.width * 0.41f,
                        center = Offset(cx, size.height * 0.52f),
                        style = Stroke(width = 4.dp.toPx())
                    )
                }
            }

            if (laserDotNormX != null || pose == PurrsiPose.LASER) {
                val normX = laserDotNormX ?: if ((frameStep / 3) % 2 == 0) 0.84f else 0.16f
                val lx = (size.width * normX).coerceIn(size.width * 0.10f, size.width * 0.90f)
                val ly = size.height * 0.88f
                drawCircle(Color(0xFFFF2E54).copy(alpha = 0.38f), radius = size.width * 0.08f, center = Offset(lx, ly))
                drawCircle(Color(0xFFFF1E42), radius = size.width * 0.04f, center = Offset(lx, ly))
                drawCircle(Color.White, radius = size.width * 0.015f, center = Offset(lx, ly))
            }
        }

        // 2. Volumetric 3D Sprite Atlas Frame + Soft-Body Mesh Warp + Organic Idle Breathing
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 14f * density
                    val breathWave = if (isPureIdle || pose == PurrsiPose.SIT || pose == PurrsiPose.SLEEP) {
                        sin(breathPhaseRad)
                    } else 0f
                    val idleBreathY = 1f + breathWave * 0.015f
                    val idleBreathX = 1f - breathWave * 0.008f
                    val idleSwayDeg = if (isPureIdle) sin(breathPhaseRad * 0.5f) * 0.85f else 0f

                    translationX = sb.txNorm * size.width
                    val strideBob = if (isGaitPose) {
                        com.purrsi.physics.DexMotionMath.strideBob(frameStep) * 2.2f * density
                    } else 0f
                    val speakBounce = when {
                        liveState == LiveState.SPEAKING -> 1f + amplitude.coerceIn(0f, 1f) * 0.042f
                        beatSyncActive -> 1f + 0.040f * abs(sin(SystemClock.uptimeMillis() / 150.0).toFloat())
                        else -> 1f
                    }
                    val pop = posePop.value
                    scaleX = sb.scaleX * sb.depthScale * idleBreathX * (2f - pop)
                    scaleY = sb.scaleY * sb.depthScale * speakBounce * idleBreathY * pop
                    // v1.0.1: the window clips anything below its bottom edge — a landing squash + pose pop + sink
                    // used to cut the feet off flat (seen on «شارژ کامل شد»). Feet sit at FEET_FRACTION of the canvas;
                    // scaled around the centre they reach 0.5 + (FEET_FRACTION - 0.5) * scaleY, so never move further down.
                    val wantY = jumpY.dp.toPx() + sb.liftNorm * size.height - (breathWave * 1.1f * density) - strideBob
                    val maxDownY = size.height * (0.985f - (0.5f + (FEET_FRACTION - 0.5f) * scaleY))
                    translationY = minOf(wantY, maxDownY)
                    rotationX = sb.gyroPitchDeg.coerceIn(-18f, 18f)
                    rotationY = sb.gyroRollDeg.coerceIn(-22f, 22f)
                    rotationZ = sb.rotDeg + flipRotation.value + idleSwayDeg + climbRotation + leanDeg
                }
        ) {
            drawIntoCanvas { c ->
                val nowMs = SystemClock.uptimeMillis()
                Purrsi3DAtlasEngine.drawAtlasFrame(
                    context = context,
                    canvas = c.nativeCanvas,
                    spec = clipSpec,
                    frameIndex = activeFrame,
                    canvasWidth = size.width,
                    canvasHeight = size.height,
                    softBody = softBody,
                    mirrorHorizontally = facingLeft
                )
                if (accessory != PurrsiAccessory.NONE) {
                    Purrsi3DAtlasEngine.draw3DAccessory(
                        canvas = c.nativeCanvas,
                        width = size.width,
                        height = size.height,
                        nowMs = nowMs,
                        accessory = accessory,
                        facingLeft = facingLeft
                    )
                }
                Purrsi3DAtlasEngine.drawPhysicsParticlesAndStars(
                    canvas = c.nativeCanvas,
                    width = size.width,
                    height = size.height,
                    nowMs = nowMs,
                    softBody = sb,
                    showPointerStick = showPointerStick || pose == PurrsiPose.POINTER,
                    facingLeft = facingLeft
                )
            }
        }
    }
}

/**
 * Compact PC-Purrsi Speech Bubble right above Purrsi's head (auto-detects Persian RTL!)
 */
@Composable
fun PurrsiSpeechBubble(
    text: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasPersian = remember(text) { text.any { it.code in 0x0600..0x06FF } }
    DexTheme(isFa = hasPersian, applyLayoutDirection = true) {
        Column(
            modifier = modifier.widthIn(min = 92.dp, max = 240.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color(0xF2141419))
                    .border(1.dp, DexPurple.copy(alpha = 0.74f), RoundedCornerShape(13.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = text,
                    color = DexTextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(
                        fontFamily = dexFontFamily(hasPersian),
                        textDirection = TextDirection.Content
                    ),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
            Canvas(modifier = Modifier.size(width = 12.dp, height = 6.dp)) {
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width / 2f, size.height)
                    close()
                }
                drawPath(path, color = DexPurple.copy(alpha = 0.74f))
            }
        }
    }
}

/**
 * Complete Floating 3D Screen Pet Overlay (v9.0 — Vazirmatn + 3D Skins + Beat-Sync + True-LTR Screen Physics!)
 */
@Composable
fun FloatingPurrsiPetOverlay(
    pose: PurrsiPose,
    liveState: LiveState,
    amplitude: () -> Float,
    isLoadingChat: Boolean,
    bubbleText: String?,
    showMiniMenu: Boolean,
    isEdgePeekedLeft: Boolean,
    isEdgePeekedRight: Boolean,
    facingLeft: Boolean,
    walkStepPhase: Int,
    laserDotNormX: Float?,
    petSizeDp: Dp,
    softBody: SoftBodySnapshot = SoftBodySnapshot(),
    showPointerStick: Boolean = false,
    accessory: PurrsiAccessory = PurrsiAccessory.NONE,
    beatSyncActive: Boolean = false,
    isFa: Boolean = true,
    onPokePetBody: (Float, Float) -> Unit = { _, _ -> },
    onTapPet: () -> Unit,
    onDoubleTapPet: () -> Unit,
    onLongPressPet: () -> Unit,
    onDragPet: (Float, Float) -> Unit,
    onDragEndWithVelocity: (Float, Float) -> Unit = { _, _ -> },
    onDragEnd: () -> Unit,
    onDismissBubble: () -> Unit,
    onToggleVoice: () -> Unit,
    onOpenCommandBar: () -> Unit,
    /** v14.0:  «صفحه‌ام را ببین» (null hides the button). */
    onLookAtScreen: (() -> Unit)? = null,
    onWalkNow: () -> Unit,
    onCycleTrick: () -> Unit,
    onDockToNotch: () -> Unit = {},
    onPortalExit: () -> Unit,
    gaitFps: Int = 0,
    warpScale: () -> Float = { 1f },
    /** Purrsi 1.1: body stretch (+ taller/thinner, − squashed) and a little body flick (degrees). */
    stretch: () -> Float = { 0f },
    wiggle: () -> Float = { 0f },
    bubbleBias: Float = 0f,
    bubbleBelow: Boolean = false,
    onSpriteAnchor: (Int, Int) -> Unit = { _, _ -> }
) {
    val hAlign = remember(bubbleBias) { androidx.compose.ui.BiasAlignment.Horizontal(bubbleBias) }
    val peekOffsetFraction by animateFloatAsState(
        targetValue = when {
            isEdgePeekedLeft -> -0.42f
            isEdgePeekedRight -> 0.42f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 380f),
        label = "peekOffset"
    )
    val peekTilt by animateFloatAsState(
        targetValue = when {
            isEdgePeekedLeft -> 16f
            isEdgePeekedRight -> -16f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 380f),
        label = "peekTilt"
    )

    var smoothVelX by remember { mutableFloatStateOf(0f) }
    var smoothVelY by remember { mutableFloatStateOf(0f) }
    var lastDragTimeMs by remember { mutableLongStateOf(0L) }

    DexTheme(isFa = isFa, applyLayoutDirection = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.wrapContentSize()
    ) {
        val bubbleVisible = !bubbleText.isNullOrBlank() && !isEdgePeekedLeft && !isEdgePeekedRight
        // v13.6: the bubble is aligned with the sprite (never off-screen) and the service keeps the sprite
        // pinned on screen while the window grows, so a speech bubble no longer makes Purrsi "jump".
        if (!bubbleBelow) {
            AnimatedVisibility(
                visible = bubbleVisible,
                modifier = Modifier.align(hAlign),
                enter = fadeIn(tween(170)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 520f), initialScale = 0.7f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)),
                exit = fadeOut(tween(130)) + scaleOut(tween(130), targetScale = 0.85f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PurrsiSpeechBubble(
                        text = bubbleText.orEmpty(),
                        onDismiss = onDismissBubble
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }
        }

        // Volumetric 3D Purrsi: Zero-delay single/rapid tap pokes (no accidental Spotlight on rapid 7-hit KO!)
        Box(
            modifier = Modifier
                .align(hAlign)
                .onGloballyPositioned { c ->
                    val p = c.positionInRoot()
                    onSpriteAnchor(p.x.roundToInt(), p.y.roundToInt())
                }
                .graphicsLayer {
                    translationX = petSizeDp.toPx() * peekOffsetFraction
                    rotationZ = peekTilt + wiggle()
                    val w = warpScale()
                    val st = stretch()
                    scaleX = w * (1f - st * 0.30f)
                    scaleY = w * (1f + st)
                    alpha = w.coerceIn(0f, 1f)
                    // a stretch grows up from the feet; the portal warp shrinks toward the head
                    transformOrigin = if (st != 0f) androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.92f)
                    else androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.15f)
                }
                .alpha(if (isEdgePeekedLeft || isEdgePeekedRight) 0.88f else 1f)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            val nx = if (size.width > 0) (tapOffset.x / size.width).coerceIn(0f, 1f) else 0.5f
                            val ny = if (size.height > 0) (tapOffset.y / size.height).coerceIn(0f, 1f) else 0.6f
                            onPokePetBody(nx, ny)
                            onTapPet()
                        },
                        onLongPress = { onLongPressPet() }
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            smoothVelX = 0f
                            smoothVelY = 0f
                            lastDragTimeMs = SystemClock.uptimeMillis()
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val now = SystemClock.uptimeMillis()
                            val dtSec = ((now - lastDragTimeMs).coerceIn(4L, 80L)) / 1000f
                            lastDragTimeMs = now
                            val instVx = dragAmount.x / dtSec
                            val instVy = dragAmount.y / dtSec
                            smoothVelX = smoothVelX * 0.55f + instVx * 0.45f
                            smoothVelY = smoothVelY * 0.55f + instVy * 0.45f
                            onDragPet(dragAmount.x, dragAmount.y)
                        },
                        onDragEnd = {
                            onDragEndWithVelocity(smoothVelX, smoothVelY)
                            onDragEnd()
                        },
                        onDragCancel = { onDragEnd() }
                    )
                }
        ) {
            RealPurrsiSprite(
                pose = pose,
                liveState = liveState,
                amplitude = amplitude(),
                isLoadingChat = isLoadingChat,
                sizeDp = petSizeDp,
                facingLeft = facingLeft,
                walkStepPhase = walkStepPhase,
                laserDotNormX = laserDotNormX,
                softBody = softBody,
                showPointerStick = showPointerStick,
                accessory = accessory,
                beatSyncActive = beatSyncActive,
                gaitFps = gaitFps
            )
        }

        // Featherlight 6-Button Vector Action Dock right under Purrsi's paws!
        AnimatedVisibility(
            visible = showMiniMenu && !isEdgePeekedLeft && !isEdgePeekedRight,
            modifier = Modifier.align(hAlign),
            enter = fadeIn(tween(150)) + scaleIn(spring(dampingRatio = 0.62f, stiffness = 560f), initialScale = 0.8f),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.88f)
        ) {
            val voiceActive = liveState == LiveState.LISTENING ||
                    liveState == LiveState.SPEAKING ||
                    liveState == LiveState.CONNECTING
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xF2141419))
                    .border(1.dp, DexBorder, RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 5.dp)
            ) {
                MiniVectorPillBtn(active = voiceActive, onClick = onToggleVoice) {
                    if (voiceActive) {
                        DexIconStop(size = 14.dp, tint = Color.White)
                    } else {
                        DexIconMic(size = 14.dp, tint = DexTextPrimary)
                    }
                }
                MiniVectorPillBtn(active = false, onClick = onOpenCommandBar) {
                    DexIconChat(size = 14.dp, tint = DexPurpleGlow)
                }
                if (onLookAtScreen != null) {
                    MiniVectorPillBtn(active = false, onClick = onLookAtScreen) {
                        DexIconEye(size = 13.dp, tint = DexTextPrimary)
                    }
                }
                MiniVectorPillBtn(active = pose == PurrsiPose.WALK, onClick = onWalkNow) {
                    DexIconPaw(size = 14.dp, tint = if (pose == PurrsiPose.WALK) Color.White else DexTealDot)
                }
                MiniVectorPillBtn(active = false, onClick = onCycleTrick) {
                    DexIconSparkle(size = 14.dp, tint = DexPurpleGlow)
                }
                MiniVectorPillBtn(active = false, onClick = onDockToNotch) {
                    DexIconArrowUp(size = 14.dp, tint = Color(0xFF34D399))
                }
                MiniVectorPillBtn(active = false, onClick = onPortalExit) {
                    DexIconPortal(size = 14.dp, tint = Color(0xFFF87171))
                }
            }
        }

        if (bubbleBelow) {
            AnimatedVisibility(
                visible = bubbleVisible,
                modifier = Modifier.align(hAlign),
                enter = fadeIn(tween(170)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 520f), initialScale = 0.7f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)),
                exit = fadeOut(tween(130)) + scaleOut(tween(130), targetScale = 0.85f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.height(4.dp))
                    PurrsiSpeechBubble(
                        text = bubbleText.orEmpty(),
                        onDismiss = onDismissBubble
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun MiniVectorPillBtn(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (active) DexPurple else DexCard)
            .border(
                width = 1.dp,
                color = if (active) DexPurpleGlow else DexBorder,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
    ) {
        content()
    }
}

/**
 * Sleek PC-Purrsi Spotlight Command Bar Window (v8.0 — Bilingual FA/EN + Clipboard Smart Assistant + Focus Timer + Auto-Focus!)
 */
@Composable
fun FloatingPurrsiCommandBar(
    isLoading: Boolean,
    routeBadge: String,
    lastReply: String?,
    isFa: Boolean = true,
    onToggleLang: () -> Unit = {},
    onSendCommand: (String) -> Unit,
    onQuickTorch: () -> Unit,
    onQuickPlayPause: () -> Unit,
    onQuickNextTrack: () -> Unit,
    onQuickFocusTimer: () -> Unit = {},
    onQuickBeatSync: () -> Unit = {},
    onQuickCycleSkin: () -> Unit = {},
    onQuickPetMove: (String) -> Unit,
    onStartVoice: () -> Unit,
    onClose: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }
    val clipboard = rememberDexClipboard()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(90)
        runCatching { focusRequester.requestFocus() }
    }

    val quickMoves = remember(isFa) {
        if (isFa) {
            listOf(
                "قهوه" to "COFFEE",
                "پشتک" to "BACKFLIP",
                "استراحت" to "SLEEP"
            )
        } else {
            listOf(
                "Coffee" to "COFFEE",
                "Backflip" to "BACKFLIP",
                "Rest" to "SLEEP"
            )
        }
    }

    DexTheme(isFa = isFa, applyLayoutDirection = true) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xF7111116))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .padding(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PixelPurrsiMark(size = 14.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isFa) "فرمان سریع" else "Quick Command",
                        color = DexTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(DexCard)
                            .border(1.dp, DexBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(DexTealDot)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = routeBadge,
                            color = DexTextMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(DexCard)
                            .clickable(onClick = onClose)
                    ) {
                        DexIconClose(size = 12.dp, tint = DexTextMuted)
                    }
                }

                if (!lastReply.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DexSurface)
                            .border(1.dp, DexBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = lastReply,
                            color = DexTextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            style = TextStyle(
                                fontFamily = dexFontFamily(isFa),
                                textDirection = TextDirection.Content
                            ),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    SpotlightIconChip(
                        label = if (isFa) "کلیپ‌بورد" else "Clipboard",
                        onClick = {
                            val clipTxt = clipboard.getText()?.trim().orEmpty()
                            if (clipTxt.isNotBlank()) {
                                val prompt = if (isFa) {
                                    "این متن کپی‌شده را بررسی یا خلاصه کن:\n$clipTxt"
                                } else {
                                    "Summarize or explain this clipboard text:\n$clipTxt"
                                }
                                onSendCommand(prompt)
                            } else {
                                text = if (isFa) "خلاصه کن: " else "Summarize: "
                            }
                        }
                    ) {
                        DexIconCopy(size = 12.dp, tint = Color(0xFFFFD23F))
                    }
                    SpotlightIconChip(
                        label = if (isFa) "تمرکز ۲۵د" else "Focus 25m",
                        onClick = onQuickFocusTimer
                    ) {
                        DexIconClock(size = 12.dp, tint = Color(0xFFF59E0B))
                    }
                    SpotlightIconChip(label = if (isFa) "چراغ‌قوه" else "Torch", onClick = onQuickTorch) {
                        DexIconTorch(size = 12.dp, tint = DexPurpleGlow)
                    }
                    SpotlightIconChip(label = if (isFa) "پخش موزیک" else "Play/Pause", onClick = onQuickPlayPause) {
                        DexIconPlay(size = 12.dp, tint = DexTealDot)
                    }
                    SpotlightIconChip(
                        label = if (isFa) "ظاهر" else "Style",
                        onClick = onQuickCycleSkin
                    ) {
                        DexIconCrown(size = 12.dp, tint = Color(0xFFFBBF24))
                    }
                    quickMoves.forEach { (label, effectId) ->
                        SpotlightIconChip(
                            label = label,
                            onClick = { onQuickPetMove(effectId) }
                        ) {
                            DexIconPaw(size = 11.dp, tint = DexPurpleBright)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(9.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DexSurface)
                        .border(1.dp, DexBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 4.dp)
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = if (isFa) "پیام یا فرمان خود را بنویسید..."
                                else "Ask or command Purrsi...",
                                color = DexTextMuted.copy(alpha = 0.78f),
                                fontSize = 13.sp
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = DexTextPrimary,
                                fontSize = 13.sp,
                                fontFamily = dexFontFamily(isFa),
                                textDirection = TextDirection.Content
                            ),
                            cursorBrush = SolidColor(DexPurpleBright),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (text.isNotBlank() && !isLoading) {
                                        val q = text.trim()
                                        text = ""
                                        onSendCommand(q)
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(DexCard)
                            .clickable {
                                onClose()
                                onStartVoice()
                            }
                    ) {
                        DexIconMic(size = 15.dp, tint = DexTextPrimary)
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (text.isNotBlank() && !isLoading) DexPurple else DexCard)
                            .clickable(enabled = text.isNotBlank() && !isLoading) {
                                val q = text.trim()
                                text = ""
                                onSendCommand(q)
                            }
                            .padding(horizontal = 10.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                color = DexPurpleGlow,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DexIconSend(size = 12.dp, tint = Color.White)
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isFa) "ارسال" else "Run",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightIconChip(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(DexCard)
            .border(1.dp, DexBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        icon()
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = DexTextPrimary,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

/**
 * v14.2.9 — «حالت کم‌مصرف بیکار»: a resting Purrsi (idle / sitting / sleeping / laptop …, no voice, no chat) that
 * has seen no change for [CALM_MS] animates at most [SLOW_DELAY_MS] per frame. Any pose / state change resets it.
 * Measured before: ~4.4 % of a core with Purrsi idle in the island.
 */
object DexIdleSaver {
    const val CALM_MS = 120_000L
    const val SLOW_DELAY_MS = 200L
    private val RESTING = setOf(
        PurrsiPose.IDLE, PurrsiPose.SIT, PurrsiPose.SLEEP, PurrsiPose.LAPTOP, PurrsiPose.PHONE, PurrsiPose.CLIPBOARD,
        PurrsiPose.READING, PurrsiPose.COFFEE, PurrsiPose.SIP, PurrsiPose.GLASSES
    )
    fun isResting(p: PurrsiPose) = p in RESTING
    fun frameDelayMs(normalMs: Long, resting: Boolean, calmForMs: Long): Long =
        if (resting && calmForMs >= CALM_MS) maxOf(normalMs, SLOW_DELAY_MS) else normalMs
}
