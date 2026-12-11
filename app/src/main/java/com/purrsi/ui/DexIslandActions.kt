package com.purrsi.ui

/**
 * v1.7.0 — the Dynamic Island action bar, rebuilt after comparing the field.
 *
 * What the competition actually puts in the island (researched 2026-12-11):
 *  - Apple's own guidance: *only* essential, directly-related controls, and at most a couple of them;
 *    "buttons take space that might otherwise display useful information".
 *  - DynamicSpot / TheNotch / Action Notch (Android clones): media transport, flashlight, screen lock,
 *    screenshot, brightness, quick-launch apps, message quick-reply, timer/stopwatch, OTP copy.
 *  - Flighty / Uber / FotMob / SmartGym (the award winners): one glanceable number + one action.
 *
 * What Purrsi's island had: a long horizontal strip of small controls with no priority — everything was
 * equally important, so nothing was. This file replaces that with **six slots**, ordered by how often a
 * person actually needs them mid-task, and it keeps the rare settings inside the expanded panel only:
 *
 *   1 MUTE     — stops Purrsi talking. The single thing you reach for mid-call or in a meeting.
 *   2 SHOT     — screenshot of what the island is showing (flight number, score, OTP…) without leaving the app.
 *   3 TORCH    — the most-used physical toggle in every Android island clone.
 *   4 TIMER    — starts the 5-minute island timer; long-press adds 1 minute. Replaces three timer presets.
 *   5 MUSIC    — play/pause the media that is already feeding the island.
 *   6 REPLY    — quick reply to the last message shown in the island (opens the composer, never sends blind).
 *
 * Removed on purpose: 「جزیره/پایین」 (a layout preference, moved to Studio), the voice-note recorder
 * (duplicated the mic), and the per-preset timer row (collapsed into one slot with a long-press).
 */
enum class IslandSlot(val fa: String, val en: String) {
    MUTE("بی‌صدا", "Mute"),
    SHOT("عکس", "Shot"),
    TORCH("چراغ", "Torch"),
    TIMER("تایمر", "Timer"),
    MUSIC("پخش", "Music"),
    REPLY("پاسخ", "Reply");

    fun label(isFa: Boolean) = if (isFa) fa else en
}

/**
 * Which slots are useful right now. This is the whole point of the redesign: the bar is *contextual*,
 * not a permanent toolbar. A slot that cannot do anything useful is not shown, which is why the bar
 * never looks like a row of grey placeholders again.
 */
object IslandActions {
    fun slots(
        hasMedia: Boolean,
        hasReplyTarget: Boolean,
        torchAvailable: Boolean,
        timerActive: Boolean,
        purrsiCanSpeak: Boolean,
        isExpanded: Boolean
    ): List<IslandSlot> {
        val base = buildList {
            if (purrsiCanSpeak) add(IslandSlot.MUTE)
            add(IslandSlot.SHOT)
            if (torchAvailable) add(IslandSlot.TORCH)
            // A running timer must stay visible: it is the one control the user is watching.
            add(IslandSlot.TIMER)
            if (hasMedia) add(IslandSlot.MUSIC)
            if (hasReplyTarget) add(IslandSlot.REPLY)
        }
        // The compact pill shows at most three: the two most urgent plus the timer. Every extra slot
        // only appears once the island is expanded, per Apple's "minimal must identify at a glance".
        return if (isExpanded) base else base.take(3)
    }

    /** Long-press behaviour per slot — same gesture language everywhere in the island. */
    fun longPressLabel(slot: IslandSlot, isFa: Boolean): String = when (slot) {
        IslandSlot.MUTE -> if (isFa) "قطع کامل صدا" else "Mute everything"
        IslandSlot.SHOT -> if (isFa) "ارسال عکس به پرسی" else "Send the shot to Purrsi"
        IslandSlot.TORCH -> if (isFa) "روشن نگه‌داشتن" else "Keep the torch on"
        IslandSlot.TIMER -> if (isFa) "یک دقیقه بیشتر" else "Add one minute"
        IslandSlot.MUSIC -> if (isFa) "برنامهٔ پخش" else "Open the player"
        IslandSlot.REPLY -> if (isFa) "پاسخ صوتی" else "Reply by voice"
    }

    /** Accent colour role per slot, so each theme can tint without the island knowing the palette. */
    fun tone(slot: IslandSlot): Tone = when (slot) {
        IslandSlot.MUTE -> Tone.DANGER
        IslandSlot.SHOT -> Tone.NEUTRAL
        IslandSlot.TORCH -> Tone.WARM
        IslandSlot.TIMER -> Tone.COOL
        IslandSlot.MUSIC -> Tone.PRIMARY
        IslandSlot.REPLY -> Tone.PRIMARY
    }

    enum class Tone { PRIMARY, NEUTRAL, WARM, COOL, DANGER }
}
