package com.purrsi.feature.today

import android.content.Context
import android.util.Base64
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.GeminiRegionCloakEngine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v13.11.1 — Purrsi's OWN voice for the offline reminders (adhan, sehri, iftar).
 *
 * Also the island-timer "time's up" line (v13.12).
 * Most phones have no Persian voice in their offline TTS engine (Google TTS has no `fa`), so the v13.9 reminders were
 * silent. The set of reminder sentences is small and known in advance (≈ 2 per enabled prayer + sehri + iftar), so
 * while the phone is online we synthesize each one ONCE with the free Gemini TTS chain in the user's chosen Purrsi
 * voice and keep it as a WAV in app storage. At reminder time the clip plays fully offline. Clips are keyed by
 * voice + sentence, so changing the voice, the lead time or the language simply produces new clips (old ones pruned).
 */
object DexVoiceClips {
    private const val DIR = "voice_clips"
    private const val PREFS = "purr_voice_clips"
    private const val K_ROUTE = "route"
    private const val K_LAST_TRY = "last_try"
    private const val RETRY_GAP_MS = 15 * 60_000L
    private const val MAX_PER_RUN = 6
    private const val GAP_BETWEEN_MS = 6_500L // stay far below free-tier per-minute limits
    private val ROUTES = listOf("gen:gemini-3.8-flash-tts", "inter:gemini-3.8-flash-lite-tts", "gen:gemini-2.5-flash-preview-tts")
    private val running = AtomicBoolean(false)

    // ---------------------------------------------------------------- pure helpers (unit-tested)

    private val faOnes = arrayOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
    private val faTeens = arrayOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
    private val faTens = arrayOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")

    /** 0–99 in Persian words (enough for reminder lead times). */
    fun faWords(n: Int): String = when {
        n <= 0 -> "صفر"
        n < 10 -> faOnes[n]
        n < 20 -> faTeens[n - 10]
        n < 100 -> if (n % 10 == 0) faTens[n / 10] else faTens[n / 10] + " و " + faOnes[n % 10]
        n == 100 -> "صد"
        else -> n.toString()
    }

    /** What we actually send to TTS: Persian sentences get their numbers spelled out so they are read naturally. */
    fun ttsInput(text: String, isFa: Boolean): String =
        if (!isFa) text else Regex("[0-9۰-۹]+").replace(text) { m ->
            val n = m.value.map { if (it in '۰'..'۹') '0' + (it - '۰') else it }.joinToString("").toIntOrNull()
            if (n == null || n > 100) m.value else faWords(n)
        }

    fun key(voice: String, text: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest("v1|$voice|$text".toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }.take(24)
    }

    /** Every reminder sentence the current settings can speak. [first] (e.g. the next reminder) is put in front. */
    fun wantedTexts(
        adhan: AdhanSettings, ramadan: RamadanSettings, isFa: Boolean, afghan: Boolean, first: String? = null,
        extra: List<String> = emptyList()
    ): List<String> {
        val out = LinkedHashSet<String>()
        if (adhan.enabled && adhan.voice) {
            for (slot in AdhanPrayers) {
                if (slot !in adhan.slots) continue
                if (adhan.leadMinutes > 0) out += DexAdhan.spokenText(slot, true, adhan.leadMinutes, isFa, afghan)
                if (adhan.onTime) out += DexAdhan.spokenText(slot, false, adhan.leadMinutes, isFa, afghan)
            }
        }
        if (ramadan.auto && ramadan.iftarVoice) {
            if (ramadan.sehriLead > 0) out += DexRamadan.sehriText(ramadan.sehriLead, isFa)
            out += DexRamadan.iftarText(isFa)
        }
        out += extra
        val list = out.toList()
        return if (first != null && first in out) listOf(first) + (list - first) else list
    }

    /** PCM16 mono → WAV bytes. */
    fun wav(pcm: ByteArray, rate: Int): ByteArray {
        val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + pcm.size); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
        b.putInt(rate); b.putInt(rate * 2); b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(pcm.size); b.put(pcm)
        return b.array()
    }

    /** Raw Gemini audio (WAV or bare PCM16 @ 24 kHz) → (pcm, rate). */
    fun unwrap(bytes: ByteArray, defaultRate: Int = 24_000): Pair<ByteArray, Int> {
        if (bytes.size > 44 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte()
        ) {
            val rate = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int.takeIf { it in 8000..48000 } ?: defaultRate
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val len = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (bytes[pos] == 'd'.code.toByte() && bytes[pos + 1] == 'a'.code.toByte() &&
                    bytes[pos + 2] == 't'.code.toByte() && bytes[pos + 3] == 'a'.code.toByte()
                ) {
                    val start = pos + 8
                    return bytes.copyOfRange(start, (start + len).coerceIn(start, bytes.size)) to rate
                }
                if (len <= 0) break
                pos += 8 + len
            }
            return bytes.copyOfRange(44, bytes.size) to rate
        }
        return bytes to defaultRate
    }

    // ---------------------------------------------------------------- storage

    private fun dir(c: Context) = File(c.filesDir, DIR).apply { mkdirs() }
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun voice(c: Context) = runCatching { PurrsiPreferences.getVoiceOption(c).voiceName }.getOrDefault("Puck")
    private fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    fun fileFor(c: Context, text: String): File = File(dir(c), key(voice(c), text) + ".wav")

    fun wanted(c: Context, first: String? = null): List<String> = runCatching {
        wantedTexts(
            DexAdhan.settings(c), DexFaithPrefs.ramadan(c), isFa(c), DexDayPrefs.isAfghanCalendar(c), first,
            extra = listOf(com.purrsi.feature.island.DexTimers.doneText(isFa(c))) + // v13.12 island timer
                com.purrsi.feature.offline.DexOfflinePhrases.all(isFa(c)) // v13.14 offline voice
        )
    }.getOrDefault(emptyList())

    /** (ready, total) for the settings card. */
    fun status(c: Context): Pair<Int, Int> {
        val w = wanted(c)
        return w.count { fileFor(c, it).let { f -> f.exists() && f.length() > 1000 } } to w.size
    }

    fun hasKey(c: Context) = runCatching { PurrsiPreferences.getApiKey(c).isNotBlank() }.getOrDefault(false)

    // ---------------------------------------------------------------- synthesis

    /** Blocking. Synthesizes [text] with the free Gemini TTS chain and saves the clip; null when offline / no key / failed. */
    fun synthesize(c: Context, text: String): File? = synthesizeTo(c, text, fileFor(c, text))

    /** v13.15: same, into any file (the morning brief keeps its own daily clip outside the pruned clip folder). */
    fun synthesizeTo(c: Context, text: String, out: File, voiceOverride: String? = null): File? {
        val apiKey = runCatching { PurrsiPreferences.getApiKey(c) }.getOrDefault("")
        if (apiKey.isBlank()) return null
        val voiceName = voiceOverride ?: voice(c)
        val input = ttsInput(text, isFa(c))
        val saved = prefs(c).getString(K_ROUTE, null)
        val order = LinkedHashSet<String>().apply { if (saved != null) add(saved); addAll(ROUTES) }
        for (route in order) {
            val model = route.substringAfter(":")
            val raw = runCatching {
                if (route.startsWith("gen:")) genTts(c, apiKey, model, voiceName, input) else interTts(c, apiKey, model, voiceName, input)
            }.getOrNull() ?: continue
            if (raw.size < 2000) continue
            val (pcm, rate) = unwrap(raw)
            if (pcm.size < 2000) continue
            val f = out
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            runCatching { tmp.writeBytes(wav(pcm, rate)); tmp.renameTo(f) }.onFailure { tmp.delete(); return null }
            prefs(c).edit().putString(K_ROUTE, route).apply()
            DexDiagLog.record("VOICECLIP", "saved ${f.name} via $route (${pcm.size}B @$rate)")
            return f
        }
        DexDiagLog.record("VOICECLIP", "synth failed for all routes")
        return null
    }

    private fun genTts(c: Context, key: String, model: String, voiceName: String, text: String): ByteArray? {
        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))))
            .put(
                "generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))))
            ).toString()
        val res = GeminiRegionCloakEngine.executeGeminiPost(c, "/v1beta/models/$model:generateContent", key, payload).getOrNull() ?: return null
        if (!res.isSuccessful) return null
        val b64 = JSONObject(res.body).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
            ?.optJSONArray("parts")?.optJSONObject(0)?.optJSONObject("inlineData")?.optString("data", "").orEmpty()
        return if (b64.isBlank()) null else Base64.decode(b64, Base64.DEFAULT)
    }

    private fun interTts(c: Context, key: String, model: String, voiceName: String, text: String): ByteArray? {
        val payload = JSONObject()
            .put("model", model)
            .put(
                "input", JSONArray().put(
                    JSONObject().put("type", "user_input").put(
                        "content", JSONArray().put(
                            JSONObject().put("type", "text").put("text", text).put(
                                "annotations",
                                JSONArray().put(JSONObject().put("type", "speech_metadata").put("style", "warm, gentle, calm reminder"))
                            )
                        )
                    )
                )
            )
            .put("response_format", JSONObject().put("type", "audio"))
            .put("generation_config", JSONObject().put("speech_config", JSONArray().put(JSONObject().put("voice", voiceName))))
            .toString()
        val res = GeminiRegionCloakEngine.executeGeminiPost(c, "/v1beta/interactions", key, payload).getOrNull() ?: return null
        if (!res.isSuccessful) return null
        val trimmed = res.body.trim()
        val root = (if (trimmed.startsWith("[")) JSONArray(trimmed).optJSONObject(0) else JSONObject(trimmed)) ?: return null
        var b64 = root.optJSONObject("output_audio")?.optString("data", "").orEmpty()
        if (b64.isBlank()) {
            val steps = root.optJSONArray("steps")
            loop@ for (s in 0 until (steps?.length() ?: 0)) {
                val content = steps!!.optJSONObject(s)?.optJSONArray("content") ?: continue
                for (i in 0 until content.length()) {
                    val d = content.optJSONObject(i)?.optString("data", "").orEmpty()
                    if (d.isNotBlank()) { b64 = d; break@loop }
                }
            }
        }
        return if (b64.isBlank()) null else Base64.decode(b64, Base64.DEFAULT)
    }

    /**
     * Fire-and-forget: makes sure every wanted clip exists (a few per run, spaced out), prunes stale ones.
     * Safe to call often — it is a no-op when everything is ready, there is no key, or it tried recently.
     */
    fun ensureAsync(c: Context, first: String? = null, force: Boolean = false) {
        val app = c.applicationContext
        if (!running.compareAndSet(false, true)) return
        Thread({
            try { ensureBlocking(app, first, force) } catch (t: Throwable) {
                DexDiagLog.record("VOICECLIP", "ensure crashed: ${t.javaClass.simpleName}")
            } finally { running.set(false) }
        }, "purr-voice-clips").apply { isDaemon = true }.start()
    }

    private fun ensureBlocking(c: Context, first: String?, force: Boolean) {
        val wanted = wanted(c, first)
        val keep = wanted.map { fileFor(c, it).name }.toSet()
        // prune clips no setting can speak any more (voice / lead / language changed) + broken temp files
        dir(c).listFiles()?.forEach { f -> if (f.name !in keep) f.delete() }
        val missing = wanted.filter { fileFor(c, it).let { f -> !f.exists() || f.length() < 1000 } }
        if (missing.isEmpty() || !hasKey(c)) return
        val now = System.currentTimeMillis()
        if (!force && now - prefs(c).getLong(K_LAST_TRY, 0L) < RETRY_GAP_MS) return
        prefs(c).edit().putLong(K_LAST_TRY, now).apply()
        var made = 0
        for ((i, t) in missing.take(MAX_PER_RUN).withIndex()) {
            if (i > 0) Thread.sleep(GAP_BETWEEN_MS)
            if (synthesize(c, t) == null) break // offline or rate-limited — try again later
            made++
        }
        DexDiagLog.record("VOICECLIP", "ensure: made=$made missing=${missing.size - made}")
        if (made == missing.size) prefs(c).edit().putLong(K_LAST_TRY, 0L).apply()
    }
}
