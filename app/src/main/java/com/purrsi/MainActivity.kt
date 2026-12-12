package com.purrsi

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.audio.PurrsiSoundEngine
import com.purrsi.data.PurrsiPose
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.settings.PurrsiSettingsSheet
import com.purrsi.feature.settings.SmallActionPill
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.live.LiveState
import com.purrsi.physics.BodyTouchZone
import com.purrsi.physics.PokeReactionTier
import com.purrsi.physics.PurrsiPhysicsEngine
import com.purrsi.physics.SoftBodySnapshot
import com.purrsi.ui.ChatBubbleItem
import com.purrsi.ui.CompactClassicToolbar
import com.purrsi.ui.CompanionVoiceStage
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexIconCopy
import com.purrsi.ui.DexIconMic
import com.purrsi.ui.DexIconPaw
import com.purrsi.ui.DexIconSettings
import com.purrsi.ui.DexIconStop
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexPurpleGlow
import com.purrsi.ui.DexStrings
import com.purrsi.ui.DexSurface
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary
import com.purrsi.ui.DexTheme
import com.purrsi.ui.ModeSegmentButton
import com.purrsi.ui.PixelPurrsiMark
import com.purrsi.ui.PurrsiChatConsoleStage
import com.purrsi.ui.PurrsiGridBackground
import com.purrsi.ui.SkinnedVoiceStage
import com.purrsi.ui.StageQuickPill
import com.purrsi.ui.StageSpriteHost
import com.purrsi.ui.StageVisualizerHost
import com.purrsi.ui.dexGlassSheen
import com.purrsi.ui.dexInk
import com.purrsi.ui.dexSurf
import com.purrsi.ui.rememberDexClipboard
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DexLaunchDirective(
    val nonce: Int = 0,
    val openTab: Int = -1,
    val openSubTab: Int = -1,
    val quickAction: String? = null,
    val prefillPrompt: String? = null
)


/** v14.3.6: a prompt from another app (untrusted) is placed in the chat box instead of being sent. */
internal val DexChatDraft = androidx.compose.runtime.mutableStateOf<String?>(null)

class MainActivity : ComponentActivity() {

    private lateinit var inAppLiveClient: GeminiLiveClient
    private lateinit var inAppChatClient: GeminiChatClient
    private val stagePoseState = mutableStateOf(PurrsiPose.IDLE)
    private val stagePoseNonceState = mutableIntStateOf(0)
    private val hasOverlayPermState = mutableStateOf(false)
    private val isPetActiveState = mutableStateOf(false)
    private val launchDirectiveState = mutableStateOf(DexLaunchDirective())
    private var launchDirectiveCounter = 0
    private var waitingAutoSummonAfterOverlayGrant = false

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "service_enabled") {
            isPetActiveState.value = PurrsiPreferences.isServiceEnabled(this) && Settings.canDrawOverlays(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v13.8: load Afghan/Iranian month-name preference for the home date line
        runCatching { com.purrsi.feature.today.DexDayPrefs.calendarStyle(this) }
        // v13.9: keep the next adhan reminder armed (idempotent)
        runCatching { com.purrsi.feature.today.DexAdhan.schedule(this) }
        runCatching { com.purrsi.feature.today.DexFaithAlarms.schedule(this) } // v13.10 Ramadan + occasions
        // Deprecated window.statusBarColor/navigationBarColor were no-ops under enforced edge-to-edge (API 35+).
        // SystemBarStyle.dark keeps light icons on the app's #0E0E0E background on every API level.
        val barScrim = android.graphics.Color.parseColor("#0E0E0E")
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(barScrim),
            navigationBarStyle = SystemBarStyle.dark(barScrim)
        )
        window.decorView.setOnApplyWindowInsetsListener { v, insets ->
            DexDiagLog.captureWindowCutoutMetrics(this@MainActivity, insets)
            v.onApplyWindowInsets(insets)
        }

        hasOverlayPermState.value = Settings.canDrawOverlays(this)
        isPetActiveState.value = PurrsiPreferences.isServiceEnabled(this) && hasOverlayPermState.value
        PurrsiPreferences.getPrefs(this).registerOnSharedPreferenceChangeListener(prefsListener)

        inAppLiveClient = GeminiLiveClient(
            context = applicationContext,
            onSpecialEffect = { effect -> triggerStageEffect(effect) }
        )
        inAppChatClient = GeminiChatClient(
            context = applicationContext,
            onSpecialEffect = { effect -> triggerStageEffect(effect) }
        )
        consumeLaunchIntent(intent)
        // Purrsi 1.1 (s1): first-run guide (once; skipped for anyone who already has a key)
        if (savedInstanceState == null) runCatching { com.purrsi.feature.onboarding.DexOnboardingActivity.maybeShow(this) }

        setContent {
            // v13.7: light skins need dark status/navigation bar icons.
            val skinIsLight = com.purrsi.ui.skin.DexSkinState.palette.isLight
            LaunchedEffect(skinIsLight) {
                runCatching {
                    if (skinIsLight) {
                        val cream = android.graphics.Color.parseColor("#FFF4E0")
                        val ink = android.graphics.Color.parseColor("#111111")
                        enableEdgeToEdge(
                            statusBarStyle = SystemBarStyle.light(cream, ink),
                            navigationBarStyle = SystemBarStyle.light(cream, ink)
                        )
                    } else {
                        val scrim = android.graphics.Color.parseColor("#0E0E0E")
                        enableEdgeToEdge(
                            statusBarStyle = SystemBarStyle.dark(scrim),
                            navigationBarStyle = SystemBarStyle.dark(scrim)
                        )
                    }
                }
            }
            // v14.5: publish the real window size so every screen can scale to it.
            com.purrsi.ui.ProvideDexWindow {
            PurrsiFlagshipApp(
                liveClient = inAppLiveClient,
                chatClient = inAppChatClient,
                stagePose = stagePoseState.value,
                stagePoseNonce = stagePoseNonceState.intValue,
                hasOverlayPermission = hasOverlayPermState.value,
                isScreenPetActive = isPetActiveState.value,
                launchDirective = launchDirectiveState.value,
                onSelectStagePose = { pose ->
                    stagePoseState.value = pose
                    stagePoseNonceState.intValue++
                    if (isPetActiveState.value) {
                        PurrsiPreferences.triggerPoseFromApp(this, pose)
                    }
                },
                onToggleScreenPet = { toggleFloatingPet() },
                onRequestOverlayPermission = {
                    waitingAutoSummonAfterOverlayGrant = true
                    openOverlayPermissionScreen()
                }
            )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val tab = intent.getIntExtra("open_tab", -1)
        val subTab = intent.getIntExtra("open_sub_tab", -1)
        val qa = intent.getStringExtra("quick_action")?.trim()?.takeIf { it.isNotEmpty() }
        val prefillRaw = intent.getStringExtra("prefill_prompt")?.trim()?.takeIf { it.isNotEmpty() }?.take(2000)
        // v14.3.6 security: only our own widget / share sheet may auto-send; any other app's text is a draft
        val trusted = com.purrsi.core.DexLaunchGuard.isTrusted(this, intent)
        val prefill = prefillRaw?.takeIf { trusted }
        if (prefillRaw != null && !trusted) DexChatDraft.value = prefillRaw
        if (tab >= 0 || subTab >= 0 || qa != null || prefill != null) {
            launchDirectiveCounter++
            launchDirectiveState.value = DexLaunchDirective(
                nonce = launchDirectiveCounter,
                openTab = tab,
                openSubTab = subTab,
                quickAction = qa,
                prefillPrompt = prefill
            )
            intent.removeExtra("open_tab")
            intent.removeExtra("open_sub_tab")
            intent.removeExtra("quick_action")
            intent.removeExtra("prefill_prompt")
        }
        if (prefillRaw != null && !trusted) {
            launchDirectiveCounter++
            launchDirectiveState.value = DexLaunchDirective(nonce = launchDirectiveCounter, openTab = 1, openSubTab = -1, quickAction = null, prefillPrompt = null)
            intent.removeExtra("prefill_prompt")
        }
        intent.removeExtra(com.purrsi.core.DexLaunchGuard.EXTRA_TOKEN)
    }

    override fun onStart() {
        super.onStart()
        com.purrsi.core.DexAppVisibility.set(true)
    }

    override fun onStop() {
        com.purrsi.core.DexAppVisibility.set(false)
        calmTicker?.cancel(); calmTicker = null
        com.purrsi.ui.skin.DexSkinState.poke() // the floating pet / overlay never inherits a frozen state
        super.onStop()
    }

    // v14.3.5 idle calm: any touch wakes the skin animations; a light ticker freezes them after 45 s untouched
    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
        com.purrsi.ui.skin.DexSkinState.poke()
        return super.dispatchTouchEvent(ev)
    }

    private var calmTicker: kotlinx.coroutines.Job? = null

    override fun onResume() {
        super.onResume()
        com.purrsi.ui.skin.DexSkinState.poke()
        runCatching { com.purrsi.feature.cat.DexCatMood.noteSeen(this) } // 1.1 daily rhythm: you came by
        calmTicker?.cancel()
        calmTicker = lifecycleScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5_000)
                val busy = com.purrsi.live.GeminiLiveClient.anyVoiceSessionActive() || inAppChatClient.isLoading.value
                com.purrsi.ui.skin.DexSkinState.tickCalm(busy)
            }
        }
        // v13.15: if the overlay isn't running, opening the app in the morning also gives the brief (once a day)
        runCatching { com.purrsi.feature.brief.DexMorningBrief.onUnlock(this) }
        val canDraw = Settings.canDrawOverlays(this)
        hasOverlayPermState.value = canDraw
        if (waitingAutoSummonAfterOverlayGrant && canDraw) {
            waitingAutoSummonAfterOverlayGrant = false
            summonFloatingPet()
        } else {
            // v14.0.3: switch saved «on» but the service died (update / force stop) → start it again
            com.purrsi.core.DexOverlayRevive.reviveIfWanted(this, "app opened")
            isPetActiveState.value = PurrsiPreferences.isServiceEnabled(this) && canDraw
        }
        runCatching { com.purrsi.feature.control.DexLockScreen.sync(this) } // v14.1
        com.purrsi.update.DexUpdater.resumePendingInstall(this)
    }

    override fun onDestroy() {
        runCatching { PurrsiPreferences.getPrefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener) }
        if (::inAppLiveClient.isInitialized) {
            inAppLiveClient.releaseAll()
        }
        if (::inAppChatClient.isInitialized) {
            inAppChatClient.release()
        }
        super.onDestroy()
    }

    private fun triggerStageEffect(effect: String) {
        if (effect.startsWith("POINT:", ignoreCase = true)) {
            stagePoseState.value = PurrsiPose.POINTER
            stagePoseNonceState.intValue++
            return
        }
        stagePoseState.value = when (effect.uppercase()) {
            "WALK" -> PurrsiPose.WALK
            "SIT" -> PurrsiPose.SIT
            "SLEEP" -> PurrsiPose.SLEEP
            "CLIMB" -> PurrsiPose.CLIMB
            "DANCE" -> PurrsiPose.DANCE
            "BACKFLIP" -> PurrsiPose.BACKFLIP
            "LASER" -> PurrsiPose.LASER
            "TALK" -> PurrsiPose.TALK
            "GLASSES" -> PurrsiPose.GLASSES
            "PHONE" -> PurrsiPose.PHONE
            "CLIPBOARD" -> PurrsiPose.CLIPBOARD
            "READING" -> PurrsiPose.READING
            "IDEA" -> PurrsiPose.IDEA
            "CONFUSED" -> PurrsiPose.CONFUSED
            "SAD" -> PurrsiPose.SAD
            "ANGRY" -> PurrsiPose.ANGRY
            "POINTER" -> PurrsiPose.POINTER
            "SIUUU", "SIU" -> PurrsiPose.SIU
            "JUTSU" -> PurrsiPose.JUTSU
            "COFFEE", "SIP" -> PurrsiPose.COFFEE
            "LAPTOP" -> PurrsiPose.LAPTOP
            "TELEPORT", "PORTAL_IN" -> PurrsiPose.PORTAL_IN
            "LANDING", "NOTCH_OUT" -> PurrsiPose.LANDING
            else -> PurrsiPose.WAVE
        }
        stagePoseNonceState.intValue++
    }

    private fun toggleFloatingPet() {
        val fa = PurrsiPreferences.isPersian(this)
        if (!Settings.canDrawOverlays(this)) {
            waitingAutoSummonAfterOverlayGrant = true
            Toast.makeText(
                this,
                if (fa) "مجوز «نمایش روی برنامه‌های دیگر» را فعال کنید"
                else "Allow 'Display over other apps' for Purrsi",
                Toast.LENGTH_LONG
            ).show()
            openOverlayPermissionScreen()
            return
        }

        if (isPetActiveState.value) {
            val stopIntent = Intent(this, NotchOverlayService::class.java).apply {
                action = NotchOverlayService.ACTION_STOP_PET
            }
            runCatching { startService(stopIntent) }
            isPetActiveState.value = false
        } else {
            summonFloatingPet()
        }
    }

    private fun summonFloatingPet() {
        PurrsiPreferences.setServiceEnabled(this, true)
        val svc = Intent(this, NotchOverlayService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, svc)
            } else {
                startService(svc)
            }
            isPetActiveState.value = true
            Toast.makeText(
                this,
                if (PurrsiPreferences.getUiLanguage(this) == com.purrsi.data.UiLanguage.FA)
                    "پرسی فعال شد — وقتی از برنامه بیرون بروی روی صفحه ظاهر می‌شود"
                else "Purrsi is on — he appears on screen when you leave the app",
                Toast.LENGTH_LONG
            ).show()
            stagePoseState.value = PurrsiPose.LANDING
            stagePoseNonceState.intValue++
        }
    }

    private fun openOverlayPermissionScreen() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }
    }
}

internal suspend fun encodeUriToJpegBase64(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
        var sample = 1
        while (boundsOpts.outWidth / sample > 1280 || boundsOpts.outHeight / sample > 1280) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return@withContext null
        val maxSide = maxOf(bmp.width, bmp.height).coerceAtLeast(1)
        val scaled = if (maxSide > 1024) {
            val ratio = 1024f / maxSide
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bmp
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

@Composable
private fun PurrsiFlagshipApp(
    liveClient: GeminiLiveClient,
    chatClient: GeminiChatClient,
    stagePose: PurrsiPose,
    stagePoseNonce: Int,
    hasOverlayPermission: Boolean,
    isScreenPetActive: Boolean,
    launchDirective: DexLaunchDirective,
    onSelectStagePose: (PurrsiPose) -> Unit,
    onToggleScreenPet: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = rememberDexClipboard()
    val dexWin = com.purrsi.ui.LocalDexWindow.current

    var uiLang by rememberSaveable { mutableStateOf(PurrsiPreferences.getUiLanguage(context)) }
    val isFa = uiLang == UiLanguage.FA

    var mainTab by rememberSaveable {
        mutableIntStateOf(if (launchDirective.openTab in 0..2) launchDirective.openTab else 0)
    } // 0 = Voice, 1 = Chat, 2 = Workspace Hub
    var hubSubTab by rememberSaveable {
        mutableIntStateOf(if (launchDirective.openSubTab in 0..2) launchDirective.openSubTab else 0)
    }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showStudioSheet by rememberSaveable { mutableStateOf(false) }
    var showSkinPicker by remember { mutableStateOf(false) }
    // v1.8.0: the pet sheet — identity, care, shop, week. Opened from the «روزِ پرسی» card.
    var showPetSheet by remember { mutableStateOf(false) }
    /** v1.8.0: «ببین و بپرس» sheet — what the screen shows, asked in plain language. */
    var showSeeSheet by remember { mutableStateOf(false) }
    val skinPickerScroll = rememberScrollState()
    // v13.4.1 CRASH FIX (found by the on-device QA agent on the SM-A805F): these values are re-read from
    // PurrsiPreferences anyway, and putting them in the saved-instance Bundle crashed the app every time it went
    // to background ("Parcel: unable to marshal value CompanionNotifItem"). Prefs are the single source of truth.
    var apiKey by remember { mutableStateOf(PurrsiPreferences.getApiKey(context)) }
    var noVpnAltKey by remember { mutableStateOf(PurrsiPreferences.getNoVpnAltKey(context)) }
    var relayUrl by remember { mutableStateOf(PurrsiPreferences.getRelayBaseUrl(context)) }
    var customProxy by remember { mutableStateOf(PurrsiPreferences.getCustomProxy(context)) }
    var regionCloak by remember { mutableStateOf(PurrsiPreferences.isRegionCloakEnabled(context)) }
    var webSearchGrounding by remember { mutableStateOf(PurrsiPreferences.isWebSearchGroundingEnabled(context)) }
    var voiceOption by remember { mutableStateOf(PurrsiPreferences.getVoiceOption(context)) }
    var chatModel by remember { mutableStateOf(PurrsiPreferences.getChatModel(context)) }
    var petSizeDp by remember { mutableIntStateOf(PurrsiPreferences.getPetSizeDp(context)) }
    var autonomousLife by remember { mutableStateOf(PurrsiPreferences.isAutonomousLifeEnabled(context)) }
    var smartQuietMode by remember { mutableStateOf(PurrsiPreferences.isSmartQuietModeEnabled(context)) }
    var phoneControl by remember { mutableStateOf(PurrsiPreferences.isPhoneControlEnabled(context)) }
    var dynamicNotch by remember { mutableStateOf(PurrsiPreferences.isDynamicNotchEnabled(context)) }
    var catInsideNotch by remember { mutableStateOf(PurrsiPreferences.isCatInsideNotch(context)) }
    var gyroPhysics by remember { mutableStateOf(PurrsiPreferences.isGyroPhysicsEnabled(context)) }
    var sfxEnabled by remember { mutableStateOf(PurrsiPreferences.isSfxEnabled(context)) }
    var accessory by remember { mutableStateOf(PurrsiPreferences.getAccessory(context)) }
    var beatSync by remember { mutableStateOf(PurrsiPreferences.isBeatSyncEnabled(context)) }
    var notifReaderEnabled by remember { mutableStateOf(PurrsiPreferences.isNotifReaderEnabled(context)) }
    var memories by remember { mutableStateOf(PurrsiPreferences.getMemories(context)) }
    var quickNotes by remember { mutableStateOf(PurrsiPreferences.getQuickNotes(context)) }
    var recentNotifs by remember { mutableStateOf(PurrsiPreferences.getRecentNotifications(context)) }
    var focusRemainingSecs by remember { mutableIntStateOf(PurrsiPreferences.getRemainingFocusSeconds(context)) }
    var focusDurationMins by remember { mutableIntStateOf(PurrsiPreferences.getFocusDurationMinutes(context)) }
    var focusLabel by remember { mutableStateOf(PurrsiPreferences.getFocusLabel(context)) }
    var focusSessionsCount by remember { mutableIntStateOf(PurrsiPreferences.getFocusSessionsCount(context)) }
    var focusTotalMinutes by remember { mutableIntStateOf(PurrsiPreferences.getFocusTotalMinutes(context)) }
    var vitality by remember {
        mutableStateOf(PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0))
    }

    // ── v13.0.0: New Feature States ─────────────────────────────────────────
    var showSpotlight by remember { mutableStateOf(false) }
    var showClipboardPanel by remember { mutableStateOf(false) }
    val floatingChatPillController = remember { com.purrsi.feature.chat.FloatingChatPillController(context) }
    val smartClipboardController = remember { com.purrsi.feature.clipboard.SmartClipboardController(context) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    // v13.3: clipboard is read off the main thread, only while our window has focus (ANR fix)
    val dexWindowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    LaunchedEffect(dexWindowInfo) {
        androidx.compose.runtime.snapshotFlow { dexWindowInfo.isWindowFocused }.collect { focused ->
            if (focused) smartClipboardController.onWindowFocused()
        }
    }

    LaunchedEffect(Unit) {
        smartClipboardController.start()
        PurrsiSoundEngine.ensureInitialized(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Purrsi 1.2: if first-run onboarding is about to / did ask for notifications, don't re-prompt
            // here — that was the double notification-permission prompt. Only ask if onboarding never ran
            // (e.g. an existing user) and we still haven't asked.
            val onboardingAsked = runCatching {
                com.purrsi.feature.onboarding.DexOnboardingActivity.notifAsked(context)
            }.getOrDefault(false)
            if (!onboardingAsked &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            smartClipboardController.stop()
            floatingChatPillController.hide()
        }
    }

    var activeStagePose by remember { mutableStateOf(stagePose) }
    var localPoseNonce by remember { mutableIntStateOf(0) }
    var stageSpeech by remember { mutableStateOf<String?>(null) }
    var headPatCount by remember { mutableIntStateOf(0) }

    val stagePhysicsEngine = remember { PurrsiPhysicsEngine() }
    // v13.3 (jank): physics snapshot is held as a State object and read only by the sprite, so the 60 Hz
    // physics loop no longer recomposes the whole 2,300-line app root on every frame.
    val stageSoftBodyState = remember { mutableStateOf(SoftBodySnapshot()) }
    var stagePhysicsEpoch by remember { mutableIntStateOf(0) }

    DisposableEffect(context) {
        val prefs = PurrsiPreferences.getPrefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "gemini_api_key" -> apiKey = PurrsiPreferences.getApiKey(context)
                "purr_novpn_alt_api_key" -> noVpnAltKey = PurrsiPreferences.getNoVpnAltKey(context)
                PurrsiPreferences.KEY_UI_LANGUAGE -> {
                    uiLang = PurrsiPreferences.getUiLanguage(context)
                    stageSpeech = null
                    com.purrsi.widget.DexHomeWidgetProvider.refreshAllWidgets(context)
                }
                PurrsiPreferences.KEY_CAT_INSIDE_NOTCH -> catInsideNotch = PurrsiPreferences.isCatInsideNotch(context)
                PurrsiPreferences.KEY_DYNAMIC_NOTCH -> dynamicNotch = PurrsiPreferences.isDynamicNotchEnabled(context)
                PurrsiPreferences.KEY_MEMORIES_JSON -> memories = PurrsiPreferences.getMemories(context)
                PurrsiPreferences.KEY_QUICK_NOTES_JSON -> {
                    quickNotes = PurrsiPreferences.getQuickNotes(context)
                    com.purrsi.widget.DexHomeWidgetProvider.refreshAllWidgets(context)
                }
                PurrsiPreferences.KEY_SMART_REMINDERS_JSON -> {
                    com.purrsi.widget.DexHomeWidgetProvider.refreshAllWidgets(context)
                }
                PurrsiPreferences.KEY_RECENT_NOTIFS_JSON -> recentNotifs = PurrsiPreferences.getRecentNotifications(context)
                PurrsiPreferences.KEY_FOCUS_END_MS,
                PurrsiPreferences.KEY_FOCUS_DURATION_MINS,
                PurrsiPreferences.KEY_FOCUS_SESSIONS_COUNT,
                PurrsiPreferences.KEY_FOCUS_TOTAL_MINUTES -> {
                    focusRemainingSecs = PurrsiPreferences.getRemainingFocusSeconds(context)
                    focusDurationMins = PurrsiPreferences.getFocusDurationMinutes(context)
                    focusLabel = PurrsiPreferences.getFocusLabel(context)
                    focusSessionsCount = PurrsiPreferences.getFocusSessionsCount(context)
                    focusTotalMinutes = PurrsiPreferences.getFocusTotalMinutes(context)
                    vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                    com.purrsi.widget.DexHomeWidgetProvider.refreshAllWidgets(context)
                }
                PurrsiPreferences.KEY_COMPANION_ENERGY,
                PurrsiPreferences.KEY_COMPANION_BOND_XP -> {
                    vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                }
                PurrsiPreferences.KEY_ACCESSORY -> accessory = PurrsiPreferences.getAccessory(context)
                PurrsiPreferences.KEY_BEAT_SYNC_ENABLED -> beatSync = PurrsiPreferences.isBeatSyncEnabled(context)
                PurrsiPreferences.KEY_NOTIF_READER_ENABLED -> notifReaderEnabled = PurrsiPreferences.isNotifReaderEnabled(context)
                PurrsiPreferences.KEY_WEB_GROUNDING_ENABLED -> webSearchGrounding = PurrsiPreferences.isWebSearchGroundingEnabled(context)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    LaunchedEffect(com.purrsi.ui.skin.DexUiTestHooks.nonce) {
        val h = com.purrsi.ui.skin.DexUiTestHooks
        if (h.nonce <= 0) return@LaunchedEffect
        if (h.tab in 0..2) mainTab = h.tab
        if (h.hubSubTab in 0..2) hubSubTab = h.hubSubTab
        showSettingsSheet = h.sheet == "settings"
        showStudioSheet = h.sheet == "studio"
        showSkinPicker = h.sheet == "themes"
    }

    // v1.8.0 — the pet greets you on open, once per foreground: the trip gift, the "I missed you",
    // and the stage line. This is the "living creature" beat that was missing: before this, Purrsi's
    // identity only advanced when you opened the pet sheet, so the card looked identical every day.
    LaunchedEffect(Unit) {
        runCatching {
            val before = com.purrsi.feature.pet.DexPetIdentity.get(context)
            val after = com.purrsi.feature.pet.DexPetIdentity.onOpen(context)
            val fa = isFa
            stageSpeech = when {
                !after.isMissed && after.stage != before.stage -> {
                    if (fa) "بزرگ شدم! حالا ${after.stage.fa} هستم" else "I grew up — I'm a ${after.stage.en} now"
                }
                after.isMissed -> if (fa) "دلم برات تنگ شده بود" else "I missed you"
                before.awayHours >= 3 -> {
                    com.purrsi.feature.pet.DexPetIdentity.tripStory(context).let {
                        if (fa) "رفتم گردش، برگشتم: $it" else "I went out and came back: $it"
                    }
                }
                else -> stageSpeech
            }
        }
    }

    LaunchedEffect(launchDirective.nonce) {
        if (launchDirective.nonce <= 0) return@LaunchedEffect
        if (launchDirective.openTab in 0..2) {
            mainTab = launchDirective.openTab
        }
        if (launchDirective.openSubTab in 0..2) {
            hubSubTab = launchDirective.openSubTab
        }
        when (launchDirective.quickAction) {
            "focus25" -> {
                mainTab = 2
                hubSubTab = 1
                val topic = if (isFa) "تمرکز عمیق" else "Deep Work"
                PurrsiPreferences.startFocusTimer(context, 25, topic)
                focusRemainingSecs = PurrsiPreferences.getRemainingFocusSeconds(context)
                focusDurationMins = 25
                focusLabel = topic
                onSelectStagePose(PurrsiPose.LAPTOP)
                stageSpeech = if (isFa) "۲۵ دقیقه تمرکز شروع شد" else "25m Focus started"
            }
            "brief" -> {
                mainTab = 2
                hubSubTab = 0
                stageSpeech = PurrsiActionExecutor.buildSmartDailyBrief(context)
            }
            "routines" -> {
                mainTab = 2
                hubSubTab = 2
            }
        }
        if (!launchDirective.prefillPrompt.isNullOrBlank()) {
            mainTab = 1
            chatClient.sendMessage(launchDirective.prefillPrompt, apiKey)
        }
    }

    LaunchedEffect(stagePose, stagePoseNonce) {
        activeStagePose = stagePose
        localPoseNonce++
    }

    LaunchedEffect(stageSpeech) {
        if (!stageSpeech.isNullOrBlank()) {
            delay(3600L)
            stageSpeech = null
        }
    }

    LaunchedEffect(focusRemainingSecs > 0) {
        if (focusRemainingSecs <= 0) return@LaunchedEffect
        while (isActive) {
            val rem = PurrsiPreferences.getRemainingFocusSeconds(context)
            focusRemainingSecs = rem
            if (rem <= 0) {
                PurrsiPreferences.recordCompletedFocusSession(context)
                PurrsiPreferences.stopFocusTimer(context)
                com.purrsi.audio.FocusSoundscapeEngine.stop()
                PurrsiPreferences.setPreferredSoundscape(context, com.purrsi.data.AmbientSoundscape.OFF)
                vitality = PurrsiPreferences.getCompanionVitality(context, false)
                PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.DONE, force = true)
                activeStagePose = PurrsiPose.WAVE
                localPoseNonce++
                stageSpeech = DexStrings.focusDone(isFa)
                break
            }
            delay(1000L)
        }
    }

    LaunchedEffect(stagePhysicsEpoch) {
        if (stagePhysicsEpoch == 0) return@LaunchedEffect
        var lastMs = SystemClock.uptimeMillis()
        while (isActive) {
            delay(16L)
            val now = SystemClock.uptimeMillis()
            val dt = (now - lastMs).coerceIn(1L, 48L)
            lastMs = now
            stageSoftBodyState.value = stagePhysicsEngine.step(dt, now)
            if (!stagePhysicsEngine.isActive(now)) break
        }
    }

    val liveState = liveClient.state.value
    // v13.3 (jank): pass the State, not its value — reading it here recomposed the entire screen ~20x/s while talking
    val amplitudeState = liveClient.audioAmplitude
    val isSpeechDetected = liveClient.isSpeechDetected.value
    val liveError = liveClient.errorMessage.value
    val liveAction = liveClient.lastActionStatus.value

    LaunchedEffect(activeStagePose, localPoseNonce) {
        if (activeStagePose != PurrsiPose.IDLE) {
            val holdMs = when (activeStagePose) {
                PurrsiPose.SIT, PurrsiPose.SLEEP, PurrsiPose.LAPTOP,
                PurrsiPose.COFFEE, PurrsiPose.READING, PurrsiPose.PHONE,
                PurrsiPose.CLIPBOARD -> 5200L
                else -> 2400L
            }
            delay(holdMs)
            activeStagePose = PurrsiPose.IDLE
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (apiKey.isBlank() && noVpnAltKey.isBlank()) {
                showSettingsSheet = true
            } else {
                liveClient.connect(apiKey)
            }
        } else {
            Toast.makeText(
                context,
                DexStrings.micPermissionNeeded(isFa),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun startOrStopInAppVoice() {
        if (liveClient.isConnected() || liveState == LiveState.CONNECTING) {
            liveClient.disconnect(reason = "user tapped mic (app)")
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (apiKey.isBlank() && noVpnAltKey.isBlank()) {
            showSettingsSheet = true
            return
        }
        liveClient.connect(apiKey)
    }

    fun startInterpreter(langCode: String) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (apiKey.isBlank() && noVpnAltKey.isBlank()) {
            showSettingsSheet = true
            return
        }
        liveClient.startInterpreter(apiKey, langCode)
    }

    fun toggleFocus25m() {
        if (focusRemainingSecs > 0) {
            PurrsiPreferences.stopFocusTimer(context)
            focusRemainingSecs = 0
            stageSpeech = if (isFa) "تایمر متوقف شد." else "Timer stopped."
        } else {
            PurrsiPreferences.startFocusTimer(context, 25, if (isFa) "تمرکز" else "Focus")
            focusRemainingSecs = PurrsiPreferences.getRemainingFocusSeconds(context)
            PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.DONE)
            activeStagePose = PurrsiPose.LAPTOP
            localPoseNonce++
            stageSpeech = DexStrings.focusStarted(isFa, 25)
            // v1.7.0: a finished focus block is part of Purrsi's day.
            runCatching { com.purrsi.feature.pet.DexPetDay.record(context, com.purrsi.feature.pet.DayTick.Kind.FOCUS) }
            // v1.8.0: a focus block is the only currency source that matters — 25 minutes = 4 coins.
            runCatching { com.purrsi.feature.pet.DexPetIdentity.record(context, com.purrsi.feature.pet.CareAct.FOCUSED) }
            // ...and it is the trigger for the focus gate in DexAccessibilityService, which needs no
            // extra wiring: it reads the remaining focus seconds from prefs on every foreground change.
        }
    }

    fun handleStageBodyTouch(nx: Float, ny: Float) {
        val now = SystemClock.uptimeMillis()
        val zone = stagePhysicsEngine.classifyTouchZone(nx, ny)
        when (zone) {
            BodyTouchZone.HEAD_PAT -> {
                stagePhysicsEngine.clearDizzy()
                stagePhysicsEngine.onHeadPat(nx, now)
                stagePhysicsEpoch++
                PurrsiPreferences.boostCompanionEnergy(context, 6)
                PurrsiPreferences.addCompanionBond(context, 5)
                vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.DONE, volume = 0.45f)
                activeStagePose = PurrsiPose.WAVE
                localPoseNonce++
                stageSpeech = DexStrings.headPatReaction(isFa, headPatCount++)
            }
            BodyTouchZone.SHADES_ADJUST -> {
                stagePhysicsEngine.onShadesTap(nx, now)
                stagePhysicsEpoch++
                PurrsiPreferences.addCompanionBond(context, 3)
                vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                activeStagePose = PurrsiPose.GLASSES
                localPoseNonce++
                stageSpeech = DexStrings.shadesTapReaction(isFa)
            }
            BodyTouchZone.FEET_TICKLE -> {
                stagePhysicsEngine.onFootTickle(now)
                stagePhysicsEpoch++
                PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.WHOA, volume = 0.50f)
                activeStagePose = PurrsiPose.SIU
                localPoseNonce++
                stageSpeech = DexStrings.footTickleReaction(isFa)
            }
            BodyTouchZone.BELLY_POKE -> {
                val tier = stagePhysicsEngine.onBodyPoke(nx, ny, now)
                stagePhysicsEpoch++
                when (tier) {
                    PokeReactionTier.PLAYFUL -> {
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.WHOA, volume = 0.40f)
                        stageSpeech = DexStrings.pokePlayful(isFa)
                    }
                    PokeReactionTier.ANNOYED_HEY -> {
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.HEY)
                        activeStagePose = PurrsiPose.SAD
                        localPoseNonce++
                        stageSpeech = DexStrings.pokeAnnoyed(isFa)
                    }
                    PokeReactionTier.ANGRY_HEY -> {
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.HEY, force = true)
                        activeStagePose = PurrsiPose.ANGRY
                        localPoseNonce++
                        stageSpeech = DexStrings.pokeAngry(isFa)
                    }
                    PokeReactionTier.DIZZY_KO -> {
                        PurrsiPreferences.boostCompanionEnergy(context, -8)
                        vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.OOF, force = true)
                        activeStagePose = PurrsiPose.DROP
                        localPoseNonce++
                        stageSpeech = DexStrings.pokeKoStars(isFa)
                    }
                }
            }
        }
    }

    val hasAnyKey = apiKey.isNotBlank() || noVpnAltKey.isNotBlank()

    val backNavState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    NavigationBackHandler(
        state = backNavState,
        isBackEnabled = showSkinPicker || showStudioSheet || showSettingsSheet || showPetSheet || showSeeSheet || mainTab != 0,
        onBackCompleted = {
            when {
                showPetSheet -> showPetSheet = false
                showSeeSheet -> showSeeSheet = false
                showSkinPicker -> showSkinPicker = false
                showStudioSheet -> showStudioSheet = false
                showSettingsSheet -> showSettingsSheet = false
                mainTab != 0 -> mainTab = 0
            }
        }
    )

    DexTheme(isFa = isFa, applyLayoutDirection = true) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val activeSkin = com.purrsi.ui.skin.DexSkinState.skin
            // Purrsi 1.5: CLASSIC used to be a special case handled here, which is why DexSkinBackdrop
            // returned `Unit` for it and the default theme was the only one whose backdrop lived outside
            // the skin system. It now goes through the same entry point as every other theme.
            com.purrsi.ui.skin.DexSkinBackdrop(activeSkin, liveState = liveState, focusActive = focusRemainingSecs > 0)

            Column(
                modifier = Modifier
                    // v14.5: on a tablet the content stops at a readable width and stays centred;
                    // on a phone this equals the screen width, so nothing changes there.
                    .widthIn(max = dexWin.contentMaxWidth)
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = dexWin.pagePadding, vertical = 12.dp)
            ) {
                // v13.6: leave room for the Purrsi Island overlay so it never covers the header tabs
                if (dynamicNotch && isScreenPetActive) {
                    Spacer(modifier = Modifier.height(34.dp))
                }
                // ================= TOP BAR (v13.7.1: fully skinned per theme) =================
                if (activeSkin != com.purrsi.ui.skin.DexSkin.CLASSIC) {
                    val onTabSelect: (Int) -> Unit = { t ->
                        if (t == 1 && mainTab != 1) GeminiLiveClient.pauseAnyActiveVoiceSession("switched to Chat tab")
                        if (t == 2 && mainTab == 0) GeminiLiveClient.pauseAnyActiveVoiceSession("switched to Hub tab")
                        mainTab = t
                    }
                    com.purrsi.ui.skin.DexSkinHeader(
                        skin = activeSkin,
                        isFa = isFa,
                        level = vitality.level,
                        hasKey = hasAnyKey,
                        onSettings = { showSettingsSheet = true },
                        onStudio = { showStudioSheet = true }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    // 1.9.2: on the Voice tab the themed home already owns a dock (mic, pet, studio, chat)
                    // and the bottom nav; a second three-tab switcher on top of it was duplicated
                    // navigation — on a phone it ate a whole row and clipped the dock. Themed screens
                    // keep the tab row on Chat/Hub, where there is no dock, and reachable from the dock's
                    // own chat button.
                    if (mainTab != 0) {
                        com.purrsi.ui.skin.DexSkinTabs(
                            skin = activeSkin,
                            isFa = isFa,
                            mainTab = mainTab,
                            hubDot = focusRemainingSecs > 0 || quickNotes.any { !it.done },
                            showIslandButton = com.purrsi.ui.skin.HomeTile.ISLAND !in com.purrsi.ui.skin.skinTiles(activeSkin),
                            catInsideNotch = catInsideNotch,
                            onTab = onTabSelect,
                            onSearch = { showSpotlight = true },
                            onClipboard = { showClipboardPanel = true },
                            onIsland = {
                                if (!isScreenPetActive) onToggleScreenPet()
                                val nextInside = !catInsideNotch
                                catInsideNotch = nextInside
                                PurrsiPreferences.setCatInsideNotch(context, nextInside)
                                stageSpeech = if (nextInside) DexStrings.dockIntoIsland(isFa) else DexStrings.dropFromIsland(isFa)
                            }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                } else {
                    // The single-row bar needs ~460dp for the mark, the three tabs and the three 48dp
                    // actions. Below that, split the controls across two rows so nothing is clipped
                    // at the screen edge (most phones are 360–430dp wide).
                    val compactBar = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 470 ||
                        androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.05f
                    if (compactBar) {
                        CompactClassicToolbar(
                            isFa = isFa,
                            hasAnyKey = hasAnyKey,
                            mainTab = mainTab,
                            hubDot = focusRemainingSecs > 0 || quickNotes.any { !it.done },
                            onVoice = { mainTab = 0 },
                            onChat = {
                                if (mainTab != 1) GeminiLiveClient.pauseAnyActiveVoiceSession("switched to Chat tab")
                                mainTab = 1
                            },
                            onHub = {
                                if (mainTab == 0) GeminiLiveClient.pauseAnyActiveVoiceSession("switched to Hub tab")
                                mainTab = 2
                            },
                            onSearch = { showSpotlight = true },
                            onClipboard = { showClipboardPanel = true },
                            onSettings = { showSettingsSheet = true }
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                        PixelPurrsiMark(size = 18.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isFa) "پرسی" else "Purrsi",
                            color = DexTextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (hasAnyKey) DexTealDot else DexTextMuted.copy(alpha = 0.45f))
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        // Segmented Switcher: Voice | Chat | Hub
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(dexShape(11.dp))
                                .background(DexSurface)
                                .border(dexStroke(), DexBorder, dexShape(11.dp))
                                .padding(3.dp)
                        ) {
                            ModeSegmentButton(
                                label = if (isFa) "صدا" else "Voice",
                                selected = mainTab == 0,
                                onClick = { mainTab = 0 }
                            )
                            ModeSegmentButton(
                                label = if (isFa) "گفتگو" else "Chat",
                                selected = mainTab == 1,
                                onClick = {
                                    if (mainTab != 1) {
                                        GeminiLiveClient.pauseAnyActiveVoiceSession("switched to Chat tab")
                                    }
                                    mainTab = 1
                                }
                            )
                            ModeSegmentButton(
                                label = if (isFa) "میز کار" else "Hub",
                                selected = mainTab == 2,
                                showDot = focusRemainingSecs > 0 || quickNotes.any { !it.done },
                                onClick = {
                                    if (mainTab == 0) {
                                        GeminiLiveClient.pauseAnyActiveVoiceSession("switched to Hub tab")
                                    }
                                    mainTab = 2
                                }
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // v13.0.0: Purrsi Spotlight trigger
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(dexShape(10.dp))
                                .background(DexSurface)
                                .border(dexStroke(), DexBorder, dexShape(10.dp))
                                .semantics { contentDescription = if (isFa) "جستجو" else "Spotlight" }
                                .clickable { showSpotlight = true }
                        ) {
                            com.purrsi.ui.DexIconSearch(size = 17.dp, tint = DexTextPrimary)
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // v13.0.0: Smart Clipboard trigger
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(dexShape(10.dp))
                                .background(DexSurface)
                                .border(dexStroke(), DexBorder, dexShape(10.dp))
                                .semantics { contentDescription = if (isFa) "کپی هوشمند" else "Clipboard" }
                                .clickable { showClipboardPanel = true }
                        ) {
                            com.purrsi.ui.DexIconCopy(size = 17.dp, tint = DexTextPrimary)
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(dexShape(10.dp))
                                .background(DexSurface)
                                .border(dexStroke(), DexBorder, dexShape(10.dp))
                                .semantics { contentDescription = if (isFa) "تنظیمات" else "Settings" }
                                .clickable { showSettingsSheet = true }
                        ) {
                            DexIconSettings(size = 17.dp, tint = DexTextPrimary)
                        }
                        }
                    }
                }

                // Subtle 1-line setup card ONLY when no API key is configured
                if (!hasAnyKey) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(12.dp))
                            .background(DexSurface)
                            .border(dexStroke(), DexPurple.copy(alpha = 0.55f), dexShape(12.dp))
                            .clickable { showSettingsSheet = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isFa) "کلید API هنوز ثبت نشده است" else "API key not configured",
                                color = DexTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isFa) "برای فعال‌سازی گفتگو و مکالمه صوتی، کلید جمنای را در تنظیمات وارد کنید."
                                else "Add your Gemini API key in Settings to enable voice and chat.",
                                color = DexTextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        SmallActionPill(
                            label = if (isFa) "تنظیم" else "Setup",
                            bgColor = DexPurple,
                            textColor = Color.White,
                            onClick = { showSettingsSheet = true }
                        )
                    }
                }

                // ================= MAIN CONTENT STAGE =================
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AnimatedContent(
                        targetState = mainTab,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "mainStageMode"
                    ) { tabIdx ->
                        when (tabIdx) {
                            0 -> CompanionVoiceStage(
                                liveState = liveState,
                                amplitudeState = amplitudeState,
                                isSpeechDetected = isSpeechDetected,
                                liveError = liveError,
                                liveAction = liveAction,
                                activePose = activeStagePose,
                                stageSoftBodyState = stageSoftBodyState,
                                stageSpeech = stageSpeech,
                                vitality = vitality,
                                accessory = accessory,
                                beatSyncActive = beatSync,
                                isScreenPetActive = isScreenPetActive,
                                catInsideNotch = catInsideNotch,
                                focusRemainingSecs = focusRemainingSecs,
                                hasOverlayPermission = hasOverlayPermission,
                                isFa = isFa,
                                onForceSendVoice = { liveClient.finishCurrentUtteranceNow() },
                                onTouchPurrsi = { nx, ny -> handleStageBodyTouch(nx, ny) },
                                onToggleNotchDock = {
                                    if (!isScreenPetActive) onToggleScreenPet()
                                    val nextInside = !catInsideNotch
                                    catInsideNotch = nextInside
                                    PurrsiPreferences.setCatInsideNotch(context, nextInside)
                                    stageSpeech = if (nextInside) {
                                        DexStrings.dockIntoIsland(isFa)
                                    } else {
                                        DexStrings.dropFromIsland(isFa)
                                    }
                                },
                                onToggleFocus = { toggleFocus25m() },
                                onOpenPetCard = { showPetSheet = true },
                                onOpenSee = { showSeeSheet = true },
                                onCycleStyle = { showStudioSheet = true },
                                onClipboardAnalyze = {
                                    val clipTxt = clipboard.getText()?.trim().orEmpty()
                                    if (clipTxt.isNotBlank()) {
                                        GeminiLiveClient.pauseAnyActiveVoiceSession("clipboard analyze")
                                        mainTab = 1
                                        val prompt = if (isFa) {
                                            "این متن کپی‌شده را خلاصه یا بررسی کن:\n$clipTxt"
                                        } else {
                                            "Summarize or explain this copied text:\n$clipTxt"
                                        }
                                        chatClient.sendMessage(prompt, apiKey)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            if (isFa) "متنی در کلیپ‌بورد وجود ندارد" else "Clipboard is empty",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onRequestOverlayPerm = onRequestOverlayPermission,
                                voiceRunning = liveClient.isConnected() || liveState == LiveState.CONNECTING,
                                onMic = { startOrStopInAppVoice() },
                                onChat = { mainTab = 1 },
                                onPet = { onToggleScreenPet() },
                                // v1.6.1: the overlay panel's three toggles now reach real code instead of
                                // being dead cards. Show -> dock/undock the cat, Motion -> style sheet, Dance -> pet.
                                onShowPanel = {
                                    if (!isScreenPetActive) onToggleScreenPet()
                                    val nextInside = !catInsideNotch
                                    catInsideNotch = nextInside
                                    PurrsiPreferences.setCatInsideNotch(context, nextInside)
                                },
                                onToggleMotion = { showStudioSheet = true },
                                onToggleDance = { onToggleScreenPet() }
                            )
                            1 -> PurrsiChatConsoleStage(
                                chatClient = chatClient,
                                apiKey = apiKey,
                                activePose = activeStagePose,
                                accessory = accessory,
                                beatSyncActive = beatSync,
                                isFa = isFa
                            )
                            else -> com.purrsi.ui.PurrsiWorkspaceHub(
                                focusRemainingSecs = focusRemainingSecs,
                                focusDurationMins = focusDurationMins,
                                focusLabel = focusLabel,
                                focusSessionsCount = focusSessionsCount,
                                focusTotalMinutes = focusTotalMinutes,
                                quickNotes = quickNotes,
                                recentNotifs = recentNotifs,
                                memoriesCount = memories.size,
                                accessory = accessory,
                                isFa = isFa,
                                initialSubTab = hubSubTab,
                                onStartFocusPreset = { mins, topic ->
                                    PurrsiPreferences.startFocusTimer(context, mins, topic)
                                    focusRemainingSecs = PurrsiPreferences.getRemainingFocusSeconds(context)
                                    focusDurationMins = mins
                                    focusLabel = topic
                                    PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.DONE)
                                    onSelectStagePose(PurrsiPose.LAPTOP)
                                },
                                onStopFocus = {
                                    PurrsiPreferences.stopFocusTimer(context)
                                    focusRemainingSecs = 0
                                },
                                onAddNote = { txt ->
                                    PurrsiPreferences.addQuickNote(context, txt)
                                    quickNotes = PurrsiPreferences.getQuickNotes(context)
                                },
                                onToggleNoteDone = { id ->
                                    PurrsiPreferences.toggleQuickNoteDone(context, id)
                                    quickNotes = PurrsiPreferences.getQuickNotes(context)
                                },
                                onDeleteNote = { id ->
                                    PurrsiPreferences.removeQuickNote(context, id)
                                    quickNotes = PurrsiPreferences.getQuickNotes(context)
                                },
                                onClearDoneNotes = {
                                    PurrsiPreferences.clearCompletedQuickNotes(context)
                                    quickNotes = PurrsiPreferences.getQuickNotes(context)
                                },
                                onAskPurrsiAboutNote = { noteText ->
                                    mainTab = 1
                                    val prompt = if (isFa) {
                                        "درباره این یادداشت راهنمایی یا برنامه‌ریزی کوتاه بده:\n$noteText"
                                    } else {
                                        "Help me plan or expand on this note:\n$noteText"
                                    }
                                    chatClient.sendMessage(prompt, apiKey)
                                },
                                onSummarizeNotifs = { notifs ->
                                    mainTab = 1
                                    val joined = notifs.takeLast(6).joinToString("\n") {
                                        "- [${it.appName}] ${it.title}: ${it.text}"
                                    }
                                    val prompt = if (isFa) {
                                        "این اعلان‌های اخیر گوشی را به شکل کوتاه و اولویت‌بندی‌شده خلاصه کن:\n$joined"
                                    } else {
                                        "Summarize these recent phone notifications by priority:\n$joined"
                                    }
                                    chatClient.sendMessage(prompt, apiKey)
                                },
                                interpreterLang = liveClient.interpreterLang.value,
                                interpreterLine = if (liveClient.interpreterLang.value != null) (liveError ?: liveAction) else null,
                                onStartInterpreter = { code -> startInterpreter(code) },
                                onStopInterpreter = { liveClient.disconnect(reason = "user stopped interpreter") },
                                onSmartNotifSummary = { prompt ->
                                    mainTab = 1
                                    chatClient.sendMessage(prompt, apiKey)
                                },
                                onRunSmartBriefInChat = {
                                    mainTab = 1
                                    val rawSummary = runCatching { com.purrsi.feature.brief.DexMorningBrief.compose(context, isFa).text }
                                        .getOrElse { PurrsiActionExecutor.buildSmartDailyBrief(context) }
                                    val prompt = if (isFa) {
                                        "بر اساس این وضعیت لحظه‌ای گوشی و کارهای من، یک برنامه‌ریزی کوتاه، گرم و کاربردی برای امروز پیشنهاد بده:\n$rawSummary"
                                    } else {
                                        "Based on my current phone status, tasks, and reminders below, give me a concise, practical daily briefing and top priorities:\n$rawSummary"
                                    }
                                    chatClient.sendMessage(prompt, apiKey)
                                },
                                onRoutineExecuted = { badge ->
                                    focusRemainingSecs = PurrsiPreferences.getRemainingFocusSeconds(context)
                                    focusDurationMins = PurrsiPreferences.getFocusDurationMinutes(context)
                                    focusLabel = PurrsiPreferences.getFocusLabel(context)
                                    stageSpeech = badge
                                    Toast.makeText(context, badge, Toast.LENGTH_SHORT).show()
                                },
                                onOpenStudio = { showStudioSheet = true }
                            )
                        }
                    }
                }

                // ================= CLEAN BOTTOM DOCK (ONLY IN VOICE STAGE) =================
                if (mainTab == 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val voiceRunning = liveClient.isConnected() || liveState == LiveState.CONNECTING

                    if (activeSkin != com.purrsi.ui.skin.DexSkin.CLASSIC) {
                        com.purrsi.ui.skin.DexSkinDock(
                            skin = activeSkin,
                            isFa = isFa,
                            voiceRunning = voiceRunning,
                            petActive = isScreenPetActive,
                            studioOpen = showStudioSheet,
                            onMic = { startOrStopInAppVoice() },
                            onPet = { onToggleScreenPet() },
                            onStudio = { showStudioSheet = true },
                            onChat = { mainTab = 1 },
                            // 1.9.2: the glass dock's mark button had no action; it selects Voice now.
                            onVoice = { mainTab = 0 },
                            micIcon = { tint, running ->
                                if (running) DexIconStop(size = 18.dp, tint = tint) else DexIconMic(size = 20.dp, tint = tint)
                            },
                            pawIcon = { tint -> DexIconPaw(size = 18.dp, tint = tint) },
                            markIcon = { tint -> PixelPurrsiMark(size = 14.dp, tintWhite = tint, tongueColor = DexTealDot) }
                        )
                    } else Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier
                                .clip(dexShape(22.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(dexSurf(Color(0xFF1C1C27)), dexSurf(Color(0xFF121219)))
                                    )
                                )
                                .border(
                                    1.dp,
                                    Brush.horizontalGradient(
                                        listOf(
                                            DexTealDot.copy(alpha = 0.35f),
                                            dexInk().copy(alpha = 0.10f),
                                            DexPurpleBright.copy(alpha = 0.55f)
                                        )
                                    ),
                                    dexShape(22.dp)
                                )
                                .dexGlassSheen()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            // 1. Voice Mic / Stop Button
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(dexShape(13.dp))
                                    .background(
                                        Brush.radialGradient(
                                            if (voiceRunning) listOf(DexTealDot.copy(alpha = 0.35f), DexPurple.copy(alpha = 0.18f))
                                            else listOf(DexPurpleBright.copy(alpha = 0.22f), DexCard)
                                        )
                                    )
                                    .border(
                                        width = 1.dp,
                                        brush = if (voiceRunning) {
                                            Brush.linearGradient(listOf(DexTealDot, DexPurpleGlow))
                                        } else {
                                            Brush.linearGradient(listOf(DexPurpleBright.copy(alpha = 0.55f), DexBorder))
                                        },
                                        shape = dexShape(13.dp)
                                    )
                                    .clickable { startOrStopInAppVoice() }
                                    .semantics {
                                        contentDescription = if (voiceRunning) {
                                            if (isFa) "توقف صدا" else "Stop voice"
                                        } else {
                                            if (isFa) "میکروفون" else "Microphone"
                                        }
                                    }
                            ) {
                                if (voiceRunning) {
                                    DexIconStop(size = 18.dp, tint = DexPurpleGlow)
                                } else {
                                    DexIconMic(size = 20.dp, tint = DexTextPrimary)
                                }
                            }

                            // 2. Primary Floating Companion Button
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(46.dp)
                                    .clip(dexShape(13.dp))
                                    .background(
                                        if (isScreenPetActive) {
                                            Brush.horizontalGradient(listOf(DexPurple, Color(0xFF6D28D9)))
                                        } else {
                                            Brush.horizontalGradient(listOf(DexCard, DexCard))
                                        }
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isScreenPetActive) DexPurpleGlow else DexBorder,
                                        shape = dexShape(13.dp)
                                    )
                                    .clickable { onToggleScreenPet() }
                                    .padding(horizontal = 20.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PixelPurrsiMark(
                                        size = 15.dp,
                                        tongueColor = if (isScreenPetActive) DexTealDot else DexPurpleBright
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = when {
                                            isScreenPetActive && isFa -> "فعال روی صفحه"
                                            isScreenPetActive -> "Active on Screen"
                                            isFa -> "نمایش روی صفحه"
                                            else -> "Show on Screen"
                                        },
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            // 3. Open Purrsi Studio (Poses, Skins & Care)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(dexShape(13.dp))
                                    .background(if (showStudioSheet) DexPurple.copy(alpha = 0.24f) else DexCard)
                                    .border(
                                        1.dp,
                                        if (showStudioSheet) DexPurpleGlow else DexBorder,
                                        dexShape(13.dp)
                                    )
                                    .semantics { contentDescription = if (isFa) "استودیو" else "Studio" }
                                    .clickable { showStudioSheet = true }
                            ) {
                                DexIconPaw(size = 18.dp, tint = DexTextPrimary)
                            }
                        }
                    }
                }
            }

            // ================= SEE & ASK SHEET (v1.8.0) =================
            AnimatedVisibility(
                visible = showSeeSheet,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                com.purrsi.ui.DexSeeAskSheet(
                    isFa = isFa,
                    onAsk = { question ->
                        com.purrsi.feature.vision.DexScreenSee.start(context, question)
                    },
                    onClose = { showSeeSheet = false }
                )
            }

            // ================= PET SHEET (IDENTITY, CARE, SHOP, WEEK) =================
            // v1.8.0. A theme-agnostic surface on purpose: it is about the animal, not about the skin,
            // and it is the only place where the coin economy, the stage and the real week live.
            AnimatedVisibility(
                visible = showPetSheet,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                com.purrsi.ui.DexPetSheet(
                    isFa = isFa,
                    avatar = { scale ->
                        androidx.compose.foundation.layout.Box(
                            androidx.compose.ui.Modifier
                                .fillMaxSize()
                                .graphicsLayer { scaleX = scale; scaleY = scale }) {
                            StageSpriteHost(
                                pose = activeStagePose,
                                liveState = liveState,
                                amplitudeState = amplitudeState,
                                softBodyState = stageSoftBodyState,
                                accessory = accessory,
                                beatSyncActive = beatSync
                            )
                        }
                    },
                    onClose = { showPetSheet = false },
                    onAccessory = { acc -> accessory = acc }
                )
            }

            // ================= PURRSI STUDIO SHEET (POSES, SKINS & VITALITY) =================
            AnimatedVisibility(
                visible = showStudioSheet,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                com.purrsi.ui.PurrsiStudioSheet(
                    activePose = activeStagePose,
                    accessory = accessory,
                    beatSync = beatSync,
                    vitality = vitality,
                    isFa = isFa,
                    onSelectPose = { nextPose ->
                        onSelectStagePose(nextPose)
                        stageSpeech = DexStrings.poseReaction(nextPose.id, isFa)
                    },
                    onSelectAccessory = { acc ->
                        accessory = acc
                        PurrsiPreferences.setAccessory(context, acc)
                        activeStagePose = PurrsiPose.GLASSES
                        localPoseNonce++
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.TOGGLE_ON)
                        stageSpeech = if (isFa) "ظاهر: ${acc.labelFa}" else "Style: ${acc.labelEn}"
                    },
                    onToggleBeatSync = { en ->
                        beatSync = en
                        PurrsiPreferences.setBeatSyncEnabled(context, en)
                    },
                    onGiveCoffee = {
                        PurrsiPreferences.boostCompanionEnergy(context, 15)
                        PurrsiPreferences.addCompanionBond(context, 6)
                        vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.DONE, volume = 0.55f)
                        onSelectStagePose(PurrsiPose.COFFEE)
                        stageSpeech = if (isFa) "دمت گرم، قهوه‌ش به موقع بود." else "Thanks, needed that coffee."
                    },
                    onPatHead = {
                        stagePhysicsEngine.clearDizzy()
                        PurrsiPreferences.boostCompanionEnergy(context, 8)
                        PurrsiPreferences.addCompanionBond(context, 6)
                        vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                        PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.DONE, volume = 0.45f)
                        onSelectStagePose(PurrsiPose.WAVE)
                        stageSpeech = DexStrings.headPatReaction(isFa, headPatCount++)
                    },
                    onOpenThemes = {
                        showStudioSheet = false
                        showSkinPicker = true
                    },
                    onClose = { showStudioSheet = false }
                )
            }

            // ================= v13.7 THEME PICKER =================
            AnimatedVisibility(
                visible = showSkinPicker,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                com.purrsi.ui.skin.DexSkinPickerSheet(isFa = isFa, scrollState = skinPickerScroll, onClose = { showSkinPicker = false })
            }

            // ================= ORGANIZED SETTINGS SHEET =================
            AnimatedVisibility(
                visible = showSettingsSheet,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                PurrsiSettingsSheet(
                    apiKey = apiKey,
                    noVpnAltKey = noVpnAltKey,
                    relayUrl = relayUrl,
                    customProxy = customProxy,
                    regionCloak = regionCloak,
                    webSearchGrounding = webSearchGrounding,
                    memories = memories,
                    voiceOption = voiceOption,
                    chatModel = chatModel,
                    petSizeDp = petSizeDp,
                    autonomousLife = autonomousLife,
                    smartQuietMode = smartQuietMode,
                    phoneControl = phoneControl,
                    dynamicNotch = dynamicNotch,
                    gyroPhysics = gyroPhysics,
                    sfxEnabled = sfxEnabled,
                    accessory = accessory,
                    beatSync = beatSync,
                    notifReaderEnabled = notifReaderEnabled,
                    isFa = isFa,
                    onToggleLanguage = {
                        uiLang = PurrsiPreferences.toggleUiLanguage(context)
                    },
                    onToggleWebSearchGrounding = { en ->
                        webSearchGrounding = en
                        PurrsiPreferences.setWebSearchGroundingEnabled(context, en)
                    },
                    onVaultRestored = {
                        memories = PurrsiPreferences.getMemories(context)
                        quickNotes = PurrsiPreferences.getQuickNotes(context)
                        accessory = PurrsiPreferences.getAccessory(context)
                        voiceOption = PurrsiPreferences.getVoiceOption(context)
                        chatModel = PurrsiPreferences.getChatModel(context)
                        webSearchGrounding = PurrsiPreferences.isWebSearchGroundingEnabled(context)
                        vitality = PurrsiPreferences.getCompanionVitality(context, focusRemainingSecs > 0)
                    },
                    onSelectAccessory = { acc ->
                        accessory = acc
                        PurrsiPreferences.setAccessory(context, acc)
                    },
                    onToggleBeatSync = { en ->
                        beatSync = en
                        PurrsiPreferences.setBeatSyncEnabled(context, en)
                    },
                    onToggleNotifReader = { en ->
                        notifReaderEnabled = en
                        PurrsiPreferences.setNotifReaderEnabled(context, en)
                    },
                    onToggleSmartQuietMode = { en ->
                        smartQuietMode = en
                        PurrsiPreferences.setSmartQuietModeEnabled(context, en)
                    },
                    onSaveApiKey = { newKey ->
                        if (com.purrsi.data.DexKeyGuard.isForeignText(newKey)) {
                            Toast.makeText(
                                context,
                                if (isFa) "این متن کلید API نیست؛ فقط کلید جمنای (AIza...) را وارد کنید." else "That text is not an API key.",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            apiKey = com.purrsi.data.DexKeyGuard.sanitize(newKey)
                            PurrsiPreferences.setApiKey(context, apiKey)
                            Toast.makeText(
                                context,
                                if (isFa) "کلید API ذخیره شد" else "API key saved",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onSaveNoVpnAltKey = { newAlt ->
                        noVpnAltKey = com.purrsi.data.DexKeyGuard.cleanStored(newAlt)
                        PurrsiPreferences.setNoVpnAltKey(context, noVpnAltKey)
                        Toast.makeText(
                            context,
                            if (isFa) "کلید جایگزین ذخیره شد" else "Fallback key saved",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onSaveRelayUrl = { newRelay ->
                        relayUrl = newRelay.trim()
                        PurrsiPreferences.setRelayBaseUrl(context, relayUrl)
                        Toast.makeText(
                            context,
                            if (isFa) "نشانی رله ذخیره شد" else "Relay URL saved",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onSaveCustomProxy = { newProxy ->
                        customProxy = newProxy.trim()
                        PurrsiPreferences.setCustomProxy(context, customProxy)
                        Toast.makeText(
                            context,
                            if (isFa) "پروکسی ذخیره شد" else "Proxy saved",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleRegionCloak = { en ->
                        regionCloak = en
                        PurrsiPreferences.setRegionCloakEnabled(context, en)
                    },
                    onAddMemory = { fact ->
                        PurrsiPreferences.addMemory(context, fact)
                        memories = PurrsiPreferences.getMemories(context)
                    },
                    onRemoveMemory = { fact ->
                        PurrsiPreferences.removeMemory(context, fact)
                        memories = PurrsiPreferences.getMemories(context)
                    },
                    onSelectVoice = { v ->
                        voiceOption = v
                        PurrsiPreferences.setVoiceOption(context, v)
                    },
                    onSelectModel = { m ->
                        chatModel = m
                        PurrsiPreferences.setChatModel(context, m)
                    },
                    onChangePetSize = { sz ->
                        petSizeDp = sz
                        PurrsiPreferences.setPetSizeDp(context, sz)
                    },
                    onToggleAutonomous = { en ->
                        autonomousLife = en
                        PurrsiPreferences.setAutonomousLifeEnabled(context, en)
                    },
                    onTogglePhoneControl = { en ->
                        phoneControl = en
                        PurrsiPreferences.setPhoneControlEnabled(context, en)
                    },
                    onToggleDynamicNotch = { en ->
                        dynamicNotch = en
                        PurrsiPreferences.setDynamicNotchEnabled(context, en)
                    },
                    onToggleGyroPhysics = { en ->
                        gyroPhysics = en
                        PurrsiPreferences.setGyroPhysicsEnabled(context, en)
                    },
                    onToggleSfx = { en ->
                        sfxEnabled = en
                        PurrsiPreferences.setSfxEnabled(context, en)
                    },
                    onTriggerPose = { p ->
                        onSelectStagePose(p)
                        showSettingsSheet = false
                    },
                    onOpenThemes = {
                        showSettingsSheet = false
                        showSkinPicker = true
                    },
                    onClose = { showSettingsSheet = false }
                )
            }

            // ================= v13.0.0: PURRSI SPOTLIGHT (Global Command Palette) =================
            com.purrsi.feature.spotlight.DexSpotlight(
                visible = showSpotlight,
                isFa = isFa,
                onDismiss = { showSpotlight = false },
                onPromptSent = { prompt ->
                    chatClient.sendMessage(prompt, apiKey)
                    mainTab = 1
                },
                onActionSelected = { action ->
                    when (action.id) {
                        "chat" -> { mainTab = 1 }
                        "settings" -> { showSettingsSheet = true }
                        "translate" -> {
                            mainTab = 1
                            stageSpeech = if (isFa) "منوی ترجمه آماده است" else "Translation ready"
                        }
                    }
                }
            )

            // ================= v13.0.0: SMART CLIPBOARD PANEL =================
            AnimatedVisibility(
                visible = showClipboardPanel,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.76f))
                        .clickable(onClick = { showClipboardPanel = false }),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 80.dp)
                            .clickable(onClick = {})
                    ) {
                        com.purrsi.feature.clipboard.SmartClipboardPanel(
                            controller = smartClipboardController,
                            isFa = isFa,
                            onDismiss = { showClipboardPanel = false }
                        )
                    }
                }
            }
        }
    }
}


