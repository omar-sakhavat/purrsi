package com.purrsi.feature.offline

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.today.DexVoiceClips
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** v13.14 — Purrsi's offline voice: his own pre-recorded clips (made earlier with the free Gemini voice). */
object DexClipPlayer {
    fun has(c: Context, text: String): Boolean = DexVoiceClips.fileFor(c, text).let { it.exists() && it.length() > 1000 }

    /** Plays the cached clip for [text] and waits until it ends. False when there is no clip (→ text only). */
    suspend fun play(c: Context, text: String, onStart: () -> Unit = {}): Boolean =
        playFile(DexVoiceClips.fileFor(c, text), 20_000L, onStart)

    /** v13.15: any WAV (e.g. the morning brief), waits until it ends or [timeoutMs]. */
    suspend fun playFile(f: java.io.File, timeoutMs: Long = 20_000L, onStart: () -> Unit = {}): Boolean {
        if (!f.exists() || f.length() < 1000) return false
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    val mp = MediaPlayer()
                    fun done(ok: Boolean) {
                        runCatching { mp.release() }
                        if (cont.isActive) cont.resume(ok)
                    }
                    cont.invokeOnCancellation { runCatching { mp.release() } }
                    try {
                        mp.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        mp.setDataSource(f.absolutePath)
                        mp.setOnCompletionListener { done(true) }
                        mp.setOnErrorListener { _, _, _ -> done(false); true }
                        mp.prepare()
                        onStart()
                        mp.start()
                    } catch (t: Throwable) {
                        DexDiagLog.record("VOICE", "offline clip failed: ${t.javaClass.simpleName}")
                        done(false)
                    }
                }
            } ?: false
        }
    }
}

/**
 * v13.14 — the phone's own speech recognizer (Google / Samsung), asked to work offline. Used for offline voice
 * when the Vosk pack is not downloaded. Whether it works offline depends on the phone's installed language packs.
 */
object DexPhoneStt {
    sealed class Outcome {
        data class Heard(val text: String) : Outcome()
        /** Nothing said / not understood — just listen again. */
        object Silence : Outcome()
        /** The phone can't recognise offline (no language pack, no service…). */
        data class Unavailable(val code: Int) : Outcome()
    }

    fun isAvailable(c: Context): Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(c) }.getOrDefault(false)

    /** Pure (unit-tested): which recognizer errors mean "can't work offline" instead of "say it again". */
    fun isFatal(error: Int): Boolean = error !in setOf(
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY
    )

    suspend fun listenOnce(c: Context, isFa: Boolean, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Outcome =
        withContext(Dispatchers.Main) {
            withTimeoutOrNull(25_000L) {
                suspendCancellableCoroutine<Outcome> { cont ->
                    val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(c) }.getOrNull()
                    if (sr == null) {
                        cont.resume(Outcome.Unavailable(-1)); return@suspendCancellableCoroutine
                    }
                    fun finish(o: Outcome) {
                        runCatching { sr.destroy() }
                        if (cont.isActive) cont.resume(o)
                    }
                    cont.invokeOnCancellation { runCatching { sr.cancel(); sr.destroy() } }
                    sr.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() = onSpeech()
                        override fun onRmsChanged(rmsdB: Float) = onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onError(error: Int) {
                            DexDiagLog.record("STT", "phone recognizer error $error")
                            finish(if (isFatal(error)) Outcome.Unavailable(error) else Outcome.Silence)
                        }
                        override fun onResults(results: Bundle?) {
                            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                            finish(if (t.isBlank()) Outcome.Silence else Outcome.Heard(t))
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (isFa) "fa-IR" else "en-US")
                        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.packageName)
                    runCatching { sr.startListening(i) }.onFailure { finish(Outcome.Unavailable(-2)) }
                }
            } ?: Outcome.Silence
        }
}
