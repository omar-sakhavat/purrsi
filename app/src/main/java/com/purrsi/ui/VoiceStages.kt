package com.purrsi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.CompanionVitality
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.live.DexLiveCameraActivity
import com.purrsi.live.LiveState
import com.purrsi.physics.SoftBodySnapshot
import com.purrsi.ui.skin.DexHomeActions
import com.purrsi.ui.skin.DexHomeState
import com.purrsi.ui.skin.DexSkinHome
import com.purrsi.ui.skin.DexSkinState
import com.purrsi.ui.skin.dexPill
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke

@Composable
internal fun CompanionVoiceStage(
    liveState: LiveState,
    amplitudeState: androidx.compose.runtime.FloatState,
    isSpeechDetected: Boolean,
    liveError: String?,
    liveAction: String?,
    activePose: PurrsiPose,
    stageSoftBodyState: androidx.compose.runtime.State<SoftBodySnapshot>,
    stageSpeech: String?,
    vitality: com.purrsi.data.CompanionVitality,
    accessory: PurrsiAccessory,
    beatSyncActive: Boolean,
    isScreenPetActive: Boolean,
    catInsideNotch: Boolean,
    focusRemainingSecs: Int,
    hasOverlayPermission: Boolean,
    isFa: Boolean,
    onForceSendVoice: () -> Unit,
    onTouchPurrsi: (Float, Float) -> Unit,
    onToggleNotchDock: () -> Unit,
    onToggleFocus: () -> Unit,
    onCycleStyle: () -> Unit,
    onClipboardAnalyze: () -> Unit,
    onRequestOverlayPerm: () -> Unit,
    voiceRunning: Boolean = false,
    onMic: () -> Unit = {},
    onChat: () -> Unit = {},
    onPet: () -> Unit = {},
    onShowPanel: () -> Unit = { onToggleNotchDock() },
    onToggleMotion: () -> Unit = { onCycleStyle() },
    onToggleDance: () -> Unit = { onPet() },
    // v1.8.0: the «روزِ پرسی» card is the door to the pet sheet (identity, care, shop, week).
    onOpenPetCard: () -> Unit = {},
    /** v1.8.0: «ببین» tile → the see-and-ask sheet. */
    onOpenSee: () -> Unit = {}
) {
    val stageSkin = com.purrsi.ui.skin.DexSkinState.skin
    if (stageSkin != com.purrsi.ui.skin.DexSkin.CLASSIC) {
        SkinnedVoiceStage(
            skin = stageSkin, liveState = liveState, amplitudeState = amplitudeState, isSpeechDetected = isSpeechDetected,
            liveError = liveError, liveAction = liveAction, activePose = activePose, stageSoftBodyState = stageSoftBodyState,
            stageSpeech = stageSpeech, vitality = vitality, accessory = accessory, beatSyncActive = beatSyncActive,
            isScreenPetActive = isScreenPetActive, catInsideNotch = catInsideNotch, focusRemainingSecs = focusRemainingSecs,
            hasOverlayPermission = hasOverlayPermission, isFa = isFa, onForceSendVoice = onForceSendVoice,
            onTouchPurrsi = onTouchPurrsi, onToggleNotchDock = onToggleNotchDock, onToggleFocus = onToggleFocus,
            onCycleStyle = onCycleStyle, onClipboardAnalyze = onClipboardAnalyze, onRequestOverlayPerm = onRequestOverlayPerm,
            voiceRunning = voiceRunning, onMic = onMic, onChat = onChat, onPet = onPet,
            onShowPanel = onShowPanel, onToggleMotion = onToggleMotion, onToggleDance = onToggleDance,
            onOpenPetCard = onOpenPetCard, onOpenSee = onOpenSee
        )
        return
    }
    // v14.3.7: on a small screen or a large system font the classic stage was taller than the
    // viewport, so the last row of quick actions was cut off. Scroll it once it no longer fits.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    // v14.3.7: a 1.8x system font made the stage taller than the screen, so the quick actions were
    // cut off. The hero, the pedestal and the dot matrix shrink a little on a large font.
    val bigFont = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
    ) {
        if (!stageSpeech.isNullOrBlank() || !liveAction.isNullOrBlank()) {
            PurrsiSpeechBubble(
                text = (liveAction ?: stageSpeech).orEmpty(),
                onDismiss = {},
                modifier = Modifier.padding(bottom = 6.dp)
            )
        } else {
            // Subtle, Glassmorphic Companion Vitality Capsule (tappable -> opens Studio)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .clip(dexPill())
                    .background(
                        Brush.horizontalGradient(
                            listOf(dexSurf(Color(0xFF1B1430)).copy(alpha = 0.95f), dexSurf(Color(0xFF101820)).copy(alpha = 0.95f))
                        )
                    )
                    .border(
                        1.dp,
                        Brush.horizontalGradient(listOf(DexPurpleBright.copy(alpha = 0.55f), DexTealDot.copy(alpha = 0.45f))),
                        dexPill()
                    )
                    .clickable(onClick = onCycleStyle)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (focusRemainingSecs > 0) Color(0xFFF59E0B) else DexTealDot
                        )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isFa) {
                        "${vitality.moodFa} · ${DexBidi.num(vitality.energy, true)}٪ انرژی"
                    } else {
                        "${vitality.moodEn} · ${vitality.energy}% Energy"
                    },
                    color = DexTextPrimary.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.width(8.dp))
                com.purrsi.ui.DexEnergyMeter(energy = vitality.energy)
            }
        }

        // Living Purrsi Stage with 3D Pedestal Halo & 4-Zone Touch Sensitivity
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.pointerInput(isFa) {
                detectTapGestures { offset ->
                    val nx = if (size.width > 0) (offset.x / size.width).coerceIn(0f, 1f) else 0.5f
                    val ny = if (size.height > 0) (offset.y / size.height).coerceIn(0f, 1f) else 0.6f
                    onTouchPurrsi(nx, ny)
                }
            }
        ) {
            com.purrsi.ui.DexStageHudRing(
                liveState = liveState,
                isFocusActive = focusRemainingSecs > 0,
                sizeDp = if (bigFont) 180.dp else 226.dp
            )
            com.purrsi.ui.PurrsiStagePedestalHalo(
                liveState = liveState,
                isFocusActive = focusRemainingSecs > 0,
                sizeDp = if (bigFont) 140.dp else 176.dp
            )
            StageSpriteHost(
                pose = activePose,
                liveState = liveState,
                amplitudeState = amplitudeState,
                softBodyState = stageSoftBodyState,
                accessory = accessory,
                beatSyncActive = beatSyncActive
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        StageVisualizerHost(
            liveState = liveState,
            amplitudeState = amplitudeState,
            matrixSize = if (bigFont) 108.dp else 144.dp
        )

        Spacer(modifier = Modifier.height(12.dp))

        val statusLabel = when {
            liveState == LiveState.ERROR && !liveError.isNullOrBlank() -> liveError
            liveState == LiveState.CONNECTING -> if (isFa) "در حال اتصال..." else "Connecting..."
            liveState == LiveState.LISTENING && isSpeechDetected -> if (isFa) "در حال دریافت صدا..." else "Listening to you..."
            liveState == LiveState.LISTENING -> if (isFa) "بفرمایید، می‌شنوم" else "Listening..."
            liveState == LiveState.THINKING -> if (isFa) "در حال پردازش..." else "Thinking..."
            liveState == LiveState.SPEAKING -> if (isFa) "پرسی در حال پاسخ..." else "Speaking..."
            isScreenPetActive -> if (isFa) "پرسی روی صفحه فعال است" else "Active over other apps"
            else -> if (isFa) "برای مکالمه صوتی روی میکروفون بزنید" else "Tap the microphone to start talking"
        }

        val statusColor = when {
            liveState == LiveState.ERROR -> Color(0xFFF87171)
            liveState == LiveState.LISTENING && isSpeechDetected -> DexTealDot
            liveState == LiveState.LISTENING -> DexTealDot.copy(alpha = 0.85f)
            liveState == LiveState.THINKING || liveState == LiveState.CONNECTING -> Color(0xFF93C5FD)
            liveState == LiveState.SPEAKING -> DexPurpleGlow
            else -> DexTextMuted
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)
        ) {
            com.purrsi.ui.DexHudRule(
                color = if (liveState == LiveState.IDLE) DexPurpleBright.copy(alpha = 0.6f) else statusColor,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = statusLabel,
                color = statusColor,
                fontSize = 12.sp,
                style = TextStyle(
                    fontFamily = dexFontFamily(isFa),
                    textDirection = TextDirection.Content
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(4f, fill = false).padding(horizontal = 10.dp)
            )
            com.purrsi.ui.DexHudRule(
                color = if (liveState == LiveState.IDLE) DexPurpleBright.copy(alpha = 0.6f) else statusColor,
                modifier = Modifier.weight(1f),
                flip = true
            )
        }

        // v14.3.5: Gemini-Live-style camera while talking
        if (liveState == LiveState.LISTENING || liveState == LiveState.THINKING || liveState == LiveState.SPEAKING) {
            val camCtx = androidx.compose.ui.platform.LocalContext.current
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isFa) "نشان دادن با دوربین" else "Show with camera",
                color = DexTextPrimary,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(dexPill())
                    .background(DexSurface)
                    .border(1.dp, DexBorder, dexPill())
                    .clickable { com.purrsi.live.DexLiveCameraActivity.open(camCtx) }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        if (liveState == LiveState.LISTENING) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(dexPill())
                    .background(if (isSpeechDetected) DexTealDot.copy(alpha = 0.18f) else DexSurface)
                    .border(
                        1.dp,
                        if (isSpeechDetected) DexTealDot else DexBorder,
                        dexPill()
                    )
                    .clickable(onClick = onForceSendVoice)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                DexIconSend(size = 12.dp, tint = if (isSpeechDetected) DexTealDot else DexPurpleGlow)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isFa) "پایان صحبت و ارسال" else "Send Now",
                    color = if (isSpeechDetected) DexTealDot else DexTextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } else if (!hasOverlayPermission) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(dexShape(10.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexPurple.copy(alpha = 0.6f), dexShape(10.dp))
                    .clickable(onClick = onRequestOverlayPerm)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = if (isFa) "فعال‌سازی مجوز نمایش روی برنامه‌ها" else "Enable Overlay Permission",
                    color = DexPurpleGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Clean, Evenly-Spaced 4-Action Utility Row (Zero Clutter)
        val focusTitle = if (focusRemainingSecs > 0) {
            DexBidi.clock(focusRemainingSecs / 60, focusRemainingSecs % 60, isFa)
        } else {
            if (isFa) "تمرکز" else "Focus"
        }
        // v14.3.7: four pills on one row cut the labels at a large font, so they wrap to two rows.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (bigFont) 2 else 4,
            modifier = Modifier.fillMaxWidth()
        ) {
            StageQuickPill(
                label = if (catInsideNotch) {
                    if (isFa) "پایین آوردن" else "Drop Down"
                } else {
                    if (isFa) "کپسول بالا" else "Top Bar"
                },
                active = catInsideNotch,
                modifier = Modifier.weight(1f),
                onClick = onToggleNotchDock
            ) {
                PixelPurrsiMark(size = 11.dp)
            }
            StageQuickPill(
                label = focusTitle,
                active = focusRemainingSecs > 0,
                modifier = Modifier.weight(1f),
                onClick = onToggleFocus
            ) {
                DexIconClock(size = 12.dp, tint = if (focusRemainingSecs > 0) Color(0xFFF59E0B) else DexTextMuted)
            }
            StageQuickPill(
                label = if (accessory == PurrsiAccessory.NONE) {
                    if (isFa) "ظاهر" else "Style"
                } else {
                    accessory.localized(isFa)
                },
                active = accessory != PurrsiAccessory.NONE,
                modifier = Modifier.weight(1f),
                onClick = onCycleStyle
            ) {
                DexIconCrown(size = 12.dp, tint = if (accessory != PurrsiAccessory.NONE) Color(0xFFFBBF24) else DexTextMuted)
            }
            StageQuickPill(
                label = if (isFa) "کلیپ‌بورد" else "Clipboard",
                active = false,
                modifier = Modifier.weight(1f),
                onClick = onClipboardAnalyze
            ) {
                DexIconCopy(size = 12.dp, tint = DexTextMuted)
            }
        }
    }
    }
}

/** v13.7: the home stage for every non-classic skin (hero, chip, status and tiles drawn per skin). */
@Composable
internal fun SkinnedVoiceStage(
    skin: com.purrsi.ui.skin.DexSkin,
    liveState: LiveState,
    amplitudeState: androidx.compose.runtime.FloatState,
    isSpeechDetected: Boolean,
    liveError: String?,
    liveAction: String?,
    activePose: PurrsiPose,
    stageSoftBodyState: androidx.compose.runtime.State<SoftBodySnapshot>,
    stageSpeech: String?,
    vitality: com.purrsi.data.CompanionVitality,
    accessory: PurrsiAccessory,
    beatSyncActive: Boolean,
    isScreenPetActive: Boolean,
    catInsideNotch: Boolean,
    focusRemainingSecs: Int,
    hasOverlayPermission: Boolean,
    isFa: Boolean,
    onForceSendVoice: () -> Unit,
    onTouchPurrsi: (Float, Float) -> Unit,
    onToggleNotchDock: () -> Unit,
    onToggleFocus: () -> Unit,
    onCycleStyle: () -> Unit,
    onClipboardAnalyze: () -> Unit,
    onRequestOverlayPerm: () -> Unit,
    voiceRunning: Boolean = false,
    onMic: () -> Unit = {},
    onChat: () -> Unit = {},
    onPet: () -> Unit = {},
    // v1.6.1: real handlers for the overlay panel toggles; each falls back to a control we already have.
    onShowPanel: () -> Unit = { onToggleNotchDock() },
    onToggleMotion: () -> Unit = { onCycleStyle() },
    onToggleDance: () -> Unit = { onPet() },
    // v1.8.0: the «روزِ پرسی» card is the door to the pet sheet (identity, care, shop, week).
    onOpenPetCard: () -> Unit = {},
    /** v1.8.0: «ببین» tile → the see-and-ask sheet. */
    onOpenSee: () -> Unit = {}
) {
    // 1.8.1: the stage drew the same advisory twice in a row (the skinned theme paints an oversized
    // banner *and* the status card above), so the home screen read as duplicated text. The banner is
    // suppressed when it duplicates the status line — the card is the one that stays.
    val idleAdvisory = if (isFa) "برای مکالمه صوتی روی میکروفون بزنید" else "Tap the microphone to start talking"
    val statusLabel = when {
        liveState == LiveState.ERROR && !liveError.isNullOrBlank() -> liveError
        liveState == LiveState.CONNECTING -> if (isFa) "در حال اتصال..." else "Connecting..."
        liveState == LiveState.LISTENING && isSpeechDetected -> if (isFa) "در حال دریافت صدا..." else "Listening to you..."
        liveState == LiveState.LISTENING -> if (isFa) "بفرمایید، می‌شنوم" else "Listening..."
        liveState == LiveState.THINKING -> if (isFa) "در حال پردازش..." else "Thinking..."
        liveState == LiveState.SPEAKING -> if (isFa) "پرسی در حال پاسخ..." else "Speaking..."
        isScreenPetActive -> if (isFa) "پرسی روی صفحه فعال است" else "Active over other apps"
        else -> idleAdvisory
    }
    // v1.7.0 — the living-pet rig. Purrsi is one animal shared by the whole process: the mind picks
    // idle beats (watch / groom / play / nap / wake), the rig gives it weight, eye contact and a spring
    // on every touch. The rig only touches graphicsLayer, so it never re-measures the theme layout.
    val ctxForDay = androidx.compose.ui.platform.LocalContext.current
    // A voice turn is part of the day too: record it once per session start.
    LaunchedEffect(liveState) {
        if (liveState == LiveState.LISTENING) {
            runCatching { com.purrsi.feature.pet.DexPetDay.record(ctxForDay, com.purrsi.feature.pet.DayTick.Kind.VOICE) }
            runCatching { com.purrsi.feature.pet.DexPetIdentity.record(ctxForDay, com.purrsi.feature.pet.CareAct.TALKED) }
        }
    }
    val pet = com.purrsi.feature.pet.DexPetMind.state.collectAsState().value
    var lookAt by remember { mutableStateOf(0.5f to 0.5f) }
    var petTicket by remember { mutableIntStateOf(0) }
    var petMumble by remember { mutableStateOf<String?>(null) }
    // The mind ticks on a slow 5 s clock — four integer comparisons, no allocation, and it stops
    // completely when this stage leaves the tree (the pet simply waits, like a real one asleep).
    LaunchedEffect(ctxForDay) {
        while (true) {
            kotlinx.coroutines.delay(5_000)
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            com.purrsi.feature.pet.DexPetMind.tick(
                hour = hour,
                energy = vitality.energy,
                charged = beatSyncActive,
                batteryPct = runCatching { com.purrsi.actions.PurrsiActionExecutor.getBatteryPercent(ctxForDay) }.getOrDefault(100),
                busy = liveState != LiveState.IDLE || isScreenPetActive,
                calmMode = com.purrsi.ui.skin.DexSkinState.calm
            )
        }
    }
    LaunchedEffect(petMumble) {
        if (petMumble != null) {
            kotlinx.coroutines.delay(2600)
            petMumble = null
        }
    }
    val petPose = if (activePose == PurrsiPose.IDLE && liveState == LiveState.IDLE) {
        com.purrsi.feature.pet.DexPetMind.poseFor(pet.act)
    } else activePose

    val state = com.purrsi.ui.skin.DexHomeState(
        liveState = liveState,
        isSpeechDetected = isSpeechDetected,
        statusLabel = petMumble ?: statusLabel,
        statusIsError = liveState == LiveState.ERROR,
        speech = liveAction ?: stageSpeech,
        mood = if (isFa) vitality.moodFa else vitality.moodEn,
        energy = vitality.energy,
        level = vitality.level,
        bondPoints = vitality.bondPoints,
        focusRemainingSecs = focusRemainingSecs,
        styleLabel = if (accessory == PurrsiAccessory.NONE) { if (isFa) "ظاهر" else "Style" } else accessory.localized(isFa),
        styleActive = accessory != PurrsiAccessory.NONE,
        catInsideNotch = catInsideNotch,
        petActive = isScreenPetActive,
        voiceRunning = voiceRunning,
        hasOverlayPermission = hasOverlayPermission,
        pose = activePose,
        isFa = isFa,
        amplitude = { amplitudeState.floatValue }
    )
    val actions = com.purrsi.ui.skin.DexHomeActions(
        onMic = onMic, onChat = onChat, onFocus = onToggleFocus, onStyle = onCycleStyle, onClipboard = onClipboardAnalyze,
        onIsland = onToggleNotchDock, onForceSend = onForceSendVoice, onOverlayPerm = onRequestOverlayPerm, onPet = onPet,
        onStudio = onCycleStyle,
        onHidePanel = onShowPanel, onMotion = onToggleMotion, onDance = onToggleDance,
        // 1.9.2: the skinned stage already received `onOpenSee` but never forwarded it, so «ببین» on the
        // themed home opened the clipboard panel instead of the see-and-ask sheet. Found by the audit.
        onSee = onOpenSee
    )
    com.purrsi.ui.skin.DexSkinHome(skin, state, actions, { spriteSize ->
        com.purrsi.ui.skin.DexLivingPet(
            act = pet.act,
            facingLeft = pet.facingLeft,
            isFa = isFa,
            enabled = com.purrsi.ui.skin.DexSkinState.animatedEffects || pet.fromTouch,
            lookAt = { lookAt },
            touchTicket = petTicket,
            poseSleeping = petPose == PurrsiPose.SLEEP,
            modifier = Modifier.size(spriteSize)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().pointerInput(isFa, petTicket) {
                    detectTapGestures { offset ->
                        val nx = if (size.width > 0) (offset.x / size.width).coerceIn(0f, 1f) else 0.5f
                        val ny = if (size.height > 0) (offset.y / size.height).coerceIn(0f, 1f) else 0.6f
                        lookAt = nx to ny
                        petTicket++
                        com.purrsi.feature.pet.DexPetMind.onUserTouch()
                        // v1.7.0: every pet lands in «روزِ پرسی», the little diary of the day.
                        com.purrsi.feature.pet.DexPetDay.record(ctxForDay, com.purrsi.feature.pet.DayTick.Kind.PET)
                        // v1.8.0: petting also feeds the identity model (care, coins, the gentle trait),
                        // which is what the «روزِ پرسی» card and the shop read.
                        com.purrsi.feature.pet.DexPetIdentity.record(ctxForDay, com.purrsi.feature.pet.CareAct.PETTED)
                        // one short first-person line, Talking-Tom style; it is cleared after 2.6 s so it
                        // never fights the real transcript bubble
                        petMumble = com.purrsi.feature.pet.DexPetMind.touchLine(isFa, com.purrsi.feature.pet.PetAct.HOP)
                        onTouchPurrsi(nx, ny)
                    }
                }
            ) {
                StageSpriteHost(
                    pose = petPose,
                    liveState = liveState,
                    amplitudeState = amplitudeState,
                    softBodyState = stageSoftBodyState,
                    accessory = accessory,
                    beatSyncActive = beatSyncActive
                )
            }
        }
    }, onOpenPetCard = onOpenPetCard)
}

@Composable
internal fun StageQuickPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    // v13.3 UI: glass tile with gradient rim, tinted icon well and springy press feedback
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "pillPress"
    )
    val shape = dexShape(16.dp)
    val rim = if (active) {
        Brush.linearGradient(listOf(DexPurpleBright, DexTealDot.copy(alpha = 0.85f)))
    } else {
        Brush.linearGradient(listOf(dexInk().copy(alpha = 0.16f), dexInk().copy(alpha = 0.04f)))
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .heightIn(min = 66.dp)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (active) {
                        listOf(DexPurple.copy(alpha = 0.34f), DexPurple.copy(alpha = 0.10f))
                    } else {
                        listOf(dexInk().copy(alpha = 0.075f), dexInk().copy(alpha = 0.02f))
                    }
                )
            )
            .border(width = 1.dp, brush = rim, shape = shape)
            .dexGlassSheen()
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        if (active) listOf(dexInk().copy(alpha = 0.28f), DexPurple.copy(alpha = 0.10f))
                        else listOf(DexPurpleBright.copy(alpha = 0.30f), DexPurple.copy(alpha = 0.06f))
                    )
                )
                .border(dexStroke(), if (active) dexInk().copy(alpha = 0.35f) else DexPurpleBright.copy(alpha = 0.30f), CircleShape)
        ) {
            icon()
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            color = if (active) dexInk() else DexTextPrimary.copy(alpha = 0.92f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
