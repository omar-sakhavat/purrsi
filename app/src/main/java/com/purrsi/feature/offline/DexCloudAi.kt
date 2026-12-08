package com.purrsi.feature.offline

import android.content.Context
import android.util.Base64
import com.purrsi.data.PurrsiPreferences
import com.purrsi.diag.DexDiagLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/**
 * v13.14 — free backup brain: Cloudflare Workers AI on the owner's own relay (10,000 free Neurons a day, no card).
 * Used only when the Gemini free quota is used up or Gemini can't be reached:
 *  • chat  → Llama 4 Scout (good Persian), ~25 Neurons per compact Purrsi turn
 *  • voice → Whisper large-v3-turbo transcription (~1 s, very good Persian), then chat
 */
object DexCloudAi {
    private val JSON = "application/json; charset=utf-8".toMediaType()
    @Volatile private var exhaustedDay: Long = -1L

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .build()
    }

    private fun utcDay(): Long = LocalDate.now(ZoneOffset.UTC).toEpochDay()

    /** Pure (unit-tested): the relay endpoint for an AI route, or "" when there is no relay. */
    fun endpoint(relayBase: String, route: String): String =
        if (relayBase.isBlank()) "" else relayBase.trimEnd('/') + "/ai/" + route.trimStart('/')

    fun isAvailable(c: Context): Boolean =
        PurrsiPreferences.isCloudBackupEnabled(c) &&
            PurrsiPreferences.getRelayBaseUrl(c).isNotBlank() &&
            exhaustedDay != utcDay()

    private fun post(c: Context, route: String, body: JSONObject): Result<JSONObject> {
        val url = endpoint(PurrsiPreferences.getRelayBaseUrl(c), route)
        if (url.isBlank()) return Result.failure(IllegalStateException("NO_RELAY"))
        return runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", "okhttp/4.12.0 Purrsi")
                .post(body.toString().toRequestBody(JSON))
                .build()
            client.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (resp.code == 429) {
                    exhaustedDay = utcDay() // the free daily Neurons are used up; resets 00:00 UTC
                    throw IllegalStateException("CF_QUOTA")
                }
                if (!resp.isSuccessful) throw IllegalStateException("CF_HTTP_${resp.code}")
                JSONObject(txt)
            }
        }.onFailure { DexDiagLog.record("CFAI", "$route failed: ${it.message ?: it.javaClass.simpleName}") }
    }

    /** Persona + today's facts + the few action tags that matter, kept short so each turn costs few Neurons. */
    fun compactSystemPrompt(c: Context, allowPhoneControl: Boolean, userText: String? = null): String = buildString {
        append(PurrsiPreferences.getSystemPrompt(c).take(900))
        append("\nReply briefly (1-3 short sentences) in the user's language. Persian users may speak Dari; answer in natural Persian.")
        runCatching { append("\n").append(com.purrsi.feature.today.DexTodayContext.promptLine(c).take(1400)) }
        // v13.15: the few memories that matter for this message (+ when to save new ones)
        if (com.purrsi.feature.control.DexPhoneControl.locked(c)) {
            append("\nTHE PHONE IS LOCKED: never reveal personal information and never try to unlock the phone.")
        } else runCatching {
            val mem = com.purrsi.feature.memory.DexMemory.promptBlock(c, userText, 700)
            if (mem.isNotBlank()) append("\n").append(mem)
            if (allowPhoneControl) append("\n").append(com.purrsi.feature.memory.DexMemory.instruction(c))
        }
        // v13.15: the user explicitly asked for a smart notification summary → attach the digest to this one request
        if (userText != null && com.purrsi.feature.notifs.DexNotifDigest.wantsSmartSummary(userText)) runCatching {
            val fa = userText.any { it.code in 0x0600..0x06FF }
            append("\n").append(com.purrsi.feature.notifs.DexNotifDigest.aiInstruction(fa))
            append("\n").append(com.purrsi.feature.notifs.DexNotifDigest.aiContext(c, fa, 30))
        }
        append("\nLocal time: ").append(java.text.SimpleDateFormat("HH:mm, EEEE", java.util.Locale.US).format(java.util.Date()))
        if (allowPhoneControl) {
            append(
                """
To act on the phone, append ONE tag at the end of your reply:
[ACTION:TIMER:Seconds:Label] [ACTION:TIMER_STOP] [ACTION:STOPWATCH:START|STOP|LAP|RESET] [ACTION:ALARM:HH:MM:Label]
[ACTION:REMINDER:Minutes:Title] [ACTION:FLASHLIGHT:ON|OFF] [ACTION:OPEN_APP:AppName] [ACTION:YOUTUBE:query]
[ACTION:WEB:query] [ACTION:MAPS:destination] [ACTION:VOLUME:UP|DOWN|MUTE] [ACTION:MEDIA:PLAY_PAUSE|NEXT|PREV]
[ACTION:NOTE:text] [ACTION:REMEMBER:category|fact] [ACTION:DIAL:number] [ACTION:TRANSLATE:LangCode:translation] [ACTION:CAPTIONS:MIC|MEDIA|OFF]
Only add a tag when the user clearly asks for that action."""
            )
        }
    }

    /** [history]: (isUser, text), oldest first, last one is the user's message. */
    suspend fun chat(
        c: Context,
        system: String,
        history: List<Pair<Boolean, String>>,
        maxTokens: Int = 450
    ): Result<String> = withContext(Dispatchers.IO) {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.takeLast(8).forEach { (user, text) ->
            if (text.isNotBlank()) msgs.put(JSONObject().put("role", if (user) "user" else "assistant").put("content", text.take(2_000)))
        }
        post(c, "chat", JSONObject().put("messages", msgs).put("max_tokens", maxTokens)).mapCatching { o ->
            val t = o.optString("text", "").trim()
            if (t.isBlank()) throw IllegalStateException("CF_EMPTY")
            DexDiagLog.record("CFAI", "chat ok via ${o.optString("model").substringAfterLast('/')}")
            t
        }
    }

    data class Heard(val text: String, val lang: String)

    /** Speech → text (WAV or AAC/ADTS). [lang] "fa"/"en"/… or null to auto-detect. */
    suspend fun transcribe(c: Context, audio: ByteArray, lang: String?, prompt: String? = null): Result<Heard> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("audio", Base64.encodeToString(audio, Base64.NO_WRAP))
        if (!lang.isNullOrBlank()) body.put("language", lang)
        if (!prompt.isNullOrBlank()) body.put("prompt", prompt.take(200))
        post(c, "stt", body).map {
            Heard(
                it.optString("text", "").replace('ي', 'ی').replace('ك', 'ک').trim(),
                it.optString("language", lang.orEmpty()).lowercase().take(2)
            )
        }
    }
}
