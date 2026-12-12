package com.purrsi.ui

import com.purrsi.live.LiveState

/**
 * v13.6 Purrsi Island — pure state model (no Android / Compose deps, unit-tested on the JVM).
 *
 * Mirrors the iPhone Dynamic Island ideas:
 *  - one **primary** live activity rendered as a compact pill with leading + trailing content,
 *  - an optional **secondary** activity rendered as a detached circle next to the pill ("split" mode),
 *  - short **events** (charging, silent mode, headphones, notifications…) that pop the island open,
 *  - a long-press / tap **expanded** card with controls.
 */
enum class IslandEventKind {
    CHARGING, UNPLUGGED, BATTERY_LOW, BATTERY_FULL,
    SILENT, VIBRATE, RINGER_ON,
    HEADPHONES_ON, HEADPHONES_OFF,
    NOTIFICATION, REMINDER,
    FOCUS_STARTED, FOCUS_DONE,
    STYLE, AIRPLANE_ON, AIRPLANE_OFF,
    VOICE_ERROR, INFO,
    /** v13.12: a download tracked on the island finished. */
    DOWNLOAD_DONE,
    /** v13.13: a quick-phrase translation («ترجمه کن …»). */
    TRANSLATED,
    /** v13.15: «یادم ماند ✓» — a fact was saved to memory; a tap undoes it. */
    MEMORY,
    /** v14.0: a voice note was saved (its one-line summary follows a moment later). */
    VOICE_NOTE,
    /** v14.0: «صفحه‌ام را ببین» — the answer is ready (full text in the bubble / notification). */
    SCREEN,
    /** v14.0: «ستاره بگیر» finished — score + best. */
    GAME_OVER
}

data class IslandEvent(
    val kind: IslandEventKind,
    val title: String,
    val subtitle: String = "",
    /** 0..1 for battery-like events, -1 when not applicable. */
    val progress: Float = -1f,
    val id: Long = nextId()
) {
    companion object {
        private var counter = 0L
        @Synchronized
        fun nextId(): Long = ++counter

        /** How long an event stays on the island before it shrinks back. */
        fun durationMsFor(kind: IslandEventKind): Long = when (kind) {
            IslandEventKind.NOTIFICATION -> 4_800L
            IslandEventKind.REMINDER -> 6_000L
            IslandEventKind.FOCUS_DONE -> 5_000L
            IslandEventKind.CHARGING, IslandEventKind.BATTERY_FULL, IslandEventKind.BATTERY_LOW -> 3_600L
            IslandEventKind.VOICE_ERROR -> 4_200L
            IslandEventKind.DOWNLOAD_DONE -> 3_600L
            IslandEventKind.TRANSLATED -> 6_500L
            IslandEventKind.MEMORY -> 5_500L
            IslandEventKind.VOICE_NOTE -> 4_200L
            IslandEventKind.SCREEN -> 6_500L
            IslandEventKind.GAME_OVER -> 4_800L
            else -> 2_600L
        }
    }
}

enum class IslandMode {
    IDLE, CAT, CONNECTING, LISTENING, THINKING, SPEAKING, VOICE_ERROR, FOCUS, PRAYER, TASBIH,
    /** v13.12: Google Maps turn-by-turn. */
    NAV,
    /** v13.12: countdown timer / stopwatch. */
    CLOCK,
    /** v13.12: download progress from another app. */
    DOWNLOAD,
    /** v13.13: live captions running (the text itself is in the caption bubble). */
    CAPTIONS,
    /** v14.0: recording a voice note — red dot + timer; tap = save, long-press = cancel. */
    RECORDING,
    /** v14.0: «ستاره بگیر» mini game — the whole island is the playfield. */
    GAME,
    MEDIA, STATUS, EVENT, EXPANDED;

    val isCompactActivity: Boolean
        get() = this == CONNECTING || this == LISTENING || this == THINKING || this == SPEAKING ||
            this == VOICE_ERROR || this == FOCUS || this == PRAYER || this == TASBIH || this == MEDIA || this == STATUS ||
            this == NAV || this == CLOCK || this == DOWNLOAD || this == CAPTIONS || this == RECORDING
}

/**
 * Localized TalkBack label for the main Dynamic Island touch target.
 * The pill supports tap, long-press and vertical gestures, so expose its current activity clearly.
 */
fun islandAccessibilityLabel(mode: IslandMode, isFa: Boolean, expanded: Boolean = false): String {
    if (expanded) return if (isFa) "جزیرهٔ پرسی، باز شده" else "Purrsi Island, expanded"
    return when (mode) {
        IslandMode.IDLE -> if (isFa) "جزیرهٔ پرسی" else "Purrsi Island"
        IslandMode.CAT -> if (isFa) "پرسی داخل جزیره" else "Purrsi inside the island"
        IslandMode.CONNECTING -> if (isFa) "در حال اتصال" else "Connecting"
        IslandMode.LISTENING -> if (isFa) "در حال گوش دادن، لمس برای باز کردن، نگه‌داشتن برای فرمان صوتی" else "Listening, double action: tap to expand or hold for voice"
        IslandMode.THINKING -> if (isFa) "در حال فکر کردن" else "Thinking"
        IslandMode.SPEAKING -> if (isFa) "پرسی در حال صحبت" else "Purrsi is speaking"
        IslandMode.VOICE_ERROR -> if (isFa) "خطای صوتی" else "Voice error"
        IslandMode.FOCUS -> if (isFa) "جلسهٔ تمرکز فعال" else "Focus session active"
        IslandMode.PRAYER -> if (isFa) "شمارش معکوس نماز" else "Prayer countdown"
        IslandMode.TASBIH -> if (isFa) "شمارندهٔ ذکر" else "Tasbih counter"
        IslandMode.NAV -> if (isFa) "مسیریابی فعال" else "Navigation active"
        IslandMode.CLOCK -> if (isFa) "تایمر یا کرنومتر فعال" else "Timer or stopwatch active"
        IslandMode.DOWNLOAD -> if (isFa) "دانلود در حال انجام" else "Download in progress"
        IslandMode.CAPTIONS -> if (isFa) "زیرنویس زنده فعال" else "Live captions active"
        IslandMode.RECORDING -> if (isFa) "ضبط یادداشت صوتی، لمس برای ذخیره" else "Recording a voice note, tap to save"
        IslandMode.GAME -> if (isFa) "بازی ستاره بگیر" else "Catch the star game"
        IslandMode.MEDIA -> if (isFa) "رسانه در حال پخش" else "Media playing"
        IslandMode.STATUS -> if (isFa) "وضعیت دستگاه" else "Device status"
        IslandMode.EVENT -> if (isFa) "اعلان یا رویداد جدید" else "New notification or event"
        IslandMode.EXPANDED -> if (isFa) "جزیرهٔ پرسی، باز شده" else "Purrsi Island, expanded"
    }
}

data class IslandSize(val widthDp: Float, val heightDp: Float) {
    val cornerDp: Float get() = minOf(heightDp / 2f, 30f)
}

object DexIslandModel {

    fun primaryMode(
        expanded: Boolean,
        hasEvent: Boolean,
        liveState: LiveState,
        isLoadingChat: Boolean,
        focusRemainingSecs: Int,
        mediaPlaying: Boolean,
        hasStatus: Boolean,
        catInside: Boolean,
        prayerSoon: Boolean = false,
        tasbihActive: Boolean = false,
        navActive: Boolean = false,
        clockActive: Boolean = false,
        downloadActive: Boolean = false,
        captionsActive: Boolean = false,
        recordingActive: Boolean = false,
        gameActive: Boolean = false
    ): IslandMode = when {
        gameActive -> IslandMode.GAME // v14.0: the user is playing — nothing else may steal the playfield
        expanded -> IslandMode.EXPANDED
        hasEvent -> IslandMode.EVENT
        liveState == LiveState.ERROR -> IslandMode.VOICE_ERROR
        liveState == LiveState.CONNECTING -> IslandMode.CONNECTING
        liveState == LiveState.SPEAKING -> IslandMode.SPEAKING
        liveState == LiveState.LISTENING -> IslandMode.LISTENING
        liveState == LiveState.THINKING || isLoadingChat -> IslandMode.THINKING
        recordingActive -> IslandMode.RECORDING // v14.0: a voice note is being recorded
        tasbihActive -> IslandMode.TASBIH // v13.10: the user explicitly put the counter on the island
        navActive -> IslandMode.NAV // v13.12: the next turn matters most while driving / walking
        captionsActive -> IslandMode.CAPTIONS // v13.13: the user is reading live captions
        clockActive -> IslandMode.CLOCK // v13.12: timer / stopwatch the user just started
        focusRemainingSecs > 0 -> IslandMode.FOCUS
        prayerSoon -> IslandMode.PRAYER // v13.9: adhan countdown (last 15 min)
        downloadActive -> IslandMode.DOWNLOAD // v13.12: transient, beats music
        mediaPlaying -> IslandMode.MEDIA
        hasStatus -> IslandMode.STATUS
        catInside -> IslandMode.CAT
        else -> IslandMode.IDLE
    }

    /**
     * The secondary activity shown as a detached bubble (iPhone "split" island), or null.
     * Only compact activities split; events / expanded take the whole island.
     */
    fun secondaryMode(
        primary: IslandMode, focusRemainingSecs: Int, mediaPlaying: Boolean, prayerSoon: Boolean = false,
        navActive: Boolean = false, clockActive: Boolean = false, downloadActive: Boolean = false,
        captionsActive: Boolean = false,
        recordingActive: Boolean = false,
        tasbihActive: Boolean = false
    ): IslandMode? {
        if (!primary.isCompactActivity && primary != IslandMode.CAT && primary != IslandMode.IDLE) return null
        if (primary == IslandMode.CAT || primary == IslandMode.IDLE) return null
        return when {
            primary != IslandMode.RECORDING && recordingActive -> IslandMode.RECORDING
            primary != IslandMode.TASBIH && tasbihActive -> IslandMode.TASBIH
            primary != IslandMode.NAV && navActive -> IslandMode.NAV
            primary != IslandMode.CAPTIONS && captionsActive -> IslandMode.CAPTIONS
            primary != IslandMode.CLOCK && clockActive -> IslandMode.CLOCK
            primary != IslandMode.FOCUS && focusRemainingSecs > 0 -> IslandMode.FOCUS
            primary != IslandMode.MEDIA && mediaPlaying -> IslandMode.MEDIA
            primary != IslandMode.PRAYER && prayerSoon -> IslandMode.PRAYER
            primary != IslandMode.DOWNLOAD && downloadActive -> IslandMode.DOWNLOAD
            else -> null
        }
    }

    /**
     * v14.4 — a THIRD live activity in its own bubble (iOS 27 shows up to three).
     * Only shown when a secondary activity already exists, so the island grows one bubble at a time.
     */
    fun tertiaryMode(
        primary: IslandMode,
        secondary: IslandMode?,
        focusRemainingSecs: Int,
        mediaPlaying: Boolean,
        prayerSoon: Boolean = false,
        navActive: Boolean = false,
        clockActive: Boolean = false,
        downloadActive: Boolean = false,
        captionsActive: Boolean = false,
        recordingActive: Boolean = false,
        tasbihActive: Boolean = false
    ): IslandMode? {
        if (secondary == null) return null
        if (!primary.isCompactActivity) return null
        val candidates = listOf(
            IslandMode.RECORDING to recordingActive,
            IslandMode.TASBIH to tasbihActive,
            IslandMode.NAV to navActive,
            IslandMode.CAPTIONS to captionsActive,
            IslandMode.CLOCK to clockActive,
            IslandMode.FOCUS to (focusRemainingSecs > 0),
            IslandMode.MEDIA to mediaPlaying,
            IslandMode.PRAYER to prayerSoon,
            IslandMode.DOWNLOAD to downloadActive
        )
        return candidates.firstOrNull { (mode, on) -> on && mode != primary && mode != secondary }?.first
    }

    fun sizeFor(mode: IslandMode, hasMedia: Boolean, hasFocus: Boolean): IslandSize = when (mode) {
        IslandMode.IDLE -> IslandSize(112f, 30f)
        IslandMode.CAT -> IslandSize(132f, 32f)
        IslandMode.CONNECTING, IslandMode.LISTENING, IslandMode.THINKING, IslandMode.SPEAKING,
        IslandMode.VOICE_ERROR, IslandMode.FOCUS, IslandMode.PRAYER, IslandMode.TASBIH, IslandMode.MEDIA,
        IslandMode.CLOCK, IslandMode.DOWNLOAD, IslandMode.CAPTIONS, IslandMode.RECORDING -> IslandSize(232f, 36f)
        IslandMode.GAME -> IslandSize(336f, 68f)
        IslandMode.NAV -> IslandSize(276f, 40f)
        IslandMode.STATUS -> IslandSize(256f, 36f)
        IslandMode.EVENT -> IslandSize(336f, 68f)
        IslandMode.EXPANDED -> {
            // 1.9.1: the expanded island is measured content, not an estimate. 268dp reserved space for
            // rows that no longer exist, which is what produced a tall empty box on a real phone.
            // header (46) + moment card (34) + control row (58) + padding/gaps ≈ 196.
            var h = 196f
            if (hasMedia) h += 58f
            if (hasFocus) h += 14f
            IslandSize(352f, h)
        }
    }

    /** Where the 0..1 focus ring should be, never fully empty so the ring is always visible. */
    fun focusProgress(remainingSecs: Int, totalMinutes: Int): Float {
        val total = (totalMinutes * 60).coerceAtLeast(60)
        return (1f - remainingSecs.toFloat() / total).coerceIn(0.03f, 1f)
    }
}
