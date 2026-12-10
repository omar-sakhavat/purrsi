package com.purrsi

import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexPill
import com.purrsi.ui.skin.dexStroke
import com.purrsi.ui.skin.skinBubble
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
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import com.purrsi.ui.rememberDexClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.audio.PurrsiSoundEngine
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.data.GeminiChatModel
import com.purrsi.data.GeminiVoiceOption
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.settings.PurrsiSettingsSheet
import com.purrsi.feature.settings.SmallActionPill
import com.purrsi.live.ChatMessage
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.live.GeminiRegionCloakEngine
import com.purrsi.live.LiveState
import com.purrsi.physics.BodyTouchZone
import com.purrsi.physics.PurrsiPhysicsEngine
import com.purrsi.physics.PokeReactionTier
import com.purrsi.physics.SoftBodySnapshot
import com.purrsi.ui.DexBgBlack
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexIconBell
import com.purrsi.ui.DexIconClock
import com.purrsi.ui.DexIconClose
import com.purrsi.ui.DexIconCopy
import com.purrsi.ui.DexIconCrown
import com.purrsi.ui.DexIconEye
import com.purrsi.ui.DexIconGlobe
import com.purrsi.ui.DexIconMic
import com.purrsi.ui.DexIconPaw
import com.purrsi.ui.DexIconSend
import com.purrsi.ui.DexIconSettings
import com.purrsi.ui.DexIconShieldBolt
import com.purrsi.ui.DexIconSparkle
import com.purrsi.ui.DexIconStop
import com.purrsi.ui.DexIconTrash
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexPurpleGlow
import com.purrsi.ui.DexStrings
import com.purrsi.ui.DexSurface
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.dexGlassSheen
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary
import com.purrsi.ui.DexTheme
import com.purrsi.ui.PurrsiDotMatrixVisualizer
import com.purrsi.ui.PurrsiGridBackground
import com.purrsi.ui.PurrsiSpeechBubble
import com.purrsi.ui.dexInk
import com.purrsi.ui.dexSurf
import com.purrsi.ui.skin.skinSurface
import com.purrsi.ui.PixelPurrsiMark
import com.purrsi.ui.RealPurrsiSprite
import com.purrsi.ui.VazirmatnFontFamily
import com.purrsi.ui.dexFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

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

private suspend fun encodeUriToJpegBase64(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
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
        isBackEnabled = showSkinPicker || showStudioSheet || showSettingsSheet || mainTab != 0,
        onBackCompleted = {
            when {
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
            if (activeSkin == com.purrsi.ui.skin.DexSkin.CLASSIC) {
                PurrsiGridBackground(
                    liveState = liveState,
                    isFocusActive = focusRemainingSecs > 0
                )
                com.purrsi.ui.DexStarfieldLayer()
            } else {
                com.purrsi.ui.skin.DexSkinBackdrop(activeSkin)
            }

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
                                onPet = { onToggleScreenPet() }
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

@Composable
private fun CompactClassicToolbar(
    isFa: Boolean,
    hasAnyKey: Boolean,
    mainTab: Int,
    hubDot: Boolean,
    onVoice: () -> Unit,
    onChat: () -> Unit,
    onHub: () -> Unit,
    onSearch: () -> Unit,
    onClipboard: () -> Unit,
    onSettings: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            PixelPurrsiMark(size = 18.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = if (isFa) "پرسی" else "Purrsi",
                color = DexTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(7.dp))
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .background(if (hasAnyKey) DexTealDot else DexTextMuted.copy(alpha = 0.45f))
            )
            Spacer(Modifier.weight(1f))
            CompactClassicToolbarAction(if (isFa) "جستجو" else "Spotlight", onSearch) {
                com.purrsi.ui.DexIconSearch(size = 17.dp, tint = DexTextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            CompactClassicToolbarAction(if (isFa) "کپی هوشمند" else "Clipboard", onClipboard) {
                com.purrsi.ui.DexIconCopy(size = 17.dp, tint = DexTextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            CompactClassicToolbarAction(if (isFa) "تنظیمات" else "Settings", onSettings) {
                DexIconSettings(size = 17.dp, tint = DexTextPrimary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .clip(dexShape(11.dp))
                .background(DexSurface)
                .border(dexStroke(), DexBorder, dexShape(11.dp))
                .padding(3.dp)
        ) {
            ModeSegmentButton(
                label = if (isFa) "صدا" else "Voice",
                selected = mainTab == 0,
                modifier = Modifier.weight(1f),
                onClick = onVoice
            )
            ModeSegmentButton(
                label = if (isFa) "گفتگو" else "Chat",
                selected = mainTab == 1,
                modifier = Modifier.weight(1f),
                onClick = onChat
            )
            ModeSegmentButton(
                label = if (isFa) "میز کار" else "Hub",
                selected = mainTab == 2,
                showDot = hubDot,
                modifier = Modifier.weight(1f),
                onClick = onHub
            )
        }
    }
}

@Composable
private fun CompactClassicToolbarAction(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp)
            .clip(dexShape(10.dp))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(10.dp))
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick)
    ) { icon() }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    selected: Boolean,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(dexShape(9.dp))
            .background(
                if (selected) {
                    Brush.verticalGradient(listOf(dexSurf(Color(0xFF281E3B)), dexSurf(Color(0xFF1C1829))))
                } else {
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                }
            )
            .border(
                width = 1.dp,
                color = if (selected) DexPurpleGlow.copy(alpha = 0.65f) else Color.Transparent,
                shape = dexShape(9.dp)
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected) dexInk() else DexTextMuted,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
        if (showDot) {
            Spacer(modifier = Modifier.width(5.dp))
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (selected) DexTealDot else Color(0xFFF59E0B))
            )
        }
    }
}

/** v13.3: isolated recomposition scope — only this tiny host restarts when amplitude / physics change. */
@Composable
private fun StageSpriteHost(
    pose: PurrsiPose,
    liveState: LiveState,
    amplitudeState: androidx.compose.runtime.FloatState,
    softBodyState: androidx.compose.runtime.State<SoftBodySnapshot>,
    accessory: PurrsiAccessory,
    beatSyncActive: Boolean
) {
    RealPurrsiSprite(
        freezeWhenCalm = true,
        pose = pose,
        liveState = liveState,
        amplitude = if (liveState == LiveState.SPEAKING || liveState == LiveState.LISTENING) amplitudeState.floatValue else 0f,
        isLoadingChat = false,
        sizeDp = 142.dp,
        softBody = softBodyState.value,
        showPointerStick = pose == PurrsiPose.POINTER,
        accessory = accessory,
        beatSyncActive = beatSyncActive
    )
}

@Composable
private fun StageVisualizerHost(
    liveState: LiveState,
    amplitudeState: androidx.compose.runtime.FloatState,
    matrixSize: androidx.compose.ui.unit.Dp = 144.dp
) {
    PurrsiDotMatrixVisualizer(
        liveState = liveState,
        amplitude = amplitudeState.floatValue,
        matrixSize = matrixSize
    )
}

@Composable
private fun CompanionVoiceStage(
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
    onPet: () -> Unit = {}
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
            voiceRunning = voiceRunning, onMic = onMic, onChat = onChat, onPet = onPet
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
private fun SkinnedVoiceStage(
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
    onPet: () -> Unit = {}
) {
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
    val state = com.purrsi.ui.skin.DexHomeState(
        liveState = liveState,
        isSpeechDetected = isSpeechDetected,
        statusLabel = statusLabel,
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
        onStudio = onCycleStyle
    )
    com.purrsi.ui.skin.DexSkinHome(skin, state, actions) { spriteSize ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(spriteSize).pointerInput(isFa) {
                detectTapGestures { offset ->
                    val nx = if (size.width > 0) (offset.x / size.width).coerceIn(0f, 1f) else 0.5f
                    val ny = if (size.height > 0) (offset.y / size.height).coerceIn(0f, 1f) else 0.6f
                    onTouchPurrsi(nx, ny)
                }
            }
        ) {
            StageSpriteHost(
                pose = activePose,
                liveState = liveState,
                amplitudeState = amplitudeState,
                softBodyState = stageSoftBodyState,
                accessory = accessory,
                beatSyncActive = beatSyncActive
            )
        }
    }
}

private fun Modifier.skinSurfaceCompat(skin: com.purrsi.ui.skin.DexSkin): Modifier =
    this.skinSurface(skin, com.purrsi.ui.skin.SkinRole.CHIP)

@Composable
private fun StageQuickPill(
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

@Composable
private fun PurrsiChatConsoleStage(
    chatClient: GeminiChatClient,
    apiKey: String,
    activePose: PurrsiPose,
    accessory: PurrsiAccessory,
    beatSyncActive: Boolean,
    isFa: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    // v14.3.6: text another app handed to Purrsi waits in the box (never auto-sent)
    val draft = DexChatDraft.value
    LaunchedEffect(draft) { if (!draft.isNullOrBlank()) { input = draft; DexChatDraft.value = null } }
    var attachedImageB64 by remember { mutableStateOf<String?>(null) }
    var isEncodingImg by remember { mutableStateOf(false) }

    val messages = chatClient.messages
    val isLoading = chatClient.isLoading.value
    val activeRoute = chatClient.activeRouteLabel.value
    val listState = rememberLazyListState()

    val pickerCtx = androidx.compose.ui.platform.LocalContext.current
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            isEncodingImg = true
            scope.launch {
                val b64 = encodeUriToJpegBase64(context, uri)
                isEncodingImg = false
                if (b64 != null) {
                    attachedImageB64 = b64
                }
            }
        }
    }

    LaunchedEffect(messages.size, isLoading) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }
    // v14.3.4: keep the streaming reply in view as it grows
    val streamLen = chatClient.streamingText.value?.length ?: 0
    LaunchedEffect(streamLen / 120) {
        if (streamLen > 0 && isLoading) listState.scrollToItem(messages.size, 100_000)
    }

    // v14.3.5: suggestions that fit the moment (who just wrote, who is waiting, morning brief, evening plan…)
    val suggestCtx = androidx.compose.ui.platform.LocalContext.current
    val digestVer by com.purrsi.feature.notifs.DexNotifDigest.version.collectAsState()
    val starterChips = remember(isFa, digestVer, messages.isEmpty()) {
        com.purrsi.feature.chat.DexSuggest.forNow(suggestCtx, isFa)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 10.dp)
    ) {
        if (messages.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Text(
                    text = activeRoute,
                    color = DexTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(dexShape(8.dp))
                        .background(DexSurface)
                        .border(dexStroke(), DexBorder, dexShape(8.dp))
                        .clickable { chatClient.clearHistory() }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    DexIconTrash(size = 11.dp, tint = DexTextMuted)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isFa) "پاک کردن" else "Clear",
                        color = DexTextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (messages.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val chatSkin = com.purrsi.ui.skin.DexSkinState.skin
                if (chatSkin == com.purrsi.ui.skin.DexSkin.NOTHING || chatSkin == com.purrsi.ui.skin.DexSkin.ARCADE) {
                    com.purrsi.ui.skin.DexRetroSprite(
                        if (chatSkin == com.purrsi.ui.skin.DexSkin.NOTHING) com.purrsi.ui.skin.RetroStyle.DOTS else com.purrsi.ui.skin.RetroStyle.PIXELS,
                        if (isLoading) PurrsiPose.LAPTOP else activePose, LiveState.IDLE, 108.dp
                    )
                } else RealPurrsiSprite(
                    freezeWhenCalm = true,
                    pose = if (isLoading) PurrsiPose.LAPTOP else activePose,
                    liveState = LiveState.IDLE,
                    amplitude = 0f,
                    isLoadingChat = isLoading,
                    sizeDp = 108.dp,
                    accessory = accessory,
                    beatSyncActive = beatSyncActive
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (isFa) "چطور کمکت کنم؟" else "How can I help?",
                    color = DexTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isFa) "سؤال بپرسید، فرمان سیستمی بدهید یا تصویر ارسال کنید."
                    else "Ask a question, run a phone command, or attach an image.",
                    color = DexTextMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                Spacer(modifier = Modifier.height(18.dp))
                // v14.3.6: chips wrap onto a second line and stay centred (the 4th chip used to be cut at the screen edge)
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    starterChips.forEach { (label, prompt) ->
                        Box(
                            modifier = Modifier
                                .clip(dexShape(10.dp))
                                .background(DexSurface)
                                .border(dexStroke(), DexBorder, dexShape(10.dp))
                                .clickable { chatClient.sendMessage(prompt, apiKey) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = label,
                                color = DexTextPrimary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                items(messages, key = { it.id }, contentType = { "ChatMessage" }) { msg ->
                    ChatBubbleItem(msg = msg, isFa = isFa)
                }
                val streamingNow = chatClient.streamingText.value
                if (isLoading && !streamingNow.isNullOrBlank()) {
                    // v14.3.4: the reply appears word by word while it streams in
                    item(key = "purr_streaming", contentType = "ChatMessage") {
                        ChatBubbleItem(msg = remember(streamingNow) { ChatMessage(id = "purr_streaming", isUser = false, text = streamingNow) }, isFa = isFa)
                    }
                } else if (isLoading) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            RealPurrsiSprite(
                                freezeWhenCalm = true,
                                pose = PurrsiPose.LAPTOP,
                                liveState = LiveState.THINKING,
                                amplitude = 0f,
                                isLoadingChat = true,
                                sizeDp = 38.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = DexStrings.cookingReply(isFa),
                                color = DexTextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        if (attachedImageB64 != null || isEncodingImg) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(dexShape(10.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexPurple.copy(alpha = 0.65f), dexShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = if (isEncodingImg) {
                        if (isFa) "در حال آماده‌سازی تصویر..." else "Preparing image..."
                    } else {
                        if (isFa) "تصویر پیوست شد" else "Image attached"
                    },
                    color = DexTextPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                if (!isEncodingImg) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DexCard)
                            .clickable { attachedImageB64 = null }
                            .padding(4.dp)
                    ) {
                        DexIconClose(size = 11.dp, tint = DexTextMuted)
                    }
                }
            }
        }

        val canSend = (input.isNotBlank() || attachedImageB64 != null) && !isLoading && !isEncodingImg
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(14.dp))
                .background(DexSurface)
                .border(dexStroke(), DexBorder, dexShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(48.dp)
                    .clip(dexShape(9.dp))
                    .background(if (attachedImageB64 != null) DexPurple.copy(alpha = 0.30f) else DexCard)
                    .border(
                        1.dp,
                        if (attachedImageB64 != null) DexPurpleGlow else DexBorder,
                        dexShape(9.dp)
                    )
                    .clickable(role = Role.Button) {
                        // v14.3.5: phones with the Files / Documents app disabled have no GET_CONTENT handler (crash found on ATD)
                        runCatching { imagePickerLauncher.launch("image/*") }.onFailure {
                            com.purrsi.diag.DexDiagLog.record("CHAT", "image picker missing: ${it.javaClass.simpleName}")
                            android.widget.Toast.makeText(
                                pickerCtx,
                                if (isFa) "برنامه‌ای برای انتخاب عکس پیدا نشد (Files / Gallery)." else "No app found to pick a photo (Files / Gallery).",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    .padding(horizontal = 10.dp)
                    .semantics { contentDescription = if (isFa) "افزودن تصویر" else "Attach image" }
            ) {
                Text(
                    text = if (isFa) "+ تصویر" else "+ Image",
                    color = if (attachedImageB64 != null) Color.White else DexTextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (input.isEmpty()) {
                    Text(
                        text = if (isFa) "پیام خود را بنویسید..." else "Write a message...",
                        color = DexTextMuted,
                        fontSize = 13.sp
                    )
                }
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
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
                            if (canSend) {
                                val q = input.trim()
                                val img = attachedImageB64
                                input = ""
                                attachedImageB64 = null
                                chatClient.sendMessage(q, apiKey, img)
                            }
                        }
                    ),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(48.dp)
                    .clip(dexShape(9.dp))
                    .background(if (canSend) DexPurple else DexCard)
                    .clickable(enabled = canSend, role = Role.Button) {
                        val q = input.trim()
                        val img = attachedImageB64
                        input = ""
                        attachedImageB64 = null
                        chatClient.sendMessage(q, apiKey, img)
                    }
                    .padding(horizontal = 12.dp)
                    .semantics { contentDescription = if (isFa) "ارسال پیام" else "Send message" }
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
                            text = if (isFa) "ارسال" else "Send",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatBubbleItem(msg: ChatMessage, isFa: Boolean) {
    val context = LocalContext.current
    val clipboard = rememberDexClipboard()

    Row(
        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (!msg.isUser) {
            when (com.purrsi.ui.skin.DexSkinState.skin) {
                com.purrsi.ui.skin.DexSkin.NOTHING -> com.purrsi.ui.skin.DexRetroSprite(
                    com.purrsi.ui.skin.RetroStyle.DOTS, PurrsiPose.IDLE, LiveState.IDLE, 34.dp
                )
                com.purrsi.ui.skin.DexSkin.ARCADE -> com.purrsi.ui.skin.DexRetroSprite(
                    com.purrsi.ui.skin.RetroStyle.PIXELS, PurrsiPose.IDLE, LiveState.IDLE, 34.dp
                )
                else -> RealPurrsiSprite(
                    freezeWhenCalm = true,
                    pose = PurrsiPose.IDLE,
                    liveState = LiveState.IDLE,
                    amplitude = 0f,
                    isLoadingChat = false,
                    sizeDp = 34.dp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(
                max = com.purrsi.ui.LocalDexWindow.current.bubbleMaxWidth(0.80f, 460.dp)
            )
        ) {
            if (msg.hasImageAttachment) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .clip(dexShape(6.dp))
                        .background(DexCard)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isFa) "تصویر پیوست‌شده" else "Attached image",
                        color = DexTealDot,
                        fontSize = 10.sp
                    )
                }
            }

            if (!msg.actionBadge.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .clip(dexShape(6.dp))
                        .background(DexPurple.copy(alpha = 0.18f))
                        .border(dexStroke(), DexPurple.copy(alpha = 0.65f), dexShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    DexIconSparkle(size = 10.dp, tint = DexPurpleGlow)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = msg.actionBadge,
                        color = DexPurpleGlow,
                        fontSize = 11.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .skinBubble(msg.isUser, msg.isError)
                    .padding(horizontal = 13.dp, vertical = 9.dp)
            ) {
                Text(
                    text = msg.text,
                    color = com.purrsi.ui.skin.skinBubbleText(msg.isUser),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    style = TextStyle(
                        fontFamily = dexFontFamily(isFa),
                        textDirection = TextDirection.Content
                    )
                )
            }

            if (!msg.isUser && !msg.isError && msg.text.isNotBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(dexShape(6.dp))
                            .clickable {
                                clipboard.setText(msg.text)
                                Toast.makeText(
                                    context,
                                    if (isFa) "پاسخ کپی شد" else "Copied",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        DexIconCopy(size = 10.dp, tint = DexTextMuted)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isFa) "کپی" else "Copy",
                            color = DexTextMuted,
                            fontSize = 10.sp
                        )
                    }

                    msg.sources.forEach { src ->
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(dexShape(7.dp))
                                    .background(DexCard)
                                    .border(dexStroke(), DexBorder, dexShape(7.dp))
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(src.url)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                            )
                                        }
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                DexIconGlobe(size = 10.dp, tint = DexTealDot)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = src.domain.ifBlank { src.title }.take(24),
                                    color = DexTextPrimary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
