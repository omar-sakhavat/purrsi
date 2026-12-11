package com.purrsi.ui.skin

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.purrsi.feature.pet.PetAct
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * v1.7.0 — makes the cat behave like a living thing inside every theme.
 *
 * What "alive" means here, learned from Talking Tom and from what Tamagotchi owners ask for:
 *  1. **Eye contact.** The head turns slightly toward wherever the user last touched / toward the
 *     centre of the screen, and the whole body leans into it.
 *  2. **Weight.** A constant, very small rotation + scale that never repeats exactly — a breathing
 *     creature stands on a spine, not on a slide.
 *  3. **Reaction with overshoot.** Touching it squashes the body and springs back (spring, not tween),
 *     so the touch has a physical answer.
 *  4. **Idle micro-life.** Blinks, tail flicks, ear twitches, yawns and a full nap cycle come from
 *     [com.purrsi.feature.pet.DexPetMind], which picks them by weight so they never loop on beat.
 *  5. **Nobody is ever interrupted.** Voice turns and the user's finger always win.
 *
 * All of it is `graphicsLayer` (no relayout, no re-measure), so it costs a draw call, not a layout pass.
 */
@Composable
fun DexLivingPet(
    act: PetAct,
    facingLeft: Boolean,
    isFa: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    /** Where the last touch landed, as a share of the sprite's box (0..1). Drives the head turn. */
    lookAt: () -> Pair<Float, Float>,
    /** Increments on every pet; triggers the squash-and-spring. */
    touchTicket: Int,
    poseSleeping: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val leanX = remember { Animatable(0f) }
    val leanY = remember { Animatable(0f) }
    val squash = remember { Animatable(1f) }
    var boxW by remember { mutableStateOf(1) }

    // Head follows the last touch, then slowly drifts back to centre on its own.
    LaunchedEffect(touchTicket, enabled) {
        if (!enabled) return@LaunchedEffect
        val (x, y) = lookAt()
        while (isActive) {
            val tx = ((x - 0.5f) * 2f).coerceIn(-1f, 1f)
            val ty = ((y - 0.5f) * 2f).coerceIn(-1f, 1f)
            leanX.animateTo(tx, spring(dampingRatio = 0.35f, stiffness = 120f))
            leanY.animateTo(ty, spring(dampingRatio = 0.35f, stiffness = 120f))
            break
        }
    }
    // Drift back to neutral when nothing touches it for a while (the mind decides when that is).
    LaunchedEffect(act) {
        delay((act.minMs + act.maxMs) / 2)
        leanX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 40f))
        leanY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 40f))
    }
    // Squash on touch.
    LaunchedEffect(touchTicket) {
        if (touchTicket <= 0) return@LaunchedEffect
        squash.snapTo(0.88f)
        squash.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 420f))
    }

    // Breathing: a slow sine that never stops, but is skipped entirely when motion is off or asleep.
    val breathe = rememberPulse(enabled && !poseSleeping, 3800, 0f, 1f)

    Box(
        modifier = modifier
            .onSizeChanged { boxW = it.width.coerceAtLeast(1) }
            .drawBehind {
                if (!enabled) return@drawBehind
                // A soft contact shadow that tightens when the cat is awake and spreads when it naps.
                val w = size.width * if (poseSleeping) 0.46f else 0.34f
                drawOval(
                    color = Color.Black.copy(alpha = if (poseSleeping) 0.22f else 0.30f),
                    topLeft = androidx.compose.ui.geometry.Offset((size.width - w) / 2f, size.height * 0.93f),
                    size = androidx.compose.ui.geometry.Size(w, size.height * 0.05f)
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val b = breathe()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // weight: lean toward the touch, plus the breathing lift
                    rotationZ = leanX.value * 3.2f
                    translationX = leanX.value * (boxW * 0.012f)
                    translationY = leanY.value * -6f - b * 1.5f
                    val lift = 1f + b * 0.012f
                    scaleX = lift * squash.value * if (facingLeft) -1f else 1f
                    scaleY = (2f - lift) * squash.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.85f)
                },
            content = content
        )
    }
}

/**
 * A minimal, dependency-free eye rig: two eyes that blink with a two-stage animation (quick close,
 * slightly slower open) and look toward [lookX]. Only drawn for themes that ask for it — pixel themes
 * keep their own sprite eyes.
 */
@Composable
fun DexEyes(
    lookX: Float,
    lookY: Float,
    awake: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    iris: Color = Color(0xFF1B1B1F),
    eyeSize: Dp = 22.dp
) {
    if (!enabled) return
    var blink by remember { mutableStateOf(0f) }
    LaunchedEffect(awake) {
        if (!awake) { blink = 1f; return@LaunchedEffect }
        while (isActive) {
            delay(kotlin.random.Random.nextLong(2600L, 6800L))
            // close
            repeat(3) { blink = (it + 1) / 3f; delay(22) }
            delay(60)
            // open a touch slower than it closed — that asymmetry is what reads as alive
            repeat(3) { blink = 1f - (it + 1) / 3f; delay(34) }
            blink = 0f
        }
    }
    WiredEyes(
        modifier = modifier,
        lookX = lookX,
        lookY = lookY,
        blink = blink,
        iris = iris,
        eyeSize = eyeSize
    )
}

@Composable
private fun WiredEyes(
    modifier: Modifier,
    lookX: Float,
    lookY: Float,
    blink: Float,
    iris: Color,
    eyeSize: Dp
) {
    androidx.compose.foundation.Canvas(modifier) {
        val eyePx = eyeSize.toPx()
        val w = eyePx
        val h = eyePx * (1f - blink * 0.92f).coerceAtLeast(0.08f)
        val gap = eyePx * 0.55f
        val cy = size.height / 2f
        val cx = size.width / 2f
        listOf(-1f, 1f).forEach { side ->
            val ex = cx + side * gap
            // sclera keeps the character readable on dark themes
            drawRoundRect(
                color = Color.White.copy(alpha = 0.92f),
                topLeft = androidx.compose.ui.geometry.Offset(ex - w / 2f, cy - h / 2f),
                size = androidx.compose.ui.geometry.Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f, h / 2f)
            )
            if (blink < 0.75f) {
                val offX = lookX.coerceIn(-1f, 1f) * w * 0.16f
                val offY = lookY.coerceIn(-1f, 1f) * h * 0.16f
                drawCircle(
                    color = iris,
                    radius = w * 0.30f * (1f - blink * 0.4f),
                    center = androidx.compose.ui.geometry.Offset(ex + offX, cy + offY)
                )
                // catch-light: the single detail that makes an eye look wet and alive
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = w * 0.09f,
                    center = androidx.compose.ui.geometry.Offset(ex + offX - w * 0.10f, cy + offY - h * 0.12f)
                )
            }
        }
    }
}
