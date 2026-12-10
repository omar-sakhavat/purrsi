package com.purrsi.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.ui.DexBidi
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

enum class LiveState {
    IDLE,
    CONNECTING,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR
}

class GeminiLiveClient(
    private val context: Context,
    var onSpecialEffect: ((String) -> Unit)? = null
) {

    val state = mutableStateOf(LiveState.IDLE)
    val audioAmplitude = mutableFloatStateOf(0f)
    val isSpeechDetected = mutableStateOf(false)
    val errorMessage = mutableStateOf<String?>(null)
    val lastActionStatus = mutableStateOf<String?>(null)
    val voiceModeBadge = mutableStateOf("Gemini")

    @Volatile
    private var forceSubmitUtterance = false

    // Prefer currently documented Live API models; retain compatible legacy fallbacks for older API keys.
    // Keep this order aligned with Google's published Live API model IDs.
    private val liveModelCandidates = listOf(
        "models/gemini-3.8-live",
        "models/gemini-3.8-live-extended-thinking",
        "models/gemini-live-2.5-flash-native-audio",
        "models/gemini-3.1-flash-live-preview"
    )

    fun finishCurrentUtteranceNow() {
        forceSubmitUtterance = true
    }

    /**
     * v13.8 — two-way voice interpreter. Non-null = target language code (e.g. "en", "ps"); every utterance is
     * translated (user's language ⇄ target) instead of answered. Uses the same free REST voice route (works with or
     * without VPN); cleared on [disconnect].
     */
    val interpreterLang = mutableStateOf<String?>(null)

    @Volatile
    private var interpreterTarget: String? = null

    fun startInterpreter(apiKey: String, langCode: String) {
        disconnect(reason = "switch to interpreter $langCode")
        interpreterTarget = langCode
        scope.launch(Dispatchers.Main.immediate) {
            interpreterLang.value = langCode
            connect(apiKey)
        }
    }

    fun isInterpreterActive(): Boolean = interpreterTarget != null

    /** Spoken text returned by the model during the current Live turn. */
    private val liveTranscript = StringBuilder()
    /** Live transcription of the user's microphone input, when supported by the selected model. */
    private val liveInputTranscript = StringBuilder()

    /** v13.13: true while a Gemini Live WebSocket session (not the REST loop) is running. */
    fun isLiveSocketActive(): Boolean = !isCloakedSessionActive && isConnected()

    /**
     * v13.13 — «مترجم انگلیسی رو روشن کن» → `[ACTION:INTERPRETER:en]`: the running REST voice loop switches into
     * (or out of) the two-way interpreter between turns, without reconnecting.
     */
    private suspend fun applyPendingInterpreterSwitch() {
        val req = com.purrsi.feature.translate.DexTranslate.takePendingInterpreter() ?: return
        val code = if (req.equals("OFF", ignoreCase = true)) null else req
        interpreterTarget = code
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        DexDiagLog.record("VOICE", "interpreter switch -> ${code ?: "off"}")
        withContext(Dispatchers.Main.immediate) {
            interpreterLang.value = code
            voiceModeBadge.value = if (code != null) {
                if (isFa) "مترجم" else "Interpreter"
            } else {
                if (isFa) "جمنای" else "Gemini"
            }
        }
    }

    /** True while the REST voice loop is running (it will pick up interpreter switches itself). */
    fun isRestLoopActive(): Boolean = isCloakedSessionActive

    private val wsClient get() = DexNetwork.clientForContext(context, isWebSocket = true)

    @Volatile
    private var webSocket: WebSocket? = null

    /** L2 fix: bumped on every new socket / cleanup. Listener callbacks compare against their own generation
     *  instead of `ws === webSocket`, which was racy because `webSocket` is assigned only after newWebSocket()
     *  returns (an early onOpen could be dropped, stalling the session in CONNECTING). */
    @Volatile
    private var wsGeneration = 0
    private var isRecording = false
    private var recordJob: Job? = null
    private var playJob: Job? = null
    private var cloakedVoiceLoopJob: Job? = null
    private var setupTimeoutJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private val audioPlayQueue = LinkedBlockingQueue<ByteArray>()

    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile
    private var isPlayingAudio = false

    @Volatile
    private var lastPlaybackFinishedTime = 0L

    @Volatile
    private var handshakeSucceeded = false

    @Volatile
    private var isCloakedSessionActive = false

    private val voiceConversationHistory = ArrayList<Pair<Boolean, String>>()

    private data class VoiceTurnOutcome(
        val rawModelReply: String,
        val modelUsed: String
    )

    companion object {
        /** v13.14: a turn the phone already answered (no Gemini reply to play). */
        private const val LOCAL_TURN_MARK = "\u0000local"
        private val ttsRouteCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val activeMicLock = Any()
        private var activeMicOwner: java.lang.ref.WeakReference<GeminiLiveClient>? = null

        private fun claimExclusiveMicrophone(requester: GeminiLiveClient) {
            val previous = synchronized(activeMicLock) {
                val cur = activeMicOwner?.get()
                activeMicOwner = java.lang.ref.WeakReference(requester)
                if (cur != null && cur !== requester) cur else null
            }
            // v14.3.6: an answer still waiting to be spoken moves to the new session (seen: the screen answer was lost
            // when the voice chat moved from the app to floating Purrsi one second after it arrived)
            previous?.pendingSpeech?.let { parkSpeech(it) }
            previous?.disconnect(reason = "mic claimed by another voice client")
        }

        @Volatile private var parkedSpeech: Pair<String, Long>? = null
        const val PARKED_SPEECH_TTL_MS = 60_000L

        private fun parkSpeech(text: String) { parkedSpeech = text to android.os.SystemClock.elapsedRealtime() }

        /** The parked answer, if it is still fresh (≤ 60 s). Taking it clears it. */
        private fun takeParkedSpeech(): String? {
            val p = parkedSpeech ?: return null
            parkedSpeech = null
            return p.first.takeIf { isFresh(p.second, android.os.SystemClock.elapsedRealtime()) }
        }

        /** Pure: is something parked at [at] still worth saying at [now]? */
        fun isFresh(at: Long, now: Long): Boolean = now - at in 0..PARKED_SPEECH_TTL_MS

        private fun releaseExclusiveMicrophone(owner: GeminiLiveClient) {
            synchronized(activeMicLock) {
                if (activeMicOwner?.get() === owner) {
                    activeMicOwner = null
                }
            }
        }

        /** v13.13: a voice session (overlay or in-app) currently owns the microphone. */
        fun anyVoiceSessionActive(): Boolean = synchronized(activeMicLock) { activeMicOwner?.get() }?.let {
            it.isConnected() || it.state.value == LiveState.CONNECTING
        } == true

        /**
         * v14.3.5 (Gemini Live) — say [text] in the running voice chat as soon as the user isn't talking
         * (e.g. the «صفحه‌ام را ببین» answer that arrives a few seconds after «دارم نگاه می‌کنم»). False = no voice chat.
         */
        fun sayInActiveSession(text: String): Boolean {
            val cur = synchronized(activeMicLock) { activeMicOwner?.get() } ?: return false
            if (cur.sayWhenFree(text)) return true
            // v14.3.6: the session is (re)connecting or being handed over → keep it for the next voice turn loop
            if (cur.state.value == LiveState.CONNECTING || cur.isConnected()) {
                val s = spokenSummary(text)
                if (s.isBlank()) return false
                parkSpeech(s)
                return true
            }
            return false
        }

        /** The first sentences of a written answer, for speaking (no bullets / markdown, ≤ [max] chars). Pure. */
        fun spokenSummary(text: String, max: Int = 230): String {
            val clean = text.replace(Regex("[*_#`>]"), " ").replace(Regex("(?m)^\\s*(?:[-•·]|\\d+[.)])\\s*"), "")
                .replace(Regex("\\s+"), " ").trim()
            if (clean.length <= max) return clean
            val cut = clean.take(max)
            val end = maxOf(cut.lastIndexOf('.'), cut.lastIndexOf('۔'), cut.lastIndexOf('!'), cut.lastIndexOf('؟'), cut.lastIndexOf('?'))
            return if (end >= max / 3) cut.substring(0, end + 1).trim() else cut.substringBeforeLast(' ').trim() + "…"
        }

        /** Cleanly stops any active voice microphone session across Activity & Overlay before text chat / window transitions. */
        fun pauseAnyActiveVoiceSession(reason: String = "pauseAnyActiveVoiceSession") {
            val current = synchronized(activeMicLock) {
                val cur = activeMicOwner?.get()
                activeMicOwner = null
                cur
            }
            current?.disconnect(reason = reason)
        }
    }
    private var backupTts: TextToSpeech? = null
    private var backupTtsReady = false

    @Volatile private var pendingSpeech: String? = null

    /** Queues [text] to be spoken between turns of the turn-based voice chat. */
    fun sayWhenFree(text: String): Boolean {
        if (!isCloakedSessionActive || interpreterTarget != null) return false
        val s = spokenSummary(text)
        if (s.isBlank()) return false
        pendingSpeech = s
        return true
    }

    fun isConnected(): Boolean {
        return state.value == LiveState.LISTENING ||
                state.value == LiveState.THINKING ||
                state.value == LiveState.SPEAKING
    }

    fun connect(apiKey: String) {
        if (isConnected() || state.value == LiveState.CONNECTING) {
            return
        }

        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val trimmedKey = com.purrsi.data.DexKeyGuard.sanitize(apiKey).ifBlank { PurrsiPreferences.getApiKey(context) }

        // v13.14: no internet → Purrsi's offline voice (on-phone speech recognition + on-phone answers)
        val offlineNow = !com.purrsi.net.DexConnectivity.isOnline(context)
        val cloudBackup = com.purrsi.feature.offline.DexCloudAi.isAvailable(context)
        if (offlineNow && interpreterTarget != null) {
            scope.launch(Dispatchers.Main.immediate) {
                errorMessage.value = if (isFa) {
                    "مترجم زنده به اینترنت نیاز دارد. بدون اینترنت از ترجمهٔ نوشتاری آفلاین (کارت مترجم) استفاده کنید."
                } else "The live interpreter needs internet. Offline, use the typed offline translation in the translator card."
                interpreterTarget = null
                state.value = LiveState.ERROR
            }
            return
        }
        if (offlineNow || (trimmedKey.isBlank() && cloudBackup)) {
            com.purrsi.feature.translate.DexCaptions.state.value.let { st ->
                if (st.active && st.source == com.purrsi.feature.translate.CaptionSource.MIC) {
                    com.purrsi.feature.translate.DexCaptions.stop(context)
                }
            }
            claimExclusiveMicrophone(this)
            DexDiagLog.record("VOICE", if (offlineNow) "connect OFFLINE → local voice" else "connect no key → Cloudflare backup voice")
            if (offlineNow && !com.purrsi.feature.offline.DexOfflineStt.available(context, isFa)) {
                startPhoneRecognizerSession()
            } else {
                startUsCloakedGeminiNativeAudioSession(trimmedKey)
            }
            return
        }

        if (trimmedKey.isBlank()) {
            scope.launch(Dispatchers.Main.immediate) {
                errorMessage.value = if (isFa) {
                    "ابتدا کلید رایگان جمنای (${DexBidi.ltr("AIza...")} یا ${DexBidi.ltr("AQ....")}) را در تنظیمات وارد کنید تا صدای زنده بدون ${DexBidi.ltr("VPN")} فعال شود."
                } else {
                    "Paste your Gemini API key (AIza... / AQ....) in Settings to start Zero-VPN Gemini Voice."
                }
                state.value = LiveState.ERROR
            }
            return
        }

        // Prevent dual AudioRecord contention on Android 11+ (e.g. Overlay + MainActivity fighting over mic -> peakRms=0)
        // v13.13: live captions from the mic cannot share the microphone with voice
        com.purrsi.feature.translate.DexCaptions.state.value.let { st ->
            if (st.active && st.source == com.purrsi.feature.translate.CaptionSource.MIC) {
                com.purrsi.feature.translate.DexCaptions.stop(context)
            }
        }
        claimExclusiveMicrophone(this)

        // If Region Cloak is enabled AND user hasn't set a custom WS relay/proxy, launch US-Cloaked Real Gemini Native Audio immediately (0ms delay!)
        val hasCustomWs = PurrsiPreferences.getRelayBaseUrl(context).isNotBlank() ||
                PurrsiPreferences.getCustomProxyHostPort(context).isNotBlank()
        // v13.13: warm the TLS connection to the relay / first node while the mic spins up
        GeminiRegionCloakEngine.prewarm(context)
        if ((PurrsiPreferences.isRegionCloakEnabled(context) || interpreterTarget != null) && !hasCustomWs) {
            startUsCloakedGeminiNativeAudioSession(trimmedKey)
            return
        }

        val wantTools = PurrsiPreferences.isPhoneControlEnabled(context)
        connectWebSocketInternal(apiKey = trimmedKey, modelIndex = 0, includeTools = wantTools)
    }

    private fun connectWebSocketInternal(apiKey: String, modelIndex: Int, includeTools: Boolean) {
        // v13.13: the internal reset must not drop the interpreter target or this client's microphone claim
        val keepInterpreter = interpreterTarget
        disconnect(keepErrorState = true, reason = "ws (re)connect")
        interpreterTarget = keepInterpreter
        if (keepInterpreter != null) scope.launch(Dispatchers.Main.immediate) { interpreterLang.value = keepInterpreter }
        claimExclusiveMicrophone(this)
        handshakeSucceeded = false
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val usingRelay = PurrsiPreferences.getRelayBaseUrl(context).isNotBlank()
        scope.launch(Dispatchers.Main.immediate) {
            errorMessage.value = null
            lastActionStatus.value = null
            voiceModeBadge.value = if (usingRelay) {
                if (isFa) "رله اختصاصی" else "CUSTOM RELAY"
            } else {
                "GEMINI LIVE"
            }
            state.value = LiveState.CONNECTING
        }

        val modelName = liveModelCandidates.getOrElse(modelIndex) { liveModelCandidates.first() }
        val endpoint = PurrsiPreferences.getEffectiveGeminiLiveWsUrl(context)
        // Live API reads the key from the x-goog-api-key header on the WS upgrade (verified: header → key is
        // validated; no key → 1008). Keeping it out of the URL keeps it out of relay/CDN access logs.
        val request = Request.Builder()
            .url(endpoint)
            .header("x-goog-api-key", com.purrsi.data.DexKeyGuard.sanitize(apiKey))
            .build()

        val myGen = ++wsGeneration
        lateinit var currentSocket: WebSocket
        currentSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (myGen != wsGeneration) return
                sendSetupMessage(ws, modelName, includeTools)
                setupTimeoutJob?.cancel()
                setupTimeoutJob = scope.launch(Dispatchers.Main.immediate) {
                    delay(5500)
                    if (myGen == wsGeneration && state.value == LiveState.CONNECTING) {
                        startUsCloakedGeminiNativeAudioSession(apiKey)
                    }
                }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (myGen != wsGeneration) return
                handleServerMessage(ws, text, apiKey, modelIndex, includeTools)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (myGen != wsGeneration) return
                handleServerMessage(ws, bytes.utf8(), apiKey, modelIndex, includeTools)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (myGen != wsGeneration) return
                setupTimeoutJob?.cancel()
                val serverMsg = try { response?.body?.string() } catch (_: Exception) { null }
                val invalidKey = (response?.code == 400 || response?.code == 403) &&
                        serverMsg?.contains("API key", ignoreCase = true) == true

                if (!invalidKey) {
                    // Automatically cloak region via US Edge Native Gemini Audio!
                    startUsCloakedGeminiNativeAudioSession(apiKey)
                    return
                }

                scope.launch(Dispatchers.Main.immediate) {
                    errorMessage.value = if (isFa) {
                        "کلید Gemini معتبر نیست — تنظیمات را بررسی کنید."
                    } else {
                        "Invalid Gemini API key — check Settings."
                    }
                    disconnect(keepErrorState = true)
                    state.value = LiveState.ERROR
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (myGen != wsGeneration) return
                setupTimeoutJob?.cancel()

                if (!handshakeSucceeded && code != 1000) {
                    val lower = reason.lowercase(Locale.US)
                    val isKey = lower.contains("api key")
                    // v13.13: this Live model is not available for the key → try the next Live model first
                    val modelProblem = lower.contains("not found") || lower.contains("not supported") ||
                        lower.contains("is not available") || lower.contains("bidigeneratecontent")
                    if (!isKey && modelProblem && modelIndex + 1 < liveModelCandidates.size) {
                        DexDiagLog.record("VOICE", "live model ${liveModelCandidates[modelIndex]} rejected ($code) → next")
                        connectWebSocketInternal(apiKey, modelIndex + 1, includeTools)
                        return
                    }
                    if (!isKey) {
                        startUsCloakedGeminiNativeAudioSession(apiKey)
                        return
                    }
                }

                scope.launch(Dispatchers.Main.immediate) {
                    if (code != 1000 && !reason.contains("API key", ignoreCase = true)) {
                        startUsCloakedGeminiNativeAudioSession(apiKey)
                    } else {
                        disconnect()
                    }
                }
            }
        })
        webSocket = currentSocket
    }

    /**
     * REAL GEMINI NATIVE MULTIMODAL VOICE OVER US REGION CLOAK (Zero VPN, Zero Replacement Models!):
     * 1) Records 16kHz PCM microphone audio with smart Voice Activity Detection (VAD)
     * 2) Sends spoken WAV inline to real `gemini-2.5-flash` via US Edge Region Cloak (understands Persian & English natively!)
     * 3) Executes phone & 3D Purrsi actions immediately
     * 4) Synthesizes Purrsi's voice using real `gemini-2.5-flash-preview-tts` (`Puck`/`Aoede`/`Charon`/`Fenrir`/`Kore`) via US Edge Region Cloak!
     */
    @SuppressLint("MissingPermission")
    private fun startUsCloakedGeminiNativeAudioSession(apiKey: String) {
        cleanupWebSocketOnly()
        cloakedVoiceLoopJob?.cancel()
        isCloakedSessionActive = true

        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        scope.launch(Dispatchers.Main.immediate) {
            errorMessage.value = null
            voiceModeBadge.value = if (interpreterTarget != null) {
                if (isFa) "مترجم" else "Interpreter"
            } else {
                if (isFa) "جمنای" else "Gemini"
            }
            state.value = LiveState.LISTENING
        }

        cloakedVoiceLoopJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat).coerceAtLeast(3200)

            var rec: AudioRecord? = null
            try {
                rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    minBuf * 2
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    DexDiagLog.record("VOICE", "AudioRecord init FAILED (mic busy or app in background)")
                    withContext(Dispatchers.Main.immediate) {
                        errorMessage.value = if (isFa) "میکروفون در دسترس نیست." else "Microphone unavailable."
                        state.value = LiveState.ERROR
                    }
                    isCloakedSessionActive = false
                    return@launch
                }

                val sessionId = rec.audioSessionId
                if (sessionId != 0) {
                    if (AcousticEchoCanceler.isAvailable()) {
                        runCatching { echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }
                    }
                    if (NoiseSuppressor.isAvailable()) {
                        runCatching { noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true } }
                    }
                }

                rec.startRecording()
                com.purrsi.feature.offline.DexOfflineStt.warmUpAsync(context, isFa)
                val frameBuf = ByteArray(1600) // 50ms per frame at 16kHz 16-bit mono
                var consecutiveApiErrors = 0
                val vad = DexVoiceActivityDetector(sampleRate)
                vad.reset(full = true)

                while (isActive && isCloakedSessionActive) {
                    forceSubmitUtterance = false
                    applyPendingInterpreterSwitch()
                    withContext(Dispatchers.Main.immediate) {
                        if (isCloakedSessionActive) {
                            state.value = LiveState.LISTENING
                            isSpeechDetected.value = false
                            audioAmplitude.floatValue = 0f
                        }
                    }

                    // v13.5: robust adaptive VAD (see DexVoiceActivityDetector) — no more "processing" on silence.
                    vad.reset()
                    var rawPcm: ByteArray? = null
                    while (isActive && isCloakedSessionActive) {
                        // v14.3.5: an answer that arrived later (look at my screen…) is spoken while the user is quiet
                        if (pendingSpeech == null && interpreterTarget == null) takeParkedSpeech()?.let { pendingSpeech = it }
                        val say = pendingSpeech
                        if (say != null && !vad.isInSpeech) {
                            pendingSpeech = null
                            runCatching { rec.stop() }
                            DexDiagLog.record("VOICE", "speak queued answer ${say.length}ch")
                            withContext(Dispatchers.Main.immediate) {
                                state.value = LiveState.THINKING
                                lastActionStatus.value = say.take(145)
                            }
                            synchronized(voiceConversationHistory) {
                                voiceConversationHistory.add(true to "(Look at my screen)")
                                voiceConversationHistory.add(false to say)
                                while (voiceConversationHistory.size > 10) voiceConversationHistory.removeAt(0)
                            }
                            if (apiKey.isNotBlank()) runCatching { playCloakedGeminiVoiceReply(apiKey = apiKey, textToSpeak = say) }
                            if (!isActive || !isCloakedSessionActive) break
                            delay(180)
                            runCatching { rec.startRecording() }
                            vad.reset()
                            withContext(Dispatchers.Main.immediate) { if (isCloakedSessionActive) state.value = LiveState.LISTENING }
                            continue
                        }
                        val read = rec.read(frameBuf, 0, frameBuf.size)
                        if (read <= 0) {
                            delay(25)
                            continue
                        }
                        val decision = vad.offer(frameBuf, read, forceSubmit = forceSubmitUtterance)
                        if (forceSubmitUtterance && decision == DexVoiceActivityDetector.Decision.CONTINUE && !vad.isInSpeech) {
                            // tap on "send" with only silence captured -> ignore
                            forceSubmitUtterance = false
                        }
                        val uiAmp = vad.uiLevel
                        withContext(Dispatchers.Main.immediate) {
                            if (state.value == LiveState.LISTENING) audioAmplitude.floatValue = uiAmp
                        }
                        when (decision) {
                            DexVoiceActivityDetector.Decision.SPEECH_STARTED -> {
                                DexDiagLog.record("VAD", "speech start floor=${vad.noiseFloor.toInt()} onset=${vad.onsetThreshold.toInt()}")
                                withContext(Dispatchers.Main.immediate) { isSpeechDetected.value = true }
                            }
                            DexVoiceActivityDetector.Decision.DISCARDED -> {
                                DexDiagLog.record("VAD", "discarded non-speech (${vad.lastDiscardReason})")
                                withContext(Dispatchers.Main.immediate) { isSpeechDetected.value = false }
                            }
                            DexVoiceActivityDetector.Decision.SUBMIT -> {
                                rawPcm = vad.takeUtterance()
                                break
                            }
                            DexVoiceActivityDetector.Decision.CONTINUE -> Unit
                        }
                    }

                    if (!isActive || !isCloakedSessionActive) break
                    if (rawPcm == null || rawPcm.size < 6400) {
                        forceSubmitUtterance = false
                        continue
                    }
                    DexDiagLog.record("VAD", "submit ${rawPcm.size / 32}ms floor=${vad.noiseFloor.toInt()}")
                    forceSubmitUtterance = false

                    // Pause mic capture cleanly while processing & speaking to avoid echo
                    runCatching { rec.stop() }

                    withContext(Dispatchers.Main.immediate) {
                        isSpeechDetected.value = false
                        audioAmplitude.floatValue = 0f
                        state.value = LiveState.THINKING
                    }

                    // v13.13: AAC upload (~8x smaller than WAV) — the biggest win on slow mobile uplinks
                    val pcmForUpload: ByteArray = rawPcm
                    val upload = DexAudioCodec.forUpload(pcmForUpload, sampleRate) { wrapPcm16MonoAsWav(pcmForUpload, sampleRate) }
                    // v13.14: offline / no key → straight to the backup path; online with the Vosk pack → the phone
                    // transcribes in parallel and answers simple commands itself (Gemini's turn is then cancelled).
                    val onlineNow = com.purrsi.net.DexConnectivity.isOnline(context)
                    val turnOutcomeRes: Result<VoiceTurnOutcome> = when {
                        !onlineNow -> Result.failure(IllegalStateException("OFFLINE"))
                        apiKey.isBlank() -> Result.failure(IllegalStateException("NO_KEY"))
                        interpreterTarget == null && PurrsiPreferences.isLocalFirstEnabled(context) &&
                            com.purrsi.feature.offline.DexOfflineStt.available(context, isFa) -> run {
                            // own scope: a cancelled Gemini call must not hold up the next turn
                            val gem = scope.async(Dispatchers.IO) { sendAudioTurnToCloakedGemini(apiKey, upload.bytes, upload.mimeType) }
                            val heard = runCatching {
                                com.purrsi.feature.offline.DexOfflineStt.transcribe(context, pcmForUpload, if (isFa) "fa" else "en")
                            }.getOrNull().orEmpty()
                            val quick = if (heard.isBlank()) null else withContext(Dispatchers.Main.immediate) {
                                com.purrsi.feature.offline.DexLocalBrain.quick(
                                    context, heard, onSpecialEffect, PurrsiPreferences.isPhoneControlEnabled(context)
                                )
                            }
                            if (quick != null) {
                                gem.cancel()
                                DexDiagLog.record("VOICE", "local-first answered on the phone (${quick.intent})")
                                Result.success(VoiceTurnOutcome(LOCAL_TURN_MARK, "local"))
                                    .also { presentLocalVoiceReply(apiKey, heard, quick, speakFullText = true) }
                            } else gem.await()
                        }
                        else -> sendAudioTurnToCloakedGemini(apiKey, upload.bytes, upload.mimeType)
                    }

                    if (!isActive || !isCloakedSessionActive) break

                    if (turnOutcomeRes.isFailure && interpreterTarget == null) {
                        val code = turnOutcomeRes.exceptionOrNull()?.message.orEmpty()
                        if (code != "INVALID_KEY" && runBackupVoiceTurn(apiKey, pcmForUpload, upload.bytes, code)) {
                            consecutiveApiErrors = 0
                            if (isActive && isCloakedSessionActive) {
                                delay(180)
                                runCatching { rec.startRecording() }
                            }
                            continue
                        }
                    }

                    if (turnOutcomeRes.isFailure) {
                        val errCode = turnOutcomeRes.exceptionOrNull()?.message.orEmpty()
                        consecutiveApiErrors++
                        DexDiagLog.record("VOICE", "turn FAILED err=$errCode consecutive=$consecutiveApiErrors")
                        val isQuota = errCode.startsWith("QUOTA_") || errCode == "HTTP 429"
                        if (errCode == "INVALID_KEY" || isQuota || consecutiveApiErrors >= 2) {
                            withContext(Dispatchers.Main.immediate) {
                                errorMessage.value = if (isQuota) {
                                    GeminiRegionCloakEngine.friendlyQuotaMessage(errCode, isFa).orEmpty()
                                } else if (errCode == "INVALID_KEY") {
                                    if (isFa) {
                                        "کلید جمنای معتبر نیست؛ در بخش تنظیمات کلید صحیح (${DexBidi.ltr("AIza...")} یا ${DexBidi.ltr("AQ....")}) را وارد کنید."
                                    } else {
                                        "Invalid Gemini API key — check Settings."
                                    }
                                } else {
                                    if (isFa) {
                                        "خطا در پاسخ صوتی جمنای (${DexBidi.ltr(errCode.ifBlank { "NET_ERR" })})؛ اتصال اینترنت را بررسی کرده و دوباره میکروفون را بزنید."
                                    } else {
                                        "Gemini voice error ($errCode) — check connection and tap Mic again."
                                    }
                                }
                                isCloakedSessionActive = false
                                state.value = LiveState.ERROR
                            }
                            break
                        } else {
                            delay(350)
                            if (isCloakedSessionActive) runCatching { rec.startRecording() }
                            continue
                        }
                    }

                    consecutiveApiErrors = 0
                    val outcome = turnOutcomeRes.getOrThrow()
                    if (outcome.rawModelReply.isNotBlank() && outcome.rawModelReply != LOCAL_TURN_MARK && isCloakedSessionActive) {
                        val interpreting = interpreterTarget != null
                        val allowPhoneControl = PurrsiPreferences.isPhoneControlEnabled(context) && !interpreting
                        // Extract clean speech text without executing/displaying yet so subtitle & action fire IN SYNC with voice!
                        val cleanSpeechPreview = outcome.rawModelReply
                            .replace(Regex("""\[ACTION:[^\]]+]""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""\s+"""), " ")
                            .trim()

                        if (cleanSpeechPreview.isNotBlank()) {
                            var didReveal = false
                            val revealSyncedOnAudioStart: () -> Unit = {
                                if (!didReveal) {
                                    didReveal = true
                                    val parsed = if (allowPhoneControl) {
                                        PurrsiActionExecutor.parseAndExecuteFromChat(
                                            context,
                                            outcome.rawModelReply,
                                            onSpecialEffect
                                        )
                                    } else {
                                        com.purrsi.actions.ActionParseResult(cleanReply = cleanSpeechPreview)
                                    }
                                    lastActionStatus.value = if (!parsed.executedBadge.isNullOrBlank()) {
                                        "${parsed.executedBadge} • ${parsed.cleanReply}"
                                    } else {
                                        parsed.cleanReply
                                    }.take(145)
                                    val shortM = outcome.modelUsed.removePrefix("gemini-")
                                    voiceModeBadge.value = if (interpreting) {
                                        if (isFa) "مترجم · ${DexBidi.ltr(shortM)}" else "INTERPRETER $shortM"
                                    } else if (isFa) {
                                        "جمنای ${DexBidi.ltr(shortM)}"
                                    } else {
                                        "GEMINI $shortM"
                                    }
                                    if (!interpreting) synchronized(voiceConversationHistory) {
                                        voiceConversationHistory.add(true to "(Spoken audio)")
                                        voiceConversationHistory.add(false to parsed.cleanReply)
                                        while (voiceConversationHistory.size > 10) {
                                            voiceConversationHistory.removeAt(0)
                                        }
                                    }
                                }
                            }

                            playCloakedGeminiVoiceReply(
                                apiKey = apiKey,
                                textToSpeak = cleanSpeechPreview,
                                onPlaybackStartingMain = revealSyncedOnAudioStart
                            )
                            // Safety guarantee if audio was interrupted mid-synthesis
                            if (!didReveal && isCloakedSessionActive) {
                                withContext(Dispatchers.Main.immediate) { revealSyncedOnAudioStart() }
                            }
                        }
                    }

                    if (isActive && isCloakedSessionActive) {
                        delay(180)
                        runCatching { rec.startRecording() }
                    }
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    Log.e("GeminiLiveClient", "Cloaked voice loop error", e)
                }
            } finally {
                runCatching { echoCanceler?.release() }
                echoCanceler = null
                runCatching { noiseSuppressor?.release() }
                noiseSuppressor = null
                runCatching {
                    rec?.stop()
                    rec?.release()
                }
            }
        }
    }

    // ------------------------------------------------------------------ v13.14 offline + free backup voice

    /** Shows (and speaks) an on-phone answer. Offline it uses Purrsi's pre-recorded clips; online the normal voice. */
    private suspend fun presentLocalVoiceReply(
        apiKey: String,
        heard: String,
        reply: com.purrsi.feature.offline.LocalReply,
        speakFullText: Boolean
    ) {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val r = reply.result
        withContext(Dispatchers.Main.immediate) {
            voiceModeBadge.value = if (speakFullText) (if (isFa) "روی گوشی" else "On-device") else (if (isFa) "آفلاین" else "Offline")
            lastActionStatus.value = (if (!r.executedBadge.isNullOrBlank()) "${r.executedBadge} • ${r.cleanReply}" else r.cleanReply).take(220)
            synchronized(voiceConversationHistory) {
                voiceConversationHistory.add(true to heard)
                voiceConversationHistory.add(false to r.cleanReply)
                while (voiceConversationHistory.size > 10) voiceConversationHistory.removeAt(0)
            }
        }
        if (!isCloakedSessionActive) return
        val clip = reply.clip?.text(isFa || heard.any { it.code in 0x0600..0x06FF })
        if (speakFullText && apiKey.isNotBlank()) {
            playCloakedGeminiVoiceReply(apiKey = apiKey, textToSpeak = r.cleanReply)
        } else if (clip != null) {
            com.purrsi.feature.offline.DexClipPlayer.play(context, clip) {
                if (isCloakedSessionActive) state.value = LiveState.SPEAKING
            }
        }
    }

    /**
     * A Gemini voice turn failed (offline, no key, quota, region, network). Tries, in order:
     *  1) the free Cloudflare backup (Whisper → Llama) when online,
     *  2) the phone itself (Vosk offline speech → on-phone answers).
     * True = handled (keep listening); false = let the normal error handling run.
     */
    private suspend fun runBackupVoiceTurn(apiKey: String, pcm: ByteArray, upload: ByteArray, errCode: String): Boolean {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val allowPhoneControl = PurrsiPreferences.isPhoneControlEnabled(context)
        val online = errCode != "OFFLINE" && com.purrsi.net.DexConnectivity.isOnline(context)
        DexDiagLog.record("VOICE", "backup turn err=$errCode online=$online")

        if (online && com.purrsi.feature.offline.DexCloudAi.isAvailable(context)) {
            val heard = com.purrsi.feature.offline.DexCloudAi.transcribe(context, upload, if (isFa) "fa" else null).getOrNull()?.text
            if (heard != null) {
                if (heard.isBlank()) return true
                val quick = withContext(Dispatchers.Main.immediate) {
                    com.purrsi.feature.offline.DexLocalBrain.quick(context, heard, onSpecialEffect, allowPhoneControl)
                }
                if (quick != null) {
                    presentLocalVoiceReply(apiKey, heard, quick, speakFullText = true)
                    return true
                }
                val hist = synchronized(voiceConversationHistory) {
                    voiceConversationHistory.filter { it.second != "(Spoken audio)" }.toList()
                } + (true to heard)
                // v14.3.3: fresh-fact questions get the same Tavily snippets as chat
                val webBlock = runCatching { DexWebSearch.augment(context, heard, isFa)?.block.orEmpty() }
                    .onFailure { DexDiagLog.fail("LIVE", "web augment", it) }.getOrDefault("")
                val system = com.purrsi.feature.offline.DexCloudAi.compactSystemPrompt(context, allowPhoneControl, heard) +
                    "\nThis is a VOICE conversation: answer in ONE short spoken sentence, no markdown." + webBlock
                val raw = com.purrsi.feature.offline.DexCloudAi.chat(context, system, hist, 220).getOrNull()
                if (raw != null && isCloakedSessionActive) {
                    val clean = raw.replace(Regex("""\[ACTION:[^\]]+]""", RegexOption.IGNORE_CASE), "").replace(Regex("""\s+"""), " ").trim()
                    var revealed = false
                    val reveal: () -> Unit = {
                        if (!revealed) {
                            revealed = true
                            val parsed = if (allowPhoneControl) {
                                PurrsiActionExecutor.parseAndExecuteFromChat(context, raw, onSpecialEffect)
                            } else com.purrsi.actions.ActionParseResult(cleanReply = clean)
                            lastActionStatus.value = (if (!parsed.executedBadge.isNullOrBlank()) "${parsed.executedBadge} • ${parsed.cleanReply}" else parsed.cleanReply).take(145)
                            voiceModeBadge.value = if (isFa) "پشتیبان کلودفلر" else "Cloudflare backup"
                            synchronized(voiceConversationHistory) {
                                voiceConversationHistory.add(true to heard)
                                voiceConversationHistory.add(false to parsed.cleanReply)
                                while (voiceConversationHistory.size > 10) voiceConversationHistory.removeAt(0)
                            }
                        }
                    }
                    if (clean.isNotBlank()) {
                        playCloakedGeminiVoiceReply(apiKey = apiKey, textToSpeak = clean, onPlaybackStartingMain = reveal)
                    }
                    if (!revealed && isCloakedSessionActive) withContext(Dispatchers.Main.immediate) { reveal() }
                    return true
                }
            }
        }

        if (online && errCode != "OFFLINE" && errCode != "NO_KEY" && !errCode.startsWith("QUOTA_") && errCode != "HTTP 429") {
            // a passing network hiccup: let the normal retry logic run (it retries once, then explains)
            if (!com.purrsi.feature.offline.DexOfflineStt.available(context, isFa)) return false
        }

        // on the phone
        val lang = if (isFa) "fa" else "en"
        if (!com.purrsi.feature.offline.DexOfflineStt.available(context, isFa)) {
            if (online) return false
            withContext(Dispatchers.Main.immediate) {
                voiceModeBadge.value = if (isFa) "آفلاین" else "Offline"
                lastActionStatus.value = if (isFa) {
                    "اینترنت نیست. برای فرمان صوتی آفلاین، «بستهٔ گفتار آفلاین» را در تنظیمات دانلود کنید؛ یا در چت بنویسید."
                } else {
                    "No internet. Download the offline speech pack in Settings for offline voice commands, or type in chat."
                }
            }
            com.purrsi.feature.offline.DexClipPlayer.play(context, com.purrsi.feature.offline.DexOfflinePhrases.OFFLINE.text(isFa)) {
                if (isCloakedSessionActive) state.value = LiveState.SPEAKING
            }
            return true
        }
        val heard = withContext(Dispatchers.IO) {
            runCatching { com.purrsi.feature.offline.DexOfflineStt.transcribe(context, pcm, lang) }.getOrNull()
        }.orEmpty()
        val trOff = if (heard.isBlank()) null else com.purrsi.feature.offline.DexLocalBrain.translateLocal(context, heard, online = false)
        val reply = trOff ?: withContext(Dispatchers.Main.immediate) {
            if (heard.isBlank()) com.purrsi.feature.offline.DexLocalBrain.offlineHelp(context, "")
            else com.purrsi.feature.offline.DexLocalBrain.offline(context, heard, onSpecialEffect, allowPhoneControl)
        }
        DexDiagLog.record("VOICE", "offline turn intent=${reply.intent} chars=${heard.length}")
        presentLocalVoiceReply(apiKey, heard.ifBlank { "…" }, reply, speakFullText = false)
        return true
    }

    /** Offline voice with the phone's own recognizer (when the Vosk pack isn't downloaded). */
    private fun startPhoneRecognizerSession() {
        cleanupWebSocketOnly()
        cloakedVoiceLoopJob?.cancel()
        isCloakedSessionActive = true
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        cloakedVoiceLoopJob = scope.launch(Dispatchers.Main.immediate) {
            errorMessage.value = null
            voiceModeBadge.value = if (isFa) "آفلاین" else "Offline"
            if (!com.purrsi.feature.offline.DexPhoneStt.isAvailable(context)) {
                errorMessage.value = if (isFa) {
                    "اینترنت نیست و این گوشی تشخیص گفتار آفلاین ندارد. «بستهٔ گفتار آفلاین» را (وقتی آنلاین شدید) در تنظیمات دانلود کنید."
                } else "No internet and this phone has no offline speech recognition. Download the offline speech pack in Settings when you're online."
                isCloakedSessionActive = false
                state.value = LiveState.ERROR
                return@launch
            }
            var misses = 0
            while (isActive && isCloakedSessionActive) {
                state.value = LiveState.LISTENING
                isSpeechDetected.value = false
                val out = com.purrsi.feature.offline.DexPhoneStt.listenOnce(
                    context, isFa,
                    onLevel = { lv -> if (state.value == LiveState.LISTENING) audioAmplitude.floatValue = lv },
                    onSpeech = { isSpeechDetected.value = true }
                )
                if (!isCloakedSessionActive) break
                when (out) {
                    is com.purrsi.feature.offline.DexPhoneStt.Outcome.Silence -> {
                        if (++misses >= 6) { disconnect(reason = "offline recognizer idle"); break }
                    }
                    is com.purrsi.feature.offline.DexPhoneStt.Outcome.Unavailable -> {
                        errorMessage.value = if (isFa) {
                            "تشخیص گفتار آفلاین گوشی برای این زبان نصب نیست. «بستهٔ گفتار آفلاین» پرسی را (وقتی آنلاین شدید) در تنظیمات دانلود کنید؛ فعلاً در چت بنویسید."
                        } else "The phone's offline speech recognition isn't installed for this language. Download Purrsi's offline speech pack in Settings when you're online; type in chat for now."
                        isCloakedSessionActive = false
                        releaseExclusiveMicrophone(this@GeminiLiveClient)
                        state.value = LiveState.ERROR
                        break
                    }
                    is com.purrsi.feature.offline.DexPhoneStt.Outcome.Heard -> {
                        misses = 0
                        state.value = LiveState.THINKING
                        audioAmplitude.floatValue = 0f
                        val reply = com.purrsi.feature.offline.DexLocalBrain.translateLocal(context, out.text, online = false)
                            ?: com.purrsi.feature.offline.DexLocalBrain.offline(
                                context, out.text, onSpecialEffect, PurrsiPreferences.isPhoneControlEnabled(context)
                            )
                        presentLocalVoiceReply("", out.text, reply, speakFullText = false)
                        delay(250)
                    }
                }
            }
        }
    }

    private suspend fun sendAudioTurnToCloakedGemini(
        apiKey: String,
        wavBytes: ByteArray,
        audioMime: String = "audio/wav"
    ): Result<VoiceTurnOutcome> {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val interpretTo = interpreterTarget
        val allowPhoneControl = PurrsiPreferences.isPhoneControlEnabled(context) && interpretTo == null

        val sysPrompt = if (interpretTo != null) {
            com.purrsi.feature.today.DexTranslatorLangs.interpreterPrompt(
                home = com.purrsi.feature.today.DexTranslatorLangs.byCode(if (isFa) "fa" else "en"),
                other = com.purrsi.feature.today.DexTranslatorLangs.byCode(interpretTo)
            )
        } else buildString {
            append(PurrsiPreferences.getSystemPrompt(context))
            append("\nYou are in a LIVE REAL-TIME VOICE CALL with the user. Keep every spoken reply super punchy, natural, and concise: 1 short conversational sentence (max ~22 words, zero markdown/asterisks) in the EXACT language the user spoke (fluent everyday Persian/Dari or English)!\n")
            append("NOISE RULE: Always answer even quiet or accented human speech. Output [SILENCE] ONLY if the audio contains zero human words (100% pure static/cough/empty room).\n")
            append(PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(context))
            if (allowPhoneControl) {
                append("\n")
                append(PurrsiActionExecutor.CHAT_ACTION_PROMPT_SUFFIX)
            }
        }

        val contents = JSONArray()
        if (interpretTo == null) synchronized(voiceConversationHistory) {
            voiceConversationHistory.takeLast(6).forEach { (isUser, txt) ->
                contents.put(
                    JSONObject()
                        .put("role", if (isUser) "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", txt)))
                )
            }
        }

        val wavB64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val userAudioParts = JSONArray()
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", audioMime)
                        .put("data", wavB64)
                )
            )
            .put(
                JSONObject().put(
                    "text",
                    if (interpretTo != null) {
                        "Translate this speech now. Output only the spoken translation, or [SILENCE] if there are no words."
                    } else if (isFa) {
                        "به صدای کاربر گوش بده و مستقیم در یک جمله کوتاه و صمیمی جواب بده (بدون تکرار جمله کاربر؛ اگر فرمانی خواست تگ [ACTION:...] مناسب را هم بگذار). فقط اگر مطلقاً هیچ کلام انسانی در صدا نبود بنویس [SILENCE]."
                    } else {
                        "Listen to the user's voice and reply directly in one short natural sentence (include [ACTION:...] tag if requested). Output [SILENCE] only if zero human words were spoken."
                    }
                )
            )
        // v14.3.5: the live camera is open → this turn also carries its newest frame
        if (interpretTo == null) DexLiveVision.frameForTurn()?.let { frame ->
            userAudioParts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", frame)))
            userAudioParts.put(JSONObject().put("text", DexLiveVision.turnHint(isFa)))
            DexDiagLog.record("VOICE", "turn + camera frame ${frame.length / 1024}KB")
        }
        contents.put(JSONObject().put("role", "user").put("parts", userAudioParts))

        // Always prioritize ultra-fast ~1.2s Gemini 3.5 Flash-Lite for live voice comprehension!
        val initialModels = GeminiRegionCloakEngine.buildVoiceFastModelChain(
            context = context,
            apiKey = apiKey
        )

        suspend fun tryAudioOnModels(models: List<String>): Result<VoiceTurnOutcome>? {
            var lastErr: String? = null
            for (model in models) {
                val payloadObj = JSONObject().apply {
                    put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysPrompt))))
                    put("contents", contents)
                    val genCfg = JSONObject().put("maxOutputTokens", if (interpretTo != null) 400 else 180)
                    if (GeminiRegionCloakEngine.supportsLowThinkingConfig(model)) {
                        genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "LOW"))
                    }
                    put("generationConfig", genCfg)
                }

                val res = GeminiRegionCloakEngine.executeGeminiPost(
                    context = context,
                    v1betaPath = "/v1beta/models/$model:generateContent",
                    apiKey = apiKey,
                    jsonPayload = payloadObj.toString()
                )
                if (res.isFailure) {
                    val msg = res.exceptionOrNull()?.message.orEmpty()
                    DexDiagLog.record("VOICE", "turn model=$model transport failure: ${msg.take(120)}")
                    if (msg == "INVALID_KEY") return Result.failure(IllegalStateException("INVALID_KEY"))
                    lastErr = msg
                    break
                }
                val httpResp = res.getOrThrow()
                DexDiagLog.record("VOICE", "turn model=$model http=${httpResp.httpCode} ${httpResp.latencyMs}ms node=${httpResp.nodeUsed.id} wav=${wavBytes.size}B")
                if (httpResp.isSuccessful) {
                    val rawReply = GeminiChatClient.extractGeminiText(httpResp.body).orEmpty()
                    DexDiagLog.record("VOICE", "reply len=${rawReply.length} silence=${rawReply.contains("[SILENCE]", ignoreCase = true)}")
                    if (rawReply.contains("[SILENCE]", ignoreCase = true)) {
                        PurrsiPreferences.setVerifiedWorkingModel(context, apiKey, model)
                        return Result.success(VoiceTurnOutcome("", model))
                    }
                    if (rawReply.isNotBlank()) {
                        PurrsiPreferences.setVerifiedWorkingModel(context, apiKey, model)
                        return Result.success(VoiceTurnOutcome(rawReply, model))
                    }
                }
                lastErr = "HTTP ${httpResp.httpCode}"
                if (httpResp.httpCode == 429) {
                    // v13.3: quota-aware cooldown (minute window vs. daily reset) + machine-readable reason
                    val q = GeminiRegionCloakEngine.parseQuotaHint(429, httpResp.body)
                    GeminiRegionCloakEngine.applyQuotaCooldown(model, q)
                    lastErr = GeminiRegionCloakEngine.quotaFailureReason(q)
                    continue
                }
                if (httpResp.httpCode == 404 || httpResp.httpCode == 503) {
                    GeminiRegionCloakEngine.markModelTemporarilyUnavailable(
                        model, if (httpResp.httpCode == 404) 30 * 60_000L else 45_000L
                    )
                    continue
                }
            }
            return if (lastErr != null) Result.failure(IllegalStateException(lastErr)) else null
        }

        val firstAttempt = tryAudioOnModels(initialModels)
        if (firstAttempt != null && firstAttempt.isSuccess) {
            return firstAttempt
        }
        val firstErr = firstAttempt?.exceptionOrNull()?.message.orEmpty()
        if (firstErr == "INVALID_KEY") {
            return Result.failure(IllegalStateException("INVALID_KEY"))
        }

        // Dynamic live model auto-discovery fallback so 404 can never block voice!
        val discovered = GeminiRegionCloakEngine.discoverLiveModelsForKey(context, apiKey)
        val extraModels = discovered?.chatModels?.filterNot { it in initialModels }.orEmpty()
        if (extraModels.isNotEmpty()) {
            val secondAttempt = tryAudioOnModels(extraModels.take(4))
            if (secondAttempt != null && secondAttempt.isSuccess) {
                return secondAttempt
            }
        }

        return Result.failure(IllegalStateException(firstErr.ifBlank { "AUDIO_TURN_FAILED" }))
    }

    /**
     * Synthesizes Purrsi's voice using REAL December 2026 Google Gemini Neural TTS in ~2.1s:
     * 1) `gemini-3.8-flash-tts:generateContent` (`prebuiltVoiceConfig`) — fastest (~2.1s WAV)
     * 2) `/v1beta/interactions` with `gemini-3.8-flash-lite-tts` — instant fallback (~2.3s WAV)
     * Fires [onPlaybackStartingMain] at the exact millisecond audio begins so subtitle & 3D mouth are 100% synced!
     */
    private suspend fun playCloakedGeminiVoiceReply(
        apiKey: String,
        textToSpeak: String,
        onPlaybackStartingMain: () -> Unit = {}
    ) {
        val voiceName = PurrsiPreferences.getVoiceOption(context).voiceName
        val keyFp = apiKey.trim().takeLast(10)
        val cachedTtsRoute = ttsRouteCache[keyFp]
        var decodedAudio: Pair<ByteArray, Int>? = null

        suspend fun tryGenTts(ttsModel: String): Pair<ByteArray, Int>? {
            val genTtsPayload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", textToSpeak)))
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("responseModalities", JSONArray().put("AUDIO"))
                        put(
                            "speechConfig",
                            JSONObject().put(
                                "voiceConfig",
                                JSONObject().put(
                                    "prebuiltVoiceConfig",
                                    JSONObject().put("voiceName", voiceName)
                                )
                            )
                        )
                    }
                )
            }.toString()

            val genRes = GeminiRegionCloakEngine.executeGeminiPost(
                context = context,
                v1betaPath = "/v1beta/models/$ttsModel:generateContent",
                apiKey = apiKey,
                jsonPayload = genTtsPayload
            )
            if (genRes.isSuccess && genRes.getOrThrow().isSuccessful) {
                val root = JSONObject(genRes.getOrThrow().body)
                val b64 = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optJSONObject("inlineData")
                    ?.optString("data", "")
                    .orEmpty()
                if (b64.isNotBlank()) {
                    val raw = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                    if (raw != null && raw.size > 128) {
                        ttsRouteCache[keyFp] = "gen:$ttsModel"
                        DexDiagLog.record("TTS", "OK generateContent/$ttsModel (${raw.size}B)")
                        return unwrapWavOrRawPcm(raw, defaultRate = 24000)
                    }
                }
            }
            return null
        }

        suspend fun tryInteractionTts(ttsModel: String): Pair<ByteArray, Int>? {
            val interactionPayload = JSONObject().apply {
                put("model", ttsModel)
                put(
                    "input",
                    JSONArray().put(
                        JSONObject()
                            .put("type", "user_input")
                            .put(
                                "content",
                                JSONArray().put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put("text", textToSpeak)
                                        .put(
                                            "annotations",
                                            JSONArray().put(
                                                JSONObject()
                                                    .put("type", "speech_metadata")
                                                    .put("style", "warm, witty, natural conversational pace")
                                            )
                                        )
                                )
                            )
                    )
                )
                put("response_format", JSONObject().put("type", "audio"))
                put(
                    "generation_config",
                    JSONObject().put(
                        "speech_config",
                        JSONArray().put(JSONObject().put("voice", voiceName))
                    )
                )
            }.toString()

            val interRes = GeminiRegionCloakEngine.executeGeminiPost(
                context = context,
                v1betaPath = "/v1beta/interactions",
                apiKey = apiKey,
                jsonPayload = interactionPayload
            )
            if (interRes.isSuccess && interRes.getOrThrow().isSuccessful) {
                val b64 = extractInteractionAudioBase64(interRes.getOrThrow().body)
                if (!b64.isNullOrBlank()) {
                    val raw = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                    if (raw != null && raw.size > 128) {
                        ttsRouteCache[keyFp] = "inter:$ttsModel"
                        DexDiagLog.record("TTS", "OK interactions/$ttsModel (${raw.size}B)")
                        return unwrapWavOrRawPcm(raw, defaultRate = 24000)
                    }
                }
            }
            return null
        }

        if (cachedTtsRoute != "NO_GEMINI_TTS") {
            val routeOrder = LinkedHashSet<String>().apply {
                if (!cachedTtsRoute.isNullOrBlank()) add(cachedTtsRoute)
                add("gen:gemini-3.8-flash-tts")
                add("inter:gemini-3.8-flash-lite-tts")
                add("inter:gemini-3.8-flash-tts")
            }

            for (route in routeOrder) {
                val kind = route.substringBefore(":")
                val ttsModel = route.substringAfter(":")
                decodedAudio = if (kind == "gen") tryGenTts(ttsModel) else tryInteractionTts(ttsModel)
                if (decodedAudio != null) break
            }

            if (decodedAudio == null) {
                ttsRouteCache[keyFp] = "NO_GEMINI_TTS"
                DexDiagLog.record("TTS", "Gemini TTS unavailable for this key -> switching to Google Speech Engine")
            }
        }

        if (decodedAudio != null && decodedAudio.first.isNotEmpty()) {
            playRawPcmBlocking(
                pcmData = decodedAudio.first,
                sampleRate = decodedAudio.second,
                onPlaybackStartingMain = onPlaybackStartingMain
            )
        } else {
            playBackupSystemTtsBlocking(
                text = textToSpeak,
                onPlaybackStartingMain = onPlaybackStartingMain
            )
        }
    }

    private fun extractInteractionAudioBase64(bodyJson: String): String? {
        return runCatching {
            val trimmed = bodyJson.trim()
            val root = if (trimmed.startsWith("[")) JSONArray(trimmed).optJSONObject(0) else JSONObject(trimmed)
            if (root == null) return null
            val outAudio = root.optJSONObject("output_audio")?.optString("data", "")
            if (!outAudio.isNullOrBlank()) return outAudio
            val steps = root.optJSONArray("steps") ?: return null
            for (s in 0 until steps.length()) {
                val content = steps.optJSONObject(s)?.optJSONArray("content") ?: continue
                for (c in 0 until content.length()) {
                    val item = content.optJSONObject(c) ?: continue
                    val d = item.optString("data", "")
                    if (d.isNotBlank()) return d
                }
            }
            null
        }.getOrNull()
    }

    private fun unwrapWavOrRawPcm(bytes: ByteArray, defaultRate: Int = 24000): Pair<ByteArray, Int> {
        if (bytes.size > 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            val rate = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                .takeIf { it in 8000..48000 } ?: defaultRate
            // Locate "data" chunk
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val isData = bytes[pos] == 'd'.code.toByte() &&
                    bytes[pos + 1] == 'a'.code.toByte() &&
                    bytes[pos + 2] == 't'.code.toByte() &&
                    bytes[pos + 3] == 'a'.code.toByte()
                val chunkLen = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (isData) {
                    val dataStart = pos + 8
                    val safeEnd = (dataStart + chunkLen).coerceIn(dataStart, bytes.size)
                    return bytes.copyOfRange(dataStart, safeEnd) to rate
                }
                if (chunkLen <= 0) break
                pos += 8 + chunkLen
            }
            return bytes.copyOfRange(44, bytes.size) to rate
        }
        return bytes to defaultRate
    }

    private suspend fun playRawPcmBlocking(
        pcmData: ByteArray,
        sampleRate: Int = 24000,
        onPlaybackStartingMain: () -> Unit = {}
    ) {
        val channelConfig = AudioFormat.CHANNEL_OUT_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelConfig, audioFormat).coerceAtLeast(4096)

        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(audioFormat)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelConfig)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            withContext(Dispatchers.Main.immediate) {
                onPlaybackStartingMain()
                state.value = LiveState.SPEAKING
            }

            var offset = 0
            val step = ((sampleRate / 10).coerceAtLeast(1600)) and 0x7FFFFFFE // 50ms even-byte PCM16 chunks
            while (offset < pcmData.size && currentCoroutineContext().isActive && isCloakedSessionActive) {
                val len = minOf(step, pcmData.size - offset)
                val chunk = pcmData.copyOfRange(offset, offset + len)
                val rms = calculateRms(chunk, len)
                val amp = (rms / 2800f).coerceIn(0.08f, 1f)
                withContext(Dispatchers.Main.immediate) {
                    if (state.value == LiveState.SPEAKING) {
                        audioAmplitude.floatValue = amp
                    }
                }
                track.write(chunk, 0, len)
                offset += len
            }
        } finally {
            runCatching {
                track?.stop()
                track?.release()
            }
            withContext(Dispatchers.Main.immediate) {
                audioAmplitude.floatValue = 0f
            }
        }
    }

    private suspend fun playBackupSystemTtsBlocking(
        text: String,
        onPlaybackStartingMain: () -> Unit = {}
    ) {
        val doneSignal = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main.immediate) {
            onPlaybackStartingMain()
            state.value = LiveState.SPEAKING
            if (backupTts == null) {
                // On Samsung One UI (e.g. SM-A805F), default `com.samsung.SMT` lacks Persian (`fa-IR`),
                // whereas `com.google.android.tts` (Google Speech Services) supports Persian!
                val hasGoogleTts = runCatching {
                    context.packageManager.getPackageInfo("com.google.android.tts", 0) != null
                }.getOrDefault(false)
                backupTts = if (hasGoogleTts) {
                    TextToSpeech(context, { status ->
                        backupTtsReady = (status == TextToSpeech.SUCCESS)
                    }, "com.google.android.tts")
                } else {
                    TextToSpeech(context) { status ->
                        backupTtsReady = (status == TextToSpeech.SUCCESS)
                    }
                }
            }
        }
        var waited = 0
        while (!backupTtsReady && waited < 20) {
            delay(80)
            waited++
        }
        if (!backupTtsReady) {
            DexDiagLog.record("TTS", "Local TTS not ready")
            delay(1200)
            return
        }
        val uttId = UUID.randomUUID().toString()
        var spokeOk = false
        withContext(Dispatchers.Main.immediate) {
            val hasPersian = text.any { it.code in 0x0600..0x06FF }
            val langCode = if (hasPersian) {
                val faRes = backupTts?.setLanguage(Locale.forLanguageTag("fa-IR")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (faRes >= TextToSpeech.LANG_AVAILABLE) {
                    "fa-IR"
                } else {
                    val urRes = backupTts?.setLanguage(Locale.forLanguageTag("ur-PK")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    if (urRes >= TextToSpeech.LANG_AVAILABLE) "ur-PK" else "UNSUPPORTED_FA"
                }
            } else {
                // v13.8: interpreter replies may be Russian, Chinese, Hindi, Turkish… pick a matching device voice.
                val guess = guessNonPersianLocaleTag(text, interpreterTarget)
                val r = backupTts?.setLanguage(Locale.forLanguageTag(guess)) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (r >= TextToSpeech.LANG_AVAILABLE) guess else {
                    backupTts?.language = Locale.US
                    "en-US"
                }
            }
            DexDiagLog.record("TTS", "Device TTS engine=${backupTts?.defaultEngine} lang=$langCode")
            if (langCode != "UNSUPPORTED_FA") {
                backupTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { doneSignal.complete(Unit) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { doneSignal.complete(Unit) }
                })
                val res = backupTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, uttId)
                spokeOk = (res == TextToSpeech.SUCCESS)
            }
        }
        if (!spokeOk) {
            com.purrsi.audio.PurrsiSoundEngine.play(context, com.purrsi.audio.PurrsiSoundEngine.Cue.HEY)
            delay(1200)
            withContext(Dispatchers.Main.immediate) { audioAmplitude.floatValue = 0f }
            return
        }
        var t = 0f
        while (!doneSignal.isCompleted && currentCoroutineContext().isActive && isCloakedSessionActive) {
            withContext(Dispatchers.Main.immediate) {
                audioAmplitude.floatValue = (0.32f + 0.45f * abs(sin(t))).coerceIn(0f, 1f)
            }
            t += 0.55f
            withTimeoutOrNull(60) { doneSignal.await() }
        }
        withContext(Dispatchers.Main.immediate) {
            audioAmplitude.floatValue = 0f
        }
    }

    private fun wrapPcm16MonoAsWav(pcmData: ByteArray, sampleRate: Int): ByteArray {
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + pcmData.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // AudioFormat = 1 (PCM)
            putShort(1) // NumChannels = 1
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // BlockAlign
            putShort(16) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmData.size)
        }.array()
        return header + pcmData
    }

    private fun sendSetupMessage(ws: WebSocket, modelName: String, includeToolsRequested: Boolean) {
        try {
            val interp = interpreterTarget
            val includeTools = includeToolsRequested && interp == null
            val isFaUi = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
            val systemPrompt = if (interp != null) {
                // v13.13: two-way interpreter over Gemini Live (streaming audio → ~1 s instead of 4–6 s)
                com.purrsi.feature.today.DexTranslatorLangs.interpreterPrompt(
                    home = com.purrsi.feature.today.DexTranslatorLangs.byCode(if (isFaUi) "fa" else "en"),
                    other = com.purrsi.feature.today.DexTranslatorLangs.byCode(interp)
                ) + "\nNever answer questions yourself, never add comments — only speak the translation. Stay silent when there are no words."
            } else buildString {
                append(PurrsiPreferences.getSystemPrompt(context))
                append("\n")
                append(PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(context))
                if (includeTools) {
                    append("\nWhenever the user asks to open an app, play/search YouTube, search Google, toggle flashlight, set an alarm/timer, start a focus timer, remember a fact, control music, adjust volume, point on screen, or do a 3D animation, call the matching tool immediately and confirm in 1 punchy sentence.")
                    append("\nFor questions about current or recent facts (news, prices, scores, events after your training) call ${DexWebSearch.TOOL_NAME} first, then answer briefly from its results. search_web only opens Google on the phone when the user asks for that.")
                }
            }
            val voiceName = PurrsiPreferences.getVoiceOption(context).voiceName
            val setupInner = JSONObject().apply {
                put("model", modelName)
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().apply {
                                put("voiceName", voiceName)
                            })
                        })
                    })
                })
                // Live captions for both sides of the conversation, surfaced in the island status line.
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                })
                if (includeTools) {
                    put("tools", PurrsiActionExecutor.buildLiveToolDeclarations().also { tools ->
                        // v14.3.3: voice web search (Tavily) — same key / keyless mode as chat
                        tools.optJSONObject(0)?.optJSONArray("functionDeclarations")?.put(DexWebSearch.toolDeclaration())
                    })
                }
            }
            ws.send(JSONObject().put("setup", setupInner).toString())
        } catch (e: Exception) {
            Log.e("GeminiLiveClient", "Failed to send setup", e)
        }
    }

    private fun handleServerMessage(
        ws: WebSocket,
        jsonStr: String,
        apiKey: String,
        modelIndex: Int,
        includeTools: Boolean
    ) {
        try {
            val root = JSONObject(jsonStr)

            if (root.has("error")) {
                val errObj = root.optJSONObject("error")
                val errMsg = errObj?.optString("message") ?: root.optString("error")
                val isKey = errMsg.contains("API key", ignoreCase = true)

                if (!isKey) {
                    startUsCloakedGeminiNativeAudioSession(apiKey)
                    return
                }

                scope.launch(Dispatchers.Main.immediate) {
                    errorMessage.value = "Invalid API key — check Settings."
                    disconnect(keepErrorState = true)
                    state.value = LiveState.ERROR
                }
                return
            }

            if (root.has("setupComplete")) {
                handshakeSucceeded = true
                setupTimeoutJob?.cancel()
                setupTimeoutJob = null
                scope.launch(Dispatchers.Main.immediate) {
                    state.value = LiveState.LISTENING
                }
                startAudioPlayback()
                startAudioRecording()
                return
            }

            val toolCall = root.optJSONObject("toolCall")
            if (toolCall != null) {
                val calls = toolCall.optJSONArray("functionCalls")
                if (calls != null && calls.length() > 0) {
                    val responsesArray = JSONArray()
                    for (i in 0 until calls.length()) {
                        val call = calls.optJSONObject(i) ?: continue
                        val callId = call.optString("id", "")
                        val funcName = call.optString("name", "")
                        val args = call.optJSONObject("args")

                        if (funcName == DexWebSearch.TOOL_NAME) {
                            // v14.3.3: answered asynchronously with real snippets (own toolResponse)
                            val q = args?.optString("query").orEmpty()
                            val fa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA || q.any { it.code in 0x0600..0x06FF }
                            scope.launch(Dispatchers.Main.immediate) { lastActionStatus.value = if (fa) "در حال جستجو در وب…" else "Searching the web…" }
                            scope.launch(Dispatchers.IO) {
                                val r = runCatching { DexWebSearch.search(context, q, 4, 8_000) }
                                    .onFailure { DexDiagLog.fail("LIVE", "web tool", it) }.getOrNull()
                                DexDiagLog.record("LIVE", "web tool: " + (r?.let { "${it.hits.size} hits ${it.ms}ms" + (it.error?.let { e -> " err=$e" } ?: "") } ?: "paused"))
                                val resp = JSONObject().apply {
                                    if (callId.isNotBlank()) put("id", callId)
                                    put("name", funcName)
                                    put("response", DexWebSearch.toolResponse(r, fa))
                                }
                                runCatching { ws.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", JSONArray().put(resp))).toString()) }
                                    .onFailure { DexDiagLog.fail("LIVE", "web tool send", it) }
                                launch(Dispatchers.Main.immediate) { lastActionStatus.value = DexWebSearch.statusLine(r, fa) }
                            }
                            continue
                        }

                        scope.launch(Dispatchers.Main.immediate) {
                            val status = PurrsiActionExecutor.executeLiveFunctionCall(
                                context = context,
                                funcName = funcName,
                                args = args,
                                onSpecialEffect = onSpecialEffect
                            )
                            lastActionStatus.value = status
                        }

                        responsesArray.put(JSONObject().apply {
                            if (callId.isNotBlank()) put("id", callId)
                            put("name", funcName)
                            put("response", JSONObject().put("result", "ok"))
                        })
                    }
                    if (responsesArray.length() > 0) {
                        ws.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", responsesArray)).toString())
                    }
                }
                return
            }

            val serverContent = root.optJSONObject("serverContent") ?: return

            serverContent.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { piece ->
                synchronized(liveInputTranscript) {
                    liveInputTranscript.append(piece)
                    val line = liveInputTranscript.toString().replace(Regex("\\s+"), " ").trim().takeLast(120)
                    val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
                    scope.launch(Dispatchers.Main.immediate) {
                        lastActionStatus.value = (if (isFa) "تو: " else "You: ") + line
                    }
                }
            }

            serverContent.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { piece ->
                synchronized(liveTranscript) {
                    liveTranscript.append(piece)
                    val line = liveTranscript.toString().replace(Regex("\\s+"), " ").trim().takeLast(145)
                    scope.launch(Dispatchers.Main.immediate) { lastActionStatus.value = line }
                }
            }

            if (serverContent.optBoolean("interrupted", false)) {
                audioPlayQueue.clear()
                isPlayingAudio = false
                lastPlaybackFinishedTime = System.currentTimeMillis()
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.play()
                scope.launch(Dispatchers.Main.immediate) {
                    state.value = LiveState.LISTENING
                }
                return
            }

            val modelTurn = serverContent.optJSONObject("modelTurn")
            if (modelTurn != null) {
                val parts = modelTurn.optJSONArray("parts")
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        val inlineData = part.optJSONObject("inlineData") ?: continue
                        val mimeType = inlineData.optString("mimeType", "")
                        if (mimeType.startsWith("audio/pcm")) {
                            val base64Data = inlineData.optString("data", "")
                            if (base64Data.isNotBlank()) {
                                val pcmBytes = Base64.decode(base64Data, Base64.DEFAULT)
                                audioPlayQueue.offer(pcmBytes)
                                scope.launch(Dispatchers.Main.immediate) {
                                    if (state.value != LiveState.SPEAKING) {
                                        state.value = LiveState.SPEAKING
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (serverContent.optBoolean("turnComplete", false)) {
                synchronized(liveTranscript) { liveTranscript.setLength(0) }
                synchronized(liveInputTranscript) { liveInputTranscript.setLength(0) }
                scope.launch {
                    while (!audioPlayQueue.isEmpty()) {
                        delay(60)
                    }
                    delay(300)
                    isPlayingAudio = false
                    lastPlaybackFinishedTime = System.currentTimeMillis()
                    withContext(Dispatchers.Main.immediate) {
                        if (state.value == LiveState.SPEAKING) {
                            state.value = LiveState.LISTENING
                            audioAmplitude.floatValue = 0f
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("GeminiLiveClient", "Error parsing server message", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioRecording() {
        if (isRecording) return
        isRecording = true

        recordJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            val bufferSize = (minBufferSize * 2).coerceAtLeast(2048)

            // H2 fix: this coroutine is the SOLE owner of its native AudioRecord + effects. They are released
            // only in this `finally`, on this thread, after read() has returned — never concurrently from
            // cleanupWebSocketOnly() on the main thread (that race could SIGSEGV inside native read()).
            var rec: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            try {
                rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    bufferSize
                )
                audioRecord = rec

                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    isRecording = false
                    return@launch
                }

                val sessionId = rec.audioSessionId
                if (sessionId != 0) {
                    if (AcousticEchoCanceler.isAvailable()) {
                        runCatching {
                            aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                        }
                    }
                    if (NoiseSuppressor.isAvailable()) {
                        runCatching {
                            ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                        }
                    }
                }

                rec.startRecording()
                val buffer = ByteArray(1600)

                while (isActive && isRecording) {
                    val read = rec.read(buffer, 0, buffer.size)
                    if (read < 0) {
                        delay(100)
                        continue
                    }
                    if (read > 0) {
                        val isModelSpeaking = isPlayingAudio || state.value == LiveState.SPEAKING
                        val timeSincePlayback = System.currentTimeMillis() - lastPlaybackFinishedTime
                        if (isModelSpeaking || timeSincePlayback < 400) {
                            continue
                        }

                        val rms = calculateRms(buffer, read)
                        val normAmp = (rms / 2200f).coerceIn(0f, 1f)

                        withContext(Dispatchers.Main.immediate) {
                            if (state.value == LiveState.LISTENING) {
                                audioAmplitude.floatValue = normAmp
                            }
                        }

                        val base64Chunk = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                        val realtimeInput = JSONObject().apply {
                            put("realtimeInput", JSONObject().apply {
                                put("audio", JSONObject().apply {
                                    put("mimeType", "audio/pcm;rate=16000")
                                    put("data", base64Chunk)
                                })
                            })
                        }
                        webSocket?.send(realtimeInput.toString())
                        // v14.3.5: live camera → ~1 frame per second on the same stream
                        DexLiveVision.nextStreamFrame()?.let { frame ->
                            webSocket?.send(JSONObject().put("realtimeInput", JSONObject().put("video",
                                JSONObject().put("mimeType", "image/jpeg").put("data", frame))).toString())
                        }
                    }
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    Log.e("GeminiLiveClient", "Audio recording error", e)
                }
            } finally {
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { rec?.stop() }
                runCatching { rec?.release() }
                // Only clear shared state if a newer session hasn't already replaced us
                if (audioRecord === rec) {
                    audioRecord = null
                    isRecording = false
                }
            }
        }
    }

    private fun startAudioPlayback() {
        playJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 24000
            val channelConfig = AudioFormat.CHANNEL_OUT_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioTrack.getMinBufferSize(sampleRate, channelConfig, audioFormat)

            // H2 fix: sole owner of its AudioTrack — released only here, never concurrently with write().
            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(audioFormat)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelConfig)
                            .build()
                    )
                    .setBufferSizeInBytes((minBufferSize * 2).coerceAtLeast(4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                audioTrack = track

                track.play()

                while (isActive) {
                    val chunk = audioPlayQueue.poll(150, TimeUnit.MILLISECONDS)
                    if (chunk != null) {
                        isPlayingAudio = true
                        val rms = calculateRms(chunk, chunk.size)
                        val normAmp = (rms / 2800f).coerceIn(0f, 1f)

                        withContext(Dispatchers.Main.immediate) {
                            if (state.value == LiveState.SPEAKING) {
                                audioAmplitude.floatValue = normAmp
                            }
                        }

                        track.write(chunk, 0, chunk.size)
                    } else {
                        if (isPlayingAudio) {
                            isPlayingAudio = false
                            lastPlaybackFinishedTime = System.currentTimeMillis()
                        }
                        withContext(Dispatchers.Main.immediate) {
                            if (state.value == LiveState.SPEAKING && audioPlayQueue.isEmpty()) {
                                state.value = LiveState.LISTENING
                                audioAmplitude.floatValue = 0f
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    Log.e("GeminiLiveClient", "Audio playback error", e)
                }
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                if (audioTrack === track) {
                    audioTrack = null
                    isPlayingAudio = false
                    lastPlaybackFinishedTime = System.currentTimeMillis()
                }
            }
        }
    }

    private fun cleanupWebSocketOnly() {
        isRecording = false
        isPlayingAudio = false
        lastPlaybackFinishedTime = 0L
        recordJob?.cancel()
        recordJob = null
        playJob?.cancel()
        playJob = null
        setupTimeoutJob?.cancel()
        setupTimeoutJob = null
        audioPlayQueue.clear()
        // H2 fix: do NOT stop()/release() AudioRecord/AudioTrack here. Cancelling the jobs above makes each
        // coroutine exit its loop after the in-flight read()/write() returns (≤50 ms) and release its own
        // native objects in `finally`. We only drop our shared references.
        audioRecord = null
        audioTrack = null
        // Effects created by the cloaked-voice loop are shared fields; that loop is cancelled before this runs.
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        wsGeneration++
        val oldSocket = webSocket
        webSocket = null
        runCatching { oldSocket?.close(1000, "Switch/Disconnect") }
    }

    fun disconnect(keepErrorState: Boolean = false, reason: String = "internal") {
        if (isCloakedSessionActive || webSocket != null || state.value != LiveState.IDLE) {
            DexDiagLog.record("LIVE", "disconnect reason=$reason keepErr=$keepErrorState state=${state.value}")
        }
        releaseExclusiveMicrophone(this)
        isCloakedSessionActive = false
        forceSubmitUtterance = false
        interpreterTarget = null
        cloakedVoiceLoopJob?.cancel()
        cloakedVoiceLoopJob = null
        cleanupWebSocketOnly()
        com.purrsi.feature.offline.DexOfflineStt.release() // v13.14: free the offline speech model's RAM

        scope.launch(Dispatchers.Main.immediate) {
            runCatching { backupTts?.stop() }
            isSpeechDetected.value = false
            if (interpreterTarget == null) interpreterLang.value = null
            if (!keepErrorState) {
                state.value = LiveState.IDLE
                lastActionStatus.value = null
            }
            audioAmplitude.floatValue = 0f
        }
    }

    /** Terminal release (service/activity destroyed). After this the client must not be reused. */
    fun releaseAll() {
        disconnect(reason = "releaseAll (owner destroyed)")
        // M5 fix: shut TTS down synchronously and cancel the scope so no coroutine outlives the owner.
        runCatching { backupTts?.stop() }
        runCatching { backupTts?.shutdown() }
        backupTts = null
        backupTtsReady = false
        scope.cancel()
    }

    private fun guessNonPersianLocaleTag(text: String, target: String?): String = when {
        text.any { it.code in 0x0400..0x04FF } -> if (target == "uz") "uz" else "ru"
        text.any { it.code in 0x4E00..0x9FFF } -> "zh-CN"
        text.any { it.code in 0x0900..0x097F } -> "hi-IN"
        target in setOf("de", "fr", "es", "tr", "uz") -> target!!
        else -> "en-US"
    }

    private fun calculateRms(buffer: ByteArray, length: Int): Float {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i < length - 1) {
            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort().toInt()
            sum += (sample * sample).toDouble()
            count++
            i += 2
        }
        return if (count > 0) sqrt(sum / count).toFloat() else 0f
    }
}
