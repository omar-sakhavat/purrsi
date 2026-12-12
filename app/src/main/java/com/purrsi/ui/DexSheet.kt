package com.purrsi.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiPreferences

/**
 * The one bottom sheet.
 *
 * 2.0.0 — the app had five large sheets and each re-implemented the same four decisions, differently:
 * its own enter offset (`it / 3`), its own scrim alpha (0.62 / 0.72 / 0.76), its own corner radius
 * (24 / 26) and its own padding. None of them could be thrown away with a drag, and each carried its
 * own second full-size `clickable` scrim *inside* the sheet body.
 *
 * This owns the shared shell — scrim, spring slide, grabber, drag-to-dismiss, radius, page padding,
 * one close button — and nothing about content. The caller keeps its own surface colour, because the
 * theme picker legitimately paints itself with the theme it is previewing.
 *
 * Behaviour:
 *  - scrim fades in and closes on tap;
 *  - panel slides up on a spring (0.78 damping — physical, not linear);
 *  - dragging the header down 96dp dismisses, and the panel follows the finger while dragging;
 *  - reduced motion keeps the fade and removes the slide.
 */
@Composable
fun DexSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    isFa: Boolean,
    title: String? = null,
    subtitle: String? = null,
    /** Fraction of the screen height the sheet may occupy. */
    heightFraction: Float = 0.88f,
    maxWidth: Dp = 560.dp,
    /** Panel colour. `null` keeps the app's classic dark gradient. */
    surface: Color? = null,
    radius: Dp = DexMetrics.radius() + 8.dp,
    /** Actions that belong in the header, next to the close button (e.g. «فارسی / English»). */
    headerActions: (@Composable () -> Unit)? = null,
    /** Pinned under the header, above the scrolling content (e.g. Settings' jump chips). */
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!visible) return
    val ctx = LocalContext.current
    val reduced = remember { PurrsiPreferences.isReducedMotion(ctx) }
    val dragDp = with(LocalDensity.current) { 1.dp.toPx() }

    val appear = remember { Animatable(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(
            1f,
            if (reduced) tween(DexMotion.ENTER_MS, easing = FastOutSlowInEasing)
            else spring(dampingRatio = 0.78f, stiffness = 320f)
        )
    }

    val shape = RoundedCornerShape(topStart = radius, topEnd = radius)
    val panelBrush = remember(surface) {
        if (surface != null) Brush.verticalGradient(listOf(surface, surface))
        else Brush.verticalGradient(listOf(dexSurf(Color(0xFF191A22)), dexSurf(Color(0xFF0B0C11))))
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // ── scrim ─────────────────────────────────────────────────────────────────────────────────
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appear.value }
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onDismiss
                )
                .semantics {
                    contentDescription = if (isFa) "بستن" else "Close"
                }
        )

        Column(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .fillMaxHeight(heightFraction)
                .graphicsLayer {
                    alpha = appear.value
                    translationY = if (reduced) 0f else (1f - appear.value) * 90.dp.toPx() + drag
                }
                .clip(shape)
                .background(panelBrush)
                .border(1.dp, dexInk().copy(alpha = 0.12f), shape)
                .padding(horizontal = DexMetrics.Space.m, vertical = DexMetrics.Space.m)
        ) {
            // ── grabber + drag-to-dismiss ─────────────────────────────────────────────────────────
            Box(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(onDismiss) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = {
                                if (total > 96f * dragDp) onDismiss() else drag = 0f
                                total = 0f
                            },
                            onDragCancel = {
                                drag = 0f
                                total = 0f
                            },
                            onVerticalDrag = { _, dy ->
                                total += dy
                                drag = total.coerceAtLeast(0f)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(dexInk().copy(alpha = 0.20f))
                        .semantics { contentDescription = if (isFa) "بکش پایین تا بسته شود" else "Drag down to close" }
                )
            }

            // ── header ────────────────────────────────────────────────────────────────────────────
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = DexMetrics.Space.s, bottom = DexMetrics.Space.xs)
            ) {
                Column(Modifier.weight(1f)) {
                    if (title != null) {
                        Text(
                            title,
                            color = dexInk(),
                            fontSize = DexMetrics.Type.title,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            color = dexInk().copy(alpha = 0.62f),
                            fontSize = DexMetrics.Type.caption,
                            maxLines = 2
                        )
                    }
                }
                if (headerActions != null) {
                    headerActions()
                    Spacer(Modifier.width(DexMetrics.Space.s))
                }
                // The close control lives here, once, so no sheet can forget it or lose it under a scroll.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(DexMetrics.Touch.min)
                        .width(DexMetrics.Touch.min)
                        .clip(CircleShape)
                        .background(dexInk().copy(alpha = 0.06f))
                        .semantics { contentDescription = if (isFa) "بستن" else "Close" }
                        .dexPress(accent = DexPurple) { onDismiss() }
                ) {
                    Text(
                        "✕",
                        color = dexInk().copy(alpha = 0.85f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (pinned != null) {
                pinned()
            }

            Column(Modifier.fillMaxWidth().weight(1f)) { content() }
        }
    }
}
