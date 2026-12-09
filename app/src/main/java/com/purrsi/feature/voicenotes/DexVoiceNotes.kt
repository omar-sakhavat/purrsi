package com.purrsi.feature.voicenotes

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.offline.DexCloudAi
import com.purrsi.feature.offline.DexOfflinePacks
import com.purrsi.feature.offline.DexOfflineStt
import com.purrsi.feature.offline.DexOfflineTranslate
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.net.DexConnectivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class NoteStatus { TRANSCRIBING, READY, NO_TEXT, PENDING }

data class VoiceNote(
    val id: Long,
    val file: String,
    val createdAt: Long,
    val durationMs: Long,
    val text: String = "",
    val summary: String = "",
    val lang: String = "",
    val status: NoteStatus = NoteStatus.TRANSCRIBING,
    /** "Cloudflare Whisper", "Vosk"… */
    val engine: String = ""
)

data class RecState(
    val recording: Boolean = false,
    val startedAt: Long = 0L,
    val elapsedMs: Long = 0L,
    /** 0..1 microphone level for the island waveform. */
    val level: Float = 0f
)

/** Island / overlay events: a note was saved (and later: its text is ready). */
data class NoteEvent(val id: Long, val noteId: Long, val saved: Boolean, val summary: String)

/**
 * v14.0 (wave 6) — voice notes with automatic text:
 *  record (16 kHz WAV on the phone) → text with the free Cloudflare Whisper when online, or Vosk offline →
 *  a one-line summary (AI when online, the first sentence offline) → searchable list with playback.
 * Recording shows a red timer on the Purrsi Island; tap the island to stop.
 */
object DexVoiceNotes {

    const val SAMPLE_RATE = 16_000
    const val MAX_MS = 10 * 60_000L
    const val MAX_NOTES = 100
    /** Whisper upload limit on the relay is ~3 MB base64 → 50 s of 16 kHz PCM per request. */
    const val CHUNK_MS = 50_000L
    private const val PREFS = "purr_voice_notes"
    private const val KEY = "items"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _notes = MutableStateFlow<List<VoiceNote>>(emptyList())
    val notes: StateFlow<List<VoiceNote>> = _notes
    private val _rec = MutableStateFlow(RecState())
    val rec: StateFlow<RecState> = _rec
    private val _events = MutableStateFlow<NoteEvent?>(null)
    val events: StateFlow<NoteEvent?> = _events
    private val _playing = MutableStateFlow<Long?>(null)
    val playing: StateFlow<Long?> = _playing
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private var eventSeq = 0L
    private var loaded = false

    private var recJob: Job? = null
    @Volatile private var cancelRequested = false
    @Volatile private var stopFlag = false
    private var player: MediaPlayer? = null

    fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    fun wavHeader(dataBytes: Int, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + dataBytes); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
        b.putInt(sampleRate); b.putInt(sampleRate * 2); b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(dataBytes)
        return b.array()
    }

    /** Byte ranges of [pcmBytes] (16-bit mono) split into ≤ [chunkMs] pieces on sample boundaries. */
    fun chunkRanges(pcmBytes: Int, chunkMs: Long = CHUNK_MS, sampleRate: Int = SAMPLE_RATE): List<IntRange> {
        if (pcmBytes <= 0) return emptyList()
        val per = ((sampleRate * 2L * chunkMs) / 1000L).toInt().let { it - it % 2 }.coerceAtLeast(2)
        val out = ArrayList<IntRange>()
        var i = 0
        while (i < pcmBytes) {
            val end = minOf(pcmBytes, i + per)
            out += i until end
            i = end
        }
        return out
    }

    fun durationMsFor(pcmBytes: Long, sampleRate: Int = SAMPLE_RATE): Long = pcmBytes * 1000L / (sampleRate * 2L)

    /** Offline summary: the first sentence, max ~90 characters. */
    fun firstSentence(text: String, max: Int = 90): String {
        val t = text.trim().replace(Regex("\\s+"), " ")
        if (t.isBlank()) return ""
        val cut = Regex("[.!?؟!\\n]").find(t)?.range?.first ?: -1
        val s = if (cut in 8..max) t.substring(0, cut + 1) else t
        return if (s.length <= max) s else s.take(max).substringBeforeLast(' ', s.take(max)).trimEnd() + "…"
    }

    private fun norm(s: String) = s.lowercase().replace('ي', 'ی').replace('ك', 'ک').replace('\u200C', ' ')

    fun search(list: List<VoiceNote>, query: String): List<VoiceNote> {
        val q = norm(query.trim())
        if (q.isBlank()) return list
        val words = q.split(' ').filter { it.isNotBlank() }
        return list.filter { n ->
            val hay = norm(n.text + " " + n.summary)
            words.all { hay.contains(it) }
        }
    }

    fun summaryPrompt(text: String, isFa: Boolean): String =
        if (isFa) "این متنِ یک یادداشت صوتی است. فقط یک جملهٔ کوتاه (حداکثر ۱۴ کلمه) به همان زبانِ متن بنویس که خلاصه‌اش باشد؛ بدون مقدمه:\n\n${text.take(4_000)}"
        else "This is the transcript of a voice note. Write ONE short sentence (max 14 words) in the same language summarising it, no preamble:\n\n${text.take(4_000)}"

    fun toJson(n: VoiceNote): JSONObject = JSONObject()
        .put("id", n.id).put("f", n.file).put("ts", n.createdAt).put("d", n.durationMs)
        .put("t", n.text).put("s", n.summary).put("l", n.lang).put("st", n.status.name).put("e", n.engine)

    fun fromJson(o: JSONObject): VoiceNote? = runCatching {
        VoiceNote(
            id = o.getLong("id"), file = o.getString("f"), createdAt = o.optLong("ts"), durationMs = o.optLong("d"),
            text = o.optString("t"), summary = o.optString("s"), lang = o.optString("l"),
            status = runCatching { NoteStatus.valueOf(o.optString("st")) }.getOrDefault(NoteStatus.PENDING),
            engine = o.optString("e")
        )
    }.getOrNull()

    // ------------------------------------------------------------------ storage

    fun dir(c: Context) = File(c.filesDir, "voicenotes").apply { mkdirs() }

    fun ensureLoaded(c: Context) {
        synchronized(lock) {
            if (loaded) return
            loaded = true
            val arr = runCatching { JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]")) }.getOrDefault(JSONArray())
            val list = (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
                // a transcription interrupted by the app being killed → "pending" (retry button)
                .map { if (it.status == NoteStatus.TRANSCRIBING) it.copy(status = NoteStatus.PENDING) else it }
            _notes.value = list.sortedByDescending { it.createdAt }
        }
    }

    private fun persist(c: Context) {
        val arr = JSONArray()
        _notes.value.forEach { arr.put(toJson(it)) }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    private fun update(c: Context, id: Long, f: (VoiceNote) -> VoiceNote) {
        synchronized(lock) {
            _notes.value = _notes.value.map { if (it.id == id) f(it) else it }
            persist(c)
        }
    }

    fun delete(c: Context, id: Long) {
        ensureLoaded(c)
        if (_playing.value == id) stopPlayback()
        synchronized(lock) {
            _notes.value.firstOrNull { it.id == id }?.let { File(dir(c), it.file).delete() }
            _notes.value = _notes.value.filterNot { it.id == id }
            persist(c)
        }
    }

    fun clearAll(c: Context) {
        ensureLoaded(c)
        stopPlayback()
        synchronized(lock) {
            dir(c).listFiles()?.forEach { it.delete() }
            _notes.value = emptyList()
            persist(c)
        }
    }

    /** For tests / screenshots: adds a ready note without audio. */
    fun addForTest(c: Context, text: String, summary: String, durationMs: Long, at: Long, lang: String = "fa") {
        ensureLoaded(c)
        synchronized(lock) {
            val n = VoiceNote(at, "none-$at.wav", at, durationMs, text, summary, lang, NoteStatus.READY, "Vosk")
            _notes.value = (listOf(n) + _notes.value).sortedByDescending { it.createdAt }
            persist(c)
        }
    }

    // ------------------------------------------------------------------ recording

    fun hasMicPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun isRecording() = _rec.value.recording

    /** Start ↔ stop. Returns false when the mic permission is missing (the caller asks for it). */
    fun toggle(c: Context): Boolean = if (isRecording()) { stop(); true } else start(c)

    @SuppressLint("MissingPermission")
    fun start(c: Context): Boolean {
        val app = c.applicationContext
        ensureLoaded(app)
        if (isRecording()) return true
        if (!hasMicPermission(app)) {
            _error.value = if (isFa(app)) "برای یادداشت صوتی اجازهٔ میکروفون لازم است؛ برنامه را باز کنید." else "Voice notes need the microphone permission — open the app."
            return false
        }
        _error.value = null
        stopPlayback()
        // the voice assistant / captions and the recorder can't share the microphone
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { GeminiLiveClient.pauseAnyActiveVoiceSession(reason = "voice note") }
        }
        cancelRequested = false
        stopFlag = false
        val id = System.currentTimeMillis()
        val file = File(dir(app), "note_$id.wav")
        _rec.value = RecState(recording = true, startedAt = id)
        recJob = scope.launch {
            runCatching { delay(350L) } // let a paused voice session release the mic (suspends, does not block the IO thread)
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
            val ar = runCatching {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
            }.getOrNull()
            if (ar == null || ar.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { ar?.release() }
                _error.value = if (isFa(app)) "میکروفون در دسترس نیست (شاید برنامهٔ دیگری از آن استفاده می‌کند)." else "Microphone unavailable (another app may be using it)."
                _rec.value = RecState()
                return@launch
            }
            var bytes = 0L
            val started = System.currentTimeMillis()
            try {
                RandomAccessFile(file, "rw").use { raf ->
                    raf.setLength(0)
                    raf.write(wavHeader(0))
                    ar.startRecording()
                    val buf = ByteArray(3200) // 100 ms
                    while (!stopFlag && !cancelRequested) {
                        val n = ar.read(buf, 0, buf.size)
                        if (n > 0) {
                            raf.write(buf, 0, n)
                            bytes += n
                            var peak = 0
                            var i = 0
                            while (i + 1 < n) {
                                val v = kotlin.math.abs(((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toInt())
                                if (v > peak) peak = v
                                i += 2
                            }
                            val elapsed = System.currentTimeMillis() - started
                            _rec.value = _rec.value.copy(elapsedMs = elapsed, level = (peak / 12_000f).coerceIn(0f, 1f))
                            if (elapsed >= MAX_MS) break
                        } else if (n < 0) break
                    }
                    raf.seek(0)
                    raf.write(wavHeader(bytes.toInt()))
                }
            } catch (t: Throwable) {
                DexDiagLog.record("VNOTE", "record failed: ${t.javaClass.simpleName}")
            } finally {
                runCatching { ar.stop() }
                runCatching { ar.release() }
            }
            val dur = durationMsFor(bytes)
            _rec.value = RecState()
            if (cancelRequested || dur < 700L) {
                file.delete()
                DexDiagLog.record("VNOTE", "discarded ${dur}ms cancel=$cancelRequested")
                return@launch
            }
            val note = VoiceNote(id, file.name, id, dur)
            synchronized(lock) {
                _notes.value = (listOf(note) + _notes.value).take(MAX_NOTES)
                // over the limit → delete the oldest audio files too
                val keep = _notes.value.map { it.file }.toSet()
                dir(app).listFiles()?.filter { it.name.startsWith("note_") && it.name !in keep }?.forEach { it.delete() }
                persist(app)
            }
            _events.value = NoteEvent(++eventSeq, id, saved = true, summary = "")
            DexDiagLog.record("VNOTE", "saved ${dur}ms")
            transcribe(app, id)
        }
        return true
    }

    /** Stop and keep the recording (the loop finalises the WAV on its next 100 ms read). */
    fun stop() {
        stopFlag = true
    }

    /** Stop and throw the recording away (long-press on the island). */
    fun cancel() {
        cancelRequested = true
        stopFlag = true
    }

    // ------------------------------------------------------------------ text + summary

    fun retry(c: Context, id: Long) = transcribe(c.applicationContext, id)

    private fun transcribe(c: Context, id: Long) {
        scope.launch {
            val note = _notes.value.firstOrNull { it.id == id } ?: return@launch
            val f = File(dir(c), note.file)
            if (!f.exists() || f.length() <= 44) { update(c, id) { it.copy(status = NoteStatus.NO_TEXT) }; return@launch }
            update(c, id) { it.copy(status = NoteStatus.TRANSCRIBING) }
            val pcm = runCatching { f.readBytes().copyOfRange(44, f.length().toInt()) }.getOrNull()
            if (pcm == null || pcm.isEmpty()) { update(c, id) { it.copy(status = NoteStatus.NO_TEXT) }; return@launch }
            val fa = isFa(c)
            var text: String? = null
            var lang = ""
            var engine = ""
            val online = DexConnectivity.isOnline(c)
            if (online && DexCloudAi.isAvailable(c)) {
                val parts = ArrayList<String>()
                var ok = true
                var prev: String? = null
                for (r in chunkRanges(pcm.size)) {
                    val chunk = pcm.copyOfRange(r.first, r.last + 1)
                    val wav = wavHeader(chunk.size) + chunk
                    val h = DexCloudAi.transcribe(c, wav, null, prev?.takeLast(180)).getOrNull()
                    if (h == null) { ok = false; break }
                    if (h.text.isNotBlank()) { parts += h.text; prev = h.text }
                    if (lang.isBlank()) lang = h.lang
                }
                if (ok) { text = parts.joinToString(" ").trim(); engine = "Cloudflare Whisper" }
            }
            if (text == null) {
                val sttLang = DexOfflineStt.chooseLang(DexOfflinePacks.installedLangs(c), fa)
                if (sttLang != null) {
                    text = runCatching { DexOfflineStt.transcribe(c, pcm, sttLang) }.getOrNull()
                    lang = sttLang
                    engine = "Vosk"
                }
            }
            val t = text?.trim().orEmpty()
            if (text == null) {
                update(c, id) { it.copy(status = NoteStatus.PENDING) }
                _error.value = if (fa) "متن این یادداشت بعداً ساخته می‌شود؛ یا بستهٔ گفتار آفلاین را از کارت «آفلاین» دانلود کنید." else "The text will be made later — or download the offline speech pack in the Offline card."
                return@launch
            }
            if (t.isBlank()) { update(c, id) { it.copy(status = NoteStatus.NO_TEXT, engine = engine) }; return@launch }
            if (lang.isBlank()) lang = DexOfflineTranslate.guessSource(t)
            update(c, id) { it.copy(text = t, lang = lang, engine = engine, summary = firstSentence(t), status = NoteStatus.READY) }
            // AI summary for longer notes (free key / Cloudflare); the offline first sentence stays otherwise
            var summary = firstSentence(t)
            if (online && t.length > 90) {
                val prompt = summaryPrompt(t, lang == "fa")
                val ai = GeminiChatClient.runQuickPrompt(c, prompt, background = true).getOrNull()?.first
                    ?: if (DexCloudAi.isAvailable(c)) DexCloudAi.chat(c, if (fa) "تو خلاصه‌نویس دقیق هستی." else "You write precise one-line summaries.", listOf(true to prompt), 80).getOrNull() else null
                val clean = ai?.lines()?.firstOrNull { it.isNotBlank() }?.trim()?.trim('"', '«', '»')?.take(140)
                if (!clean.isNullOrBlank()) summary = clean
                update(c, id) { it.copy(summary = summary) }
            }
            _events.value = NoteEvent(++eventSeq, id, saved = false, summary = summary)
            DexDiagLog.record("VNOTE", "text ${t.length}ch via $engine")
        }
    }

    // ------------------------------------------------------------------ playback

    fun togglePlay(c: Context, id: Long) {
        if (_playing.value == id) { stopPlayback(); return }
        stopPlayback()
        val n = _notes.value.firstOrNull { it.id == id } ?: return
        val f = File(dir(c), n.file)
        if (!f.exists()) return
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { stopPlayback() }
            mp.prepare()
            mp.start()
            player = mp
            _playing.value = id
        }.onFailure { stopPlayback() }
    }

    fun stopPlayback() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        _playing.value = null
    }
}
