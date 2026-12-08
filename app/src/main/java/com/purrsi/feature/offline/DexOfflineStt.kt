package com.purrsi.feature.offline

import android.content.Context
import com.purrsi.diag.DexDiagLog
import org.json.JSONObject

/**
 * v13.14 — offline speech-to-text with Vosk (free, on the phone). The model (~100 MB in RAM) is loaded once per
 * voice session and released when voice stops. All native calls are guarded: a broken pack or an unsupported
 * phone simply means "no offline transcript", never a crash.
 */
object DexOfflineStt {
    private val lock = Any()
    private var model: org.vosk.Model? = null
    private var modelLang: String? = null
    @Volatile private var nativeBroken = false
    private val active = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var pendingRelease = false

    /** Pure (unit-tested): which installed pack to use. The UI language wins, else whatever is installed. */
    fun chooseLang(installed: Set<String>, preferFa: Boolean): String? = when {
        installed.isEmpty() -> null
        preferFa && "fa" in installed -> "fa"
        !preferFa && "en" in installed -> "en"
        "fa" in installed -> "fa"
        else -> installed.first()
    }

    /** Pure (unit-tested): Vosk JSON → clean text with Persian letters (ي/ك → ی/ک). */
    fun parseResult(json: String?): String {
        if (json.isNullOrBlank()) return ""
        val t = runCatching { JSONObject(json).optString("text", "") }.getOrDefault("")
        return t.replace('ي', 'ی').replace('ك', 'ک').replace(Regex("\\s+"), " ").trim()
    }

    fun available(c: Context, preferFa: Boolean): Boolean =
        !nativeBroken && chooseLang(DexOfflinePacks.installedLangs(c), preferFa) != null

    private fun ensureModel(c: Context, lang: String): org.vosk.Model? { return synchronized(lock) {
        if (nativeBroken) return null
        if (model != null && modelLang == lang) return model
        if (model != null && active.get() > 0) return null // another language is still in use
        runCatching { model?.close() }
        model = null; modelLang = null
        val pack = OfflinePack.forLang(lang) ?: return null
        if (!DexOfflinePacks.isInstalled(c, pack)) return null
        val t0 = System.currentTimeMillis()
        try {
            runCatching { org.vosk.LibVosk.setLogLevel(org.vosk.LogLevel.WARNINGS) }
            org.vosk.Model(DexOfflinePacks.dir(c, pack).absolutePath).also {
                model = it; modelLang = lang
                DexDiagLog.record("STT", "vosk $lang loaded in ${System.currentTimeMillis() - t0}ms")
            }
        } catch (t: Throwable) {
            if (t is UnsatisfiedLinkError || t is NoClassDefFoundError) nativeBroken = true
            DexDiagLog.record("STT", "vosk load failed: ${t.javaClass.simpleName}")
            null
        }
    } }

    /** Load the model in the background so the first offline sentence is not delayed. */
    fun warmUpAsync(c: Context, preferFa: Boolean) {
        val app = c.applicationContext
        val lang = chooseLang(DexOfflinePacks.installedLangs(app), preferFa) ?: return
        Thread({ ensureModel(app, lang) }, "purr-stt-warm").apply { isDaemon = true }.start()
    }

    /** Frees the model (~100-300 MB) — deferred until no recognizer is still using it. */
    fun release() = synchronized(lock) {
        if (active.get() > 0) { pendingRelease = true; return@synchronized }
        pendingRelease = false
        runCatching { model?.close() }
        model = null; modelLang = null
    }

    private fun sessionEnded() {
        if (active.decrementAndGet() <= 0 && pendingRelease) release()
    }

    /** One utterance, fed while the user is still talking → the transcript is ready the moment they stop. */
    class Session internal constructor(private val rec: org.vosk.Recognizer, val lang: String) {
        @Volatile private var closed = false
        fun feed(pcm: ByteArray, len: Int = pcm.size) {
            if (closed || len <= 0) return
            runCatching { rec.acceptWaveForm(pcm, len) }
        }
        fun finish(): String {
            if (closed) return ""
            closed = true
            val text = runCatching { parseResult(rec.finalResult) }.getOrDefault("")
            runCatching { rec.close() }
            sessionEnded()
            return text
        }
        fun cancel() {
            if (closed) return
            closed = true
            runCatching { rec.close() }
            sessionEnded()
        }
    }

    fun newSession(c: Context, preferFa: Boolean, lang: String? = null): Session? {
        val l = lang ?: chooseLang(DexOfflinePacks.installedLangs(c), preferFa) ?: return null
        return synchronized(lock) {
            val m = ensureModel(c, l) ?: return null
            pendingRelease = false
            try {
                Session(org.vosk.Recognizer(m, 16000f), l).also { active.incrementAndGet() }
            } catch (t: Throwable) {
                DexDiagLog.record("STT", "recognizer failed: ${t.javaClass.simpleName}")
                null
            }
        }
    }

    /** Whole clip at once (16 kHz mono PCM16) — used for offline captions. */
    fun transcribe(c: Context, pcm: ByteArray, lang: String): String? {
        val s = newSession(c, lang == "fa", lang) ?: return null
        var i = 0
        while (i < pcm.size) {
            val n = minOf(8000, pcm.size - i)
            s.feed(pcm.copyOfRange(i, i + n), n)
            i += n
        }
        return s.finish()
    }
}
