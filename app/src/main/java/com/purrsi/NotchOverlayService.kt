package com.purrsi

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.audio.PurrsiSoundEngine
import com.purrsi.audio.FocusSoundscapeEngine
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.data.NowPlayingInfo
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.live.LiveState
import com.purrsi.physics.BodyTouchZone
import com.purrsi.physics.PurrsiPhysicsEngine
import com.purrsi.physics.PokeReactionTier
import com.purrsi.physics.SoftBodySnapshot
import com.purrsi.ui.DexStrings
import com.purrsi.ui.DynamicIslandNotchBar
import com.purrsi.ui.FloatingPurrsiCommandBar
import com.purrsi.ui.FloatingPurrsiPetOverlay
import kotlinx.coroutines.Job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableFloatStateOf
import com.purrsi.physics.DexMotionMath
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    init {
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    fun setScreenInteractive(interactive: Boolean) {
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) return
        lifecycleRegistry.currentState = if (interactive) {
            Lifecycle.State.RESUMED
        } else {
            Lifecycle.State.CREATED
        }
    }

    fun destroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

class NotchOverlayService : LifecycleService(), SensorEventListener {

    companion object {
        const val ACTION_STOP_PET = "app.purrsi.ACTION_STOP_PET"
        /** v14.1 — the assistant / lock-screen button starts (or stops) a voice conversation. */
        const val ACTION_LIVE_VOICE = "app.purrsi.ACTION_LIVE_VOICE"
        const val ACTION_LIVE_VOICE_STOP = "app.purrsi.ACTION_LIVE_VOICE_STOP"
        /** v14.0.3 — true while the overlay service is alive (the saved switch can be stale after an update). */
        @Volatile @JvmStatic var isRunning: Boolean = false
            private set
        private const val CHANNEL_ID = "purrsi_copilot_pet_channel"
        private const val NOTIFICATION_ID = 3001
    }

    private lateinit var windowManager: WindowManager
    private lateinit var overlayLifecycleOwner: OverlayLifecycleOwner
    private lateinit var liveClient: GeminiLiveClient
    private lateinit var chatClient: GeminiChatClient
    private var sensorManager: SensorManager? = null

    private var petView: ComposeView? = null
    private lateinit var petParams: WindowManager.LayoutParams

    private var notchView: View? = null
    private var islandFrameRef: IslandTouchFrame? = null
    private lateinit var notchParams: WindowManager.LayoutParams

    private var commandWrapper: FrameLayout? = null
    private lateinit var commandParams: WindowManager.LayoutParams
    private var isCommandBarAdded = false
    private val mainHandler = Handler(Looper.getMainLooper())

    // v7.0 Soft-Body Physics & Dynamic Island States
    private val physicsEngine = PurrsiPhysicsEngine()
    private val softBodyState = mutableStateOf(SoftBodySnapshot())
    private val showPointerStickState = mutableStateOf(false)
    private val dynamicNotchEnabled = mutableStateOf(true)
    private val catInsideNotch = mutableStateOf(false)
    private val isNotchExpanded = mutableStateOf(false)
    private val gyroPhysicsEnabled = mutableStateOf(true)
    private val isFaState = mutableStateOf(true)
    private val focusRemainingSecsState = mutableIntStateOf(0)
    // v13.9: adhan countdown on the island (last 15 min before an enabled prayer)
    private val prayerCountdownState = mutableStateOf<com.purrsi.feature.today.DexPrayerCountdown?>(null)
    private var prayerTickerJob: Job? = null

    // v13.10: tasbih counter mirrored on the island (same-process StateFlow shared with the Hub card)
    private val tasbihState = mutableStateOf<com.purrsi.feature.today.TasbihState?>(null)
    private var tasbihJob: Job? = null

    private fun startTasbihMirror() {
        tasbihJob?.cancel()
        com.purrsi.feature.today.DexTasbih.ensureLoaded(this)
        tasbihJob = lifecycleScope.launch {
            com.purrsi.feature.today.DexTasbih.state.collect { tasbihState.value = it }
        }
    }

    // v13.12 (wave 3): timer / stopwatch, Google Maps navigation and downloads on the island
    private val clockState = mutableStateOf<com.purrsi.feature.island.ClockState?>(null)
    private val navState = mutableStateOf<com.purrsi.feature.island.DexNav?>(null)
    private val downloadsState = mutableStateOf<List<com.purrsi.feature.island.DexDownload>>(emptyList())
    private var liveActivitiesJob: Job? = null

    private fun startLiveActivitiesMirror() {
        liveActivitiesJob?.cancel()
        com.purrsi.feature.island.DexTimers.ensureLoaded(this)
        val la = com.purrsi.feature.island.DexLiveActivities
        liveActivitiesJob = lifecycleScope.launch {
            launch { com.purrsi.feature.island.DexTimers.state.collect { clockState.value = it } }
            launch { la.nav.collect { navState.value = it } }
            launch { la.downloads.collect { downloadsState.value = it } }
            launch {
                var lastId = la.events.value?.id ?: 0L
                la.events.collect { ev ->
                    if (ev != null && ev.id != lastId) {
                        lastId = ev.id
                        val fa = isFaState.value
                        pushIslandEvent(IslandEventKind.DOWNLOAD_DONE, if (fa) "دانلود تمام شد" else "Download complete", ev.title.take(60))
                    }
                }
            }
            launch { while (isActive) { delay(30_000L); la.pruneStale() } }
        }
    }

    // v13.13 (wave 4): live captions bubble + quick translations + interpreter requests
    private val captionsState = mutableStateOf(com.purrsi.feature.translate.CaptionState())
    private var translateJob: Job? = null
    private var captionView: View? = null
    private var captionParams: WindowManager.LayoutParams? = null

    // v13.15 (wave 5): «یادم ماند ✓» on the island (tap = undo) + the morning brief
    private var wave5Job: Job? = null
    private var islandMemoryUndoId: Long? = null
    private var islandMemoryEventId: Long = -1L

    private fun startWave5Mirror() {
        wave5Job?.cancel()
        wave5Job = lifecycleScope.launch {
            launch {
                var lastId = com.purrsi.feature.memory.DexMemory.events.value?.id ?: 0L
                com.purrsi.feature.memory.DexMemory.events.collect { ev ->
                    if (ev != null && ev.id != lastId) {
                        lastId = ev.id
                        val fa = isFaState.value
                        pushIslandEvent(
                            IslandEventKind.MEMORY,
                            if (fa) "یادم ماند ✓" else "Remembered ✓",
                            ev.text.take(60) + if (fa) " · برای لغو بزن" else " · tap to undo"
                        )
                        islandMemoryUndoId = ev.memId
                        islandMemoryEventId = islandEventState.value?.id ?: -1L
                    }
                }
            }
            launch {
                var lastId = com.purrsi.feature.brief.DexMorningBrief.events.value?.id ?: 0L
                com.purrsi.feature.brief.DexMorningBrief.events.collect { ev ->
                    if (ev != null && ev.id != lastId) {
                        lastId = ev.id
                        pushIslandEvent(IslandEventKind.INFO, ev.title, ev.firstLine.take(80))
                        runCatching {
                            if (!catInsideNotch.value) playTemporaryPose(pose = PurrsiPose.COFFEE, durationMs = 2600L, sayText = null)
                        }
                    }
                }
            }
        }
    }

    // v14.0 (wave 7): moods, edge walk — each behind its own switch (DexPetLife.settings)
    private var wave7Job: Job? = null
    private var edgeWalkJob: Job? = null
    private var lastMoodShown: com.purrsi.feature.pet.PetMood? = null
    private var lastMoodBeatMs = 0L

    /** Same "free to do something" rules the autonomous life loop uses. */
    private fun petFreeForLife(): Boolean =
        isScreenInteractive && !isUserDragging && !catInsideNotch.value &&
            !com.purrsi.core.DexAppVisibility.isAppInForeground &&
            !isEdgePeekedLeft.value && !isEdgePeekedRight.value &&
            currentPose.value == PurrsiPose.IDLE &&
            motionRoutineJob?.isActive != true && poseResetJob?.isActive != true &&
            !liveClient.isConnected() && !chatClient.isLoading.value && !isCommandBarAdded && !showMiniMenu.value &&
            !com.purrsi.feature.pet.DexStarGame.isPlaying() && !recordingState.value.recording

    /** A full-screen app (video, game) hides the status bar — Purrsi stays out of the way then. */
    private fun isForegroundFullscreen(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return false
        val v = petView ?: return false
        return runCatching {
            val ins = v.rootWindowInsets ?: return false
            !ins.isVisible(android.view.WindowInsets.Type.statusBars())
        }.getOrDefault(false)
    }

    private fun startWave7Life() {
        wave7Job?.cancel()
        edgeWalkJob?.cancel()
        val PL = com.purrsi.feature.pet.DexPetLife
        val PR = com.purrsi.feature.pet.PetMoodRules
        PL.settings(this)
        wave7Job = lifecycleScope.launch {
            delay(20_000L)
            while (isActive) {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val m = PL.refresh(hour, batteryPctState.intValue, isChargingState.value)
                val now = SystemClock.uptimeMillis()
                if (PL.settings(this@NotchOverlayService).moods && m != lastMoodShown &&
                    m != com.purrsi.feature.pet.PetMood.CALM &&
                    (lastMoodBeatMs == 0L || now - lastMoodBeatMs > PR.MOOD_BEAT_GAP_MS) &&
                    petFreeForLife() && !isForegroundFullscreen()
                ) {
                    lastMoodShown = m
                    lastMoodBeatMs = now
                    com.purrsi.diag.DexDiagLog.record("PET", "mood beat $m")
                    playTemporaryPose(PR.poseFor(m), durationMs = 2600L, sayText = PR.lineFor(m, isFaState.value, Random.nextInt(4)))
                } else if (m == com.purrsi.feature.pet.PetMood.CALM) {
                    lastMoodShown = m
                }
                delay(60_000L)
            }
        }
        lifecycleScope.launch {
            PL.walkRequests.collect {
                PL.lastWalkResult = when {
                    catInsideNotch.value -> "skipped: Purrsi is inside the island"
                    !::petParams.isInitialized -> "skipped: pet window not ready"
                    isForegroundFullscreen() -> "skipped: a full-screen app is open"
                    else -> { triggerEdgeWalkRoutine(); "started at ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())}" }
                }
            }
        }
        edgeWalkJob = lifecycleScope.launch {
            while (isActive) {
                delay(PR.nextEdgeWalkDelayMs(Random.Default))
                // not now? try again every 2 minutes for a while, then wait for the next slot
                for (attempt in 0 until 8) {
                    val ok = PR.mayEdgeWalk(
                        enabled = PL.settings(this@NotchOverlayService).edgeWalk && autonomousLifeEnabled.value,
                        screenOn = isScreenInteractive,
                        fullscreen = isForegroundFullscreen(),
                        appForeground = com.purrsi.core.DexAppVisibility.isAppInForeground,
                        idle = petFreeForLife(),
                        insideNotch = catInsideNotch.value,
                        gameActive = com.purrsi.feature.pet.DexStarGame.isPlaying(),
                        recording = recordingState.value.recording
                    )
                    if (ok) { triggerEdgeWalkRoutine(); PL.lastWalkResult = "auto walk ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date())}"; break }
                    delay(120_000L)
                }
                motionRoutineJob?.join()
            }
        }
    }

    private fun triggerEdgeWalkRoutine() {
        if (catInsideNotch.value || !::petParams.isInitialized) return
        cancelActiveMotion()
        poseResetJob?.cancel()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        val fa = isFaState.value
        com.purrsi.diag.DexDiagLog.record("PET", "edge walk")
        showSpeech(if (fa) "یه دور دورِ صفحه قدم می‌زنم" else "Taking a stroll around the edges", autoHideMs = 3000L)
        motionRoutineJob = launchMotionRoutine {
            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val path = com.purrsi.feature.pet.PetMoodRules.edgeWalkPath(
                screenW = dm.widthPixels, screenH = dm.heightPixels, petPx = petPx,
                startX = petParams.x, startY = petParams.y,
                margin = (4 * dm.density).toInt(), topY = (72 * dm.density).toInt(), bottomPad = (110 * dm.density).toInt()
            )
            for (wp in path) {
                if (isForegroundFullscreen()) break
                facingLeftState.value = wp.x < petParams.x
                walkPetSmoothlyTo(wp.x, wp.y, speedDpPerSec = wp.speedDp, poseDuringMove = wp.pose)
            }
            PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
            currentPose.value = PurrsiPose.SIT
            delay(2600L)
            if (currentPose.value == PurrsiPose.SIT) currentPose.value = PurrsiPose.IDLE
        }
    }

    // v14.0 (wave 6): voice-note timer on the island, «صفحه‌ام را ببین» answers; (wave 7) «ستاره بگیر»
    private val recordingState = mutableStateOf(com.purrsi.feature.voicenotes.RecState())
    private val starGameState = mutableStateOf(com.purrsi.feature.pet.StarGameState())
    private var wave6Job: Job? = null

    private fun startWave6Mirror() {
        wave6Job?.cancel()
        val VN = com.purrsi.feature.voicenotes.DexVoiceNotes
        val SS = com.purrsi.feature.vision.DexScreenSee
        val SG = com.purrsi.feature.pet.DexStarGame
        wave6Job = lifecycleScope.launch {
            launch {
                var wasRecording = VN.rec.value.recording
                VN.rec.collect { r ->
                    recordingState.value = r
                    if (r.recording != wasRecording) {
                        wasRecording = r.recording
                        // background microphone access needs the "microphone" FGS type while recording
                        if (r.recording) startForegroundCompat(hasMicActive = true)
                        else if (!GeminiLiveClient.anyVoiceSessionActive()) startForegroundCompat(hasMicActive = false)
                    }
                }
            }
            launch {
                var lastId = VN.events.value?.id ?: 0L
                VN.events.collect { ev ->
                    if (ev != null && ev.id != lastId) {
                        lastId = ev.id
                        val fa = isFaState.value
                        if (ev.saved) pushIslandEvent(
                            IslandEventKind.VOICE_NOTE,
                            if (fa) "یادداشت صوتی ذخیره شد" else "Voice note saved",
                            ev.summary.ifBlank { if (fa) "در حال نوشتن متن…" else "Writing the text…" }.take(70)
                        )
                    }
                }
            }
            launch {
                var lastId = SS.state.value.id
                SS.state.collect { st ->
                    // the pet must not cover what the user wants Purrsi to look at
                    val hide = st.phase == com.purrsi.feature.vision.SeePhase.ASKING ||
                        st.phase == com.purrsi.feature.vision.SeePhase.CAPTURING
                    applyPetHiddenForCapture(hide)
                    if (st.id == lastId) return@collect
                    lastId = st.id
                    val fa = isFaState.value
                    when (st.phase) {
                        com.purrsi.feature.vision.SeePhase.THINKING -> runCatching {
                            if (!catInsideNotch.value) playTemporaryPose(PurrsiPose.READING, durationMs = 2400L, sayText = null)
                        }
                        com.purrsi.feature.vision.SeePhase.DONE -> {
                            pushIslandEvent(IslandEventKind.SCREEN, st.answer.take(110), if (fa) "جواب کامل در اعلان" else "Full answer in the notification")
                            if (!catInsideNotch.value) showSpeech(st.answer.take(170), autoHideMs = 11_000L)
                            SS.postAnswerNotification(this@NotchOverlayService, st.answer, st.route)
                            // v14.3.5: during a voice chat Purrsi also SAYS the answer (Gemini Live style)
                            if (GeminiLiveClient.sayInActiveSession(st.answer)) com.purrsi.diag.DexDiagLog.record("SEE", "answer queued for voice")
                        }
                        com.purrsi.feature.vision.SeePhase.ERROR ->
                            pushIslandEvent(IslandEventKind.VOICE_ERROR, if (fa) "صفحه‌ام را ببین" else "Look at my screen", st.error.orEmpty().take(90))
                        else -> Unit
                    }
                }
            }
            launch { SG.state.collect { starGameState.value = it } }
            launch {
                var lastId = SG.over.value?.id ?: 0L
                SG.over.collect { ov ->
                    if (ov == null || ov.id == lastId) return@collect
                    lastId = ov.id
                    val fa = isFaState.value
                    val title = if (fa) "امتیاز: ${com.purrsi.ui.DexBidi.toPersianDigits(ov.score.toString())}" else "Score: ${ov.score}"
                    val sub = if (ov.newBest) (if (fa) "رکورد تازه!" else "New best!")
                    else if (fa) "رکورد: ${com.purrsi.ui.DexBidi.toPersianDigits(ov.best.toString())}" else "Best: ${ov.best}"
                    pushIslandEvent(IslandEventKind.GAME_OVER, title, sub)
                    runCatching {
                        if (!catInsideNotch.value) {
                            if (ov.newBest) playTemporaryPose(PurrsiPose.SIU, durationMs = 2600L, sayText = if (fa) "رکورد زدی!" else "New record!")
                            else if (ov.score > 0) playTemporaryPose(PurrsiPose.WAVE, durationMs = 1800L, sayText = null)
                        }
                    }
                }
            }
        }
    }

    private var petHiddenForCapture = false

    private fun applyPetHiddenForCapture(hide: Boolean) {
        if (hide == petHiddenForCapture) return
        petHiddenForCapture = hide
        val v = petView ?: return
        v.animate().cancel()
        if (hide) {
            bubbleText.value = null
            v.alpha = 0f
        } else {
            applyPetAppForeground(com.purrsi.core.DexAppVisibility.isAppInForeground, animate = true)
        }
    }

    /** Tap on the island while «یادم ماند ✓» is showing → forget that fact again. */
    private fun undoIslandMemoryIfShowing(): Boolean {
        val ev = islandEventState.value ?: return false
        val memId = islandMemoryUndoId ?: return false
        if (ev.kind != IslandEventKind.MEMORY || ev.id != islandMemoryEventId) return false
        islandMemoryUndoId = null
        val ok = com.purrsi.feature.memory.DexMemory.undo(this, memId)
        val fa = isFaState.value
        if (ok) pushIslandEvent(IslandEventKind.INFO, if (fa) "فراموش شد" else "Forgotten", if (fa) "از حافظهٔ پرسی پاک شد" else "Removed from Purrsi's memory")
        return true
    }

    private fun startTranslateMirror() {
        translateJob?.cancel()
        val T = com.purrsi.feature.translate.DexTranslate
        val C = com.purrsi.feature.translate.DexCaptions
        translateJob = lifecycleScope.launch {
            launch {
                var shownErr: String? = C.state.value.error
                C.state.collect { st ->
                    captionsState.value = st
                    syncCaptionWindow(st.active)
                    val err = st.error
                    if (err == null) {
                        shownErr = null
                    } else if (!st.active && err != shownErr) {
                        shownErr = err
                        pushIslandEvent(IslandEventKind.VOICE_ERROR, if (isFaState.value) "زیرنویس زنده" else "Live captions", err.take(90))
                    }
                }
            }
            launch {
                var lastId = T.events.value?.id ?: 0L
                T.events.collect { ev ->
                    if (ev != null && ev.id != lastId) {
                        lastId = ev.id
                        val fa = isFaState.value
                        val sub = if (ev.target.isNotBlank()) (if (fa) "ترجمه به " else "→ ") + T.langName(ev.target, fa) else ""
                        pushIslandEvent(IslandEventKind.TRANSLATED, ev.text, sub)
                    }
                }
            }
            launch {
                var seen = T.interpreterRequests.value
                T.interpreterRequests.collect { n ->
                    if (n == seen) return@collect
                    seen = n
                    delay(700L)
                    // the REST voice loop switches by itself between turns; a Gemini Live socket in this overlay is
                    // reconnected with the interpreter prompt; with no session (typed command) one is started here
                    if (!T.hasPendingInterpreter()) return@collect
                    val liveSocket = liveClient.isLiveSocketActive()
                    if (GeminiLiveClient.anyVoiceSessionActive() && !liveSocket) return@collect
                    val code = T.takePendingInterpreter() ?: return@collect
                    if (code.equals("OFF", ignoreCase = true)) {
                        if (liveClient.isInterpreterActive()) {
                            liveClient.disconnect(reason = "interpreter off (command)")
                            startForegroundCompat(hasMicActive = false)
                        }
                        return@collect
                    }
                    if (liveSocket) delay(1_800L) // let Purrsi finish confirming before the socket is replaced
                    val hasMic = ContextCompat.checkSelfPermission(this@NotchOverlayService, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    val key = PurrsiPreferences.getApiKey(this@NotchOverlayService)
                    if (!hasMic || (key.isBlank() && PurrsiPreferences.getNoVpnAltKey(this@NotchOverlayService).isBlank())) return@collect
                    if (C.state.value.active && C.state.value.source == com.purrsi.feature.translate.CaptionSource.MIC) {
                        C.stop(this@NotchOverlayService)
                    }
                    startForegroundCompat(hasMicActive = true)
                    liveClient.startInterpreter(key, code)
                }
            }
        }
    }

    private fun captionPrefs() = getSharedPreferences("purr_translate", MODE_PRIVATE)

    private fun syncCaptionWindow(show: Boolean) {
        if (show && captionView == null) addCaptionWindow()
        else if (!show && captionView != null) removeCaptionWindow()
    }

    private fun addCaptionWindow() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val dm = resources.displayMetrics
        val margin = (12 * dm.density).toInt()
        val defaultY = computeSmartTopCapsuleY() + (64 * dm.density).toInt()
        val lp = WindowManager.LayoutParams(
            dm.widthPixels - margin * 2, // fixed width: never re-centred / resized while dragging
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = margin
            y = captionPrefs().getInt("bubble_y", defaultY).coerceIn(0, (dm.heightPixels - (140 * dm.density).toInt()).coerceAtLeast(0))
        }
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(overlayLifecycleOwner)
            setViewTreeViewModelStoreOwner(overlayLifecycleOwner)
            setViewTreeSavedStateRegistryOwner(overlayLifecycleOwner)
            setContent {
                com.purrsi.ui.DexCaptionBubble(
                    state = captionsState.value,
                    isFa = isFaState.value,
                    modifier = androidx.compose.ui.Modifier
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = {
                                hapticTick()
                                com.purrsi.feature.translate.DexCaptions.stop(this@NotchOverlayService)
                            })
                        }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = { captionParams?.let { captionPrefs().edit().putInt("bubble_y", it.y).apply() } }
                            ) { change, dy ->
                                change.consume()
                                moveCaptionWindow(dy)
                            }
                        }
                )
            }
        }
        captionParams = lp
        captionView = view
        runCatching { windowManager.addView(view, lp) }.onFailure { captionView = null }
    }

    private fun moveCaptionWindow(dy: Float) {
        val v = captionView ?: return
        val lp = captionParams ?: return
        val maxY = (resources.displayMetrics.heightPixels - v.height).coerceAtLeast(0)
        lp.y = (lp.y + dy.toInt()).coerceIn(0, maxY)
        runCatching { windowManager.updateViewLayout(v, lp) }
    }

    private fun removeCaptionWindow() {
        val v = captionView ?: return
        captionView = null
        runCatching { windowManager.removeView(v) }
    }

    private fun startPrayerCountdownTicker() {
        prayerTickerJob?.cancel()
        prayerTickerJob = lifecycleScope.launch {
            while (isActive) {
                val cd = runCatching { com.purrsi.feature.today.DexAdhan.countdown(this@NotchOverlayService) }.getOrNull()
                if (cd != prayerCountdownState.value) prayerCountdownState.value = cd
                delay(if (cd != null) 15_000L else 45_000L)
            }
        }
    }
    private val accessoryState = mutableStateOf(PurrsiAccessory.NONE)
    private val beatSyncState = mutableStateOf(false)
    private val nowPlayingState = mutableStateOf<NowPlayingInfo?>(null)
    private val notchAlertTextState = mutableStateOf<String?>(null)
    private var focusTickerJob: Job? = null
    private var beatSyncLoopJob: Job? = null
    private var notchAlertClearJob: Job? = null

    // Reactive UI state for Floating Purrsi Pet
    private val currentPose = mutableStateOf(PurrsiPose.LANDING)
    private val bubbleText = mutableStateOf<String?>(null)
    private val showMiniMenu = mutableStateOf(false)
    private val petSizeDpState = mutableIntStateOf(PurrsiPreferences.DEFAULT_PET_SIZE_DP)
    private val autonomousLifeEnabled = mutableStateOf(true)
    private val isEdgePeekedLeft = mutableStateOf(false)
    private val isEdgePeekedRight = mutableStateOf(false)

    // Locomotion State
    private val facingLeftState = mutableStateOf(false)
    private val walkStepPhaseState = mutableIntStateOf(0)
    private val laserDotNormXState = mutableStateOf<Float?>(null)

    private var poseResetJob: Job? = null
    private var motionRoutineJob: Job? = null
    private var physicsTickerJob: Job? = null
    private var bubbleDismissJob: Job? = null
    private var miniMenuHideJob: Job? = null
    private var autonomousJob: Job? = null
    private var poseWatchdogJob: Job? = null
    private var edgePeekReturnJob: Job? = null
    @Volatile private var walkInProgress = false
    private var motionPoseSinceMs = 0L

    // ---- v13.6 motion engine / island state ----
    /** Bumps on every new motion so a cancelled routine's cleanup can never clobber the next routine's pose. */
    private var motionGeneration = 0L
    private val gaitFpsState = mutableIntStateOf(0)
    private val warpScaleState = mutableFloatStateOf(1f)
    // Purrsi 1.1: natural motion — body stretch / yawn and a small flick (read only inside graphicsLayer)
    private val stretchState = mutableFloatStateOf(0f)
    private val wiggleState = mutableFloatStateOf(0f)
    private var lastBoredLineMs = 0L
    /** Purrsi 1.2 — cooldown so big screen-covering acts (zoomies/flip/patrol/island/wall/laser) aren't back-to-back. */
    private var lastBigActMs = 0L
    private val bubbleBiasState = mutableFloatStateOf(0f)
    private val bubbleBelowState = mutableStateOf(false)
    /** Real window params; [petParams] x/y is the *sprite's* on-screen top-left (logical position). */
    private lateinit var petWinParams: WindowManager.LayoutParams

    // v13.8: pet steps aside while the main app (with its big hero Purrsi) is on screen
    private val appVisibilityListener: (Boolean) -> Unit = { fg -> applyPetAppForeground(fg, animate = true) }

    private fun applyPetAppForeground(foreground: Boolean, animate: Boolean) {
        val v = petView ?: return
        if (!::petWinParams.isInitialized) return
        v.animate().cancel()
        val target = if (foreground) 0f else 1f
        if (animate) v.animate().alpha(target).setDuration(if (foreground) 200L else 360L).start() else v.alpha = target
        val notTouch = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val newFlags = if (foreground) petWinParams.flags or notTouch else petWinParams.flags and notTouch.inv()
        if (newFlags != petWinParams.flags) {
            petWinParams.flags = newFlags
            petParams.flags = newFlags
            if (v.isAttachedToWindow) runCatching { windowManager.updateViewLayout(v, petWinParams) }
        }
    }
    private var spriteAnchorX = 0
    private var spriteAnchorY = 0
    private val islandEventState = mutableStateOf<IslandEvent?>(null)
    private var islandEventClearJob: Job? = null
    private val islandBumpState = mutableIntStateOf(0)
    private val batteryPctState = mutableIntStateOf(-1)
    private val isChargingState = mutableStateOf(false)
    private var islandAutoCollapseJob: Job? = null
    private var islandVisitActive = false
    private var islandVisitReturnJob: Job? = null
    private var lastAutonomousActMs = 0L
    private var trickCycleIndex = 0
    private var isScreenInteractive = true
    private var isUserDragging = false
    private var flingHandledOnRelease = false
    private var lastShakeTimeMs = 0L
    private var lastTiltSlideMs = 0L
    private var sensorRegistered = false
    private var receiverAttachedUptimeMs = 0L
    private var lastHeadsetPlugState = -1
    private var lastRingerMode = -1
    private var fullBatteryNotified = false
    private var lowBatteryNotified = false
    private var headPatVariant = 0
    private var suppressNextTapMenu = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val fa = isFaState.value
            val pastInitialSticky = SystemClock.uptimeMillis() - receiverAttachedUptimeMs > 1400L

            when (action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    PurrsiPreferences.setLastScreenOffMs(this@NotchOverlayService, System.currentTimeMillis())
                    cancelActiveMotion()
                    updateSensorRegistration()
                    overlayLifecycleOwner.setScreenInteractive(false)
                    // v14.1: fresh lock-screen card (weather / next reminder) right before the lock screen shows
                    com.purrsi.feature.control.DexLockScreen.sync(this@NotchOverlayService)
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    overlayLifecycleOwner.setScreenInteractive(true)
                    updateSensorRegistration()
                }
                Intent.ACTION_USER_PRESENT -> {
                    // v13.15: first unlock after the chosen hour → spoken morning brief (once a day)
                    runCatching { com.purrsi.feature.brief.DexMorningBrief.onUnlock(this@NotchOverlayService) }
                    isScreenInteractive = true
                    overlayLifecycleOwner.setScreenInteractive(true)
                    updateSensorRegistration()
                    val lastOff = PurrsiPreferences.getLastScreenOffMs(this@NotchOverlayService)
                    if (lastOff > 0L && !catInsideNotch.value) {
                        val awayMins = ((System.currentTimeMillis() - lastOff) / 60_000L).coerceAtLeast(0L)
                        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                        when {
                            awayMins >= 90L -> {
                                val isMorning = hour in 6..10
                                playTemporaryPose(
                                    pose = if (isMorning) PurrsiPose.COFFEE else PurrsiPose.WAVE,
                                    durationMs = if (isMorning) 2300L else 1500L,
                                    sayText = DexStrings.welcomeBackLong(fa, isMorning)
                                )
                            }
                            awayMins >= 12L -> {
                                playTemporaryPose(
                                    pose = PurrsiPose.WAVE,
                                    durationMs = 1200L,
                                    sayText = DexStrings.welcomeBackShort(fa)
                                )
                            }
                            else -> {
                                if (currentPose.value == PurrsiPose.IDLE) {
                                    playTemporaryPose(PurrsiPose.WAVE, durationMs = 900L)
                                }
                            }
                        }
                    }
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    fullBatteryNotified = false
                    lowBatteryNotified = false
                    isChargingState.value = true
                    val pct = currentBatteryPct()
                    if (pct >= 0) batteryPctState.intValue = pct
                    pushIslandEvent(
                        IslandEventKind.CHARGING,
                        if (fa) "در حال شارژ" else "Charging",
                        DexStrings.chargerConnected(fa),
                        progress = if (pct >= 0) pct / 100f else -1f
                    )
                    if (!com.purrsi.feature.pet.DexPetLife.settings(this@NotchOverlayService).reactCharging) {
                        // wave 7: charging reaction switched off — the island event above is enough
                    } else if (!catInsideNotch.value) {
                        com.purrsi.diag.DexDiagLog.record("PET", "react charger on")
                        PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.DONE, volume = 0.65f)
                        playTemporaryPose(
                            if (com.purrsi.feature.pet.DexPetLife.settings(this@NotchOverlayService).moods) PurrsiPose.DANCE else PurrsiPose.IDEA,
                            durationMs = 2000L,
                            sayText = DexStrings.chargerConnected(fa)
                        )
                    } else {
                        showSpeech(DexStrings.chargerConnected(fa), autoHideMs = 3000L)
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    fullBatteryNotified = false
                    isChargingState.value = false
                    val pct = currentBatteryPct()
                    pushIslandEvent(
                        IslandEventKind.UNPLUGGED,
                        if (fa) "شارژر جدا شد" else "Unplugged",
                        DexStrings.chargerDisconnected(fa),
                        progress = if (pct >= 0) pct / 100f else -1f
                    )
                    if (!catInsideNotch.value && com.purrsi.feature.pet.DexPetLife.settings(this@NotchOverlayService).reactCharging) {
                        com.purrsi.diag.DexDiagLog.record("PET", "react charger off")
                        playTemporaryPose(
                            PurrsiPose.CONFUSED,
                            durationMs = 1600L,
                            sayText = DexStrings.chargerDisconnected(fa)
                        )
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    if (level >= 0) {
                        val pct = (level * 100) / scale
                        batteryPctState.intValue = pct
                        isChargingState.value = plugged
                        if (plugged && pct >= 100 && !fullBatteryNotified && pastInitialSticky) {
                            fullBatteryNotified = true
                            com.purrsi.diag.DexDiagLog.record("ISLAND", "battery full event")
                            pushIslandEvent(IslandEventKind.BATTERY_FULL, if (fa) "شارژ کامل شد" else "Fully charged", DexStrings.batteryFull(fa), 1f)
                            if (!catInsideNotch.value) {
                                playTemporaryPose(PurrsiPose.WAVE, durationMs = 2200L, sayText = DexStrings.batteryFull(fa))
                            }
                        } else if (!plugged && pct in 1..15 && !lowBatteryNotified && pastInitialSticky) {
                            lowBatteryNotified = true
                            com.purrsi.diag.DexDiagLog.record("ISLAND", "battery low event $pct%")
                            pushIslandEvent(IslandEventKind.BATTERY_LOW, if (fa) "باتری کمه" else "Low battery", DexStrings.lowBatteryWarn(fa, pct), pct / 100f)
                            if (!catInsideNotch.value) {
                                playTemporaryPose(PurrsiPose.SLEEP, durationMs = 2800L, sayText = DexStrings.lowBatteryWarn(fa, pct))
                            }
                        } else if (pct > 20) {
                            lowBatteryNotified = false
                        }
                    }
                }
                Intent.ACTION_BATTERY_LOW -> {
                    // v14.3.6: real percentage (it always said «۱۵٪») and the island event too — this broadcast often
                    // arrives before ACTION_BATTERY_CHANGED and used to swallow the island pop-up
                    if (!lowBatteryNotified) {
                        lowBatteryNotified = true
                        // v1.0.1: this broadcast comes BEFORE the matching ACTION_BATTERY_CHANGED, so the cached level is
                        // stale (the emulator run said «64%» at 9%) — ask BatteryManager for the live value first
                        val live = runCatching {
                            (getSystemService(BATTERY_SERVICE) as? BatteryManager)
                                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                        }.getOrDefault(-1)
                        val pct = live.takeIf { it in 1..100 } ?: currentBatteryPct().takeIf { it in 1..100 } ?: 15
                        if (live in 1..100) batteryPctState.intValue = live
                        com.purrsi.diag.DexDiagLog.record("ISLAND", "battery low (system) $pct%")
                        pushIslandEvent(IslandEventKind.BATTERY_LOW, if (fa) "باتری کمه" else "Low battery", DexStrings.lowBatteryWarn(fa, pct), pct / 100f)
                        if (!catInsideNotch.value) {
                            playTemporaryPose(PurrsiPose.SLEEP, durationMs = 2800L, sayText = DexStrings.lowBatteryWarn(fa, pct))
                        }
                    }
                }
                Intent.ACTION_HEADSET_PLUG -> {
                    val state = intent.getIntExtra("state", -1)
                    if (state == 0 || state == 1) {
                        val changed = lastHeadsetPlugState != -1 && lastHeadsetPlugState != state
                        lastHeadsetPlugState = state
                        if (changed && pastInitialSticky) {
                            pushIslandEvent(
                                if (state == 1) IslandEventKind.HEADPHONES_ON else IslandEventKind.HEADPHONES_OFF,
                                if (state == 1) (if (fa) "هدفون وصل شد" else "Headphones connected") else (if (fa) "هدفون جدا شد" else "Headphones disconnected")
                            )
                        }
                        if (changed && pastInitialSticky && !catInsideNotch.value) {
                            if (state == 1) {
                                playTemporaryPose(PurrsiPose.DANCE, durationMs = 2100L, sayText = DexStrings.headsetConnected(fa))
                            } else {
                                playTemporaryPose(PurrsiPose.CONFUSED, durationMs = 1500L, sayText = DexStrings.headsetDisconnected(fa))
                            }
                        }
                    }
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    val mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)
                    if (mode >= 0) {
                        val changed = lastRingerMode != -1 && lastRingerMode != mode
                        lastRingerMode = mode
                        if (changed && pastInitialSticky) {
                            when (mode) {
                                AudioManager.RINGER_MODE_NORMAL -> pushIslandEvent(IslandEventKind.RINGER_ON, if (fa) "زنگ روشن" else "Ringer on")
                                AudioManager.RINGER_MODE_VIBRATE -> pushIslandEvent(IslandEventKind.VIBRATE, if (fa) "حالت لرزش" else "Vibrate")
                                else -> pushIslandEvent(IslandEventKind.SILENT, if (fa) "حالت بی‌صدا" else "Silent mode")
                            }
                        }
                        if (changed && pastInitialSticky && !catInsideNotch.value) {
                            if (mode == AudioManager.RINGER_MODE_NORMAL) {
                                playTemporaryPose(PurrsiPose.WAVE, durationMs = 1400L, sayText = DexStrings.ringerNormal(fa))
                            } else {
                                playTemporaryPose(PurrsiPose.GLASSES, durationMs = 2100L, sayText = DexStrings.ringerSilent(fa))
                            }
                        }
                    }
                }
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                    if (pastInitialSticky) {
                        val on = intent.getBooleanExtra("state", false)
                        pushIslandEvent(
                            if (on) IslandEventKind.AIRPLANE_ON else IslandEventKind.AIRPLANE_OFF,
                            if (on) (if (fa) "حالت پرواز روشن" else "Airplane mode on") else (if (fa) "حالت پرواز خاموش" else "Airplane mode off")
                        )
                    }
                    if (pastInitialSticky && !catInsideNotch.value) {
                        val isOn = intent.getBooleanExtra("state", false)
                        playTemporaryPose(
                            pose = if (isOn) PurrsiPose.READING else PurrsiPose.WAVE,
                            durationMs = 1900L,
                            sayText = DexStrings.airplaneChanged(fa, isOn)
                        )
                    }
                }
            }
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            PurrsiPreferences.KEY_UI_LANGUAGE -> {
                isFaState.value = PurrsiPreferences.isPersian(this)
                startForegroundCompat(hasMicActive = ::liveClient.isInitialized && liveClient.isConnected())
            }
            PurrsiPreferences.KEY_FOCUS_END_MS -> {
                syncFocusTimerTicker()
            }
            PurrsiPreferences.KEY_PET_SIZE_DP -> {
                petSizeDpState.intValue = PurrsiPreferences.getPetSizeDp(this)
            }
            PurrsiPreferences.KEY_AUTONOMOUS_LIFE -> {
                autonomousLifeEnabled.value = PurrsiPreferences.isAutonomousLifeEnabled(this)
            }
            PurrsiPreferences.KEY_DYNAMIC_NOTCH -> {
                dynamicNotchEnabled.value = PurrsiPreferences.isDynamicNotchEnabled(this)
                syncNotchWindowVisibility()
            }
            PurrsiPreferences.KEY_CAT_INSIDE_NOTCH -> {
                val wantInside = PurrsiPreferences.isCatInsideNotch(this)
                if (wantInside != catInsideNotch.value) {
                    if (wantInside) dockCatIntoNotch() else dropCatOutOfNotch()
                }
            }
            PurrsiPreferences.KEY_GYRO_PHYSICS -> {
                gyroPhysicsEnabled.value = PurrsiPreferences.isGyroPhysicsEnabled(this)
                if (!gyroPhysicsEnabled.value) {
                    physicsEngine.targetGyroPitchDeg = 0f
                    physicsEngine.targetGyroRollDeg = 0f
                }
                updateSensorRegistration()
            }
            PurrsiPreferences.KEY_REQUESTED_POSE_NONCE -> {
                val poseId = PurrsiPreferences.getPrefs(this)
                    .getString(PurrsiPreferences.KEY_REQUESTED_POSE, null)
                if (!poseId.isNullOrBlank()) {
                    handleSpecialEffect(poseId)
                }
            }
            PurrsiPreferences.KEY_POINTER_NONCE -> {
                val raw = PurrsiPreferences.getPrefs(this)
                    .getString(PurrsiPreferences.KEY_POINTER_TARGET, null)
                if (!raw.isNullOrBlank()) {
                    val p = raw.split("|")
                    val nx = p.getOrNull(0)?.toFloatOrNull() ?: 0.5f
                    val ny = p.getOrNull(1)?.toFloatOrNull() ?: 0.45f
                    val lbl = p.getOrNull(2) ?: "Right here!"
                    triggerScreenPointerRoutine(nx, ny, lbl)
                }
            }
            PurrsiPreferences.KEY_AGENT_TAP_NONCE -> {
                val p = PurrsiPreferences.getPrefs(this).getString(PurrsiPreferences.KEY_AGENT_TAP, null)?.split("|")
                val ax = p?.getOrNull(0)?.toIntOrNull(); val ay = p?.getOrNull(1)?.toIntOrNull()
                if (ax != null && ay != null) runCatching { triggerAgentTapRoutine(ax, ay) }
            }
            PurrsiPreferences.KEY_ACCESSORY -> {
                accessoryState.value = PurrsiPreferences.getAccessory(this)
            }
            PurrsiPreferences.KEY_BEAT_SYNC_ENABLED -> {
                beatSyncState.value = PurrsiPreferences.isBeatSyncEnabled(this)
                syncBeatDanceLoop()
            }
            PurrsiPreferences.KEY_LATEST_NOTIF_NONCE -> {
                // Decrypted, never the raw stored value: that is AES-GCM ciphertext (see
                // PurrsiPreferences.getLatestNotificationAlert) and used to appear on the island.
                val summary = PurrsiPreferences.getLatestNotificationAlert(this)
                if (summary.isNotBlank() && PurrsiPreferences.isNotifReaderEnabled(this)) {
                    handleIncomingNotificationCompanion(summary)
                }
            }
            PurrsiPreferences.KEY_NOW_PLAYING_JSON -> {
                nowPlayingState.value = PurrsiPreferences.getNowPlaying(this)
            }
            PurrsiPreferences.KEY_REMINDER_ALERT_NONCE -> {
                val remTxt = PurrsiPreferences.getPrefs(this)
                    .getString(PurrsiPreferences.KEY_REMINDER_ALERT_TEXT, null)
                if (!remTxt.isNullOrBlank()) {
                    PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.DONE, volume = 0.75f)
                    pushIslandEvent(IslandEventKind.REMINDER, if (isFaState.value) "یادآوری" else "Reminder", remTxt)
                    if (!catInsideNotch.value) {
                        playTemporaryPose(PurrsiPose.IDEA, durationMs = 2400L, sayText = remTxt)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        com.purrsi.core.DexAppVisibility.addListener(appVisibilityListener)
        runCatching { com.purrsi.feature.control.DexLife.ensureSteps(this) } // v14.2: low-power step counter (if allowed)
        // L1 fix: satisfy the startForegroundService() contract FIRST. Stopping a service that was started
        // with startForegroundService() before it calls startForeground() crashes the whole app
        // ("did not then call Service.startForeground()").
        createNotificationChannel()
        startForegroundCompat(hasMicActive = false)
        runCatching { com.purrsi.ui.skin.DexSkinState.ensureLoaded(this) }
        if (!Settings.canDrawOverlays(this)) {
            PurrsiPreferences.setServiceEnabled(this, false)
            stopSelf()
            return
        }
        isRunning = true
        PurrsiSoundEngine.ensureInitialized(applicationContext)

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
        overlayLifecycleOwner = OverlayLifecycleOwner()

        petSizeDpState.intValue = PurrsiPreferences.getPetSizeDp(this)
        autonomousLifeEnabled.value = PurrsiPreferences.isAutonomousLifeEnabled(this)
        dynamicNotchEnabled.value = PurrsiPreferences.isDynamicNotchEnabled(this)
        catInsideNotch.value = PurrsiPreferences.isCatInsideNotch(this)
        gyroPhysicsEnabled.value = PurrsiPreferences.isGyroPhysicsEnabled(this)
        isFaState.value = PurrsiPreferences.isPersian(this)
        accessoryState.value = PurrsiPreferences.getAccessory(this)
        beatSyncState.value = PurrsiPreferences.isBeatSyncEnabled(this)
        nowPlayingState.value = PurrsiPreferences.getNowPlaying(this)
        PurrsiPreferences.getPrefs(this).registerOnSharedPreferenceChangeListener(prefsListener)

        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true

        receiverAttachedUptimeMs = SystemClock.uptimeMillis()
        val amInit = getSystemService(AUDIO_SERVICE) as? AudioManager
        lastRingerMode = amInit?.ringerMode ?: -1

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
        }

        liveClient = GeminiLiveClient(
            context = applicationContext,
            onSpecialEffect = { effect -> handleSpecialEffect(effect) }
        )
        chatClient = GeminiChatClient(
            context = applicationContext,
            onSpecialEffect = { effect -> handleSpecialEffect(effect) }
        )

        initCommandParams()
        setupPetWindow()
        setupDynamicNotchWindow()
        startPrayerCountdownTicker()
        startTasbihMirror()
        startLiveActivitiesMirror()
        startTranslateMirror()
        startWave5Mirror()
        startWave6Mirror()
        com.purrsi.feature.control.DexLockScreen.sync(this) // v14.1
        updateSensorRegistration()
        syncFocusTimerTicker()
        syncBeatDanceLoop()

        if (!catInsideNotch.value) {
            val now = SystemClock.uptimeMillis()
            physicsEngine.onLandImpact(1.0f, now)
            startPhysicsTickerIfNeeded()
            PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.THUD, volume = 0.65f)
            playTemporaryPose(
                PurrsiPose.LANDING,
                durationMs = 1300L,
                sayText = DexStrings.landGreeting(isFaState.value)
            )
        }
        startAutonomousLifeLoop()
        startWave7Life()
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            com.purrsi.ui.Purrsi3DAtlasEngine.prewarm(
                applicationContext,
                intArrayOf(
                    R.drawable.atlas_waiting, R.drawable.atlas_walk_left, R.drawable.atlas_walk_right,
                    R.drawable.atlas_drop, R.drawable.atlas_jutsu
                )
            )
        }
    }

    private fun syncFocusTimerTicker() {
        focusTickerJob?.cancel()
        val initial = PurrsiPreferences.getRemainingFocusSeconds(this)
        focusRemainingSecsState.intValue = initial
        if (initial <= 0) return

        focusTickerJob = lifecycleScope.launch {
            while (isActive) {
                val rem = PurrsiPreferences.getRemainingFocusSeconds(this@NotchOverlayService)
                focusRemainingSecsState.intValue = rem
                if (rem <= 0) {
                    PurrsiPreferences.stopFocusTimer(this@NotchOverlayService)
                    FocusSoundscapeEngine.stop()
                    PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.DONE, force = true)
                    hapticTick()
                    pushIslandEvent(IslandEventKind.FOCUS_DONE, if (isFaState.value) "تمرکز تموم شد!" else "Focus complete!", DexStrings.focusDone(isFaState.value))
                    if (!catInsideNotch.value) {
                        playTemporaryPose(
                            PurrsiPose.SIU,
                            durationMs = 3000L,
                            sayText = DexStrings.focusDone(isFaState.value)
                        )
                    } else {
                        showSpeech(DexStrings.focusDone(isFaState.value), autoHideMs = 4200L)
                    }
                    break
                }
                delay(1000L)
            }
        }
    }

    private fun toggleQuickFocus25m() {
        val rem = PurrsiPreferences.getRemainingFocusSeconds(this)
        val fa = isFaState.value
        if (rem > 0) {
            PurrsiPreferences.stopFocusTimer(this)
            focusRemainingSecsState.intValue = 0
            showSpeech(if (fa) "تایمر تمرکز متوقف شد" else "Focus timer stopped", autoHideMs = 2400L)
        } else {
            PurrsiPreferences.startFocusTimer(this, 25, if (fa) "تمرکز عمیق" else "Deep Focus")
            syncFocusTimerTicker()
            pushIslandEvent(IslandEventKind.FOCUS_STARTED, if (fa) "تمرکز شروع شد" else "Focus started", if (fa) "۲۵ دقیقه · موفق باشی" else "25 min · you got this")
            PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.DONE, volume = 0.72f)
            if (!catInsideNotch.value) {
                playTemporaryPose(PurrsiPose.LAPTOP, durationMs = 2400L, sayText = DexStrings.focusStarted(fa, 25))
            } else {
                showSpeech(DexStrings.focusStarted(fa, 25), autoHideMs = 3000L)
            }
        }
    }

    private fun syncBeatDanceLoop() {
        beatSyncLoopJob?.cancel()
        if (!beatSyncState.value) {
            if (currentPose.value == PurrsiPose.DANCE) {
                currentPose.value = PurrsiPose.IDLE
            }
            return
        }
        beatSyncLoopJob = lifecycleScope.launch {
            var step = 0
            while (isActive && beatSyncState.value) {
                val p = currentPose.value
                if (isScreenInteractive && !catInsideNotch.value && !isUserDragging &&
                    liveClient.state.value == LiveState.IDLE &&
                    motionRoutineJob?.isActive != true &&
                    (p == PurrsiPose.IDLE || p == PurrsiPose.DANCE || p == PurrsiPose.SIU)
                ) {
                    currentPose.value = if (step % 5 == 4) PurrsiPose.SIU else PurrsiPose.DANCE
                    physicsEngine.onBodyPoke(0.5f, 0.6f, SystemClock.uptimeMillis())
                    startPhysicsTickerIfNeeded()
                }
                step++
                delay(1650L)
            }
        }
    }

    private fun toggleBeatSyncFromOverlay() {
        val next = !beatSyncState.value
        beatSyncState.value = next
        PurrsiPreferences.setBeatSyncEnabled(this, next)
        val fa = isFaState.value
        if (next) {
            PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.SIX_SEVEN, volume = 0.75f)
            if (catInsideNotch.value) {
                dropCatOutOfNotch(afterPose = PurrsiPose.DANCE)
            }
            showSpeech(if (fa) "رقص با ریتم موزیک فعال شد!" else "Beat-Sync Dance Mode ON!", autoHideMs = 2800L)
        } else {
            showSpeech(if (fa) "رقص با ریتم موزیک خاموش شد" else "Beat-Sync Dance OFF", autoHideMs = 2200L)
        }
        syncBeatDanceLoop()
    }

    private fun cycleAccessoryFromOverlay() {
        val next = PurrsiPreferences.cycleAccessory(this)
        accessoryState.value = next
        val fa = isFaState.value
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.TOGGLE_ON, volume = 0.65f)
        if (!catInsideNotch.value) {
            playTemporaryPose(
                PurrsiPose.GLASSES,
                durationMs = 1800L,
                sayText = if (fa) "استایل جدید: ${next.labelFa}" else "Equipped: ${next.labelEn}"
            )
        } else {
            pushIslandEvent(IslandEventKind.STYLE, if (fa) "استایل جدید" else "New style", next.localized(fa))
        }
    }

    private fun handleIncomingNotificationCompanion(summary: String) {
        if (!isScreenInteractive) return
        // Hard stop on anything that still looks like stored ciphertext or a bare base64 blob: the
        // island must never display a secret, encrypted or not.
        if (summary.startsWith("purrenc1:") || summary.startsWith("dexenc1:")) return
        if (summary.length > 24 && summary.none { it == ' ' } && summary.count { it == '/' || it == '+' } > 2) return
        val fa = isFaState.value
        val alertLine = if (fa) "پیام جدید • $summary" else "New Alert • $summary"
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.DONE, volume = 0.55f)
        val sep = summary.indexOf(':')
        if (sep in 1..40) {
            pushIslandEvent(IslandEventKind.NOTIFICATION, summary.substring(0, sep).trim(), summary.substring(sep + 1).trim().take(80))
        } else {
            pushIslandEvent(IslandEventKind.NOTIFICATION, if (fa) "پیام جدید" else "New message", summary.take(80))
        }
        val pet = com.purrsi.feature.pet.DexPetLife
        if (catInsideNotch.value || !pet.settings(this).reactNotifs || isForegroundFullscreen()) {
            // the island already shows it
        } else {
            com.purrsi.diag.DexDiagLog.record("PET", "react notification")
            playTemporaryPose(
                com.purrsi.feature.pet.PetMoodRules.notificationPose(if (pet.settings(this).moods) pet.mood.value else null),
                durationMs = 3400L,
                sayText = alertLine.take(120)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP_PET) {
            triggerPortalExit()
        }
        // v14.1: Purrsi as the phone's assistant / the lock-screen talk button
        if (intent?.action == ACTION_LIVE_VOICE && ::liveClient.isInitialized) {
            if (!liveClient.isConnected() && liveClient.state.value != LiveState.CONNECTING) toggleLiveVoice()
        }
        if (intent?.action == ACTION_LIVE_VOICE_STOP && ::liveClient.isInitialized) {
            if (liveClient.isConnected() || liveClient.state.value == LiveState.CONNECTING) toggleLiveVoice()
        }
        return START_STICKY
    }

    private fun updateSensorRegistration() {
        val sm = sensorManager ?: return
        val shouldListen = isScreenInteractive && gyroPhysicsEnabled.value && !catInsideNotch.value
        if (shouldListen && !sensorRegistered) {
            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null) {
                runCatching {
                    sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
                    sensorRegistered = true
                }
            }
        } else if (!shouldListen && sensorRegistered) {
            runCatching {
                sm.unregisterListener(this)
                sensorRegistered = false
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val ax = event.values.getOrNull(0) ?: 0f
        val ay = event.values.getOrNull(1) ?: 0f
        val az = event.values.getOrNull(2) ?: 0f

        // 3D Perspective Tilt: map phone gravity vector to crisp +/-15 deg 3D depth!
        val targetRoll = (-ax * 2.1f).coerceIn(-16f, 16f)
        val targetPitch = ((ay - 6.5f) * 1.6f).coerceIn(-14f, 14f)
        if (abs(targetRoll - physicsEngine.targetGyroRollDeg) > 0.4f ||
            abs(targetPitch - physicsEngine.targetGyroPitchDeg) > 0.4f
        ) {
            physicsEngine.targetGyroRollDeg = targetRoll
            physicsEngine.targetGyroPitchDeg = targetPitch
            startPhysicsTickerIfNeeded()
        }

        // Shake KO / Dizzy Stars Detector!
        val mag = sqrt(ax * ax + ay * ay + az * az)
        val now = SystemClock.uptimeMillis()
        if (mag > 21.5f && now - lastShakeTimeMs > 2200L && !catInsideNotch.value &&
            com.purrsi.feature.pet.DexPetLife.settings(this).reactShake
        ) {
            lastShakeTimeMs = now
            com.purrsi.diag.DexDiagLog.record("PET", "react shake")
            hapticTick()
            PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, force = true)
            physicsEngine.triggerDizzyStars(now, durationMs = 2800L)
            startPhysicsTickerIfNeeded()
            playTemporaryPose(PurrsiPose.CONFUSED, durationMs = 2200L, sayText = DexStrings.shakeEarthquake(isFaState.value))
            return
        }

        // Steep Phone Tilt Slide: when tilted sharply sideways while standing idle, Purrsi slides gently!
        if (abs(ax) > 6.6f &&
            now - lastTiltSlideMs > 9500L &&
            now - lastShakeTimeMs > 3000L &&
            !isUserDragging &&
            !catInsideNotch.value &&
            currentPose.value == PurrsiPose.IDLE &&
            ::petParams.isInitialized
        ) {
            lastTiltSlideMs = now
            val slideLeft = ax > 0f // Positive Android accel X means left side of phone is tilted down
            triggerGentleTiltSlide(slideLeft)
        }
    }

    private fun triggerGentleTiltSlide(slideLeft: Boolean) {
        if (motionRoutineJob?.isActive == true) return
        val dm = resources.displayMetrics
        val petPx = (petSizeDpState.intValue * dm.density).toInt()
        val minX = 12
        val maxX = (dm.widthPixels - petPx - 12).coerceAtLeast(24)
        val stepPx = ((if (slideLeft) -1 else 1) * (42 * dm.density)).toInt()
        val targetX = (petParams.x + stepPx).coerceIn(minX, maxX)
        if (abs(targetX - petParams.x) < (14 * dm.density).toInt()) return

        facingLeftState.value = slideLeft
        val fa = isFaState.value
        motionRoutineJob = launchMotionRoutine {
            currentPose.value = if (slideLeft) PurrsiPose.DRAG_LEFT else PurrsiPose.DRAG_RIGHT
            showSpeech(DexStrings.tiltSlideReaction(fa), autoHideMs = 2600L)
            tweenPetTo(targetX, petParams.y, 340L, easing = { DexMotionMath.easeOutCubic(it) })
            PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
            if (!isUserDragging) {
                currentPose.value = PurrsiPose.IDLE
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun startPhysicsTickerIfNeeded() {
        if (physicsTickerJob?.isActive == true) return
        physicsTickerJob = lifecycleScope.launch {
            var lastMs = SystemClock.uptimeMillis()
            while (isActive) {
                delay(16L)
                val now = SystemClock.uptimeMillis()
                val dt = (now - lastMs).coerceIn(1L, 48L)
                lastMs = now
                val speaking = liveClient.state.value == LiveState.SPEAKING
                val amp = liveClient.audioAmplitude.floatValue
                softBodyState.value = physicsEngine.step(dt, now, voiceAmp = amp, isSpeaking = speaking)
                if (!physicsEngine.isActive(now) && !speaking) {
                    break
                }
            }
        }
    }

    private fun computeRouteBadge(): String {
        val fa = isFaState.value
        val relay = PurrsiPreferences.getRelayBaseUrl(this)
        val proxy = PurrsiPreferences.getCustomProxy(this)
        val key = PurrsiPreferences.getApiKey(this)
        val alt = PurrsiPreferences.getNoVpnAltKey(this)
        return when {
            proxy.isNotBlank() -> if (fa) "پروکسی" else "Proxy"
            relay.isNotBlank() -> if (fa) "ورکر اختصاصی" else "Relay"
            PurrsiPreferences.isGoogleGeminiKey(key) -> "Gemini"
            key.startsWith("gsk_") || alt.startsWith("gsk_") -> "Groq"
            key.startsWith("sk-or-") || alt.startsWith("sk-or-") -> "OpenRouter"
            else -> if (fa) "آماده" else "Ready"
        }
    }

    private fun computeSmartTopCapsuleY(): Int {
        val dm = resources.displayMetrics
        val cutoutInfo = PurrsiPreferences.getLastCutoutInfo(this)
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarPx = if (resId > 0) resources.getDimensionPixelSize(resId) else (dm.density * 24).toInt()
        // On notchless full-screen phones (like Samsung Galaxy A80 SM-A805F with pop-up camera),
        // sit cleanly just below the Android status bar so we never cover the clock/battery icons!
        return if (cutoutInfo == "no_display_cutout") {
            statusBarPx + (dm.density * 4).toInt()
        } else {
            (dm.density * 6).toInt()
        }
    }

    private fun setupDynamicNotchWindow() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // v13.7.4: FIXED full width — the window must never change width (a WRAP_CONTENT, centred window is re-centred
        // by WindowManager on every width change, which made the island jump/shake). Only the height follows the island.
        notchParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = computeSmartTopCapsuleY()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(overlayLifecycleOwner)
            setViewTreeViewModelStoreOwner(overlayLifecycleOwner)
            setViewTreeSavedStateRegistryOwner(overlayLifecycleOwner)
            setOnApplyWindowInsetsListener { _, insets ->
                com.purrsi.diag.DexDiagLog.captureWindowCutoutMetrics(this@NotchOverlayService, insets)
                notchParams?.let { lp ->
                    val desiredY = computeSmartTopCapsuleY()
                    if (lp.y != desiredY && notchView != null) {
                        lp.y = desiredY
                        runCatching { windowManager.updateViewLayout(notchView, lp) }
                    }
                }
                insets
            }

            setContent {
                DynamicIslandNotchBar(
                    amplitude = { liveClient.audioAmplitude.floatValue },
                    islandEvent = islandEventState.value,
                    batteryPct = batteryPctState.intValue,
                    isCharging = isChargingState.value,
                    bumpNonce = islandBumpState.intValue,
                    onDismissEvent = {
                        if (!undoIslandMemoryIfShowing()) {
                            islandEventClearJob?.cancel()
                            islandEventState.value = null
                        }
                    },
                    onLongPressVoice = {
                        hapticTick()
                        isNotchExpanded.value = false
                        toggleLiveVoice()
                    },
                    catInside = catInsideNotch.value,
                    isExpanded = isNotchExpanded.value,
                    liveState = liveClient.state.value,
                    isLoadingChat = chatClient.isLoading.value,
                    statusText = notchAlertTextState.value ?: liveClient.lastActionStatus.value,
                    focusRemainingSecs = focusRemainingSecsState.intValue,
                    prayerCountdown = prayerCountdownState.value,
                    tasbih = tasbihState.value,
                    onTasbihTap = { com.purrsi.feature.today.DexTasbih.tap(this@NotchOverlayService) },
                    clock = clockState.value,
                    onClockTap = {
                        hapticTick()
                        com.purrsi.feature.island.DexTimers.islandTap(this@NotchOverlayService)
                    },
                    onClockLongPress = {
                        hapticTick()
                        com.purrsi.feature.island.DexTimers.islandLongPress(this@NotchOverlayService)
                    },
                    nav = navState.value,
                    onNavTap = {
                        hapticTick()
                        val pi = navState.value?.open
                        val ok = pi != null && runCatching { pi.send() }.isSuccess
                        if (!ok) runCatching {
                            packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
                                ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)?.let { startActivity(it) }
                        }
                    },
                    download = downloadsState.value.firstOrNull(),
                    downloadCount = downloadsState.value.size,
                    captions = captionsState.value,
                    onCaptionsLongPress = {
                        hapticTick()
                        com.purrsi.feature.translate.DexCaptions.stop(this@NotchOverlayService)
                    },
                    recording = recordingState.value,
                    onRecordingTap = {
                        hapticTick()
                        com.purrsi.feature.voicenotes.DexVoiceNotes.stop()
                    },
                    onRecordingLongPress = {
                        hapticTick()
                        com.purrsi.feature.voicenotes.DexVoiceNotes.cancel()
                        pushIslandEvent(IslandEventKind.INFO, if (isFaState.value) "یادداشت لغو شد" else "Voice note cancelled")
                    },
                    game = starGameState.value,
                    onGameTap = { fx, fy -> com.purrsi.feature.pet.DexStarGame.tap(fx, fy) },
                    onGameLongPress = {
                        hapticTick()
                        com.purrsi.feature.pet.DexStarGame.stop(this@NotchOverlayService)
                    },
                    interpreterLabel = liveClient.interpreterLang.value?.let { code ->
                        com.purrsi.feature.translate.DexTranslate.langName(code, isFaState.value)
                    },
                    beatSyncActive = beatSyncState.value,
                    nowPlaying = nowPlayingState.value,
                    isFa = isFaState.value,
                    onToggleExpand = {
                        hapticTick()
                        val next = !isNotchExpanded.value
                        isNotchExpanded.value = next
                        scheduleIslandAutoCollapse(next)
                        PurrsiSoundEngine.play(
                            this@NotchOverlayService,
                            if (next) PurrsiSoundEngine.Cue.TOGGLE_ON else PurrsiSoundEngine.Cue.TOGGLE_OFF,
                            volume = 0.50f
                        )
                    },
                    onCatDropOut = {
                        isNotchExpanded.value = false
                        dropCatOutOfNotch()
                    },
                    onRecallCatInside = {
                        isNotchExpanded.value = false
                        dockCatIntoNotch()
                    },
                    onToggleVoice = {
                        isNotchExpanded.value = false
                        toggleLiveVoice()
                    },
                    onToggleFocusTimer = {
                        isNotchExpanded.value = false
                        toggleQuickFocus25m()
                    },
                    onToggleBeatSync = {
                        isNotchExpanded.value = false
                        toggleBeatSyncFromOverlay()
                    },
                    onCycleSkin = {
                        isNotchExpanded.value = false
                        cycleAccessoryFromOverlay()
                    },
                    onMediaControl = { cmd ->
                        hapticTick()
                        com.purrsi.actions.PurrsiActionExecutor.triggerMediaKeyDirect(this@NotchOverlayService, cmd)
                    },
                    onTriggerPose = { pose ->
                        isNotchExpanded.value = false
                        if (catInsideNotch.value) {
                            dropCatOutOfNotch(afterPose = pose)
                        } else {
                            handleSpecialEffect(pose.id)
                        }
                    },
                    onPointDemo = {
                        isNotchExpanded.value = false
                        val lbl = if (isFaState.value) "این قسمت رو ببین." else "Right here."
                        triggerScreenPointerRoutine(0.80f, 0.22f, lbl)
                    },
                    onOpenFullHud = {
                        isNotchExpanded.value = false
                        openCommandBarWindow()
                    },
                    onTouchBounds = { r -> islandFrameRef?.setTouchBounds(r) }
                )
            }
        }

        // v13.6: a tap anywhere outside the expanded island collapses it (like iOS)
        val frame = IslandTouchFrame(this) {
            if (isNotchExpanded.value) {
                isNotchExpanded.value = false
                islandAutoCollapseJob?.cancel()
            }
        }
        // Compose installs its window recomposer on the window's ROOT view, so the owners must live there too
        frame.setViewTreeLifecycleOwner(overlayLifecycleOwner)
        frame.setViewTreeViewModelStoreOwner(overlayLifecycleOwner)
        frame.setViewTreeSavedStateRegistryOwner(overlayLifecycleOwner)
        frame.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        islandFrameRef = frame
        notchView = frame
        if (dynamicNotchEnabled.value) {
            runCatching { windowManager.addView(frame, notchParams) }
        }
    }

    private fun syncNotchWindowVisibility() {
        val nv = notchView ?: return
        if (dynamicNotchEnabled.value) {
            if (!nv.isAttachedToWindow) {
                runCatching { windowManager.addView(nv, notchParams) }
            }
        } else {
            if (catInsideNotch.value) {
                catInsideNotch.value = false
                PurrsiPreferences.setCatInsideNotch(this, false)
                petView?.visibility = View.VISIBLE
            }
            if (nv.isAttachedToWindow) {
                runCatching { windowManager.removeView(nv) }
            }
        }
    }

    /**
     * Real Purrsi Camera Island Gravity Drop-Out!
     * Purrsi leaps straight out of the top selfie camera notch with gravity acceleration -> Hero Landing!
     */
    private fun dropCatOutOfNotch(afterPose: PurrsiPose? = null) {
        if (!catInsideNotch.value && petView?.visibility == View.VISIBLE) return
        cancelActiveMotion()
        poseResetJob?.cancel()
        islandVisitActive = false
        islandVisitReturnJob?.cancel()
        motionRoutineJob = launchMotionRoutine { performDropFromNotch(afterPose) }
    }

    /**
     * v13.6: Purrsi pops out of the island — starts tiny right under it, grows while falling with real
     * gravity (vsync-locked), squashes on landing.
     */
    private suspend fun performDropFromNotch(afterPose: PurrsiPose?) {
        catInsideNotch.value = false
        PurrsiPreferences.setCatInsideNotch(this, false)
        updateSensorRegistration()
        islandBumpState.intValue++

        val dm = resources.displayMetrics
        val petPx = petPx()
        val startX = ((dm.widthPixels - petPx) / 2).coerceAtLeast(16)
        val startY = (4 * dm.density).toInt()
        val landY = (dm.heightPixels * 0.28f).toInt().coerceIn(96, (dm.heightPixels - petPx - 120).coerceAtLeast(120))

        petParams.x = startX
        petParams.y = startY
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        warpScaleState.floatValue = 0.2f
        currentPose.value = PurrsiPose.DROP
        petView?.visibility = View.VISIBLE
        updatePetWindowLayout()
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.65f)

        try {
            val fallPx = (landY - startY).toFloat().coerceAtLeast(1f)
            val durSec = kotlin.math.sqrt(2f * fallPx / dpPx(3000f)).coerceIn(0.30f, 0.62f)
            val start = awaitVsyncNanos()
            while (true) {
                val now = awaitVsyncNanos()
                val f = ((now - start) / 1_000_000_000f / durSec).coerceIn(0f, 1f)
                petParams.y = (startY + fallPx * DexMotionMath.easeInQuad(f)).roundToInt()
                warpScaleState.floatValue = 0.2f + 0.8f * DexMotionMath.easeOutBack((f * 1.7f).coerceAtMost(1f))
                updatePetWindowLayout()
                if (f >= 1f || isUserDragging) break
            }
        } finally {
            warpScaleState.floatValue = 1f
        }
        PurrsiPreferences.setPetPosPx(this, petParams.x, petParams.y)
        physicsEngine.onLandImpact(1.15f, SystemClock.uptimeMillis())
        startPhysicsTickerIfNeeded()
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.THUD, volume = 0.80f)
        hapticTick()

        currentPose.value = afterPose ?: PurrsiPose.LANDING
        showSpeech(DexStrings.notchDroppedOut(isFaState.value), autoHideMs = 2600L)
        delay(1150L)
        if (currentPose.value == PurrsiPose.LANDING) {
            currentPose.value = PurrsiPose.IDLE
        }
    }

    /**
     * Docks Purrsi smoothly UP into the Dynamic Island (user action — he stays inside).
     */
    private fun dockCatIntoNotch() {
        if (!dynamicNotchEnabled.value) {
            dynamicNotchEnabled.value = true
            PurrsiPreferences.setDynamicNotchEnabled(this, true)
            syncNotchWindowVisibility()
        }
        cancelActiveMotion()
        poseResetJob?.cancel()
        showMiniMenu.value = false
        showPointerStickState.value = false
        islandVisitActive = false
        islandVisitReturnJob?.cancel()
        motionRoutineJob = launchMotionRoutine { performDockIntoNotch() }
    }

    /** v13.6: arcing jump up to the island while shrinking — looks like the island "swallows" him. */
    private suspend fun performDockIntoNotch(): Boolean {
        val dm = resources.displayMetrics
        val petPx = petPx()
        val targetX = ((dm.widthPixels - petPx) / 2).coerceAtLeast(16)
        val targetY = (2 * dm.density).toInt()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        facingLeftState.value = targetX < petParams.x

        currentPose.value = PurrsiPose.JUTSU
        delay(140L)
        currentPose.value = PurrsiPose.PORTAL_IN
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.TOGGLE_ON, volume = 0.65f)
        var completed = false
        try {
            completed = tweenPetTo(
                targetX, targetY, 520L,
                easing = { DexMotionMath.easeInOutCubic(it) },
                arcPx = dpPx(36f),
                onProgress = { t -> warpScaleState.floatValue = 1f - 0.82f * DexMotionMath.easeInQuad(((t - 0.35f) / 0.65f).coerceIn(0f, 1f)) }
            )
        } finally {
            // cancelled or grabbed mid-jump: never leave a shrunken / transparent Purrsi behind
            if (!completed) warpScaleState.floatValue = 1f
        }
        if (!completed) return false
        catInsideNotch.value = true
        PurrsiPreferences.setCatInsideNotch(this, true)
        petView?.visibility = View.GONE
        warpScaleState.floatValue = 1f
        currentPose.value = PurrsiPose.IDLE
        islandBumpState.intValue++
        updateSensorRegistration()
        hapticTick()
        return true
    }

    /**
     * Wooden Pointer Stick Screen Guide!
     * Purrsi dashes across the screen to (normX, normY), pulls out his wooden pointer stick, and highlights it!
     */
    private fun triggerScreenPointerRoutine(normX: Float, normY: Float, label: String) {
        cancelActiveMotion()
        poseResetJob?.cancel()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false

        motionRoutineJob = launchMotionRoutine {
            if (catInsideNotch.value) {
                catInsideNotch.value = false
                PurrsiPreferences.setCatInsideNotch(this@NotchOverlayService, false)
                petView?.visibility = View.VISIBLE
                updateSensorRegistration()
            }

            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val screenTargetX = (normX.coerceIn(0.08f, 0.92f) * dm.widthPixels).toInt()
            val screenTargetY = (normY.coerceIn(0.08f, 0.88f) * dm.heightPixels).toInt()

            val pointLeft = screenTargetX < dm.widthPixels / 2
            val standX = if (pointLeft) {
                (screenTargetX + (petPx * 0.22f).toInt()).coerceIn(12, (dm.widthPixels - petPx - 12).coerceAtLeast(16))
            } else {
                (screenTargetX - (petPx * 0.82f).toInt()).coerceIn(12, (dm.widthPixels - petPx - 12).coerceAtLeast(16))
            }
            val standY = (screenTargetY - (petPx * 0.35f).toInt()).coerceIn(48, (dm.heightPixels - petPx - 72).coerceAtLeast(80))

            val startX = petParams.x.toFloat()
            val startY = petParams.y.toFloat()
            facingLeftState.value = pointLeft
            currentPose.value = PurrsiPose.WALK

            physicsEngine.spawnDashSpeedLines(standX - startX, standY - startY, SystemClock.uptimeMillis())
            startPhysicsTickerIfNeeded()

            gaitFpsState.intValue = 24
            val dashDist = hypot(standX - startX, standY - startY)
            val dashMs = (dashDist / dpPx(560f) * 1000f).toLong().coerceIn(240L, 720L)
            tweenPetTo(standX, standY, dashMs, easing = { DexMotionMath.easeOutCubic(it) })
            gaitFpsState.intValue = 0
            PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)

            currentPose.value = PurrsiPose.POINTER
            showPointerStickState.value = true
            PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.DONE, volume = 0.72f)
            showSpeech(label, autoHideMs = 4200L)

            // Keep pulsing target ring alive via physics ticker while pointing
            val endMs = SystemClock.uptimeMillis() + 3400L
            while (SystemClock.uptimeMillis() < endMs && !isUserDragging) {
                softBodyState.value = physicsEngine.step(32L, SystemClock.uptimeMillis())
                delay(32L)
            }
            showPointerStickState.value = false
            if (currentPose.value == PurrsiPose.POINTER) {
                currentPose.value = PurrsiPose.IDLE
            }
        }
    }

    /**
     * v14.2.6 — the multi-step agent is tapping at (x, y): Purrsi dashes next to it (never on top of it) and points with
     * his stick. While he does, his window ignores touches so the real tap always reaches the app underneath.
     */
    private var agentTapGen = 0L

    private fun triggerAgentTapRoutine(x: Int, y: Int) {
        if (!::petParams.isInitialized || !::petWinParams.isInitialized) return
        val v = petView ?: return
        cancelActiveMotion()
        poseResetJob?.cancel()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        val notTouch = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        fun setPassThrough(on: Boolean) {
            val nf = if (on) petWinParams.flags or notTouch else petWinParams.flags and notTouch.inv()
            if (nf != petWinParams.flags) {
                petWinParams.flags = nf; petParams.flags = nf
                if (v.isAttachedToWindow) runCatching { windowManager.updateViewLayout(v, petWinParams) }
            }
        }
        setPassThrough(true)
        val myGen = ++agentTapGen
        motionRoutineJob = launchMotionRoutine {
            try {
                setPassThrough(true)
                if (catInsideNotch.value) {
                    catInsideNotch.value = false
                    PurrsiPreferences.setCatInsideNotch(this@NotchOverlayService, false)
                    petView?.visibility = View.VISIBLE
                    updateSensorRegistration()
                }
                val dm = resources.displayMetrics
                val petPx = petPx()
                val gap = (petPx * 0.18f).toInt()
                val pointLeft = x < dm.widthPixels / 2 // target on the left half → stand on its right and point left
                val maxX = (dm.widthPixels - petPx - 8).coerceAtLeast(16)
                val standX = if (pointLeft) (x + gap).coerceIn(8, maxX) else (x - petPx - gap).coerceIn(8, maxX)
                val standY = (y - petPx / 2).coerceIn(40, (dm.heightPixels - petPx - 60).coerceAtLeast(60))
                facingLeftState.value = pointLeft
                currentPose.value = PurrsiPose.WALK
                gaitFpsState.intValue = 24
                val dist = hypot(standX - petParams.x.toFloat(), standY - petParams.y.toFloat())
                val ms = (dist / dpPx(1400f) * 1000f).toLong().coerceIn(140L, 360L)
                tweenPetTo(standX, standY, ms, easing = { DexMotionMath.easeOutCubic(it) })
                gaitFpsState.intValue = 0
                PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
                currentPose.value = PurrsiPose.POINTER
                showPointerStickState.value = true
                delay(900L)
                showPointerStickState.value = false
                if (currentPose.value == PurrsiPose.POINTER) currentPose.value = PurrsiPose.IDLE
            } finally {
                // no delay here: a cancelled routine must still give Purrsi his touches back
                showPointerStickState.value = false
                if (myGen == agentTapGen) setPassThrough(false) // a newer agent tap keeps the pass-through
            }
        }
    }

    private fun initCommandParams() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        commandParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (resources.displayMetrics.density * 72).toInt()
            dimAmount = 0.35f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
    }

    private fun setupPetWindow() {
        val dm = resources.displayMetrics
        val petBasePx = ((petSizeDpState.intValue + 36) * dm.density).toInt()
        val defaultX = (dm.widthPixels - petBasePx).coerceAtLeast(24)
        val defaultY = (dm.heightPixels * 0.28f).toInt()
        val savedX = PurrsiPreferences.getPetPosXPx(this, defaultX).coerceIn(12, (dm.widthPixels - petBasePx).coerceAtLeast(16))
        val savedY = PurrsiPreferences.getPetPosYPx(this, defaultY).coerceIn(48, (dm.heightPixels - petBasePx - 64).coerceAtLeast(80))

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        petParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            // CRITICAL RTL FIX: Always use absolute Gravity.LEFT (not Gravity.START!) so x=0..widthPixels
            // never inverts on Persian/Dari/Arabic RTL system locales!
            gravity = Gravity.TOP or Gravity.LEFT
            x = savedX
            y = savedY
        }

        petWinParams = WindowManager.LayoutParams().apply { copyFrom(petParams) }
        refreshBubblePlacement()

        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(overlayLifecycleOwner)
            setViewTreeViewModelStoreOwner(overlayLifecycleOwner)
            setViewTreeSavedStateRegistryOwner(overlayLifecycleOwner)
            visibility = if (catInsideNotch.value) View.GONE else View.VISIBLE

            setContent {
                val liveState = liveClient.state.value
                // v13.4 perf: amplitude (~30 Hz) is read lazily inside the pet, not at the overlay root.
                val ampState = liveClient.audioAmplitude
                val liveErr = liveClient.errorMessage.value
                val liveAction = liveClient.lastActionStatus.value
                val chatReply = chatClient.latestBubbleText.value
                val isChatLoading = chatClient.isLoading.value
                val fa = isFaState.value

                LaunchedEffect(liveState, fa) {
                    when (liveState) {
                        LiveState.CONNECTING -> showSpeech(if (fa) "در حال اتصال صوتی..." else "Connecting voice...")
                        LiveState.LISTENING -> showSpeech(
                            if (fa) "گوش به زنگم (${liveClient.voiceModeBadge.value})..." else "Listening (${liveClient.voiceModeBadge.value})...",
                            autoHideMs = 3000L
                        )
                        LiveState.SPEAKING -> {
                            startPhysicsTickerIfNeeded()
                            showSpeech(if (fa) "در حال صحبت..." else "Speaking...", autoHideMs = 4200L)
                        }
                        LiveState.ERROR -> if (!liveErr.isNullOrBlank()) showSpeech(liveErr, autoHideMs = 5200L)
                        else -> {}
                    }
                }

                LaunchedEffect(liveAction) {
                    if (!liveAction.isNullOrBlank()) {
                        showSpeech(liveAction, autoHideMs = 4600L)
                    }
                }

                LaunchedEffect(chatReply) {
                    if (!chatReply.isNullOrBlank()) {
                        showSpeech(chatReply, autoHideMs = 6000L)
                        if (!isChatLoading && currentPose.value == PurrsiPose.IDLE) {
                            playTemporaryPose(PurrsiPose.TALK, durationMs = 2200L)
                        }
                    }
                }

                FloatingPurrsiPetOverlay(
                    pose = currentPose.value,
                    liveState = liveState,
                    amplitude = { ampState.floatValue },
                    isLoadingChat = isChatLoading,
                    bubbleText = bubbleText.value,
                    showMiniMenu = showMiniMenu.value,
                    isEdgePeekedLeft = isEdgePeekedLeft.value,
                    isEdgePeekedRight = isEdgePeekedRight.value,
                    facingLeft = facingLeftState.value,
                    walkStepPhase = walkStepPhaseState.intValue,
                    laserDotNormX = laserDotNormXState.value,
                    petSizeDp = petSizeDpState.intValue.dp,
                    softBody = softBodyState.value,
                    showPointerStick = showPointerStickState.value,
                    accessory = accessoryState.value,
                    beatSyncActive = beatSyncState.value,
                    isFa = fa,
                    onPokePetBody = { nx, ny -> handleLocalizedBodyPoke(nx, ny) },
                    onTapPet = { handlePetTap() },
                    onDoubleTapPet = {
                        hapticTick()
                        cancelActiveMotion()
                        isEdgePeekedLeft.value = false
                        isEdgePeekedRight.value = false
                        showMiniMenu.value = false
                        openCommandBarWindow()
                    },
                    onLongPressPet = { handlePetLongPress() },
                    onDragPet = { dx, dy -> handlePetDrag(dx, dy) },
                    onDragEndWithVelocity = { vx, vy -> handlePetFlingVelocity(vx, vy) },
                    onDragEnd = { handlePetDragEnd() },
                    onDismissBubble = { bubbleText.value = null },
                    onToggleVoice = {
                        scheduleMiniMenuHide()
                        toggleLiveVoice()
                    },
                    onOpenCommandBar = {
                        showMiniMenu.value = false
                        openCommandBarWindow()
                    },
                    onLookAtScreen = {
                        hapticTick()
                        showMiniMenu.value = false
                        com.purrsi.feature.vision.DexScreenSee.start(applicationContext, null)
                    },
                    onWalkNow = {
                        scheduleMiniMenuHide()
                        triggerRandomScreenWalk(sayLine = DexStrings.strollLine(isFaState.value))
                    },
                    onCycleTrick = {
                        scheduleMiniMenuHide()
                        cycleTrickPose()
                    },
                    onDockToNotch = {
                        showMiniMenu.value = false
                        dockCatIntoNotch()
                    },
                    onPortalExit = {
                        showMiniMenu.value = false
                        triggerPortalExit()
                    },
                    gaitFps = gaitFpsState.intValue,
                    warpScale = { warpScaleState.floatValue },
                    stretch = { stretchState.floatValue },
                    wiggle = { wiggleState.floatValue },
                    bubbleBias = bubbleBiasState.floatValue,
                    bubbleBelow = bubbleBelowState.value,
                    onSpriteAnchor = { ax, ay -> onSpriteAnchorChanged(ax, ay) }
                )
            }
        }

        petView = view
        runCatching { windowManager.addView(view, petWinParams) }
        applyPetAppForeground(com.purrsi.core.DexAppVisibility.isAppInForeground, animate = false)
    }

    private fun openCommandBarWindow() {
        if (isCommandBarAdded) return
        isNotchExpanded.value = false
        showMiniMenu.value = false

        val wrapper = object : FrameLayout(this) {
            // v13.2 fix: the manifest opts into predictive back (enableOnBackInvokedCallback="true"), so on
            // Android 13+ the system NO LONGER delivers KEYCODE_BACK to our windows — the back gesture went to
            // the app underneath while the command bar stayed open. Register a real OnBackInvokedCallback on
            // this overlay window's dispatcher; keep the key-event path for Android 8-12.
            private val backCallback: Any? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    android.window.OnBackInvokedCallback { closeCommandBarWindow() }
                } else {
                    null
                }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val cb = backCallback as? android.window.OnBackInvokedCallback ?: return
                    runCatching {
                        findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                            cb
                        )
                    }
                }
            }

            override fun onDetachedFromWindow() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val cb = backCallback as? android.window.OnBackInvokedCallback
                    if (cb != null) {
                        runCatching { findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb) }
                    }
                }
                super.onDetachedFromWindow()
            }

            override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                if (event?.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closeCommandBarWindow()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun onTouchEvent(event: MotionEvent?): Boolean {
                if (event?.action == MotionEvent.ACTION_OUTSIDE) {
                    closeCommandBarWindow()
                    return true
                }
                return super.onTouchEvent(event)
            }
        }

        wrapper.setViewTreeLifecycleOwner(overlayLifecycleOwner)
        wrapper.setViewTreeViewModelStoreOwner(overlayLifecycleOwner)
        wrapper.setViewTreeSavedStateRegistryOwner(overlayLifecycleOwner)

        val cmdCompose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val fa = isFaState.value
                FloatingPurrsiCommandBar(
                    isLoading = chatClient.isLoading.value,
                    routeBadge = computeRouteBadge(),
                    lastReply = chatClient.messages.lastOrNull { !it.isUser }?.let { msg ->
                        if (!msg.actionBadge.isNullOrBlank()) "${msg.actionBadge} • ${msg.text}" else msg.text
                    },
                    isFa = fa,
                    onToggleLang = { PurrsiPreferences.toggleUiLanguage(this@NotchOverlayService) },
                    onSendCommand = { cmd ->
                        val key = PurrsiPreferences.getApiKey(this@NotchOverlayService)
                        if (liveClient.isConnected() || liveClient.state.value == LiveState.CONNECTING) {
                            liveClient.disconnect(reason = "overlay command bar")
                            startForegroundCompat(hasMicActive = false)
                        } else {
                            GeminiLiveClient.pauseAnyActiveVoiceSession("overlay command bar")
                        }
                        closeCommandBarWindow()
                        playTemporaryPose(
                            PurrsiPose.LAPTOP,
                            durationMs = 2200L,
                            sayText = DexStrings.cookingLine(fa)
                        )
                        chatClient.sendMessage(cmd, key)
                    },
                    onQuickTorch = {
                        val nowOn = PurrsiActionExecutor.toggleTorchDirect(this@NotchOverlayService)
                        showSpeech(
                            if (fa) {
                                if (nowOn) "چراغ‌قوه روشن شد" else "چراغ‌قوه خاموش شد"
                            } else {
                                if (nowOn) "Flashlight ON" else "Flashlight OFF"
                            },
                            autoHideMs = 2400L
                        )
                    },
                    onQuickPlayPause = {
                        PurrsiActionExecutor.triggerMediaKeyDirect(this@NotchOverlayService, "PLAY_PAUSE")
                        showSpeech(if (fa) "پخش / توقف موزیک" else "Media Play / Pause", autoHideMs = 2200L)
                    },
                    onQuickNextTrack = {
                        PurrsiActionExecutor.triggerMediaKeyDirect(this@NotchOverlayService, "NEXT")
                        showSpeech(if (fa) "آهنگ بعدی" else "Skipped to next track", autoHideMs = 2200L)
                    },
                    onQuickFocusTimer = {
                        closeCommandBarWindow()
                        toggleQuickFocus25m()
                    },
                    onQuickBeatSync = {
                        closeCommandBarWindow()
                        toggleBeatSyncFromOverlay()
                    },
                    onQuickCycleSkin = {
                        cycleAccessoryFromOverlay()
                    },
                    onQuickPetMove = { effectId ->
                        closeCommandBarWindow()
                        handleSpecialEffect(effectId)
                    },
                    onStartVoice = {
                        closeCommandBarWindow()
                        toggleLiveVoice()
                    },
                    onClose = { closeCommandBarWindow() }
                )
            }
        }
        wrapper.addView(cmdCompose)

        runCatching {
            windowManager.addView(wrapper, commandParams)
            commandWrapper = wrapper
            isCommandBarAdded = true
        }
    }

    private fun closeCommandBarWindow() {
        closeCommandBarWindow(true)
    }

    private fun closeCommandBarWindow(deferRemove: Boolean) {
        if (!isCommandBarAdded) return
        val w = commandWrapper
        commandWrapper = null
        isCommandBarAdded = false
        if (w != null) {
            runCatching {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(w.windowToken, 0)
            }
            if (deferRemove) {
                w.visibility = View.INVISIBLE
                mainHandler.post {
                    if (w.isAttachedToWindow && ::windowManager.isInitialized) {
                        runCatching { windowManager.removeView(w) }
                    }
                }
            } else {
                if (w.isAttachedToWindow && ::windowManager.isInitialized) {
                    runCatching { windowManager.removeView(w) }
                }
            }
        }
    }

    private fun cancelActiveMotion() {
        motionGeneration++
        motionRoutineJob?.cancel()
        motionRoutineJob = null
        walkInProgress = false
        gaitFpsState.intValue = 0
        if (warpScaleState.floatValue != 1f && !catInsideNotch.value) warpScaleState.floatValue = 1f
        laserDotNormXState.value = null
        showPointerStickState.value = false
        walkStepPhaseState.intValue = 0
        val p = currentPose.value
        if (p == PurrsiPose.WALK || p == PurrsiPose.CLIMB || p == PurrsiPose.LASER || p == PurrsiPose.POINTER ||
            (!isUserDragging && (p == PurrsiPose.DRAG_LEFT || p == PurrsiPose.DRAG_RIGHT))
        ) {
            currentPose.value = PurrsiPose.IDLE
        }
    }

    // ============================ v13.6 MOTION ENGINE ============================
    // All movement is locked to the display's vsync (Choreographer) and is time-based, so Purrsi glides at
    // the panel's refresh rate instead of hopping in 42 ms steps, and a dropped frame never slows him down.

    private suspend fun awaitVsyncNanos(): Long = suspendCancellableCoroutine { cont ->
        val choreographer = Choreographer.getInstance()
        val cb = Choreographer.FrameCallback { t -> if (cont.isActive) cont.resume(t) }
        choreographer.postFrameCallback(cb)
        cont.invokeOnCancellation { runCatching { choreographer.removeFrameCallback(cb) } }
    }

    private fun petPx(): Int = (petSizeDpState.intValue * resources.displayMetrics.density).toInt()
    private fun petMinX(): Int = 10
    private fun petMaxX(): Int = (resources.displayMetrics.widthPixels - petPx() - 10).coerceAtLeast(16)
    private fun petMinY(): Int = 56
    private fun petMaxY(): Int = (resources.displayMetrics.heightPixels - petPx() - 80).coerceAtLeast(80)
    private fun dpPx(dp: Float): Float = dp * resources.displayMetrics.density

    /**
     * Vsync-locked tween of Purrsi's window from where he is to (tx, ty).
     * [arcPx] > 0 lifts him on a parabola (hops / jumps). Returns false if the user grabbed him mid-way.
     */
    private suspend fun tweenPetTo(
        tx: Int,
        ty: Int,
        durationMs: Long,
        easing: (Float) -> Float = { DexMotionMath.easeInOutCubic(it) },
        arcPx: Float = 0f,
        onProgress: ((Float) -> Unit)? = null
    ): Boolean {
        val sx = petParams.x.toFloat()
        val sy = petParams.y.toFloat()
        val durNs = durationMs.coerceAtLeast(16L) * 1_000_000L
        val start = awaitVsyncNanos()
        while (true) {
            if (isUserDragging) return false
            val now = awaitVsyncNanos()
            val t = ((now - start).toFloat() / durNs).coerceIn(0f, 1f)
            val e = easing(t)
            val lift = if (arcPx != 0f) DexMotionMath.hopArc(t) * arcPx else 0f
            petParams.x = (sx + (tx - sx) * e).roundToInt()
            petParams.y = (sy + (ty - sy) * e - lift).roundToInt()
            onProgress?.invoke(t)
            updatePetWindowLayout()
            if (t >= 1f) return true
        }
    }

    private suspend fun walkPetSmoothlyTo(
        targetX: Int,
        targetY: Int,
        speedDpPerSec: Float = 96f,
        poseDuringMove: PurrsiPose = PurrsiPose.WALK
    ) {
        val dm = resources.displayMetrics
        val safeTargetX = targetX.coerceIn(petMinX(), petMaxX())
        val safeTargetY = targetY.coerceIn(petMinY(), petMaxY())

        val sx = petParams.x.toFloat()
        val sy = petParams.y.toFloat()
        val dx = safeTargetX - sx
        val dy = safeTargetY - sy
        val dist = hypot(dx, dy)
        if (abs(dx) > 4f) {
            facingLeftState.value = dx < 0f
        }
        if (dist < 2f) return

        motionGeneration++
        val gen = motionGeneration
        currentPose.value = poseDuringMove
        gaitFpsState.intValue = DexMotionMath.gaitFpsForSpeed(speedDpPerSec)
        val speedPx = speedDpPerSec * dm.density
        // ease in over ~0.2 s, cruise, ease out — a real start/stop instead of an instant full-speed slide
        val accelSec = 0.20f
        val total = DexMotionMath.trapezoidDuration(dist, speedPx, accelSec)
        walkInProgress = true
        try {
            val start = awaitVsyncNanos()
            while (!isUserDragging && isScreenInteractive && !catInsideNotch.value) {
                val now = awaitVsyncNanos()
                val t = (now - start) / 1_000_000_000f
                val f = DexMotionMath.trapezoidFraction(t, dist, speedPx, accelSec)
                petParams.x = (sx + dx * f).roundToInt()
                petParams.y = (sy + dy * f).roundToInt()
                updatePetWindowLayout()
                if (f >= 1f || t > total + 0.5f) break
            }
        } finally {
            // v13.5/13.6: never leave Purrsi "walking in place" — but only if no newer motion took over
            if (gen == motionGeneration) {
                walkInProgress = false
                gaitFpsState.intValue = 0
                walkStepPhaseState.intValue = 0
                if (currentPose.value == poseDuringMove &&
                    (poseDuringMove == PurrsiPose.WALK || poseDuringMove == PurrsiPose.CLIMB)
                ) {
                    currentPose.value = PurrsiPose.IDLE
                }
            }
            PurrsiPreferences.setPetPosPx(this, petParams.x, petParams.y)
        }
    }

    /** Holds a pose for [ms]; resets to IDLE afterwards unless something newer took over. */
    private suspend fun holdPose(pose: PurrsiPose, ms: Long) {
        val gen = motionGeneration
        currentPose.value = pose
        try {
            delay(ms)
        } finally {
            if (gen == motionGeneration && currentPose.value == pose) currentPose.value = PurrsiPose.IDLE
        }
    }

    /** Anticipation crouch → parabolic hop → soft landing squash. */
    private suspend fun hopTo(tx: Int, ty: Int, apexDp: Float = 34f): Boolean {
        val x = tx.coerceIn(petMinX(), petMaxX())
        val y = ty.coerceIn(petMinY(), petMaxY())
        if (abs(x - petParams.x) > 4) facingLeftState.value = x < petParams.x
        currentPose.value = PurrsiPose.JUTSU
        delay(150L)
        currentPose.value = PurrsiPose.DROP
        val apexPx = dpPx(apexDp)
        val durMs = (DexMotionMath.hopDurationSec(apexPx, dpPx(2600f)) * 1000f).toLong()
        val ok = tweenPetTo(x, y, durMs, easing = { DexMotionMath.easeInOutSine(it) }, arcPx = apexPx)
        if (!ok) return false
        physicsEngine.onLandImpact(0.55f, SystemClock.uptimeMillis())
        startPhysicsTickerIfNeeded()
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.THUD, volume = 0.28f)
        currentPose.value = PurrsiPose.IDLE
        PurrsiPreferences.setPetPosPx(this, petParams.x, petParams.y)
        delay(120L)
        return true
    }

    private fun triggerRandomScreenWalk(sayLine: String? = null) {
        if (catInsideNotch.value) return
        cancelActiveMotion()
        poseResetJob?.cancel()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        if (!sayLine.isNullOrBlank()) {
            showSpeech(sayLine, autoHideMs = 3000L)
        }

        motionRoutineJob = launchMotionRoutine {
            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val minX = (14 * dm.density).toInt()
            val maxX = (dm.widthPixels - petPx - minX).coerceAtLeast(minX + 20)

            val onRightHalf = petParams.x > dm.widthPixels / 2
            val targetX = if (onRightHalf) {
                val low = minX
                val high = maxOf(low + 12, (dm.widthPixels * 0.40f).toInt())
                Random.nextInt(low, high)
            } else {
                val low = (dm.widthPixels * 0.52f).toInt()
                val high = maxOf(low + 12, maxX)
                Random.nextInt(low, high)
            }
            val deltaY = (Random.nextInt(-55, 56) * dm.density).toInt()
            val targetY = (petParams.y + deltaY).coerceIn(72, (dm.heightPixels - petPx - 110).coerceAtLeast(100))

            walkPetSmoothlyTo(targetX, targetY, speedDpPerSec = 94f, poseDuringMove = PurrsiPose.WALK)

            currentPose.value = if (Random.nextBoolean()) PurrsiPose.SIT else PurrsiPose.IDLE
            if (currentPose.value == PurrsiPose.SIT) {
                delay(3200L)
                if (currentPose.value == PurrsiPose.SIT) currentPose.value = PurrsiPose.IDLE
            }
        }
    }

    private fun triggerWallClimbRoutine() {
        if (catInsideNotch.value) return
        cancelActiveMotion()
        poseResetJob?.cancel()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false

        motionRoutineJob = launchMotionRoutine {
            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val goLeftWall = petParams.x < (dm.widthPixels - petPx) / 2
            val edgeX = if (goLeftWall) 4 else (dm.widthPixels - petPx - 4).coerceAtLeast(8)

            showSpeech(DexStrings.climbLine(isFaState.value), autoHideMs = 3200L)
            walkPetSmoothlyTo(edgeX, petParams.y, speedDpPerSec = 110f, poseDuringMove = PurrsiPose.WALK)

            facingLeftState.value = goLeftWall
            val climbTopY = (petParams.y - (155 * dm.density).toInt()).coerceAtLeast(64)
            walkPetSmoothlyTo(edgeX, climbTopY, speedDpPerSec = 78f, poseDuringMove = PurrsiPose.CLIMB)

            currentPose.value = PurrsiPose.SIT
            delay(950L)

            val jumpInwardX = if (goLeftWall) {
                (edgeX + (64 * dm.density).toInt()).coerceAtMost(dm.widthPixels - petPx - 16)
            } else {
                (edgeX - (64 * dm.density).toInt()).coerceAtLeast(16)
            }
            val landY = (climbTopY + (72 * dm.density).toInt()).coerceAtMost(dm.heightPixels - petPx - 100)
            currentPose.value = PurrsiPose.JUTSU
            delay(160L)
            currentPose.value = PurrsiPose.BACKFLIP
            facingLeftState.value = !goLeftWall
            tweenPetTo(jumpInwardX, landY, 620L, easing = { DexMotionMath.easeInOutSine(it) }, arcPx = dpPx(48f))
            PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
            val now = SystemClock.uptimeMillis()
            physicsEngine.onLandImpact(0.95f, now)
            startPhysicsTickerIfNeeded()
            PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.THUD, volume = 0.65f)
            currentPose.value = PurrsiPose.LANDING
            delay(950L)
            if (currentPose.value == PurrsiPose.LANDING) currentPose.value = PurrsiPose.IDLE
        }
    }

    private fun triggerLaserChaseRoutine() {
        if (catInsideNotch.value) return
        cancelActiveMotion()
        poseResetJob?.cancel()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false

        motionRoutineJob = launchMotionRoutine {
            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val fa = isFaState.value
            showSpeech(DexStrings.laserChaseLine(fa), autoHideMs = 2800L)

            for (dash in 0..1) {
                val goLeft = if (dash == 0) petParams.x > dm.widthPixels / 2 else petParams.x <= dm.widthPixels / 2
                laserDotNormXState.value = if (goLeft) 0.12f else 0.88f
                val dashX = if (goLeft) {
                    (petParams.x - (95 * dm.density).toInt()).coerceAtLeast(16)
                } else {
                    (petParams.x + (95 * dm.density).toInt()).coerceAtMost((dm.widthPixels - petPx - 16).coerceAtLeast(24))
                }
                walkPetSmoothlyTo(dashX, petParams.y, speedDpPerSec = 152f, poseDuringMove = PurrsiPose.LASER)
            }

            laserDotNormXState.value = 0.50f
            currentPose.value = PurrsiPose.LANDING
            PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.DONE, volume = 0.55f)
            showSpeech(DexStrings.laserGotIt(fa), autoHideMs = 2000L)
            delay(850L)
            laserDotNormXState.value = null
            if (currentPose.value == PurrsiPose.LANDING) currentPose.value = PurrsiPose.IDLE
        }
    }

    private fun handleLocalizedBodyPoke(nx: Float, ny: Float) {
        val now = SystemClock.uptimeMillis()
        val fa = isFaState.value
        if (isEdgePeekedLeft.value || isEdgePeekedRight.value) return

        // Purrsi 1.1: he turns toward the side you touched
        if (currentPose.value == PurrsiPose.IDLE && motionRoutineJob?.isActive != true && abs(nx - 0.5f) > 0.14f) {
            facingLeftState.value = nx < 0.5f
        }
        val zone = physicsEngine.classifyTouchZone(nx, ny)
        when (zone) {
            BodyTouchZone.HEAD_PAT -> {
                suppressNextTapMenu = true
                physicsEngine.onHeadPat(nx, now)
                startPhysicsTickerIfNeeded()
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.DONE, volume = 0.45f)
                playTemporaryPose(
                    pose = PurrsiPose.WAVE,
                    durationMs = 1250L,
                    sayText = DexStrings.headPatReaction(fa, headPatVariant++)
                )
            }
            BodyTouchZone.SHADES_ADJUST -> {
                suppressNextTapMenu = true
                physicsEngine.onShadesTap(nx, now)
                startPhysicsTickerIfNeeded()
                playTemporaryPose(
                    pose = PurrsiPose.GLASSES,
                    durationMs = 2200L,
                    sayText = DexStrings.shadesTapReaction(fa)
                )
            }
            BodyTouchZone.FEET_TICKLE -> {
                suppressNextTapMenu = true
                physicsEngine.onFootTickle(now)
                startPhysicsTickerIfNeeded()
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.50f)
                playTemporaryPose(
                    pose = PurrsiPose.SIU,
                    durationMs = 1200L,
                    sayText = DexStrings.footTickleReaction(fa)
                )
            }
            BodyTouchZone.BELLY_POKE -> {
                suppressNextTapMenu = false
                val tier = physicsEngine.onBodyPoke(nx, ny, now)
                startPhysicsTickerIfNeeded()
                when (tier) {
                    PokeReactionTier.PLAYFUL -> {
                        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.40f)
                        showSpeech(DexStrings.pokePlayful(fa), autoHideMs = 1800L)
                    }
                    PokeReactionTier.ANNOYED_HEY -> {
                        suppressNextTapMenu = true
                        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.HEY)
                        playTemporaryPose(PurrsiPose.SAD, durationMs = 1500L, sayText = DexStrings.pokeAnnoyed(fa))
                    }
                    PokeReactionTier.ANGRY_HEY -> {
                        suppressNextTapMenu = true
                        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.HEY, force = true)
                        playTemporaryPose(PurrsiPose.ANGRY, durationMs = 1700L, sayText = DexStrings.pokeAngry(fa))
                    }
                    PokeReactionTier.DIZZY_KO -> {
                        suppressNextTapMenu = true
                        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.OOF, force = true)
                        showMiniMenu.value = false
                        playTemporaryPose(PurrsiPose.DROP, durationMs = 2400L, sayText = DexStrings.pokeDizzyKo(fa))
                    }
                }
            }
        }
    }

    private fun handlePetTap() {
        hapticTick()
        runCatching { com.purrsi.feature.cat.DexCatMood.notePlay(this); com.purrsi.widget.DexCatWidgetProvider.refreshAll(this) }
        // v14.0 (wave 7): taps count as petting — three within 10 minutes make Purrsi feel loved
        val petCount = com.purrsi.feature.pet.DexPetLife.onPetted()
        if (petCount == com.purrsi.feature.pet.PetMoodRules.PETS_FOR_LOVED &&
            com.purrsi.feature.pet.DexPetLife.settings(this).moods
        ) {
            val m = com.purrsi.feature.pet.DexPetLife.refresh(
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY), batteryPctState.intValue, isChargingState.value
            )
            lastMoodShown = m
            lastMoodBeatMs = SystemClock.uptimeMillis()
            showSpeech(com.purrsi.feature.pet.PetMoodRules.lineFor(m, isFaState.value, Random.nextInt(4)), autoHideMs = 3200L)
        }
        if (isEdgePeekedLeft.value || isEdgePeekedRight.value) {
            cancelActiveMotion()
            edgePeekReturnJob?.cancel()
            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val backX = if (isEdgePeekedLeft.value) {
                (16 * dm.density).toInt()
            } else {
                (dm.widthPixels - petPx - (16 * dm.density).toInt()).coerceAtLeast(16)
            }
            isEdgePeekedLeft.value = false
            isEdgePeekedRight.value = false
            playTemporaryPose(
                PurrsiPose.WAVE,
                durationMs = 1000L,
                sayText = DexStrings.edgePeekBack(isFaState.value)
            )
            // launched after playTemporaryPose (which cancels motion) so the pop-back isn't cancelled
            motionRoutineJob = launchMotionRoutine {
                tweenPetTo(backX, petParams.y, 300L, easing = { DexMotionMath.easeOutBack(it) })
                PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
            }
            return
        }

        if (suppressNextTapMenu) {
            suppressNextTapMenu = false
            return
        }

        cancelActiveMotion()
        if (currentPose.value == PurrsiPose.DROP || currentPose.value == PurrsiPose.ANGRY) {
            return
        }

        val next = !showMiniMenu.value
        showMiniMenu.value = next
        if (next) {
            if (currentPose.value == PurrsiPose.IDLE) {
                playTemporaryPose(PurrsiPose.WAVE, durationMs = 950L)
            }
            scheduleMiniMenuHide()
        } else {
            miniMenuHideJob?.cancel()
        }
    }

    private fun handlePetLongPress() {
        hapticTick()
        cancelActiveMotion()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        val fa = isFaState.value
        playTemporaryPose(
            PurrsiPose.JUTSU,
            durationMs = 1400L,
            sayText = DexStrings.poseReaction("TALK", fa)
        )
        toggleLiveVoice()
    }

    private fun handlePetDrag(dx: Float, dy: Float) {
        if (!isUserDragging) {
            isUserDragging = true
            flingHandledOnRelease = false
            edgePeekReturnJob?.cancel()
            isEdgePeekedLeft.value = false
            isEdgePeekedRight.value = false
            if (hypot(dx, dy) > 8f) {
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.55f)
            }
        }
        cancelActiveMotion()
        val dm = resources.displayMetrics
        val petPx = (petSizeDpState.intValue * dm.density).toInt()
        isEdgePeekedLeft.value = false
        isEdgePeekedRight.value = false
        if (abs(dx) > 1.8f) {
            facingLeftState.value = dx < 0f
        }
        // Authentic Real Purrsi 3D Dangle Clips!
        currentPose.value = if (facingLeftState.value) PurrsiPose.DRAG_LEFT else PurrsiPose.DRAG_RIGHT
        val minDragX = -petPx / 4
        val maxDragX = (dm.widthPixels - (petPx * 3 / 4)).coerceAtLeast(minDragX + 1)
        petParams.x = (petParams.x + dx.toInt()).coerceIn(minDragX, maxDragX)
        petParams.y = (petParams.y + dy.toInt()).coerceIn(12, (dm.heightPixels - petPx - 48).coerceAtLeast(48))
        updatePetWindowLayout()
    }

    private fun handlePetFlingVelocity(vxPxPerSec: Float, vyPxPerSec: Float) {
        val speed = hypot(vxPxPerSec, vyPxPerSec)
        val dm = resources.displayMetrics
        // If dragged right up to the top selfie camera area -> dock straight into Dynamic Island!
        if (dynamicNotchEnabled.value && petParams.y < (36 * dm.density).toInt() && vyPxPerSec < 120f) {
            isUserDragging = false
            flingHandledOnRelease = true
            dockCatIntoNotch()
            return
        }

        if (speed < 520f * dm.density * 0.45f) {
            return
        }

        flingHandledOnRelease = true
        isUserDragging = false
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.70f)

        motionRoutineJob = launchMotionRoutine {
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val minX = 8f
            val maxX = (dm.widthPixels - petPx - 8).coerceAtLeast(16).toFloat()
            val minY = 48f
            val maxY = (dm.heightPixels - petPx - 64).coerceAtLeast(80).toFloat()

            var fx = petParams.x.toFloat()
            var fy = petParams.y.toFloat()
            var vx = vxPxPerSec.coerceIn(-2600f * dm.density, 2600f * dm.density)
            var vy = vyPxPerSec.coerceIn(-2200f * dm.density, 2200f * dm.density)
            val gravity = 2300f * dm.density
            // v13.6: vsync-locked ballistic flight that ends on the "floor" (with one small bounce),
            // instead of 28 fixed 20 ms steps that often froze Purrsi mid-air.
            var last = awaitVsyncNanos()
            val t0 = last
            var bounced = false
            while (true) {
                if (isUserDragging) return@launchMotionRoutine
                val now = awaitVsyncNanos()
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.034f)
                last = now
                vy += gravity * dt
                fx += vx * dt
                fy += vy * dt
                vx *= (1f - 1.4f * dt)

                if (fx <= minX) {
                    fx = minX
                    vx = abs(vx) * 0.62f
                    physicsEngine.onWallBounce(hitLeftWall = true, speedNorm = (abs(vx) / (1400f * dm.density)), nowMs = SystemClock.uptimeMillis())
                    startPhysicsTickerIfNeeded()
                    hapticTick()
                } else if (fx >= maxX) {
                    fx = maxX
                    vx = -abs(vx) * 0.62f
                    physicsEngine.onWallBounce(hitLeftWall = false, speedNorm = (abs(vx) / (1400f * dm.density)), nowMs = SystemClock.uptimeMillis())
                    startPhysicsTickerIfNeeded()
                    hapticTick()
                }
                if (fy <= minY) {
                    fy = minY
                    vy = abs(vy) * 0.5f
                }
                var landed = false
                if (fy >= maxY) {
                    fy = maxY
                    if (!bounced && vy > 900f * dm.density) {
                        bounced = true
                        vy = -vy * 0.28f
                        physicsEngine.onLandImpact(0.7f, SystemClock.uptimeMillis())
                        startPhysicsTickerIfNeeded()
                    } else {
                        landed = true
                    }
                }
                petParams.x = fx.roundToInt()
                petParams.y = fy.roundToInt()
                updatePetWindowLayout()
                if (landed || now - t0 > 1_700_000_000L) break
            }

            PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
            val now = SystemClock.uptimeMillis()
            physicsEngine.onLandImpact(1.1f, now)
            startPhysicsTickerIfNeeded()
            PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.THUD, volume = 0.78f)
            playTemporaryPose(PurrsiPose.DROP, durationMs = 950L)
        }
    }

    private fun handlePetDragEnd() {
        if (flingHandledOnRelease) {
            flingHandledOnRelease = false
            return
        }
        isUserDragging = false
        val dm = resources.displayMetrics
        val petPx = (petSizeDpState.intValue * dm.density).toInt()
        val snapThreshold = (10 * dm.density).toInt()

        when {
            petParams.x <= snapThreshold -> {
                petParams.x = 0
                isEdgePeekedLeft.value = true
                isEdgePeekedRight.value = false
                showMiniMenu.value = false
                currentPose.value = PurrsiPose.IDLE
                updatePetWindowLayout()
                PurrsiPreferences.setPetPosPx(this, petParams.x, petParams.y)
                scheduleEdgePeekReturn()
            }
            petParams.x >= dm.widthPixels - petPx - snapThreshold -> {
                petParams.x = (dm.widthPixels - petPx).coerceAtLeast(0)
                isEdgePeekedRight.value = true
                isEdgePeekedLeft.value = false
                showMiniMenu.value = false
                currentPose.value = PurrsiPose.IDLE
                updatePetWindowLayout()
                PurrsiPreferences.setPetPosPx(this, petParams.x, petParams.y)
                scheduleEdgePeekReturn()
            }
            else -> {
                isEdgePeekedLeft.value = false
                isEdgePeekedRight.value = false
                motionRoutineJob = launchMotionRoutine {
                    val dropPx = (14 * dm.density).toInt()
                    val maxBottom = (dm.heightPixels - petPx - 56).coerceAtLeast(64)
                    val targetY = (petParams.y + dropPx).coerceAtMost(maxBottom)
                    tweenPetTo(petParams.x, targetY, 170L, easing = { DexMotionMath.easeInQuad(it) })
                    PurrsiPreferences.setPetPosPx(this@NotchOverlayService, petParams.x, petParams.y)
                    val now = SystemClock.uptimeMillis()
                    physicsEngine.onLandImpact(0.85f, now)
                    startPhysicsTickerIfNeeded()
                    PurrsiSoundEngine.play(this@NotchOverlayService, PurrsiSoundEngine.Cue.THUD, volume = 0.65f)
                    playTemporaryPose(PurrsiPose.DROP, durationMs = 850L)
                }
            }
        }
    }

    private fun updatePetWindowLayout() {
        val v = petView ?: return
        if (!::petWinParams.isInitialized) return
        refreshBubblePlacement()
        // v13.6: the window is offset by where the sprite sits inside it, so a speech bubble / menu growing
        // above or beside Purrsi no longer makes him jump around the screen.
        petWinParams.x = petParams.x - spriteAnchorX
        petWinParams.y = petParams.y - spriteAnchorY
        if (v.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(v, petWinParams) }
        }
    }

    private fun onSpriteAnchorChanged(ax: Int, ay: Int) {
        if (ax == spriteAnchorX && ay == spriteAnchorY) return
        spriteAnchorX = ax
        spriteAnchorY = ay
        updatePetWindowLayout()
    }

    private fun refreshBubblePlacement() {
        val dm = resources.displayMetrics
        val petPx = (petSizeDpState.intValue * dm.density).toInt()
        val bias = DexMotionMath.bubbleBias(petParams.x, petPx, dm.widthPixels, (124 * dm.density).toInt())
        if (bubbleBiasState.floatValue != bias) bubbleBiasState.floatValue = bias
        val below = petParams.y < (118 * dm.density).toInt()
        if (bubbleBelowState.value != below) bubbleBelowState.value = below
    }

    private fun toggleLiveVoice() {
        val fa = isFaState.value
        if (liveClient.isConnected() || liveClient.state.value == LiveState.CONNECTING) {
            liveClient.disconnect(reason = "user tapped mic (overlay)")
            startForegroundCompat(hasMicActive = false)
            showSpeech(DexStrings.voicePaused(fa), autoHideMs = 2200L)
            return
        }
        // v14.3.5: the voice chat starts over whatever app is open → «اینو خلاصه کن» means that app
        com.purrsi.feature.control.DexScreenContext.markInvoked()

        val hasAudioPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasAudioPerm) {
            showSpeech(DexStrings.micPermissionNeeded(fa), autoHideMs = 4200L)
            runCatching {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }

        val apiKey = PurrsiPreferences.getApiKey(this)
        val altKey = PurrsiPreferences.getNoVpnAltKey(this)
        if (apiKey.isBlank() && altKey.isBlank()) {
            showSpeech(DexStrings.apiKeyNeeded(fa), autoHideMs = 4200L)
            runCatching {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }

        // v13.13: captions from the mic and the voice assistant cannot share the microphone
        com.purrsi.feature.translate.DexCaptions.state.value.let { st ->
            if (st.active && st.source == com.purrsi.feature.translate.CaptionSource.MIC) {
                com.purrsi.feature.translate.DexCaptions.stop(this)
            }
        }
        startForegroundCompat(hasMicActive = true)
        liveClient.connect(apiKey)
    }

    private fun cycleTrickPose() {
        val tricks = listOf(
            "SIUUU",
            "JUTSU",
            "DANCE",
            "GLASSES",
            "COFFEE",
            "IDEA",
            "BACKFLIP",
            "LASER",
            "CLIMB",
            "READING",
            "PHONE"
        )
        val pick = tricks[trickCycleIndex % tricks.size]
        trickCycleIndex++
        handleSpecialEffect(pick)
    }

    private fun handleSpecialEffect(effect: String) {
        if (effect.startsWith("POINT:", ignoreCase = true)) {
            val parts = effect.split(":")
            val nx = parts.getOrNull(1)?.toFloatOrNull() ?: 0.5f
            val ny = parts.getOrNull(2)?.toFloatOrNull() ?: 0.45f
            val lbl = parts.drop(3).joinToString(":").ifBlank { "Right here!" }
            triggerScreenPointerRoutine(nx, ny, lbl)
            return
        }

        val up = effect.uppercase()
        if (up == "NOTCH_IN") {
            dockCatIntoNotch()
            return
        }
        if (up == "NOTCH_OUT") {
            dropCatOutOfNotch()
            return
        }

        // If Purrsi is docked inside the notch and user triggers a 3D trick, drop him onto screen first!
        if (catInsideNotch.value && up != "PORTAL" && up != "PORTAL_OUT") {
            dropCatOutOfNotch(afterPose = PurrsiPose.fromId(up))
            return
        }

        val fa = isFaState.value
        when (up) {
            "WALK" -> triggerRandomScreenWalk(sayLine = DexStrings.strollLine(fa))
            "CLIMB" -> triggerWallClimbRoutine()
            "LASER" -> triggerLaserChaseRoutine()
            "BACKFLIP" -> playTemporaryPose(PurrsiPose.BACKFLIP, durationMs = 1500L, sayText = DexStrings.poseSpeech(fa, up))
            "DANCE" -> {
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.SIX_SEVEN, volume = 0.72f)
                playTemporaryPose(PurrsiPose.DANCE, durationMs = 3400L, sayText = DexStrings.poseSpeech(fa, up))
            }
            "SIT" -> playTemporaryPose(PurrsiPose.SIT, durationMs = 4500L, sayText = DexStrings.poseSpeech(fa, up))
            "SLEEP" -> playTemporaryPose(PurrsiPose.SLEEP, durationMs = 5200L, sayText = DexStrings.poseSpeech(fa, up))
            "TALK" -> playTemporaryPose(PurrsiPose.TALK, durationMs = 2400L, sayText = DexStrings.poseSpeech(fa, up))
            "WAVE" -> playTemporaryPose(PurrsiPose.WAVE, durationMs = 1500L, sayText = DexStrings.poseSpeech(fa, up))
            "GLASSES" -> playTemporaryPose(PurrsiPose.GLASSES, durationMs = 2500L, sayText = DexStrings.poseSpeech(fa, up))
            "PHONE" -> playTemporaryPose(PurrsiPose.PHONE, durationMs = 3200L, sayText = DexStrings.poseSpeech(fa, up))
            "CLIPBOARD" -> playTemporaryPose(PurrsiPose.CLIPBOARD, durationMs = 3000L, sayText = DexStrings.poseSpeech(fa, up))
            "READING" -> playTemporaryPose(PurrsiPose.READING, durationMs = 3200L, sayText = DexStrings.poseSpeech(fa, up))
            "IDEA" -> {
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.DONE, volume = 0.65f)
                playTemporaryPose(PurrsiPose.IDEA, durationMs = 2200L, sayText = DexStrings.poseSpeech(fa, up))
            }
            "CONFUSED" -> playTemporaryPose(PurrsiPose.CONFUSED, durationMs = 2300L, sayText = DexStrings.poseSpeech(fa, up))
            "SAD" -> playTemporaryPose(PurrsiPose.SAD, durationMs = 2400L, sayText = DexStrings.poseSpeech(fa, up))
            "ANGRY" -> {
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.HEY, force = true)
                playTemporaryPose(PurrsiPose.ANGRY, durationMs = 2200L, sayText = DexStrings.poseSpeech(fa, up))
            }
            "POINTER" -> triggerScreenPointerRoutine(0.78f, 0.24f, DexStrings.poseSpeech(fa, up))
            "SIUUU", "SIU" -> {
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.SIU, volume = 0.78f)
                playTemporaryPose(PurrsiPose.SIU, durationMs = 2500L, sayText = DexStrings.poseSpeech(fa, up))
            }
            "JUTSU" -> playTemporaryPose(PurrsiPose.JUTSU, durationMs = 2600L, sayText = DexStrings.poseSpeech(fa, up))
            "COFFEE", "SIP" -> {
                cancelActiveMotion()
                poseResetJob?.cancel()
                poseResetJob = lifecycleScope.launch {
                    currentPose.value = PurrsiPose.COFFEE
                    showSpeech(DexStrings.poseSpeech(fa, "COFFEE"), autoHideMs = 3400L)
                    delay(1800L)
                    currentPose.value = PurrsiPose.SIP
                    delay(1800L)
                    currentPose.value = PurrsiPose.IDLE
                }
            }
            "LAPTOP" -> playTemporaryPose(PurrsiPose.LAPTOP, durationMs = 2800L, sayText = DexStrings.poseSpeech(fa, up))
            "LANDING" -> {
                physicsEngine.onLandImpact(1.05f, SystemClock.uptimeMillis())
                startPhysicsTickerIfNeeded()
                PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.THUD, volume = 0.72f)
                playTemporaryPose(PurrsiPose.LANDING, durationMs = 1500L, sayText = DexStrings.poseSpeech(fa, up))
            }
            "TELEPORT", "PORTAL_IN" -> {
                cancelActiveMotion()
                val dm = resources.displayMetrics
                val petPx = (petSizeDpState.intValue * dm.density).toInt()
                petParams.x = Random.nextInt(24, (dm.widthPixels - petPx - 24).coerceAtLeast(40))
                petParams.y = Random.nextInt(120, (dm.heightPixels - petPx - 180).coerceAtLeast(160))
                isEdgePeekedLeft.value = false
                isEdgePeekedRight.value = false
                updatePetWindowLayout()
                PurrsiPreferences.setPetPosPx(this, petParams.x, petParams.y)
                playTemporaryPose(PurrsiPose.PORTAL_IN, durationMs = 1300L, sayText = DexStrings.poseSpeech(fa, up))
            }
            "PORTAL", "PORTAL_OUT" -> triggerPortalExit()
            else -> {
                val matched = PurrsiPose.fromId(up)
                if (matched != PurrsiPose.IDLE) {
                    playTemporaryPose(matched, durationMs = 2200L)
                } else {
                    currentPose.value = PurrsiPose.IDLE
                }
            }
        }
    }

    private fun triggerPortalExit() {
        cancelActiveMotion()
        poseResetJob?.cancel()
        currentPose.value = PurrsiPose.PORTAL_OUT
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.TOGGLE_OFF, volume = 0.65f)
        showSpeech(DexStrings.portalExitLine(isFaState.value), autoHideMs = 1500L)
        PurrsiPreferences.setServiceEnabled(this, false)
        lifecycleScope.launch {
            delay(750L)
            stopSelf()
        }
    }

    private fun playTemporaryPose(
        pose: PurrsiPose,
        durationMs: Long = 2000L,
        sayText: String? = null
    ) {
        cancelActiveMotion()
        poseResetJob?.cancel()
        if (pose != PurrsiPose.DROP && pose != PurrsiPose.CONFUSED) {
            physicsEngine.clearDizzy()
            softBodyState.value = physicsEngine.step(16L, SystemClock.uptimeMillis())
        }
        currentPose.value = pose
        if (!sayText.isNullOrBlank()) {
            showSpeech(sayText, autoHideMs = durationMs + 1200L)
        }
        poseResetJob = lifecycleScope.launch {
            delay(durationMs)
            if (currentPose.value != PurrsiPose.PORTAL_OUT) {
                currentPose.value = PurrsiPose.IDLE
            }
        }
    }

    private fun showSpeech(text: String, autoHideMs: Long = 4500L) {
        bubbleDismissJob?.cancel()
        bubbleText.value = text
        bubbleDismissJob = lifecycleScope.launch {
            delay(autoHideMs)
            bubbleText.value = null
        }
    }

    private fun scheduleMiniMenuHide() {
        miniMenuHideJob?.cancel()
        miniMenuHideJob = lifecycleScope.launch {
            delay(7500L)
            showMiniMenu.value = false
        }
    }

    private fun isDeviceCurrentlyInCalmContext(): Boolean {
        if (!PurrsiPreferences.isSmartQuietModeEnabled(this)) return false
        if (focusRemainingSecsState.intValue > 0) return true
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour in 0..5) return true
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager
        val ringer = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        return ringer != AudioManager.RINGER_MODE_NORMAL
    }

    /**
     * Context-aware, non-repeating Autonomous Life Loop (v10.0):
     * - Never repeats the last 4 autonomous behaviors back-to-back.
     * - Automatically switches to calm desk habits (Sit, Reading, Laptop, Sleep, Shades) during
     *   Silent/Vibrate mode, active Focus timers, or late-night hours (00:00–05:59).
     * - Spaced out naturally (16–28s) so Purrsi feels genuinely alive without distracting the user.
     */
    /** v13.5: only one motion routine at a time — two routines moving the window caused jitter / frozen walks. */
    private fun launchMotionRoutine(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit): Job {
        motionGeneration++
        motionRoutineJob?.cancel()
        return lifecycleScope.launch(block = block)
    }

    /**
     * v13.5/13.6 safety net — a motion / transient pose with nothing driving it is reset to IDLE,
     * a shrunken Purrsi is restored, and a stuck "dragging" flag is cleared.
     */
    private fun startPoseWatchdog() {
        poseWatchdogJob?.cancel()
        poseWatchdogJob = lifecycleScope.launch {
            while (isActive) {
                delay(1500L)
                val p = currentPose.value
                val motionDriven = walkInProgress || motionRoutineJob?.isActive == true
                val driven = motionDriven || isUserDragging || poseResetJob?.isActive == true
                val isMotionPose = p == PurrsiPose.WALK || p == PurrsiPose.CLIMB ||
                    p == PurrsiPose.LASER || p == PurrsiPose.POINTER
                val isTransientPose = p == PurrsiPose.DRAG_LEFT || p == PurrsiPose.DRAG_RIGHT ||
                    p == PurrsiPose.DROP || p == PurrsiPose.LANDING || p == PurrsiPose.JUTSU ||
                    p == PurrsiPose.PORTAL_IN || p == PurrsiPose.BACKFLIP
                if (!motionDriven && warpScaleState.floatValue != 1f && !catInsideNotch.value) {
                    warpScaleState.floatValue = 1f
                }
                if (!isMotionPose && !isTransientPose) { motionPoseSinceMs = 0L; continue }
                val now = SystemClock.uptimeMillis()
                if (motionPoseSinceMs == 0L) motionPoseSinceMs = now
                val heldMs = now - motionPoseSinceMs
                val stuck = when {
                    isMotionPose -> !(walkInProgress || motionRoutineJob?.isActive == true || isUserDragging) || heldMs > 20_000L
                    else -> !driven && heldMs > 3_000L
                }
                if (stuck) {
                    walkStepPhaseState.intValue = 0
                    gaitFpsState.intValue = 0
                    laserDotNormXState.value = null
                    showPointerStickState.value = false
                    currentPose.value = PurrsiPose.IDLE
                    motionPoseSinceMs = 0L
                }
            }
        }
    }

    /** v13.5: a cat parked half off-screen comes back by itself instead of staying "cut in half" forever. */
    private fun scheduleEdgePeekReturn(delayMs: Long = 8_000L) {
        edgePeekReturnJob?.cancel()
        edgePeekReturnJob = lifecycleScope.launch {
            delay(delayMs)
            if (isUserDragging || !(isEdgePeekedLeft.value || isEdgePeekedRight.value)) return@launch
            val dm = resources.displayMetrics
            val petPx = (petSizeDpState.intValue * dm.density).toInt()
            val wasLeft = isEdgePeekedLeft.value
            isEdgePeekedLeft.value = false
            isEdgePeekedRight.value = false
            val returnX = if (wasLeft) (22 * dm.density).toInt()
            else (dm.widthPixels - petPx - (22 * dm.density).toInt()).coerceAtLeast(16)
            motionRoutineJob = launchMotionRoutine {
                // a little hop back onto the screen instead of an instant snap
                hopTo(returnX, petParams.y, apexDp = 26f)
                currentPose.value = PurrsiPose.IDLE
            }
        }
    }

    // ===================== v13.6 island helpers =====================

    /** Shows a short live-activity style pop-up on the Purrsi Island. */
    private fun pushIslandEvent(kind: IslandEventKind, title: String, subtitle: String = "", progress: Float = -1f) {
        if (!dynamicNotchEnabled.value) return
        val ev = IslandEvent(kind = kind, title = title, subtitle = subtitle, progress = progress)
        islandEventState.value = ev
        islandEventClearJob?.cancel()
        islandEventClearJob = lifecycleScope.launch {
            delay(IslandEvent.durationMsFor(kind))
            if (islandEventState.value?.id == ev.id) islandEventState.value = null
        }
    }

    private fun scheduleIslandAutoCollapse(expanded: Boolean) {
        islandAutoCollapseJob?.cancel()
        if (!expanded) return
        islandAutoCollapseJob = lifecycleScope.launch {
            delay(9_000L)
            isNotchExpanded.value = false
        }
    }

    /** v14.3.6: the last ACTION_BATTERY_CHANGED level wins (same number as the island battery icon); the property is a fallback. */
    private fun currentBatteryPct(): Int = batteryPctState.intValue.takeIf { it in 0..100 } ?: runCatching {
        (getSystemService(BATTERY_SERVICE) as? BatteryManager)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    }.getOrDefault(-1)

    // ===================== v13.6 new life behaviours =====================

    private fun lifeLine(fa: Boolean, faLines: List<String>, enLines: List<String>): String =
        if (fa) faLines[Random.nextInt(faLines.size)] else enLines[Random.nextInt(enLines.size)]

    /** Turns his head left / right a few times, like he heard something. */
    private suspend fun actLookAround() {
        currentPose.value = PurrsiPose.IDLE
        repeat(Random.nextInt(2, 4)) {
            delay(Random.nextLong(520L, 900L))
            facingLeftState.value = !facingLeftState.value
        }
        delay(400L)
    }

    /** A couple of small steps (weight shift) — keeps him from standing frozen. */
    private suspend fun actShuffle() {
        val step = dpPx(Random.nextInt(22, 46).toFloat()).toInt() * (if (Random.nextBoolean()) 1 else -1)
        walkPetSmoothlyTo(petParams.x + step, petParams.y, speedDpPerSec = 58f)
    }

    /** 1–3 playful hops to nearby spots. */
    private suspend fun actHops(count: Int) {
        repeat(count) {
            val dx = dpPx(Random.nextInt(40, 96).toFloat()).toInt() * (if (Random.nextBoolean()) 1 else -1)
            val towardCentre = if (petParams.x < resources.displayMetrics.widthPixels / 3) abs(dx)
            else if (petParams.x > resources.displayMetrics.widthPixels * 2 / 3) -abs(dx) else dx
            val dy = dpPx(Random.nextInt(-24, 25).toFloat()).toInt()
            if (!hopTo(petParams.x + towardCentre, petParams.y + dy, apexDp = Random.nextInt(26, 44).toFloat())) return
            delay(Random.nextLong(120L, 260L))
        }
        if (count > 1) holdPose(PurrsiPose.SIU, 900L)
    }

    /** Cat "zoomies": wind-up, sprint across the screen, skid, pant. Purrsi 1.2: stops partway, not pinned to the far corner. */
    private suspend fun actZoomies() {
        val fa = isFaState.value
        val dm = resources.displayMetrics
        val goLeft = petParams.x > dm.widthPixels / 2
        // Purrsi 1.2: sprint most of the way but leave a margin from the screen edge so he doesn't park in a corner.
        val margin = dpPx(70f).toInt()
        val farX = if (goLeft) (petMinX() + margin).coerceAtLeast(petMinX() + 8)
        else (petMaxX() - margin).coerceAtMost(petMaxX() - 8)
        showSpeech(lifeLine(fa, listOf("زومیز!!", "برووو!", "وقت دویدنه!"), listOf("ZOOMIES!!", "Gotta go fast!", "Sprint time!")), autoHideMs = 1500L)
        facingLeftState.value = goLeft
        holdPose(PurrsiPose.JUTSU, 260L)
        physicsEngine.spawnDashSpeedLines(if (goLeft) -1f else 1f, 0f, SystemClock.uptimeMillis())
        startPhysicsTickerIfNeeded()
        walkPetSmoothlyTo(farX, petParams.y + dpPx(Random.nextInt(-30, 31).toFloat()).toInt(), speedDpPerSec = 300f)
        // skid to a stop
        currentPose.value = if (goLeft) PurrsiPose.DRAG_RIGHT else PurrsiPose.DRAG_LEFT
        val skid = dpPx(16f).toInt() * (if (goLeft) -1 else 1)
        tweenPetTo((petParams.x + skid).coerceIn(petMinX(), petMaxX()), petParams.y, 260L, easing = { DexMotionMath.easeOutCubic(it) })
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.35f)
        showSpeech(lifeLine(fa, listOf("هوف… عالی بود", "نفسم گرفت!"), listOf("Phew… that was fun", "Out of breath!")), autoHideMs = 1800L)
        holdPose(PurrsiPose.SIT, 1_800L)
    }

    /** Walks somewhere, looks around, walks somewhere else, sits. */
    private suspend fun actPatrol() {
        val dm = resources.displayMetrics
        repeat(2) {
            val tx = Random.nextInt(petMinX() + 20, petMaxX().coerceAtLeast(petMinX() + 40))
            val ty = (petParams.y + dpPx(Random.nextInt(-70, 71).toFloat()).toInt())
                .coerceIn((dm.heightPixels * 0.12f).toInt(), (dm.heightPixels * 0.78f).toInt())
            walkPetSmoothlyTo(tx, ty, speedDpPerSec = Random.nextInt(70, 100).toFloat())
            actLookAround()
        }
        holdPose(PurrsiPose.SIT, 2_200L)
    }

    /** Sit → doze off → wake up with a start. */
    /** Purrsi 1.1 — tweens a float state (vsync-locked, frame-paced), always ends exactly on [to]. */
    private suspend fun tweenFloat(state: androidx.compose.runtime.MutableFloatState, to: Float, ms: Long, easing: (Float) -> Float) {
        val from = state.floatValue
        val durNs = ms.coerceAtLeast(16L) * 1_000_000L
        val start = awaitVsyncNanos()
        while (true) {
            val now = awaitVsyncNanos()
            val t = ((now - start).toFloat() / durNs).coerceIn(0f, 1f)
            state.floatValue = from + (to - from) * easing(t)
            if (t >= 1f) break
        }
    }

    /** Purrsi 1.1 — a real cat stretch: rises tall from the feet, holds, yawns, settles with a tiny bounce. */
    private suspend fun actYawnStretch(hour: Int) {
        val fa = isFaState.value
        try {
            currentPose.value = PurrsiPose.IDLE
            tweenFloat(stretchState, 0.15f, 620L) { DexMotionMath.easeInOutSine(it) }
            if (hour >= 21 || hour < 9 || Random.nextFloat() < 0.5f) {
                showSpeech(lifeLine(fa, listOf("هاااام…", "اوووم… چه کِشی", "خمیازه…"), listOf("Yaaawn…", "Mmm, good stretch", "*yawn*")), autoHideMs = 1600L)
            }
            delay(Random.nextLong(600L, 1_000L))
            tweenFloat(stretchState, -0.07f, 210L) { DexMotionMath.easeInOutSine(it) }
            tweenFloat(stretchState, 0f, 300L) { DexMotionMath.easeOutBack(it) }
            if (hour >= 22 || hour < 6) holdPose(PurrsiPose.SLEEP, Random.nextLong(3_000L, 5_000L)) else holdPose(PurrsiPose.SIT, 1_400L)
        } finally {
            stretchState.floatValue = 0f
        }
    }

    /** Purrsi 1.1 — quick flick of the body (the sprites have no separate tail), a damped wiggle. Vsync-locked. */
    private suspend fun actFlick() {
        try {
            val amp = if (Random.nextBoolean()) 4.5f else -4.5f
            val durNs = 820L * 1_000_000L
            val start = awaitVsyncNanos()
            while (true) {
                val now = awaitVsyncNanos()
                val t = ((now - start).toFloat() / durNs).coerceIn(0f, 1f)
                wiggleState.floatValue = amp * (1f - t) * kotlin.math.sin(t * 3f * 2f * Math.PI.toFloat())
                if (t >= 1f) break
            }
        } finally {
            wiggleState.floatValue = 0f
        }
    }

    private suspend fun actStretchNap() {
        holdPose(PurrsiPose.SIT, 1_800L)
        holdPose(PurrsiPose.SLEEP, Random.nextLong(3_800L, 6_000L))
        physicsEngine.onLandImpact(0.35f, SystemClock.uptimeMillis())
        startPhysicsTickerIfNeeded()
        holdPose(PurrsiPose.JUTSU, 650L)
    }

    /** Spontaneous backflip with a real jump arc. */
    private suspend fun actFlip() {
        holdPose(PurrsiPose.JUTSU, 200L)
        currentPose.value = PurrsiPose.BACKFLIP
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.WHOA, volume = 0.4f)
        tweenPetTo(petParams.x, petParams.y, 640L, easing = { it }, arcPx = dpPx(54f))
        physicsEngine.onLandImpact(0.9f, SystemClock.uptimeMillis())
        startPhysicsTickerIfNeeded()
        PurrsiSoundEngine.play(this, PurrsiSoundEngine.Cue.THUD, volume = 0.5f)
        holdPose(PurrsiPose.LANDING, 700L)
    }

    private suspend fun actWaveHello() {
        val fa = isFaState.value
        showSpeech(
            lifeLine(
                fa,
                listOf("سلام! حواسم بهت هست", "چه خبر؟", "اگه کاری داشتی صدام کن!", "روز خوبی داشته باشی!"),
                listOf("Hey! I'm here", "What's up?", "Call me if you need anything!", "Have a great day!")
            ),
            autoHideMs = 2600L
        )
        holdPose(PurrsiPose.WAVE, 1_500L)
    }

    /** Jumps into the island, hides there for a few seconds, then pops back out. */
    private suspend fun actIslandVisit() {
        if (!dynamicNotchEnabled.value || notchView?.isAttachedToWindow != true) {
            actHops(1)
            return
        }
        val fa = isFaState.value
        showSpeech(lifeLine(fa, listOf("یه سر به جزیره بزنم…", "قایم‌موشک!"), listOf("Let me check the island…", "Hide and seek!")), autoHideMs = 1500L)
        delay(700L)
        islandVisitActive = true
        if (!performDockIntoNotch()) {
            islandVisitActive = false
            return
        }
        try {
            delay(Random.nextLong(5_000L, 8_500L))
        } finally {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive && islandVisitActive && catInsideNotch.value) {
                // interrupted while hiding (e.g. another action) — come back out a bit later anyway
                islandVisitReturnJob?.cancel()
                islandVisitReturnJob = lifecycleScope.launch {
                    delay(3_000L)
                    if (islandVisitActive && catInsideNotch.value) dropCatOutOfNotch()
                }
            }
        }
        if (islandVisitActive && catInsideNotch.value) {
            islandVisitActive = false
            performDropFromNotch(null)
        }
    }

    private fun startAutonomousLifeLoop() {
        if (poseWatchdogJob?.isActive != true) startPoseWatchdog()
        autonomousJob?.cancel()
        autonomousJob = lifecycleScope.launch {
            val recentActs = ArrayDeque<Int>(5)
            var lateNightNotified = false

            while (isActive) {
                val calmMode = isDeviceCurrentlyInCalmContext()
                // v13.6: livelier — something small happens every ~6–12 s, a bigger act every few beats
                val baseWaitMs = if (calmMode) Random.nextLong(16_000L, 28_000L) else Random.nextLong(6_000L, 12_000L)
                // Purrsi 1.1 daily rhythm: slower late at night, livelier in the morning
                val waitMs = (baseWaitMs / com.purrsi.feature.cat.DexCatMood.energy(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))).toLong()
                delay(waitMs)

                if (!isScreenInteractive || !autonomousLifeEnabled.value || isUserDragging || catInsideNotch.value) continue
                if (com.purrsi.core.DexAppVisibility.isAppInForeground) continue // v13.8: hidden while app open
                if (isEdgePeekedLeft.value || isEdgePeekedRight.value) {
                    if (edgePeekReturnJob?.isActive != true) scheduleEdgePeekReturn(1_500L)
                    continue
                }
                if (currentPose.value != PurrsiPose.IDLE) continue
                if (motionRoutineJob?.isActive == true || poseResetJob?.isActive == true) continue
                if (liveClient.isConnected() || chatClient.isLoading.value || isCommandBarAdded || showMiniMenu.value) continue

                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                if (hour in 0..4 && !lateNightNotified) {
                    lateNightNotified = true
                    showSpeech(DexStrings.lateNightHint(isFaState.value), autoHideMs = 4200L)
                } else if (hour >= 7) {
                    lateNightNotified = false
                }

                // Purrsi 1.1: bored after hours without anyone playing → asks for attention (at most every 2 h)
                val mood = com.purrsi.feature.cat.DexCatMood.current(this@NotchOverlayService)
                val nowMs = SystemClock.uptimeMillis()
                if (mood == com.purrsi.feature.cat.DexCatMood.Mood.BORED && (lastBoredLineMs == 0L || nowMs - lastBoredLineMs > 2 * 3_600_000L)) {
                    lastBoredLineMs = nowMs
                    showSpeech(if (isFaState.value) mood.fa else mood.en, autoHideMs = 3_600L)
                }
                val justPlayed = mood == com.purrsi.feature.cat.DexCatMood.Mood.HAPPY

                // ~30% of beats are micro-moves (look around / shuffle / hop / flick) when not in a calm context.
                // Purrsi 1.2: less constant twitching — micro-moves are a smaller share and big roaming acts
                // have a cooldown so he doesn't dash across the screen over and over.
                val micro = !calmMode && Random.nextFloat() < 0.30f
                val bigActs = setOf(0, 4, 10, 13, 14, 17, 18) // screen-walk, wall, laser, zoomies, flip, patrol, island
                val bigCooldownOk = nowMs - lastBigActMs > 35_000L
                val act = if (micro) {
                    listOf(100, 100, 101, 101, 102, 103)[Random.nextInt(6)]
                } else {
                    val pool = when {
                        focusRemainingSecsState.intValue > 0 -> listOf(1, 2, 3, 3, 8, 8, 100)
                        hour == 23 || hour in 0..5 -> listOf(1, 1, 5, 5, 8, 15, 19, 19)
                        calmMode -> listOf(1, 2, 3, 5, 7, 8, 9, 15, 19)
                        justPlayed -> listOf(6, 12, 12, 13, 16, 16, 103)          // remembers you played with him
                        nowPlayingState.value?.isPlaying == true -> listOf(0, 1, 6, 6, 7, 8, 12, 13, 16)
                        hour in 6..10 -> listOf(0, 1, 2, 2, 3, 7, 8, 9, 12, 14, 17, 19)
                        mood == com.purrsi.feature.cat.DexCatMood.Mood.BORED -> listOf(0, 11, 13, 16, 17, 103)
                        else -> listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19)
                    }
                    // Purrsi 1.2: drop big acts from the pool if the cooldown hasn't elapsed, so he settles
                    // between dashes instead of sprinting around for no reason.
                    val filteredPool = if (bigCooldownOk) pool else pool.filter { it !in bigActs }.ifEmpty { listOf(1, 8, 15, 19) }
                    val filtered = filteredPool.filter { it !in recentActs }.ifEmpty { filteredPool }
                    filtered[Random.nextInt(filtered.size)].also {
                        if (recentActs.size >= 5) recentActs.removeFirst()
                        recentActs.addLast(it)
                    }
                }
                if (bigActs.contains(act)) lastBigActMs = nowMs
                lastAutonomousActMs = SystemClock.uptimeMillis()

                when (act) {
                    0 -> triggerRandomScreenWalk()
                    4 -> triggerWallClimbRoutine()
                    10 -> triggerLaserChaseRoutine()
                    else -> motionRoutineJob = launchMotionRoutine { runLifeAct(act, hour) }
                }
                // wait for the act to finish before planning the next one
                motionRoutineJob?.join()
            }
        }
    }

    private suspend fun runLifeAct(act: Int, hour: Int) {
        when (act) {
            1 -> holdPose(PurrsiPose.SIT, 5_800L)
            2 -> {
                holdPose(PurrsiPose.COFFEE, 2_100L)
                holdPose(PurrsiPose.SIP, 2_200L)
            }
            3 -> holdPose(PurrsiPose.LAPTOP, 3_600L)
            5 -> holdPose(PurrsiPose.SLEEP, if (hour in 0..5) 7_500L else 5_200L)
            6 -> holdPose(PurrsiPose.DANCE, 2_700L)
            7 -> holdPose(PurrsiPose.GLASSES, 2_100L)
            8 -> holdPose(PurrsiPose.READING, 3_800L)
            9 -> holdPose(PurrsiPose.PHONE, 3_300L)
            11 -> {
                // Walk to the nearest side and peek over the edge; the walk-back runs in its own job.
                val dm = resources.displayMetrics
                val goLeft = petParams.x < dm.widthPixels / 2
                walkPetSmoothlyTo(if (goLeft) 0 else dm.widthPixels, petParams.y, speedDpPerSec = 88f)
                if (!isUserDragging) {
                    isEdgePeekedLeft.value = goLeft
                    isEdgePeekedRight.value = !goLeft
                    currentPose.value = PurrsiPose.IDLE
                    scheduleEdgePeekReturn(4_200L)
                }
            }
            12 -> actHops(Random.nextInt(1, 4))
            13 -> actZoomies()
            14 -> actFlip()
            15 -> actStretchNap()
            19 -> actYawnStretch(hour)
            103 -> actFlick()
            16 -> actWaveHello()
            17 -> actPatrol()
            18 -> actIslandVisit()
            100 -> actLookAround()
            101 -> actShuffle()
            102 -> actHops(1)
        }
    }

    private fun hapticTick() {
        runCatching {
            // minSdk 26: VibrationEffect always available. API 31+ uses VibratorManager (VIBRATOR_SERVICE deprecated).
            val vib: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(android.os.VibratorManager::class.java))?.defaultVibrator ?: return
            } else {
                getSystemService(Vibrator::class.java) ?: return
            }
            vib.vibrate(VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Purrsi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Purrsi active over other apps"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val fa = PurrsiPreferences.isPersian(this)
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NotchOverlayService::class.java).apply { action = ACTION_STOP_PET },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val portalAction = NotificationCompat.Action.Builder(
            null as androidx.core.graphics.drawable.IconCompat?,
            if (fa) "بستن" else "Dismiss",
            stopIntent
        ).build()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(if (fa) "پرسی" else "Purrsi")
            .setContentText(
                if (fa) "فعال روی صفحه"
                else "Active on screen"
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(portalAction)
            .build()
    }

    private fun startForegroundCompat(hasMicActive: Boolean) {
        val notif = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (hasMicActive && ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(NOTIFICATION_ID, notif, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
        } catch (e: Throwable) {
            Log.e("NotchOverlayService", "startForeground fallback to SPECIAL_USE", e)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        com.purrsi.core.DexAppVisibility.removeListener(appVisibilityListener)
        prayerTickerJob?.cancel()
        translateJob?.cancel()
        wave5Job?.cancel()
        wave6Job?.cancel()
        wave7Job?.cancel()
        edgeWalkJob?.cancel()
        runCatching { com.purrsi.feature.pet.DexStarGame.stop(this) }
        removeCaptionWindow()
        tasbihJob?.cancel()
        liveActivitiesJob?.cancel()
        autonomousJob?.cancel()
        motionRoutineJob?.cancel()
        physicsTickerJob?.cancel()
        focusTickerJob?.cancel()
        poseResetJob?.cancel()
        bubbleDismissJob?.cancel()
        miniMenuHideJob?.cancel()
        beatSyncLoopJob?.cancel()
        notchAlertClearJob?.cancel()

        if (sensorRegistered) {
            runCatching { sensorManager?.unregisterListener(this) }
            sensorManager = null
            sensorRegistered = false
        }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { PurrsiPreferences.getPrefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener) }

        if (::liveClient.isInitialized) {
            liveClient.releaseAll()
        }
        if (::chatClient.isInitialized) {
            chatClient.release()
        }
        closeCommandBarWindow(deferRemove = false)

        notchView?.let { nv ->
            if (nv.isAttachedToWindow && ::windowManager.isInitialized) {
                runCatching { windowManager.removeView(nv) }
            }
        }
        notchView = null

        petView?.let { v ->
            if (v.isAttachedToWindow && ::windowManager.isInitialized) {
                runCatching { windowManager.removeView(v) }
            }
        }
        petView = null

        if (::overlayLifecycleOwner.isInitialized) {
            overlayLifecycleOwner.destroy()
        }
        super.onDestroy()
    }
}

/**
 * v13.6: root of the island window. Receives the single ACTION_OUTSIDE event the system sends
 * (FLAG_WATCH_OUTSIDE_TOUCH) when the user taps anywhere else, so the expanded island can collapse.
 */
private class IslandTouchFrame(
    context: Context,
    private val onOutsideTouch: () -> Unit
) : FrameLayout(context) {
    // v13.7.4: the window is full-width now; only the pill (+ bubble) is "the island" for touches.
    private val touchBounds = android.graphics.Rect()
    private var hasTouchBounds = false
    private var insetsListener: Any? = null

    fun setTouchBounds(r: android.graphics.Rect) {
        if (hasTouchBounds && r == touchBounds) return
        touchBounds.set(r)
        hasTouchBounds = true
        invalidate() // next traversal re-reports the touchable region
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutsideTouch()
            return false
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && hasTouchBounds &&
            !touchBounds.contains(ev.x.toInt(), ev.y.toInt())
        ) {
            // beside the pill (only reachable where the touchable region is not honoured): behave like "outside"
            onOutsideTouch()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        installTouchRegion()
    }

    override fun onDetachedFromWindow() {
        insetsListener?.let { l ->
            runCatching {
                ViewTreeObserver::class.java.getMethod("removeOnComputeInternalInsetsListener", l.javaClass.interfaces[0])
                    .invoke(viewTreeObserver, l)
            }
        }
        insetsListener = null
        super.onDetachedFromWindow()
    }

    /**
     * Tell WindowManager that only the pill is touchable, so taps on the transparent rest of the full-width window
     * reach the app underneath (where the platform allows it). Best effort: if the platform hides this API we keep
     * the default (whole window touchable) and [dispatchTouchEvent] treats those taps as "outside".
     */
    private fun installTouchRegion() {
        if (insetsListener != null) return
        runCatching {
            val lc = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            val proxy = java.lang.reflect.Proxy.newProxyInstance(lc.classLoader, arrayOf(lc)) { p, m, args ->
                when (m.name) {
                    "onComputeInternalInsets" -> { args?.getOrNull(0)?.let { applyTouchRegion(it) }; null }
                    "hashCode" -> System.identityHashCode(p)
                    "equals" -> p === args?.getOrNull(0)
                    "toString" -> "IslandTouchRegion"
                    else -> null
                }
            }
            ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", lc).invoke(viewTreeObserver, proxy)
            insetsListener = proxy
        }
    }

    private fun applyTouchRegion(info: Any) {
        if (!hasTouchBounds) return
        runCatching {
            val c = info.javaClass
            val region = (regionField ?: c.getField("touchableRegion").also { regionField = it }).get(info) as android.graphics.Region
            region.set(touchBounds)
            (setInsetsMethod ?: c.getMethod("setTouchableInsets", Int::class.javaPrimitiveType).also { setInsetsMethod = it })
                .invoke(info, 3 /* TOUCHABLE_INSETS_REGION */)
        }
    }

    private companion object {
        var regionField: java.lang.reflect.Field? = null
        var setInsetsMethod: java.lang.reflect.Method? = null
    }

    /**
     * v13.6.1: ViewRootImpl first measures every WRAP_CONTENT window at `config_prefDialogWidth`
     * (≈320dp) and keeps that width unless the root reports MEASURED_STATE_TOO_SMALL. Compose never
     * sets that flag, so the expanded island (352dp) got clipped on both sides. Measure the island
     * at its real size and report TOO_SMALL when the offered width is not enough, which makes the
     * window manager re-measure with the full screen width.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val child = if (childCount > 0) getChildAt(0) else null
        if (child == null || child.visibility == View.GONE) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        val dm = resources.displayMetrics
        val maxW = maxOf(dm.widthPixels, dm.heightPixels)
        child.measure(
            MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
        )
        val w = View.resolveSizeAndState(child.measuredWidth, widthMeasureSpec, 0)
        val h = View.resolveSizeAndState(child.measuredHeight, heightMeasureSpec, 0)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val child = if (childCount > 0) getChildAt(0) else return
        // keep the island centred inside whatever width we finally got
        val cw = child.measuredWidth
        val ch = child.measuredHeight
        val x = ((right - left) - cw) / 2
        child.layout(x, 0, x + cw, ch)
    }
}
