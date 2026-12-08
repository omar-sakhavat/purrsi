package com.purrsi.feature.translate

import android.content.Context
import android.util.Base64
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.today.DexTranslatorLangs
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiRegionCloakEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/**
 * v13.13 (wave 4) — island translator + live captions.
 *
 *  - quick phrase: «ترجمه کن … به انگلیسی» → Purrsi says the translation and the island shows it
 *    (`[ACTION:TRANSLATE:en:…]`, no extra request — the voice/chat model already produced the text);
 *  - conversation: `[ACTION:INTERPRETER:xx]` switches the running voice loop into the two-way interpreter;
 *  - live captions: ~4–7 s audio chunks (mic or phone playback) → Gemini (free tier) → original + Persian.
 *
 * Everything that can be pure is pure (unit-tested on the JVM).
 */
enum class CaptionSource { MIC, MEDIA }

data class CaptionLine(
    val id: Long,
    val original: String,
    val translated: String,
    val lang: String,
    val ts: Long
)

data class CaptionState(
    val active: Boolean = false,
    val source: CaptionSource = CaptionSource.MIC,
    val lines: List<CaptionLine> = emptyList(),
    /** Speech-level energy in the current 100 ms frame. */
    val hearing: Boolean = false,
    /** A chunk is on its way to Gemini. */
    val busy: Boolean = false,
    val error: String? = null,
    val startedAt: Long = 0L
) {
    val last: CaptionLine? get() = lines.lastOrNull()
}

data class TranslatedEvent(val id: Long, val target: String, val text: String)

object DexTranslate {

    // ------------------------------------------------------------------ languages
    private val langWords: List<Pair<String, List<String>>> = listOf(
        "en" to listOf("انگلیسی", "انگلیش", "english"),
        "ar" to listOf("عربی", "arabic"),
        "tr" to listOf("ترکی", "ترکیه", "استانبولی", "turkish"),
        "ur" to listOf("اردو", "urdu"),
        "ps" to listOf("پشتو", "پښتو", "pashto", "pushto"),
        "ru" to listOf("روسی", "russian"),
        "de" to listOf("آلمانی", "german"),
        "fr" to listOf("فرانسوی", "فرانسه", "french"),
        "zh" to listOf("چینی", "chinese", "mandarin"),
        "hi" to listOf("هندی", "hindi"),
        "uz" to listOf("ازبکی", "uzbek"),
        "es" to listOf("اسپانیایی", "اسپانیولی", "spanish"),
        "fa" to listOf("فارسی", "دری", "persian", "farsi", "dari")
    )

    /** First language named in [text] (whole words only, so «دریا» is not «دری»), or null. */
    fun langFromSpoken(text: String): String? {
        val tokens = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }.toSet()
        if (tokens.isEmpty()) return null
        return langWords.firstOrNull { (_, words) -> words.any { it in tokens } }?.first
    }

    fun langName(code: String, fa: Boolean): String {
        val l = DexTranslatorLangs.all.firstOrNull { it.code == code } ?: return code.uppercase()
        return if (fa) l.fa else l.en
    }

    /** Interpreter partner language: a known code different from the user's own language. */
    fun interpreterCode(raw: String, homeFa: Boolean): String {
        val home = if (homeFa) "fa" else "en"
        val c = raw.trim().lowercase().take(2)
        val known = DexTranslatorLangs.all.any { it.code == c }
        return when {
            !known -> langFromSpoken(raw)?.takeIf { it != home } ?: (if (homeFa) "en" else "fa")
            c == home -> if (homeFa) "en" else "fa"
            else -> c
        }
    }

    /** `[ACTION:TRANSLATE:en:Hello: world]` payload → ("en", "Hello: world"); unknown language → ("", text). */
    fun parseTranslatePayload(payload: String): Pair<String, String>? {
        val p = payload.trim()
        if (p.isEmpty()) return null
        val i = p.indexOf(':')
        if (i in 2..5) {
            val code = p.substring(0, i).trim().lowercase()
            if (code.matches(Regex("[a-z]{2,3}(-[a-z]{2})?"))) {
                val t = p.substring(i + 1).trim()
                return if (t.isEmpty()) null else code.take(2) to t
            }
        }
        return "" to p
    }

    /** Voice / text command about live captions → "MIC", "MEDIA", "OFF" or null when it is not about captions. */
    fun parseCaptionCommand(text: String): String? {
        val l = text.lowercase()
        if (!(l.contains("زیرنویس") || l.contains("caption") || l.contains("subtitle"))) return null
        return when {
            listOf("خاموش", "قطع", "ببند", "بسته", "بس کن", "تمام", "stop", " off", "close", "disable").any { l.contains(it) } -> "OFF"
            listOf("ویدیو", "ویدئو", "فیلم", "یوتیوب", "صدای گوشی", "صدای موبایل", "video", "youtube", "media", "phone audio").any { l.contains(it) } -> "MEDIA"
            else -> "MIC"
        }
    }

    // ------------------------------------------------------------------ audio chunking (16 kHz mono PCM16)
    const val SAMPLE_RATE = 16_000
    /** 100 ms of PCM16 mono. */
    const val FRAME_BYTES = 3_200
    const val MIN_CHUNK_FRAMES = 35   // 3.5 s
    const val MAX_CHUNK_FRAMES = 70   // 7 s

    fun rms(pcm: ByteArray, len: Int): Float {
        val n = (len / 2).coerceAtMost(pcm.size / 2)
        if (n <= 0) return 0f
        var sum = 0.0
        var i = 0
        while (i < n) {
            val s = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xFF)).toShort().toInt()
            sum += (s * s).toDouble()
            i++
        }
        return sqrt(sum / n).toFloat()
    }

    /** Slow-rising, fast-falling noise floor. */
    fun updateNoiseFloor(floor: Float, rms: Float): Float = when {
        floor <= 0f -> rms
        rms < floor -> floor * 0.7f + rms * 0.3f
        else -> floor * 0.995f + rms * 0.005f
    }

    fun speechThreshold(floor: Float): Float = maxOf(floor * 3f, 450f)
    private fun quietThreshold(floor: Float): Float = maxOf(floor * 2.2f, 260f)

    /** Cut the running chunk at a pause once it is long enough, or force it at [MAX_CHUNK_FRAMES]. */
    fun shouldCut(frames: Int, lastRms: Float, floor: Float): Boolean =
        frames >= MAX_CHUNK_FRAMES || (frames >= MIN_CHUNK_FRAMES && lastRms < quietThreshold(floor))

    /** At least ~0.4 s of speech-level frames — otherwise the chunk is not worth a request. */
    fun hasSpeech(rmsFrames: List<Float>, floor: Float): Boolean =
        rmsFrames.count { it > speechThreshold(floor) } >= 4

    fun buildWav(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val byteRate = sampleRate * 2
        return ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(sampleRate); putInt(byteRate); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size); put(pcm)
        }.array()
    }

    // ------------------------------------------------------------------ caption lines
    fun appendLine(lines: List<CaptionLine>, line: CaptionLine, max: Int = 8): List<CaptionLine> {
        if (line.original.isBlank()) return lines
        val prev = lines.lastOrNull()
        if (prev != null && norm(prev.original) == norm(line.original)) return lines
        return (lines + line).takeLast(max)
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Gemini caption reply `{"lang":"en","text":"…","translation":"…"}` (fences tolerated) →
     * (lang, original, translation-or-empty) or null when there was no speech.
     */
    fun parseCaptionReply(raw: String, target: String): Triple<String, String, String>? {
        val a = raw.indexOf('{')
        val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        val o = runCatching { JSONObject(raw.substring(a, b + 1)) }.getOrNull() ?: return null
        val text = o.optString("text").trim()
        if (text.isBlank() || text.contains("[SILENCE]", ignoreCase = true)) return null
        val lang = o.optString("lang").trim().lowercase().take(2)
        var tr = o.optString("translation").ifBlank { o.optString(target) }.trim()
        if (lang == target || norm(tr) == norm(text)) tr = ""
        return Triple(lang, text, tr)
    }

    fun captionPrompt(target: String, previous: String): String {
        val targetName = DexTranslatorLangs.byCode(target).englishName
        return buildString {
            append("You write LIVE CAPTIONS. Transcribe the human speech in this short audio clip exactly, in its original language and script, ")
            append("then translate it into natural $targetName.\n")
            append("Reply with ONLY this JSON: {\"lang\":\"<ISO-639-1 code of the speech>\",\"text\":\"<transcript>\",\"translation\":\"<$targetName translation, or empty if the speech is already $targetName>\"}.\n")
            append("Music, noise or no clear words → {\"lang\":\"\",\"text\":\"\",\"translation\":\"\"}. Never invent words, never answer the speaker.")
            if (previous.isNotBlank()) append("\nPrevious caption (context only, do not repeat it): ").append(previous.take(240))
        }
    }

    fun translatePrompt(target: String): String {
        val targetName = DexTranslatorLangs.byCode(target).englishName
        return "Translate the user's text into natural $targetName. Output ONLY the translation — no quotes, notes or transliteration. " +
            "If it is already $targetName, translate it into Persian instead."
    }

    // ------------------------------------------------------------------ Gemini (free tier, same cloaked REST route as voice)
    fun geminiKey(c: Context): String {
        val k = PurrsiPreferences.getApiKey(c)
        if (k.isNotBlank() && !k.startsWith("gsk_") && !k.startsWith("sk-or-")) return k
        val alt = PurrsiPreferences.getNoVpnAltKey(c)
        if (alt.isNotBlank() && !alt.startsWith("gsk_") && !alt.startsWith("sk-or-")) return alt
        return ""
    }

    fun isFa(c: Context): Boolean = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    fun friendlyError(c: Context, reason: String): String {
        val fa = isFa(c)
        GeminiRegionCloakEngine.friendlyQuotaMessage(reason, fa)?.let { return it }
        return when (reason) {
            "NO_KEY" -> if (fa) "برای ترجمه و زیرنویس، کلید رایگان جمنای را در تنظیمات وارد کنید." else "Add your free Gemini key in Settings first."
            "INVALID_KEY" -> if (fa) "کلید جمنای معتبر نیست؛ در تنظیمات درستش کنید." else "Invalid Gemini key — check Settings."
            "OFFLINE" -> if (fa) "اینترنت نیست. برای زیرنویس آفلاین «بستهٔ گفتار آفلاین» و برای ترجمهٔ آفلاین بستهٔ زبان را (وقتی آنلاین شدید) دانلود کنید."
                else "No internet. Download the offline speech pack (captions) and the language pack (translation) while online."
            "OFFLINE_MISSING" -> if (fa) "برای ترجمهٔ بدون اینترنت، بستهٔ این زبان را در کارت مترجم دانلود کنید (پشتو آفلاین ندارد)."
                else "To translate offline, download this language in the translator card (Pashto has no offline pack)."
            else -> if (fa) "ارتباط با جمنای برقرار نشد؛ اینترنت را بررسی کنید." else "Couldn't reach Gemini — check the connection."
        }
    }

    private suspend fun postGemini(
        c: Context,
        system: String,
        parts: JSONArray,
        json: Boolean,
        maxTokens: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = geminiKey(c)
        if (key.isBlank()) return@withContext Result.failure(IllegalStateException("NO_KEY"))
        var lastErr = "NET_ERR"
        for (model in GeminiRegionCloakEngine.buildVoiceFastModelChain(c, key).take(4)) {
            val gen = JSONObject().put("maxOutputTokens", maxTokens).put("temperature", 0.2)
            if (json) gen.put("responseMimeType", "application/json")
            GeminiRegionCloakEngine.defaultThinkingLevel(model)?.let { gen.put("thinkingConfig", JSONObject().put("thinkingLevel", it)) }
            val payload = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", gen)
            val res = GeminiRegionCloakEngine.executeGeminiPost(c, "/v1beta/models/$model:generateContent", key, payload.toString())
            if (res.isFailure) {
                val msg = res.exceptionOrNull()?.message.orEmpty()
                if (msg == "INVALID_KEY") return@withContext Result.failure(IllegalStateException("INVALID_KEY"))
                lastErr = msg.ifBlank { "NET_ERR" }
                break
            }
            val http = res.getOrThrow()
            if (http.isSuccessful) {
                val txt = GeminiChatClient.extractGeminiText(http.body).orEmpty()
                PurrsiPreferences.setVerifiedWorkingModel(c, key, model)
                return@withContext Result.success(txt)
            }
            lastErr = "HTTP ${http.httpCode}"
            when (http.httpCode) {
                429 -> {
                    val q = GeminiRegionCloakEngine.parseQuotaHint(429, http.body)
                    GeminiRegionCloakEngine.applyQuotaCooldown(model, q)
                    lastErr = GeminiRegionCloakEngine.quotaFailureReason(q)
                }
                404, 503 -> GeminiRegionCloakEngine.markModelTemporarilyUnavailable(model, if (http.httpCode == 404) 30 * 60_000L else 45_000L)
                400, 401, 403 -> if (GeminiRegionCloakEngine.isInvalidApiKey(http.httpCode, http.body)) {
                    return@withContext Result.failure(IllegalStateException("INVALID_KEY"))
                }
            }
        }
        Result.failure(IllegalStateException(lastErr))
    }

    /** One caption chunk → a line (null = no speech in it). */
    suspend fun transcribeChunk(
        c: Context,
        wav: ByteArray,
        target: String,
        previous: String,
        mimeType: String = "audio/wav"
    ): Result<CaptionLine?> {
        val parts = JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", mimeType).put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))
            .put(JSONObject().put("text", "Caption this clip now."))
        val r = postGemini(c, captionPrompt(target, previous), parts, json = true, maxTokens = 500)
        return r.map { raw ->
            val p = parseCaptionReply(raw, target)
            DexDiagLog.record("CAPTIONS", "chunk ${wav.size}B $mimeType → ${if (p == null) "no speech" else "${p.first} ${p.second.length}ch"}")
            p?.let { (lang, text, tr) -> CaptionLine(DexCaptions.nextId(), text, tr, lang, System.currentTimeMillis()) }
        }
    }

    /**
     * Typed text → translation (the card's quick box, the island translator).
     * v13.14: no internet → ML Kit on the phone; Gemini failed (quota/region) → ML Kit, then the free Cloudflare AI.
     */
    suspend fun translateText(c: Context, text: String, target: String): Result<String> {
        if (text.isBlank()) return Result.success("")
        val offline = com.purrsi.feature.offline.DexOfflineTranslate
        if (!com.purrsi.net.DexConnectivity.isOnline(c)) {
            val off = offline.translate(text, target)
            if (off.isSuccess) {
                DexDiagLog.record("TRANSLATE", "offline ML Kit → $target")
                return off
            }
            val why = if (off.exceptionOrNull()?.message == "OFFLINE_MISSING") "OFFLINE_MISSING" else "OFFLINE"
            return Result.failure(IllegalStateException(why))
        }
        val r = postGemini(c, translatePrompt(target), JSONArray().put(JSONObject().put("text", text.take(2_000))), json = false, maxTokens = 700)
            .map { it.trim().removeSurrounding("\"").trim() }
        if (r.isSuccess || r.exceptionOrNull()?.message == "INVALID_KEY") return r
        offline.translate(text, target).onSuccess { return Result.success(it) }
        if (com.purrsi.feature.offline.DexCloudAi.isAvailable(c)) {
            com.purrsi.feature.offline.DexCloudAi.chat(c, translatePrompt(target), listOf(true to text.take(2_000)), 700)
                .onSuccess { return Result.success(it.trim().removeSurrounding("\"").trim()) }
        }
        return r
    }

    /**
     * v13.14 — captions when Gemini can't: the free Cloudflare Whisper online, or the Vosk pack offline; the
     * translation comes from ML Kit (offline) or Cloudflare AI. Failure → the caller's normal error handling.
     */
    suspend fun backupCaption(c: Context, pcm: ByteArray, upload: ByteArray, target: String, previous: String): Result<CaptionLine?> {
        val online = com.purrsi.net.DexConnectivity.isOnline(c)
        val cf = com.purrsi.feature.offline.DexCloudAi
        var text: String? = null
        var lang = ""
        if (online && cf.isAvailable(c)) {
            cf.transcribe(c, upload, null, previous.takeIf { it.isNotBlank() }).onSuccess { text = it.text; lang = it.lang }
        }
        if (text == null) {
            val stt = com.purrsi.feature.offline.DexOfflineStt
            val sttLang = stt.chooseLang(com.purrsi.feature.offline.DexOfflinePacks.installedLangs(c), isFa(c))
            if (sttLang != null) {
                text = withContext(Dispatchers.Default) { runCatching { stt.transcribe(c, pcm, sttLang) }.getOrNull() }
                lang = sttLang
            }
        }
        val heard = text ?: return Result.failure(IllegalStateException(if (online) "BACKUP_FAILED" else "OFFLINE"))
        if (heard.isBlank()) return Result.success(null)
        if (lang.isBlank()) lang = com.purrsi.feature.offline.DexOfflineTranslate.guessSource(heard)
        var tr = ""
        if (lang != target) {
            tr = com.purrsi.feature.offline.DexOfflineTranslate.translate(heard, target, lang).getOrNull().orEmpty()
            if (tr.isBlank() && online && cf.isAvailable(c)) {
                tr = cf.chat(c, translatePrompt(target), listOf(true to heard), 400).getOrNull().orEmpty().trim().removeSurrounding("\"")
            }
            if (norm(tr) == norm(heard)) tr = ""
        }
        DexDiagLog.record("CAPTIONS", "backup chunk → $lang ${heard.length}ch tr=${tr.length}ch")
        return Result.success(CaptionLine(DexCaptions.nextId(), heard, tr, lang, System.currentTimeMillis()))
    }

    // ------------------------------------------------------------------ island events / history
    private val _events = MutableStateFlow<TranslatedEvent?>(null)
    val events: StateFlow<TranslatedEvent?> = _events
    private var eventId = 0L

    @Synchronized
    fun announce(c: Context, target: String, text: String) {
        _events.value = TranslatedEvent(++eventId, target, text.take(400))
        runCatching {
            val p = c.getSharedPreferences("purr_translate", Context.MODE_PRIVATE)
            val arr = runCatching { JSONArray(p.getString("hist", "[]")) }.getOrDefault(JSONArray())
            val out = JSONArray().put(JSONObject().put("t", target).put("x", text.take(400)).put("ts", System.currentTimeMillis()))
            for (i in 0 until minOf(arr.length(), 9)) out.put(arr.get(i))
            p.edit().putString("hist", out.toString()).apply()
        }
    }

    // ------------------------------------------------------------------ interpreter switch requests
    private data class Pending(val code: String, val at: Long)
    private val pending = AtomicReference<Pending?>(null)
    private val _interpreterRequests = MutableStateFlow(0L)
    /** Bumps whenever a new interpreter request arrives (the overlay starts voice if it is not running). */
    val interpreterRequests: StateFlow<Long> = _interpreterRequests

    /** [code] = partner language, or "OFF". Valid for 20 s. */
    fun requestInterpreter(code: String) {
        pending.set(Pending(code, System.currentTimeMillis()))
        _interpreterRequests.value = _interpreterRequests.value + 1
    }

    fun takePendingInterpreter(now: Long = System.currentTimeMillis()): String? {
        val p = pending.getAndSet(null) ?: return null
        return if (now - p.at <= 20_000L) p.code else null
    }

    fun hasPendingInterpreter(): Boolean = pending.get() != null
}
