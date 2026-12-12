package com.purrsi.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import com.purrsi.data.PurrsiPreferences

/**
 * The one press behaviour.
 *
 * 2.0.0 — before this, every button in the app was a bare `Modifier.clickable`. On the dark themes the
 * system ripple is close to invisible, so a tap looked like it did nothing until the next screen
 * appeared: touch felt dead on nine of thirteen themes. Apple's own guidance is that a control must
 * respond on *pointer-down*, not on release, so the feedback here starts the moment the finger lands.
 *
 * Every part is optional and every part is governed by `DexMotion`:
 *  - scale 1 → 0.96 on press, 110 ms down / 160 ms up (reduced motion: none);
 *  - a haptic tick on press-down (honours the app's haptics switch);
 *  - a soft accent glow that fades in only while pressed.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.dexPress(
    enabled: Boolean = true,
    accent: Color? = null,
    role: Role = Role.Button,
    haptics: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val reduced = remember { PurrsiPreferences.isReducedMotion(ctx) }
    val hapticsOn = remember { PurrsiPreferences.isHapticsEnabled(ctx) }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = remember { Animatable(1f) }

    LaunchedEffect(pressed, reduced) {
        val target = if (pressed && enabled && !reduced) DexMotion.pressScale else 1f
        if (reduced) {
            scale.snapTo(1f)
        } else {
            scale.animateTo(
                target,
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f)
            )
        }
    }
    LaunchedEffect(pressed) {
        if (pressed && enabled && haptics && hapticsOn) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Built step by step: a chained `.then(if …)` here gave Kotlin two candidate overloads and no way to
    // pick one (CI: "None of the following candidates is applicable").
    var m: Modifier = this
    m = m.graphicsLayer {
        scaleX = DexMotionTileScale(scale.value)
        scaleY = DexMotionTileScale(scale.value)
    }
    if (accent != null) {
        m = m.drawWithContent {
            drawContent()
            if (pressed) {
                drawRect(Brush.radialGradient(listOf(accent.copy(alpha = 0.18f), Color.Transparent)))
            }
        }
    }
    // No `return` inside composed {} — the final expression is the modifier.
    // `clickable` has no onLongClick parameter (CI: "None of the following candidates is applicable");
    // long-press lives on `combinedClickable`, so pick the overload that matches the call site.
    if (onLongClick != null) {
        m.combinedClickable(
            enabled = enabled,
            interactionSource = source,
            indication = null,
            role = role,
            onLongClick = onLongClick,
            onClick = onClick
        )
    } else {
        m.clickable(
            enabled = enabled,
            interactionSource = source,
            indication = null, // the scale + glow is the indication; the system ripple read as noise
            role = role,
            onClick = onClick
        )
    }
}

/** Identity helper kept tiny on purpose: it makes the graphicsLayer body read the same everywhere. */
private fun DexMotionTileScale(v: Float): Float = v

/**
 * A one-shot pulse for "this value just changed".
 *
 * Returns a modifier that scales from 1 → 1.06 → 1 over `DexMotion.COMMIT_MS`. Call sites pass a
 * [ticket] that changes when the value changes; nothing moves when [ticket] is null or reduced motion
 * is on, so the *number* still updates — reduced motion removes the movement, never the state.
 */
@Composable
fun rememberPulse(ticket: Any?, strength: Float = 0.06f): Modifier {
    val ctx = LocalContext.current
    val reduced = remember { PurrsiPreferences.isReducedMotion(ctx) }
    val anim = remember { Animatable(1f) }
    var seen by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(ticket) {
        if (ticket == null || ticket == seen) { seen = ticket; return@LaunchedEffect }
        seen = ticket
        if (reduced) return@LaunchedEffect
        anim.snapTo(1f + strength)
        anim.animateTo(1f, tween(DexMotion.COMMIT_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return Modifier.graphicsLayer {
        scaleX = anim.value
        scaleY = anim.value
    }
}

/** A slow, 1.5 % breathing scale for hero areas. Stops when effects are off or motion is reduced. */
@Composable
fun rememberBreath(enabled: Boolean = true): Modifier {
    val ctx = LocalContext.current
    val reduced = remember { PurrsiPreferences.isReducedMotion(ctx) }
    val anim = remember { Animatable(1f) }
    LaunchedEffect(enabled, reduced) {
        if (!enabled || reduced) { anim.snapTo(1f); return@LaunchedEffect }
        anim.animateTo(
            1.015f,
            androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(DexMotion.BREATH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            )
        )
    }
    return Modifier.graphicsLayer {
        scaleX = anim.value
        scaleY = anim.value
    }
}
