package com.purrsi.live

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * v14.3.5 (Gemini Live camera / Bixby Vision) — the newest camera frame while the live-camera screen is open.
 * Voice turns attach it (one small JPEG per turn, ~1 fps on the streaming socket), so «این چیه؟» / "what am I
 * holding?" is answered about what the camera sees. Frames live only in memory and only while the screen is open.
 */
object DexLiveVision {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active

    @Volatile private var frameB64: String? = null
    @Volatile private var frameAt = 0L
    @Volatile var sentAt = 0L

    const val MAX_AGE_MS = 4_000L

    fun setActive(on: Boolean) {
        _active.value = on
        if (!on) { frameB64 = null; frameAt = 0L; sentAt = 0L }
    }

    fun offer(jpegB64: String, now: Long = System.currentTimeMillis()) {
        if (!_active.value) return
        frameB64 = jpegB64; frameAt = now
    }

    /** The current frame for a voice turn, or null (camera closed / frame too old). */
    fun frameForTurn(now: Long = System.currentTimeMillis()): String? =
        frameFor(_active.value, frameB64, frameAt, now)

    /** A frame the streaming socket hasn't sent yet (≤ 1 per second). */
    fun nextStreamFrame(now: Long = System.currentTimeMillis()): String? {
        val f = frameForTurn(now) ?: return null
        if (frameAt <= sentAt || now - sentAt < 900L) return null
        sentAt = now
        return f
    }

    /** Pure (unit-tested). */
    fun frameFor(active: Boolean, b64: String?, at: Long, now: Long): String? =
        if (active && !b64.isNullOrBlank() && now - at in 0..MAX_AGE_MS) b64 else null

    fun turnHint(isFa: Boolean): String = if (isFa)
        "دوربین زندهٔ کاربر روشن است و آخرین تصویرش پیوست شده؛ اگر دربارهٔ «این» یا چیزی که می‌بیند پرسید، از روی همین تصویر جواب بده."
    else "The user's live camera is on and its latest frame is attached; if they ask about \"this\" or what they're looking at, answer from that frame."
}
