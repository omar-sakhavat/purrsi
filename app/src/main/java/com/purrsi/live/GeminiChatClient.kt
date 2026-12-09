package com.purrsi.live

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.purrsi.actions.ActionParseResult
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class WebSource(
    val title: String,
    val url: String,
    val domain: String
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val isError: Boolean = false,
    val actionBadge: String? = null,
    val routeBadge: String? = null,
    val hasImageAttachment: Boolean = false,
    val sources: List<WebSource> = emptyList()
)

private data class GeminiRawReply(
    val text: String,
    val routeLabel: String,
    val sources: List<WebSource> = emptyList()
)

class GeminiChatClient(
    private val context: Context,
    var onSpecialEffect: ((String) -> Unit)? = null
) {

    val messages = mutableStateListOf<ChatMessage>()
    val isLoading = mutableStateOf(false)
    val latestBubbleText = mutableStateOf<String?>(null)
    /** v14.3.4: the reply while it is still arriving (streaming); null when nothing is streaming. */
    val streamingText = mutableStateOf<String?>(null)
    val activeRouteLabel = mutableStateOf("Gemini")

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var activeJob: Job? = null
    private var isWritingPrefsSelf = false

    private val httpClient get() = DexNetwork.clientForContext(context, isWebSocket = false)

    private val historySyncListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PurrsiPreferences.KEY_CHAT_HISTORY_JSON && !isWritingPrefsSelf) {
            scope.launch(Dispatchers.Main.immediate) {
                reloadHistoryFromPrefs()
            }
        }
    }

    /** Terminal release (owner destroyed): unregisters the prefs listener and cancels in-flight requests. */
    fun release() {
        runCatching {
            PurrsiPreferences.getPrefs(context).unregisterOnSharedPreferenceChangeListener(historySyncListener)
        }
        activeJob?.cancel()
        activeJob = null
        scope.cancel()
    }

    init {
        reloadHistoryFromPrefs()
        runCatching {
            PurrsiPreferences.getPrefs(context).registerOnSharedPreferenceChangeListener(historySyncListener)
        }
    }

    private fun reloadHistoryFromPrefs() {
        val raw = PurrsiPreferences.getSavedChatHistoryJson(context)
        if (raw.isBlank()) {
            messages.clear()
            return
        }
        try {
            val arr = JSONArray(raw)
            val parsedList = ArrayList<ChatMessage>(arr.length())
            var historyWasSanitized = false
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val isUser = o.optBoolean("isUser", false)
                val savedText = o.optString("text", "")
                val visibleText = if (isUser) savedText else DexChatText.withoutPictographs(savedText)
                if (visibleText != savedText) historyWasSanitized = true
                val srcArr = o.optJSONArray("sources")
                val srcList = ArrayList<WebSource>()
                if (srcArr != null) {
                    for (s in 0 until srcArr.length()) {
                        val so = srcArr.optJSONObject(s) ?: continue
                        val u = so.optString("url", "")
                        if (u.isNotBlank()) {
                            srcList.add(
                                WebSource(
                                    title = so.optString("title", "Source"),
                                    url = u,
                                    domain = so.optString("domain", "")
                                )
                            )
                        }
                    }
                }
                parsedList.add(
                    ChatMessage(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        isUser = isUser,
                        text = visibleText,
                        isError = false,
                        actionBadge = o.optString("actionBadge", "").takeIf { it.isNotBlank() },
                        routeBadge = o.optString("routeBadge", "").takeIf { it.isNotBlank() },
                        hasImageAttachment = o.optBoolean("hasImage", false),
                        sources = srcList
                    )
                )
            }
            if (parsedList != messages.toList()) {
                messages.clear()
                messages.addAll(parsedList)
                if (historyWasSanitized) persistHistory()
            }
        } catch (e: Exception) {
            // v13.8: never swallow silently — corrupted chat history is now visible in /dex diag logs
            com.purrsi.diag.DexDiagLog.record("CHAT", "history restore failed: ${e.javaClass.simpleName} ${e.message?.take(80)}")
        }
    }

    private fun persistHistory() {
        try {
            val arr = JSONArray()
            messages.filter { !it.isError }.takeLast(28).forEach { m ->
                arr.put(JSONObject().apply {
                    put("id", m.id)
                    put("isUser", m.isUser)
                    put("text", m.text)
                    if (!m.actionBadge.isNullOrBlank()) put("actionBadge", m.actionBadge)
                    if (!m.routeBadge.isNullOrBlank()) put("routeBadge", m.routeBadge)
                    if (m.hasImageAttachment) put("hasImage", true)
                    if (m.sources.isNotEmpty()) {
                        val sArr = JSONArray()
                        m.sources.take(4).forEach { ws ->
                            sArr.put(
                                JSONObject()
                                    .put("title", ws.title)
                                    .put("url", ws.url)
                                    .put("domain", ws.domain)
                            )
                        }
                        put("sources", sArr)
                    }
                })
            }
            isWritingPrefsSelf = true
            PurrsiPreferences.setSavedChatHistoryJson(context, arr.toString())
            isWritingPrefsSelf = false
        } catch (_: Exception) {
            isWritingPrefsSelf = false
        }
    }

    fun sendMessage(
        rawText: String,
        apiKey: String,
        imageBase64Jpeg: String? = null
    ) {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val effectiveText = rawText.trim().ifBlank {
            if (!imageBase64Jpeg.isNullOrBlank()) {
                if (isFa) "این تصویر یا اسکرین‌شات را دقیق بررسی و به فارسی روان توضیح بده."
                else "Analyze and explain this image/screenshot."
            } else {
                ""
            }
        }
        if (effectiveText.isBlank() || isLoading.value) return

        messages.add(
            ChatMessage(
                isUser = true,
                text = effectiveText,
                hasImageAttachment = !imageBase64Jpeg.isNullOrBlank()
            )
        )
        persistHistory()
        isLoading.value = true
        latestBubbleText.value = DexStrings.cookingReply(isFa)

        val historySnapshot = messages.filter { !it.isError }.takeLast(14)

        activeJob?.cancel()
        activeJob = scope.launch {
            try {
                var lastShown = 0L
                val (parsed, routeUsed, webSources) = generateSmartReplyInternal(
                    userText = effectiveText,
                    history = historySnapshot,
                    primaryKey = apiKey,
                    imageBase64Jpeg = imageBase64Jpeg,
                    onDelta = { acc ->
                        // v14.3.4: show the words as they arrive (≈ every 70 ms), action tags hidden
                        val now = System.currentTimeMillis()
                        if (now - lastShown >= 70L) {
                            lastShown = now
                            DexChatText.withoutPictographs(DexSseAccumulator.preview(acc))
                                .takeIf { it.isNotBlank() }?.let { streamingText.value = it }
                        }
                    }
                )
                val replyText = DexChatText.withoutPictographs(parsed.cleanReply)
                val actionBadge = parsed.executedBadge?.let { DexChatText.withoutPictographs(it) }

                // v14.3.4: local / quick / offline answers count too («ساعت چنده» → «اینو برای علی بفرست»);
                // Purrsi's own share-action replies are never what the user means by "this".
                if (replyText.trimStart().let { r ->
                    !r.startsWith("ارسال:") && !r.startsWith("Share:") &&
                        !r.startsWith("صفحه:") && !r.startsWith("Screen:") &&
                        !r.startsWith("یادداشت:") && !r.startsWith("Note:")
                }) {
                    com.purrsi.feature.control.DexMedia.rememberReply(replyText)
                }
                withContext(Dispatchers.Main.immediate) {
                    streamingText.value = null
                    isLoading.value = false
                    activeRouteLabel.value = routeUsed
                    messages.add(
                        ChatMessage(
                            isUser = false,
                            text = replyText,
                            actionBadge = actionBadge,
                            routeBadge = routeUsed,
                            sources = webSources
                        )
                    )
                    persistHistory()
                    latestBubbleText.value = buildString {
                        if (!actionBadge.isNullOrBlank()) {
                            append(actionBadge)
                            append(" • ")
                        }
                        append(replyText)
                    }.take(165)
                }
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main.immediate) {
                    streamingText.value = null
                    isLoading.value = false
                }
            } catch (e: Exception) {
                Log.e("GeminiChatClient", "Chat error", e)
                withContext(Dispatchers.Main.immediate) {
                    streamingText.value = null
                    isLoading.value = false
                    val msg = DexChatText.withoutPictographs(e.message ?: if (isFa) {
                        "خطا در ارتباط؛ کلید جمنای خود را در تنظیمات بررسی کنید."
                    } else {
                        "Connection error — check your Gemini API key in Settings."
                    })
                    messages.add(ChatMessage(isUser = false, text = msg, isError = true))
                    latestBubbleText.value = msg
                }
            }
        }
    }

    suspend fun generateVoiceFallbackReply(spokenText: String): ActionParseResult {
        val primaryKey = PurrsiPreferences.getApiKey(context)
        val singleTurn = listOf(ChatMessage(isUser = true, text = spokenText))
        return try {
            val (parsed, route, _) = withContext(Dispatchers.IO) {
                generateSmartReplyInternal(spokenText, singleTurn, primaryKey, null)
            }
            withContext(Dispatchers.Main.immediate) {
                activeRouteLabel.value = route
            }
            parsed
        } catch (e: Exception) {
            PurrsiActionExecutor.tryOfflineSmartOperator(context, spokenText, onSpecialEffect)
                ?: ActionParseResult(cleanReply = e.message ?: "Check API key in Settings.")
        }
    }

    private suspend fun generateSmartReplyInternal(
        userText: String,
        history: List<ChatMessage>,
        primaryKey: String,
        imageBase64Jpeg: String?,
        onDelta: ((String) -> Unit)? = null
    ): Triple<ActionParseResult, String, List<WebSource>> {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val allowPhoneControl = PurrsiPreferences.isPhoneControlEnabled(context)

        // 0) Instant Bixby/Siri Custom Routine Macro Match (zero network latency!)
        if (allowPhoneControl && imageBase64Jpeg.isNullOrBlank()) {
            val customMacro = PurrsiPreferences.findMatchingCustomRoutine(context, userText)
            if (customMacro != null) {
                val res = withContext(Dispatchers.Main.immediate) {
                    PurrsiActionExecutor.executeCustomRoutine(context, customMacro, onSpecialEffect)
                }
                return Triple(res, if (isFa) "روتین سریع" else "Quick Routine", emptyList())
            }
        }

        // 0.5) v13.14 — offline / local-first: no internet → answer on the phone right away (no timeouts);
        //      simple commands (timer, time, prayer, torch…) are answered on the phone even online: instant + no quota.
        if (imageBase64Jpeg.isNullOrBlank()) {
            // v14.3.0: text translation with the on-phone translator when its language packs are downloaded
            val online0 = com.purrsi.net.DexConnectivity.isOnline(context)
            com.purrsi.feature.offline.DexLocalBrain.translateLocal(context, userText, online0)?.let { tr ->
                return Triple(tr.result, if (isFa) "روی گوشی" else "On-device", emptyList())
            }
            if (!com.purrsi.net.DexConnectivity.isOnline(context)) {
                val off = withContext(Dispatchers.Main.immediate) {
                    com.purrsi.feature.offline.DexLocalBrain.offline(context, userText, onSpecialEffect, allowPhoneControl)
                }
                return Triple(off.result, if (isFa) "آفلاین" else "Offline", emptyList())
            }
            val quick = withContext(Dispatchers.Main.immediate) {
                com.purrsi.feature.offline.DexLocalBrain.quick(context, userText, onSpecialEffect, allowPhoneControl)
            }
            if (quick != null) return Triple(quick.result, if (isFa) "روی گوشی" else "On-device", emptyList())
        }

        val altKey = PurrsiPreferences.getNoVpnAltKey(context)
        val cleanKey = com.purrsi.data.DexKeyGuard.sanitize(primaryKey).ifBlank { PurrsiPreferences.getApiKey(context) }

        val baseSystemPrompt = buildString {
            append(PurrsiPreferences.getSystemPrompt(context))
            append("\n")
            append(PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(context))
            if (allowPhoneControl) {
                append("\n\n")
                append(PurrsiActionExecutor.CHAT_ACTION_PROMPT_SUFFIX)
            }
            // v13.15: only when the user asks for a smart notification summary does notification text go to the AI
            if (com.purrsi.feature.notifs.DexNotifDigest.wantsSmartSummary(userText)) runCatching {
                val fa = userText.any { it.code in 0x0600..0x06FF } || isFa
                append("\n\n").append(com.purrsi.feature.notifs.DexNotifDigest.aiInstruction(fa))
                append("\n").append(com.purrsi.feature.notifs.DexNotifDigest.aiContext(context, fa))
            }
        }

        // v14.3.1: fresh facts (news, prices, results, "latest…") from the user's own free Tavily key — only the question goes out
        var webSources: List<WebSource> = emptyList()
        var webBlock = ""
        if (imageBase64Jpeg.isNullOrBlank()) {
            DexWebSearch.augment(context, userText, isFa)?.takeIf { it.hits.isNotEmpty() }?.let { a ->
                webBlock = a.block
                webSources = a.hits.map { WebSource(it.title.ifBlank { it.domain }, it.url, it.domain) }
            }
        }
        val systemPrompt = baseSystemPrompt + webBlock

        suspend fun finalizeRaw(
            rawReply: String,
            routeName: String,
            sources: List<WebSource> = webSources
        ): Triple<ActionParseResult, String, List<WebSource>> {
            val parsed = if (allowPhoneControl) {
                withContext(Dispatchers.Main.immediate) {
                    PurrsiActionExecutor.parseAndExecuteFromChat(context, rawReply, onSpecialEffect)
                }
            } else {
                ActionParseResult(cleanReply = rawReply)
            }
            return Triple(parsed, routeName, sources)
        }

        // 1) Primary Google Gemini API Key -> US Edge Region Cloak + Live Search Grounding + Model Discovery
        var geminiKeyInvalid = false
        var lastGeminiErr: String? = null
        val wantGrounding = webSources.isEmpty() && PurrsiPreferences.isWebSearchGroundingEnabled(context) && imageBase64Jpeg.isNullOrBlank() &&
            !PurrsiPreferences.isGroundingBlockedForKey(context, cleanKey)

        if (cleanKey.isNotBlank() && !cleanKey.startsWith("gsk_") && !cleanKey.startsWith("sk-or-")) {
            val selectedModelId = PurrsiPreferences.getChatModel(context).modelId
            val initialModels = GeminiRegionCloakEngine.buildSmartModelChain(
                context = context,
                apiKey = cleanKey,
                preferredModelId = selectedModelId
            )

            var geminiRes = callCloakedGeminiGenerateContent(
                context = context,
                systemPrompt = systemPrompt,
                history = history,
                apiKey = cleanKey,
                modelsToTry = initialModels,
                imageBase64Jpeg = imageBase64Jpeg,
                enableWebGrounding = wantGrounding,
                isFa = isFa,
                hedge = true, // v14.3.4: a stuck model no longer costs minutes (Tail-at-Scale hedged request)
                onDelta = onDelta
            )

            if (geminiRes.isFailure) {
                val errReason = geminiRes.exceptionOrNull()?.message.orEmpty()
                if (errReason.startsWith("HTTP 404") || errReason.startsWith("HTTP 503") || errReason == "UNAVAILABLE") {
                    val discovered = GeminiRegionCloakEngine.discoverLiveModelsForKey(context, cleanKey)
                    val freshModels = discovered?.chatModels
                        ?.filterNot { it in initialModels }
                        .orEmpty()
                    if (freshModels.isNotEmpty()) {
                        geminiRes = callCloakedGeminiGenerateContent(
                            context = context,
                            systemPrompt = systemPrompt,
                            history = history,
                            apiKey = cleanKey,
                            modelsToTry = freshModels.take(6),
                            imageBase64Jpeg = imageBase64Jpeg,
                            enableWebGrounding = wantGrounding,
                            isFa = isFa
                        )
                    }
                }
            }

            if (geminiRes.isSuccess) {
                val rawOut = geminiRes.getOrThrow()
                return finalizeRaw(rawOut.text, rawOut.routeLabel + (if (webSources.isNotEmpty() && rawOut.sources.isEmpty()) " + Tavily" else ""), rawOut.sources.ifEmpty { webSources })
            } else {
                lastGeminiErr = geminiRes.exceptionOrNull()?.message
                geminiKeyInvalid = lastGeminiErr == "INVALID_KEY"
            }
        }

        // 2) Optional Groq / OpenRouter Key
        val openAiKey = when {
            cleanKey.startsWith("gsk_") || cleanKey.startsWith("sk-or-") -> cleanKey
            altKey.startsWith("gsk_") || altKey.startsWith("sk-or-") -> altKey
            else -> ""
        }
        if (openAiKey.startsWith("gsk_")) {
            callOpenAiCompatible(
                httpClient = httpClient,
                endpoint = "https://api.groq.com/openai/v1/chat/completions",
                bearerKey = openAiKey,
                model = "llama-3.3-70b-versatile",
                systemPrompt = systemPrompt,
                history = history
            ).onSuccess { return finalizeRaw(it, "GROQ") }
        } else if (openAiKey.startsWith("sk-or-")) {
            callOpenAiCompatible(
                httpClient = httpClient,
                endpoint = "https://openrouter.ai/api/v1/chat/completions",
                bearerKey = openAiKey,
                model = "deepseek/deepseek-chat-v3-0324:free",
                systemPrompt = systemPrompt,
                history = history
            ).onSuccess { return finalizeRaw(it, "OPENROUTER") }
        }

        // 2.5) v13.14 — free backup brain on the owner's Cloudflare relay (Workers AI, 10k free Neurons/day)
        if (imageBase64Jpeg.isNullOrBlank() && com.purrsi.feature.offline.DexCloudAi.isAvailable(context)) {
            val cfHistory = history.filter { !it.isError && it.text.isNotBlank() }.map { it.isUser to it.text }
                .ifEmpty { listOf(true to userText) }
            com.purrsi.feature.offline.DexCloudAi.chat(
                context,
                com.purrsi.feature.offline.DexCloudAi.compactSystemPrompt(context, allowPhoneControl, userText) + webBlock,
                cfHistory
            ).onSuccess { return finalizeRaw(it, "Cloudflare AI") }
        }

        // 3) Local Device Operator (v13.14: + on-phone answers for time, prayer, weather, rates…)
        if (!geminiKeyInvalid) {
            val localHandled = withContext(Dispatchers.Main.immediate) {
                com.purrsi.feature.offline.DexLocalBrain.offlineOrNull(context, userText, onSpecialEffect, allowPhoneControl)
            }
            if (localHandled != null) {
                return Triple(localHandled.result, if (isFa) "حالت آفلاین" else "Offline", emptyList())
            }
        }

        val helpfulMsg = when {
            geminiKeyInvalid -> if (isFa) {
                "کلید API معتبر نیست. کلید صحیح خود را در تنظیمات وارد کنید."
            } else {
                "Invalid API key. Check your Gemini key in Settings."
            }
            cleanKey.isBlank() && openAiKey.isBlank() -> if (isFa) {
                "ابتدا کلید API خود را در بخش تنظیمات وارد کنید."
            } else {
                "Add your Gemini API key in Settings first."
            }
            GeminiRegionCloakEngine.friendlyQuotaMessage(lastGeminiErr, isFa) != null ->
                GeminiRegionCloakEngine.friendlyQuotaMessage(lastGeminiErr, isFa).orEmpty()
            else -> if (isFa) {
                "ارتباط برقرار نشد (${DexBidi.ltr(lastGeminiErr ?: "ERR")}). اتصال اینترنت خود را بررسی کنید."
            } else {
                "Connection failed ($lastGeminiErr). Check your internet connection."
            }
        }
        throw IllegalStateException(helpfulMsg)
    }

    fun clearHistory() {
        activeJob?.cancel()
        activeJob = null
        isLoading.value = false
        messages.clear()
        latestBubbleText.value = null
        isWritingPrefsSelf = true
        PurrsiPreferences.setSavedChatHistoryJson(context, "")
        isWritingPrefsSelf = false
    }

    companion object {

        /**
         * Lightweight one-shot AI execution used by OS-wide Process Text / Share Sheet
         * (`DexQuickActionActivity`), Notification Quick-Reply AI Drafts, and Smart Briefs.
         */
        /**
         * v14.2.8 — the multi-step agent's fast lane: a short system prompt (not Purrsi's chat persona), Flash-Lite
         * first, the least thinking each model allows and a fixed JSON schema (no broken / cut-off answers).
         * Gemini only; null-safe Result — the caller falls back to [runQuickPrompt].
         */
        suspend fun runAgentPrompt(
            context: Context,
            system: String,
            prompt: String,
            imageBase64Jpeg: String?,
            responseSchema: JSONObject
        ): Result<String> = withContext(Dispatchers.IO) {
            val key = PurrsiPreferences.getApiKey(context)
            if (key.isBlank() || key.startsWith("gsk_") || key.startsWith("sk-or-")) return@withContext Result.failure(IllegalStateException("NO_GEMINI_KEY"))
            val chain = GeminiRegionCloakEngine.buildSmartModelChain(context, key, preferredModelId = AGENT_MODELS.first())
            val models = (AGENT_MODELS.filter { it in chain || GeminiRegionCloakEngine.isModelHealthyNow(it) } + chain).distinct().take(4)
            val res = callCloakedGeminiGenerateContent(
                context = context,
                systemPrompt = system,
                history = listOf(ChatMessage(isUser = true, text = prompt, hasImageAttachment = !imageBase64Jpeg.isNullOrBlank())),
                apiKey = key,
                modelsToTry = models,
                imageBase64Jpeg = imageBase64Jpeg,
                enableWebGrounding = false,
                isFa = false,
                generationConfigFor = { m -> agentGenerationConfig(m, responseSchema) }
            )
            res.map { it.text }
        }

        /** Flash-Lite first (fast, ~500 free requests/day), then Flash as backup. */
        val AGENT_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemma-4-26b-a4b-it", "gemini-3.6-flash")

        /** The smallest thinking level each model accepts (MINIMAL errors on 3.8 Flash / Gemini 4 → LOW there). */
        /**
         * v14.3.0: when the fast free quota is nearly used up, background jobs go to Gemma 4 (own big quota) first,
         * so what is left of Flash-Lite stays for the user's own questions.
         */
        fun backgroundOrder(chain: List<String>, fastLow: Boolean): List<String> {
            if (!fastLow) return chain
            val (gemma, rest) = chain.partition { it.removePrefix("models/").startsWith("gemma-") }
            return gemma + rest
        }

        fun agentThinkingLevel(model: String): String? {
            val m = model.removePrefix("models/").lowercase()
            return when {
                m.startsWith("gemini-4") || m.startsWith("gemini-3.8") -> "LOW"
                m.startsWith("gemini-3") -> "MINIMAL"
                m.startsWith("gemma-4") -> "MINIMAL"
                else -> null
            }
        }

        fun agentGenerationConfig(model: String, schema: JSONObject): JSONObject = JSONObject().apply {
            put("responseMimeType", "application/json")
            put("responseSchema", schema)
            put("maxOutputTokens", 1024)
            agentThinkingLevel(model)?.let { put("thinkingConfig", JSONObject().put("thinkingLevel", it)) }
        }

        /**
         * v14.3.6 — is a 429 about the Google-Search tool (→ retry the same model without it) or the model's own quota
         * (→ next model)? Before, any 429 without the word «GenerateRequests» counted as «tool», so every quota hit
         * re-asked the same exhausted model (seen: 3.5-flash-lite 429 → retry → 503 after 31 s). Pure.
         */
        fun isGroundingQuota429(q: GeminiRegionCloakEngine.QuotaHint?, body: String): Boolean {
            if (q?.groundingRelated == true) return true
            val b = body.lowercase()
            if (b.contains("search") || b.contains("grounding") || b.contains("tool")) return true
            val modelQuota = b.contains("generaterequests") || b.contains("generate_content") ||
                b.contains("free_tier_requests") || b.contains("input_token") || b.contains("exceeded your current quota")
            return q?.limitZero == true && !modelQuota
        }

        suspend fun runQuickPrompt(
            context: Context,
            prompt: String,
            imageBase64Jpeg: String? = null,
            enableWebGrounding: Boolean = false,
            /** v14.3.0: an automatic job nobody is waiting for (e.g. a voice-note summary). */
            background: Boolean = false
        ): Result<Pair<String, List<WebSource>>> = withContext(Dispatchers.IO) {
            val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
            val cleanKey = PurrsiPreferences.getApiKey(context)
            val altKey = PurrsiPreferences.getNoVpnAltKey(context)
            val sysPrompt = PurrsiPreferences.getSystemPrompt(context)
            val singleTurn = listOf(
                ChatMessage(
                    isUser = true,
                    text = prompt,
                    hasImageAttachment = !imageBase64Jpeg.isNullOrBlank()
                )
            )

            var geminiFailure: String? = null
            if (cleanKey.isNotBlank() && !cleanKey.startsWith("gsk_") && !cleanKey.startsWith("sk-or-")) {
                val chain = GeminiRegionCloakEngine.buildSmartModelChain(
                    context = context,
                    apiKey = cleanKey,
                    preferredModelId = PurrsiPreferences.getChatModel(context).modelId
                )
                val models = backgroundOrder(chain, background && DexQuotaMeter.isFastLow(context))
                val res = callCloakedGeminiGenerateContent(
                    context = context,
                    systemPrompt = sysPrompt,
                    history = singleTurn,
                    apiKey = cleanKey,
                    modelsToTry = models,
                    imageBase64Jpeg = imageBase64Jpeg,
                    enableWebGrounding = enableWebGrounding && imageBase64Jpeg.isNullOrBlank() &&
                        !PurrsiPreferences.isGroundingBlockedForKey(context, cleanKey),
                    isFa = isFa,
                    // v14.3.6: «صفحه‌ام را ببین» waited 55 s for 5 overloaded models in a row — quick prompts are
                    // read-only (actions are stripped), so they are hedged like chat turns
                    hedge = !background
                )
                if (res.isSuccess) {
                    val out = res.getOrThrow()
                    return@withContext Result.success(out.text to out.sources)
                }
                geminiFailure = res.exceptionOrNull()?.message
            }

            val openAiKey = when {
                cleanKey.startsWith("gsk_") || cleanKey.startsWith("sk-or-") -> cleanKey
                altKey.startsWith("gsk_") || altKey.startsWith("sk-or-") -> altKey
                else -> ""
            }
            if (openAiKey.isNotBlank()) {
                val client = DexNetwork.clientForContext(context, isWebSocket = false)
                val (ep, mdl) = if (openAiKey.startsWith("gsk_")) {
                    "https://api.groq.com/openai/v1/chat/completions" to "llama-3.3-70b-versatile"
                } else {
                    "https://openrouter.ai/api/v1/chat/completions" to "deepseek/deepseek-chat-v3-0324:free"
                }
                val r = callOpenAiCompatible(client, ep, openAiKey, mdl, sysPrompt, singleTurn)
                if (r.isSuccess) return@withContext Result.success(r.getOrThrow() to emptyList())
            }

            Result.failure(
                IllegalStateException(
                    when {
                        geminiFailure == "INVALID_KEY" ->
                            if (isFa) "کلید API معتبر نیست. کلید صحیح را در تنظیمات وارد کنید." else "Invalid API key. Check Settings."
                        GeminiRegionCloakEngine.friendlyQuotaMessage(geminiFailure, isFa) != null ->
                            GeminiRegionCloakEngine.friendlyQuotaMessage(geminiFailure, isFa).orEmpty()
                        geminiFailure != null ->
                            if (isFa) "ارتباط با جمنای برقرار نشد (${DexBidi.ltr(geminiFailure)})." else "Gemini request failed ($geminiFailure)."
                        isFa -> "برای پردازش آنلاین، کلید API را در تنظیمات پرسی وارد کنید."
                        else -> "Add your Gemini API key in Purrsi Settings first."
                    }
                )
            )
        }

        @Volatile private var streamOffUntilMs = 0L
        /** Streaming is on unless it recently failed on this network (then plain requests for 30 min). */
        fun streamingAllowedNow(now: Long = System.currentTimeMillis()) = now >= streamOffUntilMs

        private suspend fun callCloakedGeminiGenerateContent(
            context: Context,
            systemPrompt: String,
            history: List<ChatMessage>,
            apiKey: String,
            modelsToTry: List<String>,
            imageBase64Jpeg: String?,
            enableWebGrounding: Boolean,
            isFa: Boolean,
            generationConfigFor: ((String) -> JSONObject?)? = null,
            hedge: Boolean = false,
            onDelta: ((String) -> Unit)? = null
        ): Result<GeminiRawReply> {
            val cleanTurns = history.filterIndexed { idx, msg ->
                idx == history.lastIndex || !msg.isError
            }
            val mergedContents = ArrayList<JSONObject>(cleanTurns.size)
            val lastUserText = cleanTurns.lastOrNull { it.isUser }?.text.orEmpty()
            val hasExplicitUrl = lastUserText.contains("https://", ignoreCase = true) ||
                lastUserText.contains("http://", ignoreCase = true)

            cleanTurns.forEachIndexed { index, msg ->
                val role = if (msg.isUser) "user" else "model"
                val partsArr = JSONArray()
                if (!imageBase64Jpeg.isNullOrBlank() && index == cleanTurns.lastIndex && msg.isUser) {
                    partsArr.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", "image/jpeg")
                                .put("data", imageBase64Jpeg)
                        )
                    )
                }
                partsArr.put(JSONObject().put("text", msg.text))

                val prev = mergedContents.lastOrNull()
                if (prev != null && prev.optString("role") == role) {
                    val prevParts = prev.optJSONArray("parts") ?: JSONArray()
                    for (p in 0 until partsArr.length()) {
                        prevParts.put(partsArr.get(p))
                    }
                } else {
                    mergedContents.add(
                        JSONObject()
                            .put("role", role)
                            .put("parts", partsArr)
                    )
                }
            }

            val contentsArray = JSONArray().apply {
                mergedContents.forEach { put(it) }
            }

            fun buildPayload(model: String, withTools: Boolean): JSONObject {
                return JSONObject().apply {
                    put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                    put("contents", contentsArray)
                    if (withTools) {
                        val toolsArr = JSONArray().put(JSONObject().put("google_search", JSONObject()))
                        if (hasExplicitUrl) {
                            toolsArr.put(JSONObject().put("url_context", JSONObject()))
                        }
                        put("tools", toolsArr)
                    }
                    val custom = generationConfigFor?.invoke(model)
                    if (custom != null) {
                        put("generationConfig", custom)
                    } else {
                        GeminiRegionCloakEngine.defaultThinkingLevel(model)?.let { lvl ->
                            put("generationConfig", JSONObject().put("thinkingConfig", JSONObject().put("thinkingLevel", lvl)))
                        }
                    }
                }
            }

            var lastError: String? = null
            var lastQuota: GeminiRegionCloakEngine.QuotaHint? = null
            var groundingAllowed = enableWebGrounding
            var autoRetriedAfterMinuteLimit = false
            var pass = 0
            while (pass < 2) {
                pass++
                var all429 = true
                for (askedModel in modelsToTry) {
                    // v13.3: don't burn a request on a model that is still locked by its minute/day quota
                    if (pass == 2 && !GeminiRegionCloakEngine.isModelHealthyNow(askedModel)) continue
                    // v14.3.6: on the first pass too — a model that just answered 503 / 429 is skipped (seen on the
                    // phone: every turn re-asked the same overloaded models, 30–60 s per answer). The last model stays.
                    if (pass == 1 && askedModel != modelsToTry.last() &&
                        !GeminiRegionCloakEngine.isModelHealthyNow(askedModel) &&
                        modelsToTry.any { it != askedModel && GeminiRegionCloakEngine.isModelHealthyNow(it) }
                    ) continue

                    // v14.3.3: chat turns are hedged — if the model is silent for 8 s, a Flash-Lite is asked too and
                    // the first good answer wins (only read-only chat; never for actions with side effects)
                    val hedgeWith = if (hedge && pass == 1) {
                        GeminiRegionCloakEngine.hedgeModelFor(askedModel, modelsToTry) { DexQuotaMeter.remaining(context, it) }
                    } else null
                    var model = askedModel
                    // v14.3.4: the chat's first request streams (first words in ~0.5 s instead of the whole reply in 3–8 s)
                    val stream = onDelta != null && pass == 1 && streamingAllowedNow()
                    val started = kotlinx.coroutines.CompletableDeferred<Unit>()
                    val deltaFn: (String) -> Unit = { acc -> started.complete(Unit); onDelta?.invoke(acc) }
                    val deltaOnce: ((String) -> Unit)? = if (stream) deltaFn else null
                    fun pathFor(m: String, s: Boolean) = if (s) "/v1beta/models/$m:streamGenerateContent?alt=sse" else "/v1beta/models/$m:generateContent"
                    var res = if (hedgeWith != null) {
                        val h = GeminiRegionCloakEngine.executeGeminiPostHedged(
                            context = context,
                            apiKey = apiKey,
                            primaryModel = askedModel,
                            primaryPayload = buildPayload(askedModel, groundingAllowed).toString(),
                            hedgeModel = hedgeWith,
                            hedgePayload = buildPayload(hedgeWith, groundingAllowed).toString(),
                            primaryStarted = if (stream) started else null
                        ) { m, pl, tk ->
                            val s = stream && m == askedModel
                            GeminiRegionCloakEngine.executeGeminiPost(context, pathFor(m, s), apiKey, pl, tk, if (s) deltaOnce else null)
                        }
                        model = h.model
                        h.result
                    } else GeminiRegionCloakEngine.executeGeminiPost(
                        context = context,
                        v1betaPath = pathFor(model, stream),
                        apiKey = apiKey,
                        jsonPayload = buildPayload(model, groundingAllowed).toString(),
                        onDelta = deltaOnce
                    )
                    // a stream that broke on the way (a proxy that can't stream) → this model once more without streaming,
                    // and no streaming for 30 min
                    if (stream && model == askedModel && res.isFailure &&
                        res.exceptionOrNull()?.message.let { it != "INVALID_KEY" && it != "CANCELLED" }
                    ) {
                        streamOffUntilMs = System.currentTimeMillis() + 30 * 60_000L
                        com.purrsi.diag.DexDiagLog.record("CHAT", "stream failed (${res.exceptionOrNull()?.message}) → plain request, streaming off 30 min")
                        res = GeminiRegionCloakEngine.executeGeminiPost(
                            context = context,
                            v1betaPath = pathFor(model, false),
                            apiKey = apiKey,
                            jsonPayload = buildPayload(model, groundingAllowed).toString()
                        )
                    }

                    // Search grounding is not on the free tier for Gemini 3+ (429 / 400 / 403). Retry the SAME model
                    // without tools and remember it, instead of marking the model dead and moving on (old bug).
                    if (groundingAllowed && res.isSuccess) {
                        val r0 = res.getOrThrow()
                        val q0 = GeminiRegionCloakEngine.parseQuotaHint(r0.httpCode, r0.body)
                        val toolRejected = r0.httpCode == 400 || r0.httpCode == 403 ||
                            (r0.httpCode == 429 && isGroundingQuota429(q0, r0.body))
                        if (toolRejected) {
                            groundingAllowed = false
                            val retry = GeminiRegionCloakEngine.executeGeminiPost(
                                context = context,
                                v1betaPath = "/v1beta/models/$model:generateContent",
                                apiKey = apiKey,
                                jsonPayload = buildPayload(model, false).toString()
                            )
                            if (retry.isSuccess && retry.getOrThrow().isSuccessful) {
                                PurrsiPreferences.setGroundingBlockedForKey(context, apiKey)
                                com.purrsi.diag.DexDiagLog.record("CHAT", "Search grounding unavailable on this key (HTTP ${r0.httpCode}) -> disabled 24h")
                            }
                            res = retry
                        }
                    }

                    if (res.isFailure) {
                        val reason = res.exceptionOrNull()?.message ?: "ERR"
                        if (reason == "INVALID_KEY") {
                            return Result.failure(IllegalStateException("INVALID_KEY"))
                        }
                        lastError = reason
                        all429 = false
                        break
                    }

                    val httpResp = res.getOrThrow()
                    if (httpResp.isSuccessful) {
                        val txt = extractGeminiText(httpResp.body)
                        if (!txt.isNullOrBlank()) {
                            PurrsiPreferences.setVerifiedWorkingModel(context, apiKey, model)
                            val sources = extractGeminiGroundingSources(httpResp.body)
                            val shortModel = GeminiRegionCloakEngine.shortModelLabel(model)
                            val regionLabel = if (isFa) {
                                "جمنای ${DexBidi.ltr(shortModel)} • ${httpResp.nodeUsed.regionBadgeFa}"
                            } else {
                                "GEMINI $shortModel • ${httpResp.nodeUsed.regionBadgeEn}"
                            }
                            return Result.success(GeminiRawReply(txt, regionLabel, sources))
                        }
                        // 200 with empty text (safety block / thoughts only) — try next model
                        all429 = false
                        lastError = "EMPTY_REPLY"
                        continue
                    }

                    when (httpResp.httpCode) {
                        429 -> {
                            val q = GeminiRegionCloakEngine.parseQuotaHint(429, httpResp.body)
                            lastQuota = q
                            GeminiRegionCloakEngine.applyQuotaCooldown(model, q)
                            lastError = GeminiRegionCloakEngine.quotaFailureReason(q)
                            continue
                        }
                        404, 503 -> {
                            all429 = false
                            GeminiRegionCloakEngine.markModelTemporarilyUnavailable(
                                model, if (httpResp.httpCode == 404) 30 * 60_000L else 90_000L
                            )
                            lastError = "HTTP ${httpResp.httpCode}"
                            continue
                        }
                        else -> {
                            all429 = false
                            lastError = "HTTP ${httpResp.httpCode}"
                        }
                    }
                }

                // Every model hit its per-minute limit: wait the server-advised delay once (if short) and retry.
                val q = lastQuota
                if (all429 && q != null && !q.perDay && !autoRetriedAfterMinuteLimit && q.retryAfterMs in 1..15_000L) {
                    autoRetriedAfterMinuteLimit = true
                    kotlinx.coroutines.delay(q.retryAfterMs + 400L)
                    continue
                }
                break
            }

            return Result.failure(IllegalStateException(lastError ?: "UNAVAILABLE"))
        }

        private fun callOpenAiCompatible(
            httpClient: okhttp3.OkHttpClient,
            endpoint: String,
            bearerKey: String,
            model: String,
            systemPrompt: String,
            history: List<ChatMessage>
        ): Result<String> {
            return try {
                val msgs = JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    history.forEach { m ->
                        put(JSONObject().put("role", if (m.isUser) "user" else "assistant").put("content", m.text))
                    }
                }
                val body = JSONObject().apply {
                    put("model", model)
                    put("messages", msgs)
                    put("temperature", 0.7)
                }.toString()

                val reqBuilder = Request.Builder()
                    .url(endpoint)
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Purrsi/12.0")
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))

                if (bearerKey.isNotBlank()) {
                    reqBuilder.header("Authorization", "Bearer ${com.purrsi.data.DexKeyGuard.sanitize(bearerKey)}")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val respStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return Result.failure(IllegalStateException("HTTP ${resp.code}"))
                    }
                    val root = JSONObject(respStr)
                    val txt = root.optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content", "")
                        ?.trim()
                    if (!txt.isNullOrBlank()) Result.success(txt)
                    else Result.failure(IllegalStateException("Empty reply"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

        fun extractGeminiText(rawJson: String): String? {
            return try {
                val root = JSONObject(rawJson)
                val parts = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: return null
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val partObj = parts.optJSONObject(i) ?: continue
                    if (partObj.optBoolean("thought", false)) continue
                    val t = partObj.optString("text", "")
                    if (t.isNotBlank()) {
                        if (sb.isNotEmpty()) sb.append("\n")
                        sb.append(t)
                    }
                }
                sb.toString().trim().takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }

        fun extractGeminiGroundingSources(rawJson: String): List<WebSource> {
            return try {
                val root = JSONObject(rawJson)
                val chunks = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("groundingMetadata")
                    ?.optJSONArray("groundingChunks") ?: return emptyList()
                val seen = HashSet<String>()
                val out = ArrayList<WebSource>()
                for (i in 0 until chunks.length()) {
                    val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                    val uri = web.optString("uri", "").trim()
                    if (uri.isBlank() || !seen.add(uri)) continue
                    val title = web.optString("title", "").trim().ifBlank {
                        runCatching { Uri.parse(uri).host.orEmpty().removePrefix("www.") }.getOrDefault("Web")
                    }
                    val domain = web.optString("domain", "").trim().ifBlank {
                        title.take(36)
                    }
                    out.add(WebSource(title = title.take(54), url = uri, domain = domain.take(36)))
                    if (out.size >= 4) break
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
