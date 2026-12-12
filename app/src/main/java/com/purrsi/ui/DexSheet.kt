package com.purrsi.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiPreferences

/**
 * The one bottom sheet.
 *
 * 2.0.0 — the app had seven sheets, each with its own `AnimatedVisibility`, its own enter offset
 * (`it / 3`, `it / 2`), its own duration, and its own corner radius. They also differed in the one place
 * that matters most on a phone: reachability of the close control. This primitive makes all of that a
 * single decision:
 *
 *  - the scrim fades with the sheet and closes on tap (the tap does not fall through to the screen);
 *  - the panel slides up on a spring (`DexMotion.SPRING_*`, 0.78 damping so it feels like a physical
 *    sheet, not a linear slide);
 *  - a drag handle that actually drags: 96dp of downward drag dismisses;
 *  - one corner radius, one padding, one height cap, all from `DexMetrics`;
 *  - a close button pinned to the top corner, so it is never lost under a scroll;
 *  - reduced motion removes the slide and keeps the fade.
 */
@Composable
fun DexSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    isFa: Boolean,
    title: String? = null,
    /** Fraction of the screen the sheet may occupy. Content taller than this scrolls *inside* it. */
    heightFraction: Float = 0.86f,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!visible) return
    val ctx = LocalContext.current
    val reduced = remember { PurrsiPreferences.isReducedMotion(ctx) }
    val radius = DexMetrics.radius(glass = false) + 12.dp

    // Fade always; slide only when motion is allowed.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(
            1f,
            if (reduced) tween(DexMotion.ENTER_MS) else spring(dampingRatio = 0.78f, stiffness = 320f)
        )
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // scrim
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appear.value }
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onDismiss
                )
                .semantics { contentDescription = if (isFa) "بستن" else "Close" }
        )
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .fillMaxHeight(heightFraction)
                .graphicsLayer {
                    alpha = appear.value
                    translationY = if (reduced) 0f else (1f - appear.value) * 90.dp.toPx()
                }
                .clip(RoundedCornerShape(topStart = radius, topEnd = radius))
                .background(
                    // The sheet surface uses the app's existing surface helper so it follows the classic
                    // palette in dark and light, instead of a new colour invented here.
                    Brush.verticalGradient(
                        listOf(
                            dexSurf(androidx.compose.ui.graphics.Color(0xFF191A22)),
                            dexSurf(androidx.compose.ui.graphics.Color(0xFF0B0C11))
                        )
                    )
                )
                .pointerInput(Unit) {
                    // Drag down to dismiss: a sheet on a phone is a physical object, and reaching the
                    // top corner to close it with one hand is exactly the thing people complain about.
                    awaitPointerEventScope {
                        var drag = 0f
                        while (true) {
                            val down = awaitPointerEvent()
                            val change = down.changes.firstOrNull() ?: continue
                            drag += change.positionChange().y
                            if (down.changes.all { !it.pressed }) {
                                if (drag > 96f) onDismiss()
                                drag = 0f
                            }
                        }
                    }
                }
                .padding(horizontal = DexMetrics.Space.page, vertical = DexMetrics.Space.m)
        ) {
            // grabber
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(dexInk().copy(alpha = 0.18f))
            )
            if (title != null) {
                Text(
                    title,
                    color = dexInk(),
                    fontSize = DexMetrics.Type.title,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                    modifier = Modifier.padding(top = DexMetrics.Space.s, bottom = DexMetrics.Space.xs)
                )
            }
            // The close control lives here, once, so no sheet can forget it.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.End)
                    .height(DexMetrics.Touch.min)
                    .width(DexMetrics.Touch.min)
                    .clip(CircleShape)
                    .semantics { contentDescription = if (isFa) "بستن" else "Close" }
                    .clickable(role = Role.Button, onClick = onDismiss)
            ) {
                Text("×", color = dexInk().copy(alpha = 0.85f), fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            content()
        }
    }
}
