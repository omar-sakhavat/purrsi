package com.purrsi.feature.translate

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * v13.13 — live captions state shared by the capture service, the island / caption bubble and the Hub card
 * (same process, so a StateFlow is enough).
 */
object DexCaptions {
    private val _state = MutableStateFlow(CaptionState())
    val state: StateFlow<CaptionState> = _state
    private var lineId = 0L

    @Synchronized
    fun nextId(): Long = ++lineId

    /** Languages a caption can be translated into (the one the user wants to READ). */
    val TARGETS = listOf("fa", "en", "ar", "tr", "ur", "ps")
    private const val KEY_TARGET = "cap_target"

    /** Captions are translated into the language the user picked in the card (default: the UI language). */
    fun target(c: Context): String {
        val saved = c.getSharedPreferences("purr_translate", Context.MODE_PRIVATE).getString(KEY_TARGET, null)
        return saved?.takeIf { it in TARGETS } ?: if (DexTranslate.isFa(c)) "fa" else "en"
    }

    fun setTarget(c: Context, code: String) {
        if (code !in TARGETS) return
        c.getSharedPreferences("purr_translate", Context.MODE_PRIVATE).edit().putString(KEY_TARGET, code).apply()
    }

    /**
     * Starts captions through a tiny transparent activity: it asks for the mic permission / the "record phone audio"
     * consent and starts the foreground service while visible (Android only lets a visible app start mic capture).
     */
    fun start(c: Context, source: CaptionSource) {
        _state.update { it.copy(error = null) }
        val i = Intent(c, DexCaptionStartActivity::class.java)
            .putExtra(DexCaptionService.EXTRA_SOURCE, source.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { c.startActivity(i) }.onFailure {
            fail(if (DexTranslate.isFa(c)) "زیرنویس شروع نشد؛ برنامه را باز کنید و دوباره امتحان کنید." else "Couldn't start captions — open the app and retry.")
        }
    }

    fun stop(c: Context) {
        val svc = DexCaptionService.instance
        if (svc != null) Handler(Looper.getMainLooper()).post { svc.shutdown() }
        else _state.update { it.copy(active = false, hearing = false, busy = false) }
    }

    fun toggle(c: Context, source: CaptionSource) {
        val s = _state.value
        if (s.active && s.source == source) stop(c) else start(c, source)
    }

    fun clearError() = _state.update { it.copy(error = null) }

    internal fun markStarted(source: CaptionSource) {
        _state.value = CaptionState(active = true, source = source, startedAt = System.currentTimeMillis())
    }

    internal fun markStopped(keepError: Boolean) =
        _state.update { it.copy(active = false, hearing = false, busy = false, error = if (keepError) it.error else null) }

    internal fun fail(msg: String) = _state.update { it.copy(error = msg, busy = false) }

    internal fun add(line: CaptionLine) =
        _state.update { it.copy(lines = DexTranslate.appendLine(it.lines, line), error = null) }

    internal fun setHearing(b: Boolean) {
        if (_state.value.hearing != b) _state.update { it.copy(hearing = b) }
    }

    internal fun setBusy(b: Boolean) {
        if (_state.value.busy != b) _state.update { it.copy(busy = b) }
    }

    /** The last caption (context for the next chunk so sentences split across chunks stay coherent). */
    internal fun contextLine(): String = _state.value.lines.lastOrNull()?.original.orEmpty()

    /** Test / preview hook. */
    fun previewState(s: CaptionState) { _state.value = s }
}
