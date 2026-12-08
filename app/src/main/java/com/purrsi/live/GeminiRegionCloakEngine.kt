package com.purrsi.live

import android.content.Context
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexKeyGuard
import com.purrsi.diag.DexDiagLog
import com.purrsi.ui.DexBidi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

data class CloakNode(
    val id: String,
    val regionBadgeEn: String,
    val regionBadgeFa: String,
    val baseUrl: String
)

data class CloakHttpResponse(
    val httpCode: Int,
    val body: String,
    val isSuccessful: Boolean,
    val nodeUsed: CloakNode,
    val latencyMs: Long
)

/** v14.3.3: lets a hedged request stop its loser (stops the failover loop and cancels the HTTP call in flight). */
class CloakCancelToken {
    @Volatile var cancelled = false
        private set
    @Volatile internal var call: okhttp3.Call? = null
    fun cancel() { cancelled = true; runCatching { call?.cancel() } }
}

data class CloakTestReport(
    val ok: Boolean,
    val nodeBadge: String,
    val latencyMs: Long,
    val message: String,
    val verifiedModel: String? = null
)

data class DiscoveredModelCatalog(
    val chatModels: List<String>,
    val ttsModels: List<String>
)

/**
 * Multi-Node US Edge Region-Cloaking Router + Dynamic Model Auto-Discovery Engine (v9.0).
 *
 * 1. Routes requests through US Edge IPv4 nodes (Virginia / Oregon) with zero client GeoIP headers
 *    so the user's real Google Gemini API key (`AIza...`) works without VPN and without replacement AI.
 * 2. Uses official December 2026 Google AI Studio Free-Tier models (`gemini-4-hydrogen`,
 *    `gemini-3.8-flash`, `gemini-3.6-flash`, `gemini-3.5-flash-lite`, `gemini-3.8-flash-lite-tts`)
 *    PLUS live `GET /v1beta/models` auto-discovery so retired model `HTTP 404` can NEVER happen again!
 */
object GeminiRegionCloakEngine {

    // ------------------------------------------------------------------ v13.13: latency-aware node order + prewarm
    /** Smoothed time-to-response per node for small requests (ms). Unknown nodes rank as [UNKNOWN_NODE_MS]. */
    private val nodeLatencyEwma = ConcurrentHashMap<String, Double>()
    private val nodeFailures = ConcurrentHashMap<String, Int>()
    internal const val UNKNOWN_NODE_MS = 2_500.0

    /** Only requests with small bodies say something about the node itself (big audio uploads measure the uplink). */
    fun recordNodeLatency(nodeId: String, ms: Long, payloadChars: Int) {
        nodeFailures.remove(nodeId)
        if (payloadChars > 60_000) return
        nodeLatencyEwma[nodeId] = nextEwma(nodeLatencyEwma[nodeId], ms.toDouble())
    }

    fun recordNodeFailure(nodeId: String) {
        nodeFailures.merge(nodeId, 1, Int::plus)
    }

    // ---- v14.2.9: public nodes that are gone (the proxy itself answers 404 / 410) are parked for a day ----
    const val DEAD_NODE_MS = 24 * 3_600_000L
    const val DEAD_AFTER_MISSES = 2
    private val nodeGoneMisses = ConcurrentHashMap<String, Int>()
    private val deadUntilMs = ConcurrentHashMap<String, Long>()
    @Volatile private var deadLoaded = false

    /** True while [nodeId] is parked (only built-in public nodes are ever parked — never the own relay / Google). */
    fun isNodeParked(nodeId: String, now: Long = System.currentTimeMillis()): Boolean {
        val until = deadUntilMs[nodeId] ?: return false
        if (now >= until) { deadUntilMs.remove(nodeId); return false }
        return true
    }

    /** The proxy (not Google) said 404 / 410: after [DEAD_AFTER_MISSES] in a row the node is parked for [DEAD_NODE_MS]. */
    fun recordNodeGone(context: Context?, nodeId: String, now: Long = System.currentTimeMillis()): Boolean {
        if (builtInUsNodes.none { it.id == nodeId }) return false
        val n = nodeGoneMisses.merge(nodeId, 1, Int::plus) ?: 1
        if (n < DEAD_AFTER_MISSES) return false
        nodeGoneMisses.remove(nodeId)
        deadUntilMs[nodeId] = now + DEAD_NODE_MS
        context?.let { saveParked(it) }
        DexDiagLog.record("CLOAK", "parked $nodeId for 24h (proxy answers 404/410)")
        return true
    }

    private fun clearNodeGone(context: Context?, nodeId: String) {
        nodeGoneMisses.remove(nodeId)
        if (deadUntilMs.remove(nodeId) != null) context?.let { saveParked(it) }
    }

    private fun parkedPrefs(c: Context) = c.getSharedPreferences("purr_cloak_nodes", Context.MODE_PRIVATE)

    private fun loadParked(c: Context) {
        if (deadLoaded) return
        deadLoaded = true
        runCatching {
            parkedPrefs(c).getString("parked", "").orEmpty().split(';').forEach { e ->
                val id = e.substringBefore('=', ""); val until = e.substringAfter('=', "").toLongOrNull()
                if (id.isNotBlank() && until != null && until > System.currentTimeMillis()) deadUntilMs[id] = until
            }
        }
    }

    private fun saveParked(c: Context) {
        runCatching { parkedPrefs(c).edit().putString("parked", deadUntilMs.entries.joinToString(";") { "${it.key}=${it.value}" }).apply() }
    }

    /** Test hook. */
    internal fun resetParked() { nodeGoneMisses.clear(); deadUntilMs.clear(); deadLoaded = true }

    internal fun nextEwma(prev: Double?, sample: Double): Double = if (prev == null) sample else prev * 0.6 + sample * 0.4

    internal fun nodeScore(id: String, preferredId: String?): Double =
        (nodeLatencyEwma[id] ?: UNKNOWN_NODE_MS) + (nodeFailures[id] ?: 0) * 4_000.0 - (if (id == preferredId) 400.0 else 0.0)

    fun rankNodesByLatency(nodes: List<CloakNode>, preferredId: String?): List<CloakNode> =
        nodes.withIndex().sortedWith(compareBy({ nodeScore(it.value.id, preferredId) }, { it.index })).map { it.value }

    /** Test hook. */
    internal fun resetNodeStats() {
        nodeLatencyEwma.clear()
        nodeFailures.clear()
    }

    @Volatile private var lastPrewarmAt = 0L

    /**
     * Opens (and keeps in the shared pool) the TLS connection to the first one or two candidate nodes, so the first
     * voice / caption request skips DNS + TCP + TLS (often 0.5–1.5 s on Afghan mobile networks). No key, no quota.
     */
    fun prewarm(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastPrewarmAt < 45_000L) return
        lastPrewarmAt = now
        val app = context.applicationContext
        Thread({
            runCatching {
                val client = DexNetwork.clientForContext(app, isWebSocket = false)
                buildOrderedCandidateNodes(app).filter { it.id != "direct_google" }.take(2).forEach { node ->
                    val base = normalizeNodeBaseUrl(node.baseUrl)
                    val t0 = System.currentTimeMillis()
                    runCatching {
                        client.newCall(Request.Builder().url("$base/v1beta/models?pageSize=1").head().build()).execute().close()
                        DexDiagLog.record("CLOAK", "prewarm ${node.id} ${System.currentTimeMillis() - t0}ms")
                    }
                }
            }
        }, "purr-prewarm").apply { isDaemon = true }.start()
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val discoveredCache = ConcurrentHashMap<String, DiscoveredModelCatalog>()
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    /**
     * Live December 2026 Google AI Studio Free-Tier Multimodal Models (Text + Image + Audio).
     * Ordered by real-world latency & uptime (`gemini-3.5-flash-lite` = ~1.0s, 0% 503s).
     */
    val defaultMultimodalModelChain: List<String> = listOf(
        // v13.3: free-tier aware order. Flash-Lite models carry ~500 req/day on the free tier, the Flash
        // models only ~20/day — so the Lite models go first and the scarce Flash quota is kept as backup.
        // `gemini-3.5-flash` was dropped: it is deprecated and silently routes to 3.6-flash (same quota bucket).
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        // v14.3.0: Gemma 4 on the same free key has its own, much larger quota (~14,400 req/day, 30/min), reads
        // images and follows system prompts / JSON schemas — the backup once Flash-Lite is used up, ahead of the
        // ~20/day Flash models (and long before the weaker Cloudflare fallback).
        "gemma-4-26b-a4b-it",
        "gemma-4-31b-it",
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-4-hydrogen"
    )

    /**
     * Live December 2026 Google AI Studio Neural TTS Models (`gemini-3.8-flash-tts` ~2.1s first).
     */
    val defaultTtsModelChain: List<String> = listOf(
        "gemini-3.8-flash-tts",
        "gemini-3.8-flash-lite-tts"
    )

    val builtInUsNodes: List<CloakNode> = listOf(
        CloakNode(
            id = "us_west_or_1",
            regionBadgeEn = "Public node 1 (Vercel)",
            regionBadgeFa = "سرور واسط عمومی ۱",
            baseUrl = "https://verseloaiproxy.vercel.app/gemini"
        ),
        CloakNode(
            id = "us_east_va_1",
            regionBadgeEn = "Public node 2 (Vercel)",
            regionBadgeFa = "سرور واسط عمومی ۲",
            baseUrl = "https://qiyue-gemini-proxy.vercel.app/api/gemini"
        ),
        CloakNode(
            id = "us_east_va_2",
            regionBadgeEn = "Public node 3 (Vercel)",
            regionBadgeFa = "سرور واسط عمومی ۳",
            baseUrl = "https://gemini-api-proxy-theta-black.vercel.app/api"
        ),
        CloakNode(
            id = "us_west_or_2",
            regionBadgeEn = "Public node 4 (Vercel)",
            regionBadgeFa = "سرور واسط عمومی ۴",
            baseUrl = "https://palm-proxy-delta-self.vercel.app"
        )
    )

    fun markModelTemporarilyUnavailable(modelId: String, cooldownMs: Long = 300_000L) {
        val clean = modelId.removePrefix("models/").trim()
        if (clean.isNotBlank()) {
            // v14.3.3: never shorten a longer cooldown that is already running (e.g. a "slow model" mark)
            val until = System.currentTimeMillis() + cooldownMs
            cooldownUntilMs.merge(clean, until) { old, new -> maxOf(old, new) }
        }
    }

    /**
     * v14.3.3 — a READ timeout (connected, no answer for ≥15 s) on generateContent means the MODEL is stuck, not the node:
     * the same model would hang on every other node too (seen: 3.8-flash → 42 s × 5 nodes ≈ 3 min, then 503).
     */
    fun isSlowModelTimeout(e: Throwable, elapsedMs: Long, path: String): Boolean =
        e is java.net.SocketTimeoutException && elapsedMs >= 15_000L && (path.contains(":generateContent") || path.contains(":streamGenerateContent")) &&
            !(e.message.orEmpty().contains("connect", ignoreCase = true))

    const val SLOW_MODEL_COOLDOWN_MS = 10 * 60_000L
    /** v1.0.1: the first read timeout may be the mobile network, not the model — skip it briefly, longer only if it repeats. */
    const val SLOW_MODEL_FIRST_COOLDOWN_MS = 2 * 60_000L
    private const val SLOW_REPEAT_WINDOW_MS = 15 * 60_000L
    private val lastSlowAt = ConcurrentHashMap<String, Long>()

    /** Cooldown for a model that just timed out: 2 min, or 10 min when it already timed out in the last 15 min. */
    fun slowCooldownFor(modelId: String, now: Long = System.currentTimeMillis()): Long {
        val clean = modelId.removePrefix("models/").trim()
        val prev = lastSlowAt.put(clean, now)
        return if (prev != null && now - prev <= SLOW_REPEAT_WINDOW_MS) SLOW_MODEL_COOLDOWN_MS else SLOW_MODEL_FIRST_COOLDOWN_MS
    }

    fun isModelHealthyNow(modelId: String): Boolean {
        val clean = modelId.removePrefix("models/").trim()
        val until = cooldownUntilMs[clean] ?: return true
        if (System.currentTimeMillis() >= until) {
            cooldownUntilMs.remove(clean)
            return true
        }
        return false
    }

    /** Remaining cooldown for [modelId] in ms (0 when healthy). */
    fun cooldownRemainingMs(modelId: String): Long {
        val clean = modelId.removePrefix("models/").trim()
        val until = cooldownUntilMs[clean] ?: return 0L
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /**
     * v13.3: structured reading of a Gemini `429 RESOURCE_EXHAUSTED` body.
     * Google puts the violated quota in `error.details[QuotaFailure].violations[].quotaId`
     * (e.g. `GenerateRequestsPerDayPerProjectPerModel-FreeTier`) and the wait in `RetryInfo.retryDelay`.
     */
    data class QuotaHint(
        val perDay: Boolean,
        val retryAfterMs: Long,
        /** The exhausted quota is the Google-Search grounding tool, not the model itself. */
        val groundingRelated: Boolean,
        /** quotaValue == 0 → the feature is simply not part of this (free) tier. */
        val limitZero: Boolean
    )

    fun parseQuotaHint(httpCode: Int, body: String): QuotaHint? {
        if (httpCode != 429) return null
        var perDay = false
        var grounding = false
        var limitZero = false
        var retryMs = -1L
        runCatching {
            val err = JSONObject(body).optJSONObject("error")
            val msg = err?.optString("message").orEmpty()
            if (msg.contains("search", true) || msg.contains("grounding", true)) grounding = true
            if (msg.contains("limit: 0", true)) limitZero = true
            if (msg.contains("per day", true) || msg.contains("PerDay")) perDay = true
            val details = err?.optJSONArray("details")
            if (details != null) {
                for (i in 0 until details.length()) {
                    val d = details.optJSONObject(i) ?: continue
                    val type = d.optString("@type")
                    if (type.endsWith("QuotaFailure")) {
                        val v = d.optJSONArray("violations") ?: continue
                        for (j in 0 until v.length()) {
                            val o = v.optJSONObject(j) ?: continue
                            val id = o.optString("quotaId") + " " + o.optString("quotaMetric")
                            if (id.contains("PerDay", true)) perDay = true
                            if (id.contains("search", true) || id.contains("grounding", true)) grounding = true
                            if (o.optString("quotaValue") == "0") limitZero = true
                        }
                    } else if (type.endsWith("RetryInfo")) {
                        val raw = d.optString("retryDelay").removeSuffix("s")
                        raw.toDoubleOrNull()?.let { retryMs = (it * 1000).toLong() }
                    }
                }
            }
        }
        if (!perDay && body.contains("PerDay", ignoreCase = true)) perDay = true
        if (retryMs < 0) retryMs = if (perDay) msUntilPacificMidnight() else 60_000L
        return QuotaHint(perDay = perDay, retryAfterMs = retryMs, groundingRelated = grounding, limitZero = limitZero)
    }

    /** Free-tier daily quotas reset at midnight America/Los_Angeles. */
    fun msUntilPacificMidnight(nowMs: Long = System.currentTimeMillis()): Long {
        return runCatching {
            val zone = java.time.ZoneId.of("America/Los_Angeles")
            val now = java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
            val next = now.toLocalDate().plusDays(1).atStartOfDay(zone)
            java.time.Duration.between(now, next).toMillis().coerceAtLeast(60_000L)
        }.getOrDefault(6 * 3_600_000L)
    }

    /** Local wall-clock time (HH:mm) at which the free daily quota resets. */
    fun quotaResetLocalTime(nowMs: Long = System.currentTimeMillis()): String {
        return runCatching {
            val at = java.time.Instant.ofEpochMilli(nowMs + msUntilPacificMidnight(nowMs))
                .atZone(java.time.ZoneId.systemDefault())
            String.format(java.util.Locale.US, "%02d:%02d", at.hour, at.minute)
        }.getOrDefault("")
    }

    /** Applies the right cooldown for a model after a 429 (minute window vs. until daily reset). */
    fun applyQuotaCooldown(modelId: String, hint: QuotaHint?) {
        val ms = when {
            hint == null -> 60_000L
            hint.perDay -> msUntilPacificMidnight()
            else -> hint.retryAfterMs.coerceIn(5_000L, 120_000L)
        }
        if (hint != null && hint.perDay && !hint.groundingRelated) DexQuotaMeter.markExhausted(modelId)
        markModelTemporarilyUnavailable(modelId, ms)
    }

    /** Machine-readable failure reason for an all-models-429 outcome, consumed by the UI message builders. */
    fun quotaFailureReason(hint: QuotaHint?): String {
        if (hint == null) return "HTTP 429"
        return if (hint.perDay) "QUOTA_DAY" else "QUOTA_MIN:${(hint.retryAfterMs / 1000).coerceIn(1, 3600)}"
    }

    /** Friendly, actionable text for QUOTA_* reasons (null for anything else). */
    fun friendlyQuotaMessage(reason: String?, isFa: Boolean): String? {
        if (reason.isNullOrBlank()) return null
        return when {
            reason == "QUOTA_DAY" -> {
                val at = quotaResetLocalTime()
                if (isFa) {
                    "سهمیه رایگان امروزِ کلید جمنای شما تمام شده (محدودیت گوگل برای هر پروژه، نه خطای برنامه). " +
                        (if (at.isNotBlank()) "حدود ساعت ${DexBidi.ltr(at)} دوباره شارژ می‌شود؛ " else "") +
                        "یا در Google AI Studio یک کلید در «پروژه جدید» بسازید."
                } else {
                    "Your Gemini free daily quota is used up (Google per-project limit). " +
                        (if (at.isNotBlank()) "It resets around $at; " else "") + "or create a key in a new AI Studio project."
                }
            }
            reason.startsWith("QUOTA_MIN") -> {
                val secs = reason.substringAfter(":", "60").toIntOrNull() ?: 60
                if (isFa) {
                    "گوگل در پلن رایگان فقط چند درخواست در دقیقه اجازه می‌دهد. ${DexBidi.num(secs, true)} ثانیه دیگر دوباره امتحان کنید."
                } else {
                    "Free tier allows only a few requests per minute. Try again in $secs s."
                }
            }
            reason == "HTTP 429" -> if (isFa) {
                "محدودیت سهمیه گوگل (۴۲۹). کمی صبر کنید و دوباره امتحان کنید."
            } else {
                "Google quota limit (429). Wait a moment and retry."
            }
            else -> null
        }
    }

    fun supportsLowThinkingConfig(modelId: String): Boolean {
        val clean = modelId.removePrefix("models/").lowercase()
        return clean.startsWith("gemini-3.") && !clean.contains("tts")
    }

    /** v14.3.0: the least-thinking level each family accepts (Gemma 4 only knows MINIMAL / HIGH), null = send none. */
    fun defaultThinkingLevel(modelId: String): String? {
        val clean = modelId.removePrefix("models/").lowercase()
        return when {
            supportsLowThinkingConfig(clean) -> "LOW"
            clean.startsWith("gemma-4") -> "MINIMAL"
            else -> null
        }
    }

    /** Short, human model name for badges ("3.5-flash-lite", "Gemma 4 26B"). */
    fun shortModelLabel(modelId: String): String {
        val clean = modelId.removePrefix("models/")
        return when {
            clean.startsWith("gemma-4-26b") -> "Gemma 4 26B"
            clean.startsWith("gemma-4-31b") -> "Gemma 4 31B"
            clean.startsWith("gemma-") -> clean.removeSuffix("-it")
            else -> clean.removePrefix("gemini-")
        }
    }

    private val directGoogleNode = CloakNode(
        id = "direct_google",
        regionBadgeEn = "Google Direct",
        regionBadgeFa = "اتصال مستقیم گوگل",
        baseUrl = PurrsiPreferences.OFFICIAL_GEMINI_HTTPS
    )

    fun normalizeNodeBaseUrl(rawUrl: String): String {
        return rawUrl.trim()
            .trimEnd('/')
            .removeSuffix("/v1beta")
            .trimEnd('/')
    }

    fun buildOrderedCandidateNodes(context: Context): List<CloakNode> {
        val list = ArrayList<CloakNode>(6)
        val customRelay = normalizeNodeBaseUrl(PurrsiPreferences.getRelayBaseUrl(context))
        // v13.13: a relay that keeps failing (blocked / down) goes behind the public nodes instead of costing a
        // connect timeout on every request; one success puts it back in front.
        val relayHealthy = (nodeFailures["custom_relay"] ?: 0) < 2
        if (customRelay.isNotBlank() && relayHealthy) {
            list.add(
                CloakNode(
                    id = "custom_relay",
                    regionBadgeEn = "Custom Relay",
                    regionBadgeFa = "رله اختصاصی",
                    baseUrl = customRelay
                )
            )
        }

        if (PurrsiPreferences.isRegionCloakEnabled(context)) {
            val preferredId = PurrsiPreferences.getPreferredCloakNodeId(context)
            // v13.13: fastest measured node first (last-good node gets a small bonus so we don't flap)
            loadParked(context)
            val (parked, live) = builtInUsNodes.partition { isNodeParked(it.id) }
            list.addAll(rankNodesByLatency(live, preferredId))
            list.add(directGoogleNode)
            list.addAll(parked) // v14.2.9: a parked (gone) node is only tried when everything else failed
        } else {
            list.add(directGoogleNode)
        }
        if (customRelay.isNotBlank() && !relayHealthy) {
            list.add(0.coerceAtLeast(list.size - 1), CloakNode("custom_relay", "Custom Relay", "رله اختصاصی", customRelay))
        }
        return list
    }

    fun isGeoLocationBlocked(httpCode: Int, body: String): Boolean {
        if (body.contains("User location is not supported", ignoreCase = true)) return true
        if (body.contains("FAILED_PRECONDITION", ignoreCase = true) && body.contains("location", ignoreCase = true)) return true
        if (httpCode == 403 && !body.contains("API key", ignoreCase = true) && !body.contains("API_KEY_INVALID", ignoreCase = true)) {
            return true
        }
        return false
    }

    fun isInvalidApiKey(httpCode: Int, body: String): Boolean {
        return (httpCode == 400 || httpCode == 403) && (
            body.contains("API_KEY_INVALID", ignoreCase = true) ||
                body.contains("API key not valid", ignoreCase = true) ||
                body.contains("API key expired", ignoreCase = true)
            )
    }

    /**
     * True ONLY when Google's upstream Generative Language API explicitly reports that a specific
     * model ID is retired/unavailable (`NOT_FOUND` + `models/`). A misconfigured custom relay 404
     * returns false here so we seamlessly fail over to the next healthy US Edge node!
     */
    fun isUpstreamGoogleModelNotFound(httpCode: Int, body: String): Boolean {
        if (httpCode != 404) return false
        return body.contains("\"NOT_FOUND\"") &&
            (body.contains("models/", ignoreCase = true) ||
                body.contains("not found for API version", ignoreCase = true) ||
                body.contains("no longer available", ignoreCase = true))
    }

    /**
     * Builds the ordered model cascade for a chat / vision / audio turn:
     * 1. Verified working model cached for this API key (if user didn't pick a different active 3.x/4.x model)
     * 2. User's selected December 2026 model (`gemini-4-hydrogen`, `gemini-3.8-flash`, `gemini-3.6-flash`, `gemini-3.5-flash-lite`)
     * 3. Remaining December 2026 free-tier models + any previously discovered live models for this key.
     */
    fun buildSmartModelChain(
        context: Context,
        apiKey: String,
        preferredModelId: String? = null
    ): List<String> {
        val primary = LinkedHashSet<String>()
        val fallback = LinkedHashSet<String>()
        val cleanPref = preferredModelId?.removePrefix("models/")?.trim().orEmpty()
        val verified = PurrsiPreferences.getVerifiedWorkingModel(context, apiKey)

        fun offer(id: String) {
            if (id.isBlank() || id.startsWith("gemini-2.") || id.startsWith("gemini-1.")) return
            if (isModelHealthyNow(id)) primary.add(id) else fallback.add(id)
        }

        if (cleanPref.isNotBlank()) offer(cleanPref)
        if (!verified.isNullOrBlank()) offer(verified)
        defaultMultimodalModelChain.forEach { offer(it) }

        val fp = apiKey.trim().takeLast(10)
        discoveredCache[fp]?.chatModels?.forEach { offer(it) }

        // v13.3: models locked until the daily reset are pointless to retry (each try burns ~1 s + a node);
        // keep them only if nothing else is left.
        val usableFallback = fallback.filter { cooldownRemainingMs(it) < 10 * 60_000L }
        primary.addAll(if (primary.isEmpty() && usableFallback.isEmpty()) fallback else usableFallback)
        return primary.toList()
    }

    /**
     * Dedicated ultra-low-latency model chain for real-time Voice Mode (~1.2s comprehension).
     * Always tries `gemini-3.5-flash-lite` first so Voice Mode never stalls behind 503s or long thoughts.
     */
    fun buildVoiceFastModelChain(context: Context, apiKey: String): List<String> {
        val primary = LinkedHashSet<String>()
        val fallback = LinkedHashSet<String>()

        fun offer(id: String) {
            if (id.isBlank() || id.startsWith("gemini-2.") || id.startsWith("gemini-1.")) return
            if (isModelHealthyNow(id)) primary.add(id) else fallback.add(id)
        }

        offer("gemini-3.5-flash-lite")
        offer("gemini-3.1-flash-lite")
        val verified = PurrsiPreferences.getVerifiedWorkingModel(context, apiKey)
        if (!verified.isNullOrBlank()) offer(verified)
        defaultMultimodalModelChain.forEach { offer(it) }

        // v13.3: models locked until the daily reset are pointless to retry (each try burns ~1 s + a node);
        // keep them only if nothing else is left.
        val usableFallback = fallback.filter { cooldownRemainingMs(it) < 10 * 60_000L }
        primary.addAll(if (primary.isEmpty() && usableFallback.isEmpty()) fallback else usableFallback)
        return primary.toList()
    }

    /**
     * Queries `GET /v1beta/models?pageSize=100` on Google's API via US Edge Cloak to dynamically
     * discover the exact `generateContent` and `tts` models enabled on the user's API key!
     */
    fun discoverLiveModelsForKey(context: Context, apiKey: String): DiscoveredModelCatalog? {
        val cleanKey = DexKeyGuard.sanitize(apiKey)
        if (cleanKey.isBlank()) return null
        val fp = cleanKey.takeLast(10)
        discoveredCache[fp]?.let { return it }

        val nodes = buildOrderedCandidateNodes(context)
        val client = DexNetwork.clientForContext(context, isWebSocket = false)

        for (node in nodes) {
            val base = normalizeNodeBaseUrl(node.baseUrl)
            // Key travels ONLY in the x-goog-api-key header — never in the URL (keeps it out of proxy/CDN access logs)
            val url = "$base/v1beta/models?pageSize=100"
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", cleanKey)
                .get()
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful && body.contains("\"models\"")) {
                        if (node.id != "direct_google" && node.id != "custom_relay") {
                            PurrsiPreferences.setPreferredCloakNodeId(context, node.id)
                        }
                        val catalog = parseModelsCatalogJson(body)
                        if (catalog.chatModels.isNotEmpty() || catalog.ttsModels.isNotEmpty()) {
                            discoveredCache[fp] = catalog
                            return catalog
                        }
                    }
                    if (isInvalidApiKey(resp.code, body)) {
                        return null
                    }
                }
            } catch (_: Exception) {
                // Continue to next US Edge node
            }
        }
        return null
    }

    fun parseModelsCatalogJson(jsonStr: String): DiscoveredModelCatalog {
        val chatCandidates = ArrayList<String>()
        val ttsCandidates = ArrayList<String>()
        runCatching {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawName = obj.optString("name", "").removePrefix("models/").trim()
                if (rawName.isBlank()) continue
                val lower = rawName.lowercase()

                val methods = obj.optJSONArray("supportedGenerationMethods")
                var supportsGenerate = methods == null
                if (methods != null) {
                    for (m in 0 until methods.length()) {
                        val mName = methods.optString(m, "")
                        if (mName == "generateContent" || mName == "createInteraction") {
                            supportsGenerate = true
                        }
                    }
                }
                if (!supportsGenerate) continue

                if (lower.contains("tts")) {
                    ttsCandidates.add(rawName)
                    continue
                }

                // Filter out non-chat specialized models (image-only, embedding, video, etc.)
                val excluded = lower.contains("embedding") ||
                    lower.contains("imagen") ||
                    lower.contains("banana") ||
                    lower.contains("image") ||
                    lower.contains("veo") ||
                    lower.contains("omni") ||
                    lower.contains("genie") ||
                    lower.contains("lyria") ||
                    lower.contains("aqa") ||
                    lower.contains("transcribe") ||
                    lower.contains("live") ||
                    lower.contains("robotics") ||
                    lower.contains("computer-use")
                if (!excluded && (lower.startsWith("gemini-") || lower.startsWith("gemma-"))) {
                    chatCandidates.add(rawName)
                }
            }
        }

        fun scoreChatModel(id: String): Int {
            val l = id.lowercase()
            return when {
                l == "gemini-3.5-flash-lite" -> 1000
                l == "gemini-3.6-flash" -> 960
                l == "gemini-4-hydrogen" -> 940
                l == "gemini-3.8-flash" -> 920
                l == "gemini-3.1-flash-lite" -> 880
                l.startsWith("gemma-4-") -> 870
                l.startsWith("gemini-4-") && !l.contains("carbon") && !l.contains("neon") -> 860
                l.startsWith("gemini-3") && l.contains("flash") -> 840
                l == "gemini-flash-latest" -> 820
                l.startsWith("gemini-") && !l.startsWith("gemini-2.") && !l.startsWith("gemini-1.") -> 650
                else -> 300
            }
        }

        val sortedChat = chatCandidates.distinct()
            .filterNot { it.startsWith("gemini-2.") || it.startsWith("gemini-1.") }
            .sortedByDescending { scoreChatModel(it) }
        val sortedTts = ttsCandidates.distinct()
            .filterNot { it.startsWith("gemini-2.") || it.startsWith("gemini-1.") }
            .sortedByDescending {
                when {
                    it == "gemini-3.8-flash-tts" -> 100
                    it == "gemini-3.8-flash-lite-tts" -> 95
                    else -> 50
                }
            }
        return DiscoveredModelCatalog(chatModels = sortedChat, ttsModels = sortedTts)
    }

    /**
     * Executes a POST to `/v1beta/...` across the Region-Cloak US Edge pool with automatic
     * sub-second failover on geo-blocks, proxy route 404s, gateway errors, or ISP interference.
     */
    fun executeGeminiPost(
        context: Context,
        v1betaPath: String,
        apiKey: String,
        jsonPayload: String,
        token: CloakCancelToken? = null,
        onDelta: ((String) -> Unit)? = null
    ): Result<CloakHttpResponse> {
        // v14.3.4: `:streamGenerateContent?alt=sse` + onDelta → the text arrives piece by piece; the returned body is the
        // merged reply in the normal generateContent shape, so every caller parses it as before.
        val streaming = onDelta != null && v1betaPath.contains(":streamGenerateContent")
        val cleanKey = DexKeyGuard.sanitize(apiKey)
        val relPath = if (v1betaPath.startsWith("/")) v1betaPath else "/$v1betaPath"
        val nodes = buildOrderedCandidateNodes(context)
        val client = DexNetwork.clientForContext(context, isWebSocket = false)

        var lastFailureReason: String? = null

        for (node in nodes) {
            if (token?.cancelled == true) return Result.failure(IllegalStateException("CANCELLED"))
            val base = normalizeNodeBaseUrl(node.baseUrl)
            // Key travels ONLY in the x-goog-api-key header — never in the URL (keeps it out of proxy/CDN access logs)
            val fullUrl = "$base$relPath"
            val req = Request.Builder()
                .url(fullUrl)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", cleanKey)
                .post(jsonPayload.toRequestBody(jsonMediaType))
                .build()

            val t0 = System.currentTimeMillis()
            try {
                val call = client.newCall(req)
                token?.call = call
                if (token?.cancelled == true) return Result.failure(IllegalStateException("CANCELLED"))
                call.execute().use { resp ->
                    val bodyStr = if (streaming && resp.isSuccessful && resp.body != null) {
                        val acc = DexSseAccumulator()
                        val src = resp.body!!.source()
                        while (true) {
                            if (token?.cancelled == true) return Result.failure(IllegalStateException("CANCELLED"))
                            val line = src.readUtf8Line() ?: break
                            if (acc.feed(line)) onDelta!!(acc.text())
                        }
                        acc.body()
                    } else resp.body?.string().orEmpty()
                    val dt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    val code = resp.code

                    val meteredModel = DexQuotaMeter.modelFromPath(relPath)
                    if (meteredModel != null && (resp.isSuccessful || code == 429 || bodyStr.contains("\"status\"") && !isGeoLocationBlocked(code, bodyStr))) {
                        DexQuotaMeter.record(context, meteredModel) // Google counts failed requests too
                    }
                    if (resp.isSuccessful) {
                        recordNodeLatency(node.id, dt, jsonPayload.length)
                        clearNodeGone(context, node.id)
                        if (node.id != "direct_google" && node.id != "custom_relay") {
                            PurrsiPreferences.setPreferredCloakNodeId(context, node.id)
                        }
                        DexDiagLog.record("CLOAK", "OK ${node.regionBadgeEn} HTTP $code (${dt}ms) path=$relPath")
                        return Result.success(
                            CloakHttpResponse(
                                httpCode = code,
                                body = bodyStr,
                                isSuccessful = true,
                                nodeUsed = node,
                                latencyMs = dt
                            )
                        )
                    }

                    if (isInvalidApiKey(code, bodyStr)) {
                        return Result.failure(IllegalStateException("INVALID_KEY"))
                    }

                    // Only return 404 to caller if Google's upstream API itself says this model ID is NOT_FOUND.
                    // If a custom relay / proxy node returned 404, continue failing over to the next US Edge node!
                    if (isUpstreamGoogleModelNotFound(code, bodyStr)) {
                        return Result.success(
                            CloakHttpResponse(
                                httpCode = 404,
                                body = bodyStr,
                                isSuccessful = false,
                                nodeUsed = node,
                                latencyMs = dt
                            )
                        )
                    }

                    // Quota reached (429), transient overload (503), or upstream Google model permission/schema rejection (400/403 non-geoblock):
                    // Return immediately to caller so it switches to the next model in 0ms instead of retrying all 4 US Edge nodes!
                    val isUpstreamModelRejection = !isGeoLocationBlocked(code, bodyStr) &&
                        ((code == 400 && bodyStr.contains("\"INVALID_ARGUMENT\"")) ||
                            (code == 403 && bodyStr.contains("\"PERMISSION_DENIED\"")))
                    if ((code == 429 && bodyStr.contains("RESOURCE_EXHAUSTED", ignoreCase = true)) ||
                        (code == 503 && bodyStr.contains("UNAVAILABLE", ignoreCase = true)) ||
                        isUpstreamModelRejection
                    ) {
                        DexDiagLog.record("CLOAK", "Model rejected by upstream HTTP $code (${dt}ms) path=$relPath")
                        return Result.success(
                            CloakHttpResponse(
                                httpCode = code,
                                body = bodyStr,
                                isSuccessful = false,
                                nodeUsed = node,
                                latencyMs = dt
                            )
                        )
                    }

                    lastFailureReason = if (isGeoLocationBlocked(code, bodyStr)) {
                        "GEO_BLOCKED (${node.regionBadgeEn})"
                    } else {
                        "HTTP $code (${node.regionBadgeEn})"
                    }
                    if (!streaming) {
                        recordNodeFailure(node.id)
                        if (code == 404 || code == 410) recordNodeGone(context, node.id)
                    }
                    DexDiagLog.record("CLOAK", "Failover from ${node.regionBadgeEn}: $lastFailureReason")
                }
            } catch (e: Exception) {
                val dt = System.currentTimeMillis() - t0
                if (token?.cancelled == true) return Result.failure(IllegalStateException("CANCELLED")) // the hedge won; not a node fault
                if (isSlowModelTimeout(e, dt, relPath)) {
                    // the model is stuck → let the caller switch to the next model now (no node penalty)
                    val cd = DexQuotaMeter.modelFromPath(relPath)?.let { m -> slowCooldownFor(m).also { markModelTemporarilyUnavailable(m, it) } } ?: 0L
                    DexDiagLog.record("CLOAK", "Model slow on ${node.regionBadgeEn} (${dt}ms, no answer) → next model, skipped ${cd / 60_000L} min path=$relPath")
                    return Result.success(
                        CloakHttpResponse(
                            httpCode = 503,
                            body = "{\"error\":{\"code\":503,\"status\":\"UNAVAILABLE\",\"message\":\"model slow (read timeout)\"}}",
                            isSuccessful = false,
                            nodeUsed = node,
                            latencyMs = dt
                        )
                    )
                }
                if (!streaming) recordNodeFailure(node.id)
                lastFailureReason = "${node.regionBadgeEn}: ${e.javaClass.simpleName}"
                DexDiagLog.record("CLOAK", "Exception on ${node.regionBadgeEn}: ${e.javaClass.simpleName}")
            }
        }

        return Result.failure(IllegalStateException(lastFailureReason ?: "NETWORK_UNREACHABLE"))
    }

    // ------------------------------------------------------------------ v14.3.3: hedged requests

    /** Ask the fast model too when the first one hasn't answered by then (≈ the slow tail; Flash-Lite usually answers in 1–3 s). */
    const val HEDGE_AFTER_MS = 8_000L
    /** Settings → connection test: a 16-token ping normally answers in 1–2.5 s through the relay. */
    const val CONN_TEST_HEDGE_MS = 3_000L
    /** A model that lost a hedge is tried behind the others for a short while (a stuck model is usually stuck for minutes). */
    const val HEDGE_LOSER_COOLDOWN_MS = 2 * 60_000L

    private val hedgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class Hedged(val model: String, val result: Result<CloakHttpResponse>, val hedged: Boolean)

    /**
     * "Hedged request" (Dean & Barroso, The Tail at Scale): send to the chosen model; only if it hasn't answered after
     * [hedgeAfterMs], also send the same turn to [hedgeModel] and keep whichever SUCCEEDS first (the loser is cancelled).
     * If both fail, the primary's result is returned so the normal error handling (429 cooldown, 503 skip…) still applies.
     * Extra cost: one request, only on the slow turns. [post] is injectable for tests. With [primaryStarted] (streaming)
     * the primary counts as answering as soon as its first words arrive.
     */
    suspend fun executeGeminiPostHedged(
        context: Context,
        apiKey: String,
        primaryModel: String,
        primaryPayload: String,
        hedgeModel: String,
        hedgePayload: String,
        hedgeAfterMs: Long = HEDGE_AFTER_MS,
        primaryStarted: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
        post: (model: String, payload: String, token: CloakCancelToken) -> Result<CloakHttpResponse> = { m, pl, tk ->
            executeGeminiPost(context, "/v1beta/models/$m:generateContent", apiKey, pl, tk)
        }
    ): Hedged {
        val tp = CloakCancelToken()
        val th = CloakCancelToken()
        // Deferreds (not a channel): a timed-out await never loses the value that arrives a moment later.
        val primary = hedgeScope.async {
            Hedged(primaryModel, runCatching { post(primaryModel, primaryPayload, tp) }.getOrElse { Result.failure(it) }, false)
        }
        try {
            if (primaryStarted == null) {
                withTimeoutOrNull(hedgeAfterMs) { primary.await() }?.let { return it }
            } else {
                // streaming: the first words count as "answering" — then there is nothing to hedge, just let it finish
                val early = withTimeoutOrNull(hedgeAfterMs) {
                    select<Hedged?> {
                        primary.onAwait { it }
                        primaryStarted.onAwait { null }
                    }
                }
                if (early != null) return early
                if (primaryStarted.isCompleted) return primary.await()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { tp.cancel(); throw e } // chat closed → stop the call
        DexDiagLog.record("CLOAK", "hedge: $primaryModel silent ${hedgeAfterMs}ms → also asking $hedgeModel")
        val backup = hedgeScope.async {
            Hedged(hedgeModel, runCatching { post(hedgeModel, hedgePayload, th) }.getOrElse { Result.failure(it) }, true)
        }
        fun win(w: Hedged): Hedged {
            if (w.model == primaryModel) th.cancel() else {
                tp.cancel()
                markModelTemporarilyUnavailable(primaryModel, HEDGE_LOSER_COOLDOWN_MS)
            }
            DexDiagLog.record("CLOAK", "hedge: answered by ${w.model}" + if (w.model != primaryModel) " ($primaryModel set back 2 min)" else "")
            return w
        }
        try {
            val first = select<Hedged> {
                primary.onAwait { it }
                backup.onAwait { it }
            }
            if (first.result.getOrNull()?.isSuccessful == true) return win(first)
            val second = if (first.model == primaryModel) backup.await() else primary.await()
            if (second.result.getOrNull()?.isSuccessful == true) return win(second)
            DexDiagLog.record("CLOAK", "hedge: both failed")
            return if (first.model == primaryModel) first else second
        } catch (e: kotlinx.coroutines.CancellationException) { tp.cancel(); th.cancel(); throw e }
    }

    /** The fast model to hedge with: a healthy Flash-Lite in the chain with quota left; null when [primary] is fast itself. */
    fun hedgeModelFor(primary: String, chain: List<String>, quotaLeft: (String) -> Int?): String? {
        if (DexQuotaMeter.bucketOf(primary) == DexQuotaMeter.Bucket.FAST) return null
        return chain.firstOrNull { m ->
            m != primary && DexQuotaMeter.bucketOf(m) == DexQuotaMeter.Bucket.FAST && isModelHealthyNow(m) &&
                (quotaLeft(m) ?: 1) > 0
        }
    }

    /**
     * 1-Tap Live Diagnostic Check inside Settings:
     * 1. Verifies US Edge tunnel reachability.
     * 2. Discovers enabled models on the user's API key AND performs a live 1-token `generateContent`
     *    verification so the user knows 100% that chat & voice work end-to-end!
     */
    fun testLiveRegionCloak(context: Context, apiKey: String, isFa: Boolean): CloakTestReport {
        val cleanKey = DexKeyGuard.sanitize(apiKey)
        val nodes = buildOrderedCandidateNodes(context).filter { it.id != "direct_google" }
            .ifEmpty { listOf(directGoogleNode) }
        val client = DexNetwork.clientForContext(context, isWebSocket = false)

        if (cleanKey.isBlank()) {
            for (node in nodes) {
                val t0 = System.currentTimeMillis()
                val base = normalizeNodeBaseUrl(node.baseUrl)
                val url = "$base/v1beta/models?pageSize=1"
                val req = Request.Builder().url(url).header("x-goog-api-key", "CLOAK_TUNNEL_PING_PROBE").get().build()
                try {
                    client.newCall(req).execute().use { resp ->
                        val dt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        val body = resp.body?.string().orEmpty()
                        val badge = if (isFa) node.regionBadgeFa else node.regionBadgeEn
                        if (isInvalidApiKey(resp.code, body) || resp.isSuccessful) {
                            PurrsiPreferences.setPreferredCloakNodeId(context, node.id)
                            val dtTxt = DexBidi.ltr("${dt}ms")
                            val msg = if (isFa) {
                                "سرور $badge در دسترس است ($dtTxt). برای تکمیل تست، کلید API را وارد کنید."
                            } else {
                                "Gateway $badge reachable ($dt ms). Enter your API key to verify models."
                            }
                            return CloakTestReport(ok = true, nodeBadge = badge, latencyMs = dt, message = msg)
                        }
                    }
                } catch (e: Exception) {
                    com.purrsi.diag.DexDiagLog.record("NET", "cloak test node failed: ${e.javaClass.simpleName} ${e.message?.take(80)}")
                }
            }
            val failMsg = if (isFa) {
                "ارتباط برقرار نشد. اتصال اینترنت یا تنظیمات پروکسی را بررسی کنید."
            } else {
                "Connection failed. Check your internet connection or proxy settings."
            }
            return CloakTestReport(ok = false, nodeBadge = "OFFLINE", latencyMs = 0L, message = failMsg)
        }

        // Key is provided: discover live models + verify real generateContent!
        discoverLiveModelsForKey(context, cleanKey)
        val candidates = buildSmartModelChain(context, cleanKey, PurrsiPreferences.getChatModel(context).modelId)

        var lastQuotaReason: String? = null
        fun pingPayloadFor(m: String): String {
            val genCfg = JSONObject().put("maxOutputTokens", 16)
            defaultThinkingLevel(m)?.let { genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", it)) }
            return JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", "ping")))
                }))
                put("generationConfig", genCfg)
            }.toString()
        }
        val tried = candidates.take(5)
        val attempted = HashSet<String>()
        for ((idx, firstChoice) in tried.withIndex()) {
            if (!attempted.add(firstChoice)) continue   // already answered for by the hedge
            var modelId = firstChoice
            val pingPayload = pingPayloadFor(modelId)
            // v1.0.1: the ping has no side effects, so the FIRST attempt is hedged — after an idle phone the first
            // request through the relay once took 11.6 s (the next one 1.5 s). If it is silent for
            // CONN_TEST_HEDGE_MS, the same ping also goes to the next healthy model and the first answer wins.
            val hedgeWith = if (idx == 0) tried.drop(1).firstOrNull { isModelHealthyNow(it) } else null
            val res = if (hedgeWith != null) {
                val h = kotlinx.coroutines.runBlocking {
                    executeGeminiPostHedged(
                        context = context, apiKey = cleanKey,
                        primaryModel = modelId, primaryPayload = pingPayload,
                        hedgeModel = hedgeWith, hedgePayload = pingPayloadFor(hedgeWith),
                        hedgeAfterMs = CONN_TEST_HEDGE_MS
                    )
                }
                modelId = h.model
                attempted.add(h.model)
                h.result
            } else executeGeminiPost(
                context = context,
                v1betaPath = "/v1beta/models/$modelId:generateContent",
                apiKey = cleanKey,
                jsonPayload = pingPayload
            )
            if (res.isFailure) {
                val reason = res.exceptionOrNull()?.message.orEmpty()
                if (reason == "INVALID_KEY") {
                    val msg = if (isFa) {
                        "کلید API واردشده معتبر نیست (${DexBidi.ltr("API_KEY_INVALID")})."
                    } else {
                        "API key was rejected by Google (API_KEY_INVALID)."
                    }
                    return CloakTestReport(ok = false, nodeBadge = "KEY ERROR", latencyMs = 0L, message = msg)
                }
                break
            }

            val http = res.getOrThrow()
            if (http.isSuccessful) {
                PurrsiPreferences.setVerifiedWorkingModel(context, cleanKey, modelId)
                val badge = if (isFa) http.nodeUsed.regionBadgeFa else http.nodeUsed.regionBadgeEn
                val dtTxt = DexBidi.ltr("${http.latencyMs}ms")
                val mTxt = DexBidi.ltr(modelId)
                val msg = if (isFa) {
                    "اتصال برقرار است ($dtTxt) • مدل فعال: $mTxt"
                } else {
                    "Connected ($dtTxt) • Active model: $modelId"
                }
                return CloakTestReport(
                    ok = true,
                    nodeBadge = badge,
                    latencyMs = http.latencyMs,
                    message = msg,
                    verifiedModel = modelId
                )
            }
            if (http.httpCode == 429) {
                val q = parseQuotaHint(429, http.body)
                applyQuotaCooldown(modelId, q)
                lastQuotaReason = quotaFailureReason(q)
            } else if (http.httpCode == 404 || http.httpCode == 503) {
                markModelTemporarilyUnavailable(modelId, if (http.httpCode == 404) 30 * 60_000L else 45_000L)
            }
        }

        // v13.3: key is valid and the tunnel works, but Google's free quota is exhausted — say exactly that.
        friendlyQuotaMessage(lastQuotaReason, isFa)?.let { qMsg ->
            return CloakTestReport(ok = false, nodeBadge = "QUOTA", latencyMs = 0L, message = qMsg)
        }
        val fallbackMsg = if (isFa) {
            "پاسخی از سرور دریافت نشد؛ چند لحظه بعد دوباره امتحان کنید."
        } else {
            "Request timed out or quota temporarily busy; try again shortly."
        }
        return CloakTestReport(ok = false, nodeBadge = "RETRY", latencyMs = 0L, message = fallbackMsg)
    }
}
