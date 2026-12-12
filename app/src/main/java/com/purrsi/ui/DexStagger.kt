package com.purrsi.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.purrsi.data.PurrsiPreferences

/**
 * A staggered entrance for a list of cards.
 *
 * 2.0.0 — lists appeared all at once, which reads as a page *loading* rather than a page *arriving*.
 * Index-based delay (40 ms per item, capped at six so a long list never feels slow), a 10dp rise and a
 * fade; all of it is zeroed by reduced motion, which keeps the list instant instead of animated.
 */
@Composable
fun rememberStagger(index: Int, enabled: Boolean = true): Modifier {
    val ctx = LocalContext.current
    val reduced = remember { PurrsiPreferences.isReducedMotion(ctx) }
    val a = remember { Animatable(if (reduced || !enabled) 1f else 0f) }
    LaunchedEffect(index, enabled, reduced) {
        if (reduced || !enabled) {
            a.snapTo(1f)
        } else {
            kotlinx.coroutines.delay((index.coerceAtMost(6) * 40).toLong())
            a.animateTo(1f, tween(DexMotion.ENTER_MS, easing = FastOutSlowInEasing))
        }
    }
    return Modifier.graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * density * 10f
    }
}

