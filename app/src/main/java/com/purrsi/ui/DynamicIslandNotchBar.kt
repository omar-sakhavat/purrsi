package com.purrsi.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import com.purrsi.ui.skin.drawIslandTexture
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.purrsi.ui.skin.DexFitBox
import androidx.compose.ui.unit.sp
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.feature.island.DexTimers
import com.purrsi.data.NowPlayingInfo
import com.purrsi.live.LiveState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// v13.7: island colours follow the selected Dynamic Island skin (getters, so a skin change recolours live).
private val IslandSpec: com.purrsi.ui.skin.IslandSkinSpec get() = com.purrsi.ui.skin.DexSkinState.island
private val IslandBlack: Color get() = IslandSpec.body
private val IslandGreen: Color get() = IslandSpec.green
private val IslandPurple: Color get() = IslandSpec.purple
private val IslandViolet: Color get() = IslandSpec.violet
private val IslandAmber: Color get() = IslandSpec.amber
private val IslandBlue: Color get() = IslandSpec.blue
private val IslandRed: Color get() = IslandSpec.red
private val IslandMuted: Color get() = IslandSpec.muted
/** Prayer / captions accent follows the selected island skin (and the app palette in Match App mode). */
private val IslandTeal: Color get() = IslandSpec.accent

private fun islandShape(style: com.purrsi.ui.skin.IslandShapeStyle, cornerDp: Float): androidx.compose.ui.graphics.Shape = when (style) {
    com.purrsi.ui.skin.IslandShapeStyle.ROUND -> RoundedCornerShape(cornerDp.dp)
    com.purrsi.ui.skin.IslandShapeStyle.PIXEL -> RoundedCornerShape((cornerDp * 0.28f).dp)
    com.purrsi.ui.skin.IslandShapeStyle.CUT -> androidx.compose.foundation.shape.CutCornerShape(
        topStart = 0.dp, topEnd = (cornerDp * 0.7f).dp, bottomEnd = 0.dp, bottomStart = (cornerDp * 0.7f).dp
    )
}

private val IslandRainbow = listOf(
    Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), Color(0xFF34C759),
    Color(0xFF32ADE6), Color(0xFF5856D6), Color(0xFFAF52DE), Color(0xFFFF3B30)
)
private val IslandGold = listOf(Color(0xFF8C6A2F), Color(0xFFF4D58D), Color(0xFFB08D57), Color(0xFFFFF1C1), Color(0xFF8C6A2F))

/** Border per island skin. */
private fun Modifier.islandBorder(spec: com.purrsi.ui.skin.IslandSkinSpec, accent: Color, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val w = spec.borderWidthDp.dp
    return when (spec.border) {
        com.purrsi.ui.skin.IslandBorderStyle.NONE -> this
        com.purrsi.ui.skin.IslandBorderStyle.SOLID -> this.border(w, spec.borderColor.copy(alpha = 0.9f), shape)
        com.purrsi.ui.skin.IslandBorderStyle.ACCENT -> this.border(
            w, Brush.linearGradient(listOf(accent.copy(alpha = 0.55f), Color.White.copy(alpha = 0.06f), accent.copy(alpha = 0.30f))), shape
        )
        com.purrsi.ui.skin.IslandBorderStyle.RAINBOW -> this.border(w, Brush.sweepGradient(IslandRainbow), shape)
        com.purrsi.ui.skin.IslandBorderStyle.GOLD -> this.border(w, Brush.sweepGradient(IslandGold), shape)
    }
}

/** Monospace for "terminal" island skins (Latin only — Persian keeps Vazirmatn). */
private fun islandFont(isFa: Boolean): androidx.compose.ui.text.font.FontFamily =
    if (!isFa && IslandSpec.monoText) androidx.compose.ui.text.font.FontFamily.Monospace else dexFontFamily(isFa)

/**
 * v13.6 "Purrsi Island" — an iPhone-style Dynamic Island for the overlay.
 *
 * - Gooey spring morph between every state (width / height / corner animate together, with overshoot).
 * - Compact live activities with leading + trailing content: live waveform while listening/speaking,
 *   shimmer while thinking, spinner while connecting, focus ring + timer, media equalizer.
 * - "Split" island: a second activity detaches into its own bubble next to the pill, and (v14.4, iOS 27
 *   style) a third activity gets its own bubble too — up to three live activities at once.
 * - Events (charging, silent mode, headphones, notifications, reminders…) pop the island open briefly.
 * - Tap = expand / collapse (instant — no double-tap delay), long-press = voice, swipe down = drop cat
 *   or expand, swipe up = collapse. Tap outside collapses (handled by the service window).
 * - Window-friendly: the outer box only resizes at the start/end of a morph, so the overlay window is
 *   not re-laid-out by WindowManager on every animation frame (the old cause of island jank).
 */
@Composable
fun DynamicIslandNotchBar(
    catInside: Boolean,
    isExpanded: Boolean,
    liveState: LiveState,
    isLoadingChat: Boolean,
    statusText: String?,
    focusRemainingSecs: Int = 0,
    beatSyncActive: Boolean = false,
    nowPlaying: NowPlayingInfo? = null,
    isFa: Boolean = true,
    amplitude: () -> Float = { 0f },
    islandEvent: IslandEvent? = null,
    batteryPct: Int = -1,
    isCharging: Boolean = false,
    bumpNonce: Int = 0,
    /** v13.9: adhan countdown shown in the last 15 minutes before an enabled prayer. */
    prayerCountdown: com.purrsi.feature.today.DexPrayerCountdown? = null,
    /** v13.10: tasbih counter on the island — while active a tap counts instead of expanding. */
    tasbih: com.purrsi.feature.today.TasbihState? = null,
    onTasbihTap: () -> Unit = {},
    /** v13.12: island timer / stopwatch — tap pauses / resumes, long-press stops / resets. */
    clock: com.purrsi.feature.island.ClockState? = null,
    onClockTap: () -> Unit = {},
    onClockLongPress: () -> Unit = {},
    /** v13.12: Google Maps turn-by-turn (tap opens Maps). */
    nav: com.purrsi.feature.island.DexNav? = null,
    onNavTap: () -> Unit = {},
    /** v13.12: newest running download + how many are running. */
    download: com.purrsi.feature.island.DexDownload? = null,
    downloadCount: Int = 0,
    /** v13.13: live captions (the text is in the separate caption bubble); long-press stops them. */
    captions: com.purrsi.feature.translate.CaptionState? = null,
    onCaptionsLongPress: () -> Unit = {},
    /** v13.13: non-null while the voice loop runs as the two-way interpreter, e.g. "انگلیسی". */
    interpreterLabel: String? = null,
    /** v14.0: voice note being recorded — tap saves, long-press cancels. */
    recording: com.purrsi.feature.voicenotes.RecState? = null,
    onRecordingTap: () -> Unit = {},
    onRecordingLongPress: () -> Unit = {},
    /** v14.0 (wave 7): «ستاره بگیر» — taps go to the game as 0..1 fractions of the pill; long-press ends it. */
    game: com.purrsi.feature.pet.StarGameState? = null,
    onGameTap: (Float, Float) -> Unit = { _, _ -> },
    onGameLongPress: () -> Unit = {},
    onToggleExpand: () -> Unit,
    onCatDropOut: () -> Unit,
    onRecallCatInside: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleFocusTimer: () -> Unit = {},
    onToggleBeatSync: () -> Unit = {},
    onCycleSkin: () -> Unit = {},
    onMediaControl: (String) -> Unit = {},
    onTriggerPose: (PurrsiPose) -> Unit = {},
    onPointDemo: () -> Unit = {},
    onOpenFullHud: () -> Unit,
    onDismissEvent: () -> Unit = {},
    onLongPressVoice: () -> Unit = onToggleVoice,
    /** v13.7.4: the touchable part of the (fixed, full-width) window, in window pixels: pill + bubble + margin. */
    onTouchBounds: ((android.graphics.Rect) -> Unit)? = null
) {
    val context = LocalContext.current
    val hasFocus = focusRemainingSecs > 0
    val hasMedia = nowPlaying != null && nowPlaying.title.isNotBlank()
    val mediaPlaying = hasMedia && nowPlaying?.isPlaying == true

    // Short-lived action/status text ("Opened YouTube"…) — shown for a few seconds, then the island shrinks back.
    var transientStatus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(statusText) {
        if (!statusText.isNullOrBlank()) {
            transientStatus = statusText
            delay(4_200L)
            transientStatus = null
        } else {
            transientStatus = null
        }
    }

    val primary = DexIslandModel.primaryMode(
        expanded = isExpanded,
        hasEvent = islandEvent != null,
        liveState = liveState,
        isLoadingChat = isLoadingChat,
        focusRemainingSecs = focusRemainingSecs,
        mediaPlaying = mediaPlaying,
        hasStatus = !transientStatus.isNullOrBlank(),
        catInside = catInside,
        prayerSoon = prayerCountdown != null,
        tasbihActive = tasbih?.onIsland == true,
        navActive = nav != null,
        clockActive = clock?.active == true,
        downloadActive = download != null,
        captionsActive = captions?.active == true,
        recordingActive = recording?.recording == true,
        gameActive = game?.active == true
    )
    val secondary = DexIslandModel.secondaryMode(
        primary, focusRemainingSecs, mediaPlaying, prayerCountdown != null,
        navActive = nav != null, clockActive = clock?.active == true, downloadActive = download != null,
        captionsActive = captions?.active == true,
        recordingActive = recording?.recording == true,
        tasbihActive = tasbih?.onIsland == true
    )
    // v14.4: iOS 27 lets the island show three live activities — the third one gets its own bubble.
    val tertiary = DexIslandModel.tertiaryMode(
        primary, secondary, focusRemainingSecs, mediaPlaying,
        prayerSoon = prayerCountdown != null,
        navActive = nav != null, clockActive = clock?.active == true, downloadActive = download != null,
        captionsActive = captions?.active == true,
        recordingActive = recording?.recording == true,
        tasbihActive = tasbih?.onIsland == true
    )
    val islandSize = DexIslandModel.sizeFor(primary, hasMedia, hasFocus)
    // v13.6.1: never wider than the screen, and give large system fonts room so tiles never clip
    val screenConfig = LocalConfiguration.current
    val screenWDp = screenConfig.screenWidthDp.toFloat().coerceAtLeast(240f)
    val screenHDp = screenConfig.screenHeightDp.toFloat().coerceAtLeast(240f)
    val fontScale = LocalDensity.current.fontScale.coerceIn(0.85f, 1.6f)
    val maxIslandW = screenWDp - 16f
    val compactExpanded = primary == IslandMode.EXPANDED && screenHDp < 430f
    val maxIslandH = (screenHDp - 28f).coerceAtLeast(180f)

    // Little "bump" when Purrsi jumps into / out of the island.
    var bumpBoost by remember { mutableStateOf(false) }
    LaunchedEffect(bumpNonce) {
        if (bumpNonce > 0) {
            bumpBoost = true
            delay(240L)
            bumpBoost = false
        }
    }

    val targetW = (islandSize.widthDp + if (bumpBoost && primary != IslandMode.EXPANDED) 26f else 0f)
        .coerceAtMost(maxIslandW)
    val textGrow = when (primary) {
        IslandMode.EXPANDED -> 96f * (fontScale - 1f)   // header + three tile labels
        IslandMode.EVENT -> 26f * (fontScale - 1f)
        else -> 0f
    }.coerceAtLeast(0f)
    // v14.4: 236 leaves room for the quick-timer / torch row on short screens.
    // 1.8.2: the expanded content is now measured and scaled (DexFitBox) instead of being given an
    // estimated height, so the island shrinks to what it actually draws. The fallback estimate only
    // applies while the content has not been measured yet.
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    // 1.9.1: measured expanded-content height (dp). Until the first measure the estimate is used.
    var measuredExpandedDp by remember { mutableStateOf<Float?>(null) }
    val expandedMeasuredH = ((measuredExpandedDp ?: 0f) + 2f * (if (compactExpanded) 6f else 12f))
        .coerceIn(120f, maxIslandH)

    val expandedCompactHeight = 236f + (if (hasMedia) 46f else 0f) + (if (hasFocus) 10f else 0f) + 34f * (fontScale - 1f).coerceAtLeast(0f)
    val targetH = when {
        // The expanded island is the only state whose content is not known ahead of time: the moment
        // card appears and disappears, media adds a row, large fonts grow everything. It uses the
        // measured height as soon as there is one, so no empty band can survive under the controls.
        primary == IslandMode.EXPANDED && measuredExpandedDp != null -> expandedMeasuredH
        primary == IslandMode.EXPANDED -> expandedCompactHeight
        else -> islandSize.heightDp + textGrow + if (bumpBoost) 6f else 0f
    }.coerceAtMost(maxIslandH)
    val targetCorner = if (primary == IslandMode.EXPANDED) 30f else minOf(targetH / 2f, 30f)

    // v13.7.1: the split bubble must never push the pill sideways (that was the "jerk to the left" when an event
    // arrived or the island was tapped while music/focus was running). Reserve its slot symmetrically on BOTH sides
    // so the pill stays exactly centred, and keep the slot until the bubble's exit animation has finished.
    val wantSlots = (if (secondary != null) 1 else 0) + (if (tertiary != null) 1 else 0)
    var slotHold by remember { mutableStateOf(wantSlots) }
    LaunchedEffect(wantSlots) {
        if (wantSlots > slotHold) slotHold = wantSlots else { delay(260L); slotHold = wantSlots }
    }
    val slotW = 36f * maxOf(wantSlots, slotHold)

    val wAnim = remember { Animatable(targetW) }
    val hAnim = remember { Animatable(targetH) }
    val cAnim = remember { Animatable(targetCorner) }
    var holdH by remember { mutableFloatStateOf(targetH) }

    /*
     * v13.7.4 — the real fix for "the island shakes when I touch it": the overlay window is now a FIXED, full-width
     * window (MATCH_PARENT, see NotchOverlayService.setupDynamicNotchWindow) and this container is ALWAYS exactly
     * screen-wide. The window's width therefore never changes, so WindowManager never re-centres it and the
     * compositor can never show a frame at a stale position — no jump, no wobble, whatever the animation does.
     * Only the height changes (twice per morph), and the window is TOP-anchored, so that never moves the island.
     * Touches beside the pill are routed by a touchable region reported via [onTouchBounds].
     */
    val winW = screenWDp

    LaunchedEffect(targetW, targetH, targetCorner) {
        holdH = max(max(holdH, hAnim.value), targetH * 1.07f + 4f).coerceAtMost(maxIslandH)
        coroutineScope {
            launch { wAnim.animateTo(targetW, spring(dampingRatio = 0.66f, stiffness = 430f)) }
            launch { hAnim.animateTo(targetH, spring(dampingRatio = 0.72f, stiffness = 430f)) }
            launch { cAnim.animateTo(targetCorner, spring(dampingRatio = 0.9f, stiffness = 500f)) }
        }
        holdH = targetH
    }

    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "islandPress"
    )
    var pullPx by remember { mutableFloatStateOf(0f) }

    // v14.4: a small haptic tick on every island touch, like the system island.
    val haptics = LocalHapticFeedback.current

    val accent = accentFor(primary, islandEvent?.kind)

    DexTheme(isFa = isFa, applyLayoutDirection = true) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier.layout { measurable, _ ->
                    val w = (winW * density).roundToInt()
                    val h = (holdH * density).roundToInt()
                    val p = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                    layout(w, h) { p.place(0, 0) }
                },
                contentAlignment = Alignment.TopCenter
            ) {
                run {
                    // ===================== The island pill (always centred) =====================
                    Box(
                        modifier = Modifier
                            .layout { measurable, _ ->
                                val w = (wAnim.value * density).roundToInt().coerceAtLeast(1)
                                val h = (hAnim.value * density).roundToInt().coerceAtLeast(1)
                                val p = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                                layout(w, h) { p.place(0, 0) }
                            }
                            .onGloballyPositioned { coords ->
                                val cb = onTouchBounds ?: return@onGloballyPositioned
                                val r = coords.boundsInWindow()
                                val side = (slotW + 6f) * dens
                                val pad = 6f * dens
                                cb(
                                    android.graphics.Rect(
                                        (r.left - side).toInt(), 0,
                                        (r.right + side).toInt() + 1, (r.bottom + pad).toInt() + 1
                                    )
                                )
                            }
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                                shape = islandShape(IslandSpec.shape, cAnim.value)
                                clip = true
                            }
                            .background(IslandBlack)
                            .semantics {
                                contentDescription = islandAccessibilityLabel(primary, isFa, isExpanded)
                                role = Role.Button
                                onClick(label = islandAccessibilityLabel(primary, isFa, isExpanded)) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when (primary) {
                                        IslandMode.GAME -> onGameTap(0.5f, 0.5f)
                                        IslandMode.RECORDING -> onRecordingTap()
                                        IslandMode.EVENT -> onDismissEvent()
                                        IslandMode.TASBIH -> onTasbihTap()
                                        IslandMode.CLOCK -> onClockTap()
                                        IslandMode.NAV -> onNavTap()
                                        else -> onToggleExpand()
                                    }
                                    true
                                }
                            }
                            .drawBehind { drawIslandTexture(IslandSpec) }
                            .islandBorder(IslandSpec, accent, islandShape(IslandSpec.shape, cAnim.value))
                            .pointerInput(catInside, primary) {
                                detectTapGestures(
                                    onPress = {
                                        pressed = true
                                        tryAwaitRelease()
                                        pressed = false
                                    },
                                    onTap = { pos ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        when (primary) {
                                            IslandMode.GAME -> onGameTap(
                                                pos.x / size.width.coerceAtLeast(1),
                                                pos.y / size.height.coerceAtLeast(1)
                                            )
                                            IslandMode.RECORDING -> onRecordingTap()
                                            IslandMode.EVENT -> onDismissEvent()
                                            IslandMode.TASBIH -> onTasbihTap()
                                            IslandMode.CLOCK -> onClockTap()
                                            IslandMode.NAV -> onNavTap()
                                            else -> onToggleExpand()
                                        }
                                    },
                                    onLongPress = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        when (primary) {
                                            IslandMode.CLOCK -> onClockLongPress()
                                            IslandMode.CAPTIONS -> onCaptionsLongPress()
                                            IslandMode.RECORDING -> onRecordingLongPress()
                                            IslandMode.GAME -> onGameLongPress()
                                            else -> onLongPressVoice()
                                        }
                                    }
                                )
                            }
                            .pointerInput(catInside, isExpanded) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        when {
                                            pullPx > 46f && catInside -> onCatDropOut()
                                            pullPx > 40f && !isExpanded -> onToggleExpand()
                                            pullPx < -30f && isExpanded -> onToggleExpand()
                                            pullPx < -30f && primary == IslandMode.EVENT -> onDismissEvent()
                                        }
                                        pullPx = 0f
                                    },
                                    onDragCancel = { pullPx = 0f },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        pullPx += dragAmount
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        // v14.3.6: an event that just expired keeps its text while the island shrinks (no empty black pill)
                        val lastEvent = remember { mutableStateOf<IslandEvent?>(null) }
                        if (islandEvent != null && lastEvent.value?.id != islandEvent.id) lastEvent.value = islandEvent
                        AnimatedContent(
                            targetState = primary,
                            transitionSpec = {
                                (fadeIn(tween(220, delayMillis = 60)) +
                                    scaleIn(tween(280, delayMillis = 40), initialScale = 0.86f))
                                    .togetherWith(fadeOut(tween(90)) + scaleOut(tween(140), targetScale = 1.06f))
                                    .using(SizeTransform(clip = false) { _, _ -> tween(0) })
                            },
                            contentAlignment = Alignment.Center,
                            label = "islandContent"
                        ) { mode ->
                            when (mode) {
                                IslandMode.EXPANDED -> ExpandedIsland(
                                    isFa = isFa, catInside = catInside, liveState = liveState,
                                    hasFocus = hasFocus, focusRemainingSecs = focusRemainingSecs,
                                    nowPlaying = nowPlaying, hasMedia = hasMedia, beatSyncActive = beatSyncActive,
                                    batteryPct = batteryPct, isCharging = isCharging,
                                    onCatDropOut = onCatDropOut, onRecallCatInside = onRecallCatInside,
                                    onToggleVoice = onToggleVoice, onToggleFocusTimer = onToggleFocusTimer,
                                    onToggleBeatSync = onToggleBeatSync, onCycleSkin = onCycleSkin,
                                    onMediaControl = onMediaControl, onTriggerPose = onTriggerPose,
                                    onPointDemo = onPointDemo, onOpenFullHud = onOpenFullHud,
                                    compact = compactExpanded,
                                    clock = clock, prayerCountdown = prayerCountdown,
                                    onContentHeightPx = { px -> measuredExpandedDp = px / dens }
                                )
                                IslandMode.EVENT -> EventIsland(islandEvent ?: lastEvent.value, isFa)
                                IslandMode.GAME -> GameIsland(game, isFa)
                                else -> CompactIsland(
                                    mode = mode, isFa = isFa, liveState = liveState,
                                    amplitude = amplitude, focusRemainingSecs = focusRemainingSecs,
                                    nowPlaying = nowPlaying, statusText = transientStatus,
                                    batteryPct = batteryPct, isCharging = isCharging,
                                    prayerCountdown = prayerCountdown,
                                    tasbih = tasbih,
                                    clock = clock, nav = nav, download = download, downloadCount = downloadCount,
                                    captions = captions, interpreterLabel = interpreterLabel,
                                    recording = recording,
                                    contextHead = { w, h, listening ->
                                        Canvas(modifier = Modifier.size(width = w, height = h)) {
                                            drawIntoCanvas { c ->
                                                Purrsi3DAtlasEngine.drawNotchHeadPortrait(
                                                    context = context,
                                                    canvas = c.nativeCanvas,
                                                    isListening = listening,
                                                    listenStep = 0,
                                                    width = size.width,
                                                    height = size.height
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // ===================== Split bubbles (2nd + 3rd activity, iOS 27 style) =====================
                    AnimatedVisibility(
                        visible = secondary != null,
                        modifier = Modifier.offset {
                            androidx.compose.ui.unit.IntOffset(
                                ((wAnim.value / 2f + 6f + 15f) * density).roundToInt(),
                                (((hAnim.value - 30f) / 2f).coerceAtLeast(0f) * density).roundToInt()
                            )
                        },
                        enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.5f, stiffness = 420f), initialScale = 0.2f) +
                            slideInHorizontally(spring(dampingRatio = 0.6f, stiffness = 380f)) { -it },
                        exit = fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.2f) +
                            slideOutHorizontally(tween(160)) { -it }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IslandBubble(
                                mode = secondary ?: IslandMode.IDLE,
                                isFa = isFa, focusRemainingSecs = focusRemainingSecs,
                                prayerCountdown = prayerCountdown, clock = clock, nav = nav,
                                download = download, captions = captions, mediaPlaying = mediaPlaying,
                                tasbih = tasbih, onTasbihTap = onTasbihTap,
                                onClick = onToggleExpand
                            )
                            if (tertiary != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                IslandBubble(
                                    mode = tertiary,
                                    isFa = isFa, focusRemainingSecs = focusRemainingSecs,
                                    prayerCountdown = prayerCountdown, clock = clock, nav = nav,
                                    download = download, captions = captions, mediaPlaying = mediaPlaying,
                                    tasbih = tasbih, onTasbihTap = onTasbihTap,
                                    onClick = onToggleExpand
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * v14.4 — one detached activity bubble (2nd or 3rd live activity next to the pill).
 */
@Composable
private fun IslandBubble(
    mode: IslandMode,
    isFa: Boolean,
    focusRemainingSecs: Int,
    prayerCountdown: com.purrsi.feature.today.DexPrayerCountdown?,
    clock: com.purrsi.feature.island.ClockState?,
    nav: com.purrsi.feature.island.DexNav?,
    download: com.purrsi.feature.island.DexDownload?,
    captions: com.purrsi.feature.translate.CaptionState?,
    mediaPlaying: Boolean,
    tasbih: com.purrsi.feature.today.TasbihState?,
    onTasbihTap: () -> Unit,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = when (mode) {
                    IslandMode.FOCUS -> if (isFa) "تمرکز" else "Focus"
                    IslandMode.MEDIA -> if (isFa) "رسانه در حال پخش" else "Media playing"
                    IslandMode.PRAYER -> if (isFa) "زمان باقی‌مانده تا نماز" else "Prayer countdown"
                    IslandMode.CLOCK -> if (isFa) "تایمر یا کرنومتر" else "Timer or stopwatch"
                    IslandMode.NAV -> if (isFa) "مسیریابی" else "Navigation"
                    IslandMode.DOWNLOAD -> if (isFa) "پیشرفت دانلود" else "Download progress"
                    IslandMode.CAPTIONS -> if (isFa) "زیرنویس زنده" else "Live captions"
                    IslandMode.RECORDING -> if (isFa) "ضبط صدا" else "Voice recording"
                    IslandMode.TASBIH -> if (isFa) "ذکر، شمارنده ${DexBidi.num(tasbih?.count ?: 0, isFa)}، لمس برای شمارش" else "Tasbih, count ${tasbih?.count ?: 0}, tap to increment"
                    else -> if (isFa) "فعالیت زنده" else "Live activity"
                }
                role = Role.Button
            }
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = if (mode == IslandMode.TASBIH) onTasbihTap else onClick
            )
            .padding(9.dp)
            .clip(CircleShape)
            .background(IslandBlack)
            .then(
                if (IslandSpec.border == com.purrsi.ui.skin.IslandBorderStyle.NONE) Modifier
                else Modifier.islandBorder(IslandSpec, accentFor(mode, null), CircleShape)
            ),
        contentAlignment = Alignment.Center
    ) {
        when (mode) {
            IslandMode.FOCUS -> FocusRing(
                progress = DexIslandModel.focusProgress(
                    focusRemainingSecs,
                    PurrsiPreferences.getFocusDurationMinutes(androidx.compose.ui.platform.LocalContext.current)
                ),
                size = 18.dp
            )
            IslandMode.MEDIA -> EqualizerBars(playing = mediaPlaying, color = IslandBlue, barCount = 3, width = 14.dp, height = 12.dp)
            IslandMode.PRAYER -> Text(
                text = DexBidi.num(prayerCountdown?.minutesLeft ?: 0, isFa),
                color = IslandTeal,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            IslandMode.CLOCK -> ClockBubble(clock, isFa)
            IslandMode.NAV -> NavArrow(nav, 17.dp)
            IslandMode.DOWNLOAD -> LiveRing(((download?.pct ?: 0).coerceAtLeast(0)) / 100f, IslandBlue, 18.dp)
            IslandMode.CAPTIONS -> Text("CC", color = IslandTeal, fontSize = 9.sp, fontWeight = FontWeight.Black)
            IslandMode.RECORDING -> RecDot(9.dp)
            IslandMode.TASBIH -> Text(
                text = DexBidi.num(tasbih?.count ?: 0, isFa),
                color = IslandGreen,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            else -> {}
        }
    }
}

private fun accentFor(mode: IslandMode, eventKind: IslandEventKind?): Color = when (mode) {
    IslandMode.LISTENING -> IslandGreen
    IslandMode.SPEAKING -> IslandViolet
    IslandMode.THINKING, IslandMode.CONNECTING -> IslandPurple
    IslandMode.VOICE_ERROR -> IslandRed
    IslandMode.FOCUS -> IslandAmber
    IslandMode.PRAYER -> IslandTeal
    IslandMode.TASBIH -> IslandGreen
    IslandMode.NAV -> IslandGreen
    IslandMode.CLOCK -> IslandOrange
    IslandMode.DOWNLOAD -> IslandBlue
    IslandMode.CAPTIONS -> IslandTeal
    IslandMode.RECORDING -> IslandRed
    IslandMode.GAME -> IslandAmber
    IslandMode.MEDIA -> IslandBlue
    IslandMode.STATUS -> IslandPurple
    IslandMode.EVENT -> eventAccent(eventKind)
    IslandMode.EXPANDED -> IslandPurple
    IslandMode.CAT -> IslandGreen
    IslandMode.IDLE -> Color.White
}

private fun eventAccent(kind: IslandEventKind?): Color = when (kind) {
    IslandEventKind.CHARGING, IslandEventKind.BATTERY_FULL -> IslandGreen
    IslandEventKind.BATTERY_LOW, IslandEventKind.VOICE_ERROR -> IslandRed
    IslandEventKind.UNPLUGGED -> IslandMuted
    IslandEventKind.SILENT, IslandEventKind.VIBRATE -> Color(0xFFFB923C)
    IslandEventKind.RINGER_ON -> IslandBlue
    IslandEventKind.HEADPHONES_ON, IslandEventKind.HEADPHONES_OFF -> Color(0xFFE5E7EB)
    IslandEventKind.NOTIFICATION -> IslandBlue
    IslandEventKind.REMINDER, IslandEventKind.FOCUS_STARTED, IslandEventKind.FOCUS_DONE -> IslandAmber
    IslandEventKind.STYLE -> Color(0xFFF472B6)
    IslandEventKind.AIRPLANE_ON, IslandEventKind.AIRPLANE_OFF -> Color(0xFFFB923C)
    IslandEventKind.INFO, null -> IslandPurple
    IslandEventKind.DOWNLOAD_DONE -> IslandGreen
    IslandEventKind.TRANSLATED -> IslandTeal
    IslandEventKind.MEMORY -> IslandPurple
    IslandEventKind.VOICE_NOTE -> IslandRed
    IslandEventKind.SCREEN -> IslandViolet
    IslandEventKind.GAME_OVER -> IslandAmber
}

// ============================================================================================
// Compact pill (leading • centre • trailing)
// ============================================================================================
@Composable
private fun CompactIsland(
    mode: IslandMode,
    isFa: Boolean,
    liveState: LiveState,
    amplitude: () -> Float,
    focusRemainingSecs: Int,
    nowPlaying: NowPlayingInfo?,
    statusText: String?,
    batteryPct: Int = -1,
    isCharging: Boolean = false,
    prayerCountdown: com.purrsi.feature.today.DexPrayerCountdown? = null,
    tasbih: com.purrsi.feature.today.TasbihState? = null,
    clock: com.purrsi.feature.island.ClockState? = null,
    nav: com.purrsi.feature.island.DexNav? = null,
    download: com.purrsi.feature.island.DexDownload? = null,
    downloadCount: Int = 0,
    captions: com.purrsi.feature.translate.CaptionState? = null,
    interpreterLabel: String? = null,
    recording: com.purrsi.feature.voicenotes.RecState? = null,
    contextHead: @Composable (Dp, Dp, Boolean) -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // ---------- leading ----------
        when (mode) {
            IslandMode.FOCUS -> FocusRing(
                progress = DexIslandModel.focusProgress(focusRemainingSecs, PurrsiPreferences.getFocusDurationMinutes(context)),
                size = 20.dp
            )
            IslandMode.MEDIA -> Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFFF59E0B)))),
                contentAlignment = Alignment.Center
            ) { DexIconMusicNote(size = 12.dp, tint = Color.White) }
            IslandMode.VOICE_ERROR -> Box(
                modifier = Modifier.size(20.dp).clip(CircleShape).background(IslandRed.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) { Text("!", color = IslandRed, fontSize = 12.sp, fontWeight = FontWeight.Black) }
            IslandMode.IDLE -> PixelPurrsiMark(size = 13.dp)
            IslandMode.PRAYER -> Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(IslandTeal.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) { DexIconPortal(size = 12.dp, tint = IslandTeal) }
            IslandMode.TASBIH -> Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(IslandGreen.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) { DexIconGrid(size = 12.dp, tint = IslandGreen) }
            IslandMode.CLOCK -> ClockLeading(clock)
            IslandMode.NAV -> Box(
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(IslandGreen.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) { NavArrow(nav, 22.dp) }
            IslandMode.DOWNLOAD -> LiveRing(((download?.pct ?: 0).coerceAtLeast(0)) / 100f, IslandBlue, 22.dp) {
                Text("↓", color = IslandBlue, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
            IslandMode.CAPTIONS -> Box(
                modifier = Modifier.size(width = 26.dp, height = 20.dp).clip(RoundedCornerShape(6.dp)).background(IslandTeal),
                contentAlignment = Alignment.Center
            ) { Text("CC", color = com.purrsi.ui.skin.DexContrast.onColor(IslandTeal), fontSize = 9.sp, fontWeight = FontWeight.Black) }
            IslandMode.RECORDING -> Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(IslandRed.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) { RecDot(9.dp) }
            else -> contextHead(30.dp, 23.dp, mode == IslandMode.LISTENING)
        }

        // ---------- centre ----------
        val label = when (mode) {
            IslandMode.CONNECTING -> if (isFa) "اتصال…" else "Connecting…"
            IslandMode.LISTENING -> interpreterLabel ?: if (isFa) "گوش می‌دم" else "Listening"
            IslandMode.THINKING -> if (interpreterLabel != null) (if (isFa) "در حال ترجمه" else "Translating")
                else if (isFa) "دارم فکر می‌کنم" else "Thinking"
            IslandMode.SPEAKING -> interpreterLabel ?: if (isFa) "پرسی" else "Purrsi"
            IslandMode.VOICE_ERROR -> if (isFa) "خطای صدا" else "Voice error"
            IslandMode.FOCUS -> if (isFa) "تمرکز" else "Focus"
            IslandMode.PRAYER -> prayerCountdown?.label.orEmpty()
            IslandMode.TASBIH -> tasbih?.let { com.purrsi.feature.today.DexTasbih.dhikr(it).let { d -> if (isFa) d.fa else d.en } }.orEmpty()
            IslandMode.CLOCK -> clockLabel(clock, isFa)
            IslandMode.DOWNLOAD -> download?.let { d -> d.title.ifBlank { d.app } }.orEmpty()
            IslandMode.CAPTIONS -> if (isFa) "زیرنویس زنده" else "Live captions"
            IslandMode.RECORDING -> if (isFa) "یادداشت صوتی" else "Voice note"
            IslandMode.MEDIA -> nowPlaying?.title.orEmpty()
            IslandMode.STATUS -> statusText.orEmpty()
            IslandMode.CAT -> if (isFa) "پرسی" else "Purrsi"
            else -> ""
        }
        if (mode == IslandMode.NAV && nav != null) {
            Column(modifier = Modifier.weight(1f).padding(horizontal = 7.dp)) {
                Text(
                    text = nav.primary, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (nav.secondary.isNotBlank()) Text(
                    text = nav.secondary, color = IslandMuted, fontSize = 9.5.sp,
                    style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        } else if (label.isNotEmpty()) {
            if (mode == IslandMode.THINKING) {
                ShimmerText(label, isFa, Modifier.weight(1f, fill = false).padding(horizontal = 6.dp))
            } else {
                Text(
                    text = label,
                    color = if (mode == IslandMode.CAT) IslandMuted else Color(0xFFF3F4F6),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 6.dp)
                )
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        // ---------- trailing ----------
        when (mode) {
            IslandMode.LISTENING -> LiveWaveform(amplitude, IslandGreen, idleMotion = true)
            IslandMode.SPEAKING -> LiveWaveform(amplitude, IslandViolet, idleMotion = true)
            IslandMode.THINKING -> BouncingDots(IslandPurple)
            IslandMode.CONNECTING -> Spinner(IslandPurple)
            IslandMode.FOCUS -> Text(
                text = DexBidi.clock(focusRemainingSecs / 60, focusRemainingSecs % 60, isFa),
                color = IslandAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            IslandMode.MEDIA -> EqualizerBars(playing = nowPlaying?.isPlaying == true, color = IslandBlue)
            IslandMode.TASBIH -> {
                val t = tasbih
                val target = t?.let { com.purrsi.feature.today.DexTasbih.dhikr(it).target } ?: 0
                androidx.compose.animation.AnimatedContent(
                    targetState = t?.count ?: 0,
                    transitionSpec = {
                        (androidx.compose.animation.slideInVertically { it / 2 } + androidx.compose.animation.fadeIn()) togetherWith
                            (androidx.compose.animation.slideOutVertically { -it / 2 } + androidx.compose.animation.fadeOut())
                    },
                    label = "tasbihCount"
                ) { n ->
                    Text(
                        text = DexBidi.num(n, isFa) + "/" + DexBidi.num(target, isFa),
                        color = IslandGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            IslandMode.PRAYER -> Text(
                text = DexBidi.num(prayerCountdown?.minutesLeft ?: 0, isFa) + if (isFa) " دقیقه" else " min",
                color = IslandTeal,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content)
            )
            IslandMode.CLOCK -> ClockTrailing(clock, isFa)
            IslandMode.NAV -> if (nav?.eta.isNullOrBlank()) Box(Modifier.size(6.dp).clip(CircleShape).background(IslandGreen))
            else Text(
                text = nav!!.eta, color = IslandGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content)
            )
            IslandMode.DOWNLOAD -> {
                val d = download
                if (d == null || d.pct < 0) Spinner(IslandBlue)
                else Text(
                    text = DexBidi.num(d.pct, isFa) + (if (isFa) "٪" else "%") +
                        (if (downloadCount > 1) " +" + DexBidi.num(downloadCount - 1, isFa) else ""),
                    color = IslandBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
            }
            IslandMode.CAPTIONS -> Row(verticalAlignment = Alignment.CenterVertically) {
                val hearing = captions?.hearing == true || captions?.busy == true
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (hearing) IslandTeal else IslandMuted.copy(alpha = 0.6f)))
                Spacer(modifier = Modifier.width(5.dp))
                if (captions?.source == com.purrsi.feature.translate.CaptionSource.MEDIA) DexIconMusicNote(size = 12.dp, tint = IslandTeal)
                else DexIconMic(size = 12.dp, tint = IslandTeal)
            }
            IslandMode.RECORDING -> {
                val ms = recording?.elapsedMs ?: 0L
                Text(
                    // "1:23" — no leading zero (reads cleaner in Persian digits)
                    text = DexBidi.ltr(DexBidi.num((ms / 60_000L).toInt(), isFa) + ":" + DexBidi.clock(0, ((ms / 1000L) % 60L).toInt(), isFa).filter { it.isDigit() }.takeLast(2)),
                    color = IslandRed, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = if (isFa) dexFontFamily(true) else FontFamily.Monospace
                )
            }
            // v14.4: a charging phone shows the level right on the resting island (no event needed).
            IslandMode.CAT, IslandMode.IDLE -> if (isCharging && batteryPct in 0..100) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DexIconBolt(size = 11.dp, tint = IslandGreen)
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = DexBidi.num(batteryPct, isFa) + (if (isFa) "٪" else "%"),
                        color = IslandGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                }
            } else Box(Modifier.size(6.dp).clip(CircleShape).background(IslandGreen.copy(alpha = 0.85f)))
            IslandMode.VOICE_ERROR -> Box(Modifier.size(6.dp).clip(CircleShape).background(IslandRed))
            IslandMode.STATUS -> Box(Modifier.size(6.dp).clip(CircleShape).background(IslandPurple))
            else -> Box(Modifier.size(6.dp).clip(CircleShape).background(IslandViolet.copy(alpha = 0.7f)))
        }
    }
}

// ============================================================================================
// Event pop-up (charging, silent mode, notifications…)
// ============================================================================================
@Composable
private fun EventIsland(event: IslandEvent?, isFa: Boolean) {
    if (event == null) return
    val accent = eventAccent(event.kind)
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.42f), accent.copy(alpha = 0.10f)))),
            contentAlignment = Alignment.Center
        ) {
            when (event.kind) {
                IslandEventKind.CHARGING, IslandEventKind.BATTERY_FULL -> DexIconBolt(size = 20.dp, tint = accent)
                IslandEventKind.BATTERY_LOW, IslandEventKind.UNPLUGGED ->
                    DexIconBattery(levelPercent = (event.progress * 100).toInt().coerceIn(0, 100), size = 14.dp, tint = accent)
                IslandEventKind.SILENT, IslandEventKind.VIBRATE, IslandEventKind.RINGER_ON -> DexIconBell(size = 19.dp, tint = accent)
                IslandEventKind.HEADPHONES_ON, IslandEventKind.HEADPHONES_OFF -> DexIconMusicNote(size = 19.dp, tint = accent)
                IslandEventKind.NOTIFICATION -> DexIconChat(size = 19.dp, tint = accent)
                IslandEventKind.REMINDER, IslandEventKind.FOCUS_STARTED, IslandEventKind.FOCUS_DONE -> DexIconClock(size = 19.dp, tint = accent)
                IslandEventKind.STYLE -> DexIconCrown(size = 19.dp, tint = accent)
                IslandEventKind.AIRPLANE_ON, IslandEventKind.AIRPLANE_OFF -> DexIconGlobe(size = 19.dp, tint = accent)
                IslandEventKind.VOICE_ERROR -> Text("!", color = accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
                IslandEventKind.INFO -> DexIconSparkle(size = 19.dp, tint = accent)
                IslandEventKind.DOWNLOAD_DONE -> DexIconCheck(size = 19.dp, tint = accent)
                IslandEventKind.TRANSLATED -> DexIconGlobe(size = 19.dp, tint = accent)
                IslandEventKind.MEMORY -> DexIconCheck(size = 19.dp, tint = accent)
                IslandEventKind.VOICE_NOTE -> DexIconMic(size = 18.dp, tint = accent)
                IslandEventKind.SCREEN -> DexIconEye(size = 18.dp, tint = accent)
                IslandEventKind.GAME_OVER -> DexIconSparkle(size = 18.dp, tint = accent)
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val twoLines = event.kind == IslandEventKind.TRANSLATED || event.kind == IslandEventKind.SCREEN
            Text(
                text = event.title,
                color = Color.White,
                fontSize = if (twoLines) 12.sp else 13.sp,
                lineHeight = if (twoLines) 16.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content),
                maxLines = if (twoLines) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
            if (event.subtitle.isNotBlank()) {
                Text(
                    text = event.subtitle,
                    color = IslandMuted,
                    fontSize = 11.sp,
                    style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (event.progress >= 0f) {
            Spacer(modifier = Modifier.width(10.dp))
            val pct = (event.progress * 100).roundToInt().coerceIn(0, 100)
            val anim = remember(event.id) { Animatable(0f) }
            LaunchedEffect(event.id) { anim.animateTo(event.progress.coerceIn(0f, 1f), tween(900)) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = DexBidi.num(pct, isFa) + "٪".takeIf { isFa }.orEmpty() + "%".takeIf { !isFa }.orEmpty(),
                    color = accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black
                )
                Spacer(modifier = Modifier.height(3.dp))
                Canvas(modifier = Modifier.size(width = 34.dp, height = 14.dp)) {
                    val r = CornerRadius(4.dp.toPx())
                    drawRoundRect(color = Color.White.copy(alpha = 0.35f), size = Size(size.width - 3.dp.toPx(), size.height), cornerRadius = r, style = Stroke(1.4.dp.toPx()))
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.35f),
                        topLeft = Offset(size.width - 2.dp.toPx(), size.height * 0.32f),
                        size = Size(2.dp.toPx(), size.height * 0.36f),
                        cornerRadius = CornerRadius(1.dp.toPx())
                    )
                    val inner = 2.5.dp.toPx()
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(inner, inner),
                        size = Size((size.width - 3.dp.toPx() - inner * 2) * anim.value, size.height - inner * 2),
                        cornerRadius = CornerRadius(2.5.dp.toPx())
                    )
                }
            }
        }
    }
}

// ============================================================================================
// Expanded card
// ============================================================================================
@Composable
private fun ExpandedIsland(
    isFa: Boolean,
    catInside: Boolean,
    liveState: LiveState,
    hasFocus: Boolean,
    focusRemainingSecs: Int,
    nowPlaying: NowPlayingInfo?,
    hasMedia: Boolean,
    beatSyncActive: Boolean,
    batteryPct: Int,
    isCharging: Boolean,
    onCatDropOut: () -> Unit,
    onRecallCatInside: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleFocusTimer: () -> Unit,
    onToggleBeatSync: () -> Unit,
    onCycleSkin: () -> Unit,
    onMediaControl: (String) -> Unit,
    onTriggerPose: (PurrsiPose) -> Unit,
    onPointDemo: () -> Unit,
    onOpenFullHud: () -> Unit,
    compact: Boolean,
    // v1.8.0: the contextual card needs the timer and the prayer countdown that the bar already owns.
    clock: com.purrsi.feature.island.ClockState? = null,
    prayerCountdown: com.purrsi.feature.today.DexPrayerCountdown? = null,
    /** 1.9.1: the island sizes itself to what this content actually measures. */
    onContentHeightPx: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val voiceOn = liveState == LiveState.LISTENING || liveState == LiveState.SPEAKING ||
        liveState == LiveState.THINKING || liveState == LiveState.CONNECTING
    // v14.4: torch state is owned by the action executor, so the tile stays in sync with voice commands.
    val torchOn by produceState(initialValue = PurrsiActionExecutor.isTorchCurrentlyOn) {
        // Voice commands can change the torch outside this composable. Keep the tile in sync
        // while the expanded island is visible, and stop polling when it leaves composition.
        while (true) {
            value = PurrsiActionExecutor.isTorchCurrentlyOn
            delay(500L)
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides if (isFa) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        // The island background is painted here, behind the content, so the content box (below) can be
        // used by DexFitBox and nothing is clipped by a second background pass.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF07070D), Color(0xFF0E0B1A))))
                .padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 6.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp)
        ) {
        DexFitBox(
            modifier = Modifier.fillMaxWidth(),
            minScale = 0.80f,
            onNaturalHeightPx = onContentHeightPx
        ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp)
        ) {
            // header
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 32.dp else 38.dp)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(IslandViolet.copy(alpha = 0.45f), Color.Transparent))),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(width = 32.dp, height = 25.dp)) {
                        drawIntoCanvas { c ->
                            Purrsi3DAtlasEngine.drawNotchHeadPortrait(
                                context = context, canvas = c.nativeCanvas,
                                isListening = liveState == LiveState.LISTENING, listenStep = 0,
                                width = size.width, height = size.height
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(if (compact) 6.dp else 9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isFa) "پرسی" else "Purrsi",
                        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFamily = islandFont(isFa))
                    )
                    val sub = when {
                        liveState == LiveState.LISTENING -> if (isFa) "دارم گوش می‌دم…" else "Listening…"
                        liveState == LiveState.SPEAKING -> if (isFa) "در حال صحبت" else "Speaking"
                        liveState == LiveState.THINKING -> if (isFa) "دارم فکر می‌کنم…" else "Thinking…"
                        catInside -> if (isFa) "توی جزیره قایم شدم · بکش پایین" else "Hiding in the island · pull down"
                        else -> if (isFa) "روی صفحه فعالم" else "Active on screen"
                    }
                    Text(
                        text = sub, color = IslandMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content)
                    )
                }
                if (batteryPct in 0..100) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        if (isCharging) DexIconBolt(size = 11.dp, tint = IslandGreen)
                        DexIconBattery(levelPercent = batteryPct, size = 10.dp, tint = if (batteryPct <= 15) IslandRed else IslandGreen)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(DexBidi.num(batteryPct, isFa), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // media card
            if (hasMedia && nowPlaying != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 5.dp else 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (compact) 30.dp else 38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFFF59E0B)))),
                        contentAlignment = Alignment.Center
                    ) { DexIconMusicNote(size = if (compact) 16.dp else 18.dp, tint = Color.White) }
                    Spacer(modifier = Modifier.width(if (compact) 6.dp else 9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            nowPlaying.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content)
                        )
                        val sub = listOf(nowPlaying.artist, nowPlaying.appName).filter { it.isNotBlank() }.joinToString(" · ")
                        if (sub.isNotBlank()) Text(
                            sub, color = IslandMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content)
                        )
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoundIslandBtn(label = if (isFa) "قبلی" else "Previous", onClick = { onMediaControl("PREV") }, compact = compact) { DexIconSkipPrev(size = 12.dp, tint = Color.White) }
                            RoundIslandBtn(label = if (nowPlaying.isPlaying) (if (isFa) "مکث" else "Pause") else (if (isFa) "پخش" else "Play"), onClick = { onMediaControl("PLAY_PAUSE") }, big = true, compact = compact) {
                                if (nowPlaying.isPlaying) DexIconPause(size = 13.dp, tint = Color.Black) else DexIconPlay(size = 13.dp, tint = Color.Black)
                            }
                            RoundIslandBtn(label = if (isFa) "بعدی" else "Next", onClick = { onMediaControl("NEXT") }, compact = compact) { DexIconSkipNext(size = 12.dp, tint = Color.White) }
                        }
                    }
                }
            }

            if (hasFocus) {
                val prog = DexIslandModel.focusProgress(focusRemainingSecs, PurrsiPreferences.getFocusDurationMinutes(context))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 4.dp else 5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(prog)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(IslandAmber, Color(0xFFA855F7))))
                    )
                }
            }

            // v1.8.0 — one contextual card above the slots. The island now answers "what matters right
            // now" (a prayer inside 15 minutes, a low battery, a running timer, whatever is playing)
            // instead of only offering controls. Precedence lives in DexIslandContext and is unit-tested.
            run {
                val (batt, plug) = remember(batteryPct, isCharging) {
                    batteryPct to isCharging
                }
                val timerOn = clock?.timer?.active == true
                val timerLeftMs = clock?.timer?.leftMs(System.currentTimeMillis()) ?: 0L
                val timerTotalMs = clock?.timer?.totalMs ?: 0L
                val moment = remember(batt, plug, focusRemainingSecs, nowPlaying?.isPlaying, prayerCountdown?.minutesLeft, timerOn, timerLeftMs) {
                    DexIslandContext.decide(
                        timerActive = timerOn,
                        // progress = elapsed share of the countdown, which is what a ring should show
                        timerProgress = if (timerOn && timerTotalMs > 0L) {
                            (1f - (timerLeftMs.toFloat() / timerTotalMs)).coerceIn(0f, 1f)
                        } else 0f,
                        minutesToPrayer = prayerCountdown?.minutesLeft ?: -1,
                        batteryPct = batt,
                        charging = plug,
                        mediaPlaying = nowPlaying?.isPlaying == true,
                        mediaTitle = nowPlaying?.title.orEmpty(),
                        focusActive = hasFocus,
                        focusProgress = if (hasFocus && focusRemainingSecs > 0) {
                            (1f - focusRemainingSecs / (25f * 60f)).coerceIn(0f, 1f)
                        } else 0f,
                        isFa = isFa
                    )
                }
                        // 1.8.2: on a short screen (compactExpanded) the card is not drawn — and neither is any
                // of its spacing. It used to return early *after* an unconditional 6dp Spacer, so the
                // island carried an invisible empty band above the tiles and the computed height was
                // larger than what was actually painted (the dead space under the tiles in the report).
                if (moment.focus != IslandFocus.IDLE && !compact) {
                    IslandMomentCard(moment, isFa)
                }
            }

            // v1.7.0 — the island stops being a toolbar. 17 controls used to live here (three rows of
            // four plus four timer presets), all equally weighted, so nothing was reachable. What is left
            // is ordered by how often it is actually needed mid-task, and slots that cannot do anything
            // right now are not drawn at all (see DexIslandActions for the research behind this).
            val slots = IslandActions.slots(
                hasMedia = nowPlaying != null,
                hasReplyTarget = false,
                torchAvailable = true,
                timerActive = false,
                purrsiCanSpeak = true,
                isExpanded = !compact
            )
            val gap = if (compact) 5.dp else 7.dp
            if (slots.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    // 1.9.1 regression fix: this row had `Modifier.weight(1f, fill = false)`. Inside
                    // DexFitBox the column is measured with an *unbounded* height, and a weighted child
                    // in an unbounded column resolves to zero height — the control row was measured,
                    // laid out, and invisible. That is the empty island in the report. It wraps its
                    // content now; vertical placement is the fit box's job.
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    slots.forEach { slot ->
                        // Explicit types: a `when` that returns Triples of lambdas infers Function0<Any>
                        // as soon as one branch returns a value (toggleTorchDirect returns Boolean).
                        val label: String
                        val tint: Color
                        val action: () -> Unit
                        val spec = when (slot) {
                            IslandSlot.MUTE -> Triple(
                                if (voiceOn) (if (isFa) "قطع" else "Stop") else (if (isFa) "صدا" else "Voice"),
                                IslandGreen, onToggleVoice as () -> Unit
                            )
                            // 1.9.2: «فرمان» used to call onOpenFullHud, which only opened the command
                            // bar *window* under the island — from inside the island that looked like a
                            // tap that did nothing. It now closes the island and enters voice, which is
                            // how a command is actually given.
                            IslandSlot.SHOT -> Triple(if (isFa) "فرمان" else "Ask", IslandPurple, onToggleVoice as () -> Unit)
                            IslandSlot.TORCH -> Triple(if (isFa) "چراغ" else "Torch", IslandAmber,
                                // The toggle itself always worked; the tile never reflected it because
                                // the state below was hard-coded false. It reads the real state now.
                                { PurrsiActionExecutor.toggleTorchDirect(context); Unit })
                            IslandSlot.TIMER -> Triple(
                                if (hasFocus) DexBidi.clock(focusRemainingSecs / 60, focusRemainingSecs % 60, isFa) else (if (isFa) "تمرکز" else "Focus"),
                                IslandAmber, onToggleFocusTimer as () -> Unit
                            )
                            IslandSlot.MUSIC -> Triple(if (isFa) "پخش" else "Play", IslandBlue,
                                { onMediaControl("PLAY_PAUSE"); Unit })
                            IslandSlot.REPLY -> Triple(if (isFa) "پاسخ" else "Reply", IslandPurple, onOpenFullHud as () -> Unit)
                        }
                        label = spec.first
                        tint = spec.second
                        action = spec.third
                        IslandTile(
                            label = label,
                            active = when (slot) {
                                IslandSlot.MUTE -> voiceOn
                                IslandSlot.TIMER -> hasFocus
                                IslandSlot.TORCH -> torchOn
                                else -> false
                            },
                            accent = tint, modifier = Modifier.weight(1f), onClick = action,
                            compact = compact, toggle = slot == IslandSlot.MUTE || slot == IslandSlot.TIMER,
                            isFa = isFa
                        ) {
                            when (slot) {
                                IslandSlot.MUTE -> if (voiceOn) DexIconStop(size = 15.dp, tint = Color.White) else DexIconMic(size = 15.dp, tint = IslandGreen)
                                IslandSlot.SHOT, IslandSlot.REPLY -> DexIconChat(size = 15.dp, tint = tint)
                                IslandSlot.TORCH -> DexIconTorch(size = 15.dp, tint = tint)
                                IslandSlot.TIMER -> DexIconClock(size = 15.dp, tint = tint)
                                IslandSlot.MUSIC -> if (nowPlaying?.isPlaying == true) DexIconPause(size = 13.dp, tint = Color.White) else DexIconPlay(size = 13.dp, tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
        }
        }
    }
}

/** One-tap timer preset inside the expanded island. */
@Composable
private fun QuickTimerTile(mins: Int, isFa: Boolean, modifier: Modifier, compact: Boolean, onClick: () -> Unit) {
    IslandTile(
        label = if (isFa) DexBidi.num(mins, true) + " دقیقه" else "$mins min",
        active = false, accent = IslandOrange, modifier = modifier, onClick = onClick, compact = compact, isFa = isFa
    ) { DexIconClock(size = 15.dp, tint = IslandOrange) }
}

@Composable
private fun IslandTile(
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit,
    compact: Boolean = false,
    toggle: Boolean = false,
    isFa: Boolean = false,
    icon: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (active) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.07f), RoundedCornerShape(14.dp))
            .semantics {
                contentDescription = label
                if (toggle) stateDescription = if (active) (if (isFa) "فعال" else "On") else (if (isFa) "غیرفعال" else "Off")
                role = if (toggle) Role.Switch else Role.Button
            }
            .clickable(role = if (toggle) Role.Switch else Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .heightIn(min = 48.dp)
            .padding(vertical = if (compact) 4.dp else 7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 21.dp else 26.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(accent.copy(alpha = if (active) 0.45f else 0.22f), Color.Transparent))),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(modifier = Modifier.height(if (compact) 2.dp else 3.dp))
        Text(label, color = if (active) Color.White else Color(0xFFD1D5DB), fontSize = if (compact) 9.sp else 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RoundIslandBtn(label: String, onClick: () -> Unit, big: Boolean = false, compact: Boolean = false, icon: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = label; role = Role.Button }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(if (compact) { if (big) 27.dp else 23.dp } else { if (big) 32.dp else 27.dp }).clip(CircleShape)
                .background(if (big) Color.White else Color.White.copy(alpha = 0.10f))
        ) { icon() }
    }
}

// ============================================================================================
// Live visuals (only animate while visible — the idle island is completely static)
// ============================================================================================
@Composable
private fun LiveWaveform(amplitude: () -> Float, color: Color, idleMotion: Boolean) {
    val t = rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(900, easing = LinearEasing)), label = "wavePhase")
    // smoothed amplitude so bars glide instead of flickering
    var smooth by remember { mutableFloatStateOf(0f) }
    Canvas(modifier = Modifier.size(width = 30.dp, height = 18.dp)) {
        val target = amplitude().coerceIn(0f, 1f)
        smooth += (target - smooth) * 0.35f
        val bars = 5
        val gap = size.width / (bars * 2f - 1f)
        val weights = floatArrayOf(0.55f, 0.85f, 1f, 0.8f, 0.6f)
        for (i in 0 until bars) {
            val wobble = if (idleMotion) (sin(phase + i * 1.1f) * 0.5f + 0.5f) * 0.22f else 0f
            val level = (0.16f + wobble + smooth * 0.9f * weights[i]).coerceIn(0.12f, 1f)
            val h = size.height * level
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(color, color.copy(alpha = 0.55f)), startY = (size.height - h) / 2f, endY = (size.height + h) / 2f),
                topLeft = Offset(i * gap * 2f, (size.height - h) / 2f),
                size = Size(gap, h),
                cornerRadius = CornerRadius(gap / 2f)
            )
        }
    }
}

@Composable
private fun EqualizerBars(playing: Boolean, color: Color, barCount: Int = 4, width: Dp = 22.dp, height: Dp = 14.dp) {
    if (!playing) {
        Canvas(modifier = Modifier.size(width = width, height = height)) {
            val gap = size.width / (barCount * 2f - 1f)
            for (i in 0 until barCount) {
                val h = size.height * 0.22f
                drawRoundRect(color.copy(alpha = 0.6f), Offset(i * gap * 2f, size.height - h), Size(gap, h), CornerRadius(gap / 2f))
            }
        }
        return
    }
    val t = rememberInfiniteTransition(label = "eq")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "eqPhase")
    Canvas(modifier = Modifier.size(width = width, height = height)) {
        val gap = size.width / (barCount * 2f - 1f)
        for (i in 0 until barCount) {
            val v = 0.25f + 0.75f * abs(sin(phase * (1f + i * 0.37f) + i * 0.9f))
            val h = size.height * v
            drawRoundRect(color, Offset(i * gap * 2f, size.height - h), Size(gap, h), CornerRadius(gap / 2f))
        }
    }
}

@Composable
private fun BouncingDots(color: Color) {
    val t = rememberInfiniteTransition(label = "dots")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "dotsPhase")
    Canvas(modifier = Modifier.size(width = 26.dp, height = 14.dp)) {
        val r = size.height * 0.16f
        for (i in 0 until 3) {
            val y = size.height / 2f - sin(phase - i * 0.9f).coerceAtLeast(0f) * size.height * 0.3f
            val a = 0.45f + 0.55f * sin(phase - i * 0.9f).coerceAtLeast(0f)
            drawCircle(color.copy(alpha = a), r, Offset(r + i * (size.width - 2 * r) / 2f, y))
        }
    }
}

@Composable
private fun Spinner(color: Color) {
    val t = rememberInfiniteTransition(label = "spin")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "spinRot")
    Canvas(modifier = Modifier.size(16.dp)) {
        val sw = 2.2.dp.toPx()
        drawCircle(color.copy(alpha = 0.18f), radius = size.minDimension / 2f - sw / 2f, style = Stroke(sw))
        drawArc(
            brush = Brush.sweepGradient(listOf(Color.Transparent, color)),
            startAngle = rot, sweepAngle = 260f, useCenter = false,
            topLeft = Offset(sw / 2f, sw / 2f), size = Size(size.width - sw, size.height - sw),
            style = Stroke(sw, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun FocusRing(progress: Float, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 2.6.dp.toPx()
        val inset = sw / 2f
        drawCircle(IslandAmber.copy(alpha = 0.18f), radius = this.size.minDimension / 2f - inset, style = Stroke(sw))
        drawArc(
            color = IslandAmber,
            startAngle = -90f, sweepAngle = 360f * progress.coerceIn(0f, 1f), useCenter = false,
            topLeft = Offset(inset, inset), size = Size(this.size.width - sw, this.size.height - sw),
            style = Stroke(sw, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun ShimmerText(text: String, isFa: Boolean, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "shimmerX")
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
        style = TextStyle(
            fontFamily = islandFont(isFa),
            textDirection = TextDirection.Content,
            brush = Brush.linearGradient(
                colors = listOf(IslandMuted, Color.White, IslandPurple, IslandMuted),
                start = Offset(x * 300f - 150f, 0f),
                end = Offset(x * 300f + 150f, 0f)
            )
        )
    )
}

// ============================================================================================
// v13.12 (wave 3) — timer / stopwatch, Maps navigation and download live activities
// ============================================================================================
private val IslandOrange = Color(0xFFFB923C)

private fun clockRunning(c: com.purrsi.feature.island.ClockState): Boolean =
    if (c.showsTimer) !c.timer.paused else c.stopwatch.running

/** Wall-clock "now" that re-composes every [periodMs] while [running]. */
@Composable
private fun rememberTickingNow(running: Boolean, periodMs: Long): Long {
    val st = androidx.compose.runtime.produceState(System.currentTimeMillis(), running, periodMs) {
        value = System.currentTimeMillis()
        while (running) {
            delay(periodMs)
            value = System.currentTimeMillis()
        }
    }
    return st.value
}

private fun clockLabel(clock: com.purrsi.feature.island.ClockState?, isFa: Boolean): String {
    val c = clock ?: return ""
    return if (c.showsTimer) {
        val base = c.timer.label.ifBlank { if (isFa) "تایمر" else "Timer" }
        if (c.timer.paused) (if (isFa) "$base (مکث)" else "$base (paused)") else base
    } else {
        val base = if (isFa) "کرنومتر" else "Stopwatch"
        val laps = c.stopwatch.laps.size
        val withLaps = if (laps > 0) (if (isFa) "$base، دور ${DexBidi.num(laps, true)}" else "$base · lap $laps") else base
        if (!c.stopwatch.running) (if (isFa) "$withLaps (مکث)" else "$withLaps (paused)") else withLaps
    }
}

@Composable
private fun LiveRing(progress: Float, color: Color, size: Dp, content: @Composable () -> Unit = {}) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val sw = 2.4.dp.toPx()
            val inset = sw / 2f
            drawCircle(color.copy(alpha = 0.20f), radius = this.size.minDimension / 2f - inset, style = Stroke(sw))
            drawArc(
                color = color,
                startAngle = -90f, sweepAngle = 360f * progress.coerceIn(0f, 1f), useCenter = false,
                topLeft = Offset(inset, inset), size = Size(this.size.width - sw, this.size.height - sw),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
        content()
    }
}

@Composable
private fun ClockLeading(clock: com.purrsi.feature.island.ClockState?) {
    val c = clock ?: return
    val now = rememberTickingNow(clockRunning(c), 500L)
    if (c.showsTimer) {
        LiveRing(c.timer.progress(now), IslandOrange, 22.dp) { DexIconClock(size = 12.dp, tint = IslandOrange) }
    } else {
        LiveRing((c.stopwatch.elapsed(now) % 60_000L) / 60_000f, IslandOrange, 22.dp) { DexIconClock(size = 12.dp, tint = IslandOrange) }
    }
}

@Composable
private fun ClockTrailing(clock: com.purrsi.feature.island.ClockState?, isFa: Boolean) {
    val c = clock ?: return
    val running = clockRunning(c)
    val now = rememberTickingNow(running, 250L)
    val txt = if (c.showsTimer) {
        val left = c.timer.leftMs(now)
        com.purrsi.feature.island.DexTimers.clock(((left + 999L) / 1000L) * 1000L)
    } else {
        val e = c.stopwatch.elapsed(now)
        com.purrsi.feature.island.DexTimers.clock(e)
    }
    Text(
        text = DexBidi.ltr(if (isFa) DexBidi.toPersianDigits(txt) else txt),
        color = if (running) IslandOrange else IslandMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        maxLines = 1
    )
}

/** Tiny bubble text: whole minutes left / elapsed (seconds in the last minute of a timer). */
@Composable
private fun ClockBubble(clock: com.purrsi.feature.island.ClockState?, isFa: Boolean) {
    val c = clock ?: return
    val now = rememberTickingNow(clockRunning(c), 1_000L)
    val txt = if (c.showsTimer) {
        val left = c.timer.leftMs(now)
        if (left < 60_000L) DexBidi.num(((left + 999L) / 1000L).toInt(), isFa) + "″"
        else DexBidi.num(((left + 59_999L) / 60_000L).toInt(), isFa) + "′"
    } else DexBidi.num((c.stopwatch.elapsed(now) / 60_000L).toInt(), isFa) + "′"
    Text(txt, color = IslandOrange, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** Maps' own turn arrow (tinted white when it is a transparent silhouette), else a glyph from the text. */
@Composable
private fun NavArrow(nav: com.purrsi.feature.island.DexNav?, size: Dp) {
    val n = nav ?: return
    val bmp = n.arrow
    if (bmp != null && !bmp.isRecycled) {
        val img = remember(bmp) { bmp.asImageBitmap() }
        val isMask = remember(bmp) { runCatching { (bmp.getPixel(0, 0) ushr 24) == 0 }.getOrDefault(false) }
        androidx.compose.foundation.Image(
            bitmap = img, contentDescription = null, modifier = Modifier.size(size),
            colorFilter = if (isMask) androidx.compose.ui.graphics.ColorFilter.tint(Color.White) else null
        )
    } else {
        Text(n.glyph, color = Color.White, fontSize = (size.value * 0.72f).sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

// ============================================================================================
// v14.0 — voice-note recording dot + «ستاره بگیر» playfield
// ============================================================================================
@Composable
private fun RecDot(size: Dp) {
    val t = rememberInfiniteTransition(label = "recDot")
    val a by t.animateFloat(
        initialValue = 1f, targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(650, easing = LinearEasing), RepeatMode.Reverse),
        label = "recDotAlpha"
    )
    Box(Modifier.size(size).graphicsLayer { alpha = a }.clip(CircleShape).background(IslandRed))
}

private fun starPath(cx: Float, cy: Float, r: Float): androidx.compose.ui.graphics.Path {
    val p = androidx.compose.ui.graphics.Path()
    for (i in 0 until 10) {
        val rad = if (i % 2 == 0) r else r * 0.45f
        val ang = -PI / 2 + i * PI / 5
        val x = cx + (rad * kotlin.math.cos(ang)).toFloat()
        val y = cy + (rad * sin(ang)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

@Composable
private fun GameIsland(game: com.purrsi.feature.pet.StarGameState?, isFa: Boolean) {
    val g = game ?: return
    val font = TextStyle(fontFamily = islandFont(isFa), textDirection = TextDirection.Content)
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            // soft playfield rail
            drawRoundRect(
                color = Color.White.copy(alpha = 0.05f),
                topLeft = Offset(size.width * (com.purrsi.feature.pet.StarGameRules.MIN_X - 0.05f), size.height * 0.14f),
                size = Size(size.width * (com.purrsi.feature.pet.StarGameRules.MAX_X - com.purrsi.feature.pet.StarGameRules.MIN_X + 0.10f), size.height * 0.72f),
                cornerRadius = CornerRadius(size.height * 0.36f)
            )
            g.stars.forEach { st ->
                val age = st.ageFraction(g.now)
                val grow = if (age < 0.15f) age / 0.15f else 1f
                val fade = if (age > 0.7f) 1f - (age - 0.7f) / 0.3f else 1f
                val r = 11.dp.toPx() * (0.55f + 0.45f * grow)
                val c = if (st.golden) Color(0xFFFFC53D) else Color(0xFFFFF4C2)
                val cx = st.x * size.width
                val cy = st.y * size.height
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.45f * fade), Color.Transparent), Offset(cx, cy), r * 2.1f), r * 2.1f, Offset(cx, cy))
                drawPath(starPath(cx, cy, r), c.copy(alpha = fade))
            }
        }
        // score (left)
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(DexBidi.num(g.score, isFa), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1)
            Text(if (isFa) "امتیاز" else "score", color = IslandMuted, fontSize = 9.sp, style = font, maxLines = 1)
        }
        // time + best (right)
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val waiting = g.now < g.startedAt
            Text(
                if (waiting) (if (isFa) "آماده" else "Ready") else DexBidi.num(g.secondsLeft, isFa),
                color = if (!waiting && g.secondsLeft <= 5) IslandRed else IslandAmber,
                fontSize = if (waiting) 13.sp else 18.sp, fontWeight = FontWeight.Black, style = font, maxLines = 1
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                DexIconCrown(size = 9.dp, tint = Color(0xFFFFC53D))
                Spacer(Modifier.width(2.dp))
                Text(DexBidi.num(g.best, isFa), color = IslandMuted, fontSize = 9.sp, maxLines = 1)
            }
        }
        // "+N" pop
        val pop = g.pop
        if (pop != null && g.now - g.popAt in 0L..650L) {
            val k = (g.now - g.popAt) / 650f
            Text(
                "+" + DexBidi.num(pop.third, isFa),
                color = if (pop.third > 1) Color(0xFFFFC53D) else Color.White,
                fontSize = 12.sp, fontWeight = FontWeight.Black,
                modifier = Modifier
                    .layout { m, c ->
                        val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
                        layout(c.maxWidth, c.maxHeight) {
                            p.place(
                                (pop.first * c.maxWidth - p.width / 2f).roundToInt(),
                                (pop.second * c.maxHeight - p.height - k * 14.dp.toPx()).roundToInt().coerceAtLeast(0)
                            )
                        }
                    }
                    .graphicsLayer { alpha = 1f - k }
            )
        }
    }
}

/**
 * v1.8.0 — one line of island that is actually about the moment. Deliberately small: a dot, a
 * headline, a caption and (when there is one) a progress bar. No buttons here — the button row below
 * is still the control surface; this is the *why*.
 */
@Composable
private fun IslandMomentCard(moment: IslandMoment, isFa: Boolean) {
    val tint = when (moment.focus) {
        IslandFocus.PRAYER -> IslandGreen
        IslandFocus.BATTERY_LOW -> IslandOrange
        IslandFocus.MEDIA -> IslandBlue
        IslandFocus.CHARGING -> IslandGreen
        IslandFocus.FOCUS -> IslandAmber
        IslandFocus.TIMER -> IslandAmber
        IslandFocus.IDLE -> IslandPurple
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        // the icon is a tiny canvas glyph so the card needs no painter per state
        Canvas(Modifier.size(14.dp)) {
            when (moment.focus) {
                IslandFocus.BATTERY_LOW, IslandFocus.CHARGING -> {
                    drawRoundRect(
                        tint, cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
                        topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.16f, size.height * 0.28f),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.56f, size.height * 0.44f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.width * 0.1f)
                    )
                    if (moment.progress > 0f) {
                        drawRect(
                            tint.copy(alpha = 0.85f),
                            topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.22f, size.height * 0.36f),
                            size = androidx.compose.ui.geometry.Size(size.width * 0.44f * moment.progress, size.height * 0.28f)
                        )
                    }
                }
                IslandFocus.PRAYER -> {
                    drawCircle(tint.copy(alpha = 0.9f), size.minDimension * 0.34f, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f))
                    drawCircle(
                        color = tint.copy(alpha = 0.5f),
                        radius = size.minDimension * 0.42f,
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.width * 0.08f)
                    )
                }
                IslandFocus.MEDIA -> {
                    repeat(3) { i ->
                        val h = size.height * (0.35f + 0.2f * ((i * 7) % 3))
                        drawRoundRect(
                            tint, cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f, 1.5f),
                            topLeft = androidx.compose.ui.geometry.Offset(size.width * (0.2f + i * 0.24f), (size.height - h) / 2f),
                            size = androidx.compose.ui.geometry.Size(size.width * 0.12f, h)
                        )
                    }
                }
                else -> {
                    drawCircle(tint, size.minDimension * 0.44f, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            moment.sub,
            color = tint.copy(alpha = 0.95f), fontSize = 10.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(6.dp))
        Text(
            moment.headline,
            color = Color.White.copy(alpha = 0.92f), fontSize = 11.sp, fontWeight = FontWeight.Black,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        if (moment.progress >= 0f) {
            Canvas(Modifier.width(46.dp).height(4.dp)) {
                val h = size.height
                drawRoundRect(Color.White.copy(alpha = 0.16f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2, h / 2))
                drawRoundRect(
                    tint, size = androidx.compose.ui.geometry.Size(size.width * moment.progress.coerceIn(0f, 1f), h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2, h / 2)
                )
            }
        }
    }
}
