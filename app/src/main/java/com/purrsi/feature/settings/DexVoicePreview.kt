package com.purrsi.feature.settings

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.purrsi.feature.offline.DexClipPlayer
import com.purrsi.feature.today.DexVoiceClips
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Purrsi 1.1 — «hear it before you pick it»: one short sample per voice, made once with the free Gemini TTS
 * and kept on the phone (≈100 KB each), so a second listen is instant and works offline.
 */
object DexVoicePreview {
    private const val DIR = "voice_samples"
    /** voiceName that is loading / playing right now (UI reads these). */
    val loading = mutableStateOf<String?>(null)
    val playing = mutableStateOf<String?>(null)
    val error = mutableStateOf<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    fun sampleText(isFa: Boolean) =
        if (isFa) "سلام! من پرسی‌ام. این صدای من است؛ دوستش داری؟" else "Hi! I'm Purrsi. This is my voice — do you like it?"

    private fun fileFor(c: Context, voice: String, isFa: Boolean) =
        File(File(c.filesDir, DIR).apply { mkdirs() }, "${voice.lowercase()}_${if (isFa) "fa" else "en"}.wav")

    fun isCached(c: Context, voice: String, isFa: Boolean) = fileFor(c, voice, isFa).let { it.exists() && it.length() > 1000 }

    fun play(c: Context, voice: String, isFa: Boolean) {
        val app = c.applicationContext
        job?.cancel()
        playing.value = null
        loading.value = null
        error.value = null
        job = scope.launch {
            val f = fileFor(app, voice, isFa)
            if (!(f.exists() && f.length() > 1000)) {
                if (!DexVoiceClips.hasKey(app)) {
                    error.value = if (isFa) "برای شنیدن نمونه، اول کلید Gemini را وارد کن." else "Add your Gemini key first to hear samples."
                    return@launch
                }
                loading.value = voice
                val made = withContext(Dispatchers.IO) { DexVoiceClips.synthesizeTo(app, sampleText(isFa), f, voiceOverride = voice) }
                loading.value = null
                if (made == null) {
                    error.value = if (isFa) "نمونه ساخته نشد (اینترنت یا سهمیهٔ رایگان). کمی بعد دوباره امتحان کن." else "Couldn't make the sample (network or free quota). Try again a bit later."
                    return@launch
                }
            }
            playing.value = voice
            DexClipPlayer.playFile(f, 15_000L)
            if (playing.value == voice) playing.value = null
        }
    }

    fun stop() {
        job?.cancel()
        loading.value = null
        playing.value = null
    }
}
