package com.purrsi

import com.purrsi.live.LiveState
import com.purrsi.physics.DexMotionMath
import com.purrsi.ui.DexIslandModel
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import com.purrsi.ui.IslandMode
import com.purrsi.ui.islandAccessibilityLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v13.6 — motion engine math + Purrsi Island state model.
 * These guard the "smooth, never stuck" guarantees: motion always reaches its target, never goes
 * backwards, keeps a real cruise speed, and the island always resolves to exactly one sensible state.
 */
class V136MotionAndIslandTest {

    // ------------------------------ motion ------------------------------

    @Test
    fun trapezoid_startsAtZero_endsAtOne_andIsMonotonic() {
        val dist = 600f
        val speed = 250f
        val total = DexMotionMath.trapezoidDuration(dist, speed, 0.2f)
        assertEquals(0f, DexMotionMath.trapezoidFraction(0f, dist, speed, 0.2f), 1e-6f)
        assertEquals(1f, DexMotionMath.trapezoidFraction(total, dist, speed, 0.2f), 1e-6f)
        assertEquals(1f, DexMotionMath.trapezoidFraction(total + 5f, dist, speed, 0.2f), 1e-6f)
        var prev = -1f
        var t = 0f
        while (t <= total) {
            val f = DexMotionMath.trapezoidFraction(t, dist, speed, 0.2f)
            assertTrue("fraction went backwards at t=$t", f >= prev - 1e-6f)
            prev = f
            t += 1f / 120f
        }
    }

    @Test
    fun trapezoid_isContinuous_noTeleportBetweenFrames() {
        // at 60 Hz, one frame must never move more than cruise speed * frame time (+ tiny epsilon)
        val dist = 900f
        val speed = 300f
        val total = DexMotionMath.trapezoidDuration(dist, speed, 0.2f)
        val dt = 1f / 60f
        var t = 0f
        var prevPx = 0f
        while (t <= total + dt) {
            val px = DexMotionMath.trapezoidFraction(t, dist, speed, 0.2f) * dist
            assertTrue("jump of ${px - prevPx}px in one frame", px - prevPx <= speed * dt + 0.5f)
            prevPx = px
            t += dt
        }
    }

    @Test
    fun trapezoid_easesIn_slowerAtStartThanCruise() {
        val dist = 800f
        val speed = 200f
        val early = DexMotionMath.trapezoidFraction(0.05f, dist, speed, 0.2f) * dist
        val cruiseStep = (DexMotionMath.trapezoidFraction(2.05f, dist, speed, 0.2f) -
            DexMotionMath.trapezoidFraction(2.0f, dist, speed, 0.2f)) * dist
        assertTrue("first 50 ms should be slower than a cruise 50 ms", early < cruiseStep)
    }

    @Test
    fun trapezoid_shortHop_doesNotTakeForever() {
        val total = DexMotionMath.trapezoidDuration(20f, 250f, 0.2f)
        assertTrue("20 px move took ${total}s", total < 0.25f)
        assertEquals(0f, DexMotionMath.trapezoidDuration(0f, 250f, 0.2f), 0f)
    }

    @Test
    fun easings_hitTheirEndpoints() {
        val curves = listOf<(Float) -> Float>(
            { DexMotionMath.easeInOutCubic(it) },
            { DexMotionMath.easeOutCubic(it) },
            { DexMotionMath.easeOutBack(it) },
            { DexMotionMath.easeInQuad(it) },
            { DexMotionMath.easeInOutSine(it) }
        )
        for (c in curves) {
            assertEquals(0f, c(0f), 1e-4f)
            assertEquals(1f, c(1f), 1e-4f)
        }
        assertTrue("easeOutBack should overshoot for the springy feel", (0..100).any { DexMotionMath.easeOutBack(it / 100f) > 1.01f })
    }

    @Test
    fun hopArc_isZeroAtEnds_andPeaksInMiddle() {
        assertEquals(0f, DexMotionMath.hopArc(0f), 1e-6f)
        assertEquals(0f, DexMotionMath.hopArc(1f), 1e-6f)
        assertEquals(1f, DexMotionMath.hopArc(0.5f), 1e-6f)
        val d = DexMotionMath.hopDurationSec(90f, 6800f)
        assertTrue(d in 0.18f..0.9f)
    }

    @Test
    fun gaitCadence_followsSpeed() {
        assertEquals(12, DexMotionMath.gaitFpsForSpeed(94f))
        assertTrue(DexMotionMath.gaitFpsForSpeed(330f) > DexMotionMath.gaitFpsForSpeed(94f))
        assertTrue(DexMotionMath.gaitFpsForSpeed(10f) >= 9)
        assertTrue(DexMotionMath.gaitFpsForSpeed(5000f) <= 26)
    }

    @Test
    fun bubbleBias_keepsBubbleOnScreen() {
        val screen = 1080
        val sprite = 300
        val half = 320
        assertEquals(-1f, DexMotionMath.bubbleBias(10, sprite, screen, half), 0f)
        assertEquals(1f, DexMotionMath.bubbleBias(screen - sprite - 10, sprite, screen, half), 0f)
        assertEquals(0f, DexMotionMath.bubbleBias((screen - sprite) / 2, sprite, screen, half), 0f)
    }

    @Test
    fun clampX_keepsSpriteFullyVisible() {
        assertEquals(10, DexMotionMath.clampX(-500, 300, 1080, 10))
        assertEquals(1080 - 300 - 10, DexMotionMath.clampX(5000, 300, 1080, 10))
    }

    // ------------------------------ island ------------------------------

    private fun mode(
        expanded: Boolean = false,
        event: Boolean = false,
        live: LiveState = LiveState.IDLE,
        loading: Boolean = false,
        focus: Int = 0,
        media: Boolean = false,
        status: Boolean = false,
        cat: Boolean = false
    ) = DexIslandModel.primaryMode(expanded, event, live, loading, focus, media, status, cat)

    @Test
    fun island_priorities() {
        assertEquals(IslandMode.IDLE, mode())
        assertEquals(IslandMode.CAT, mode(cat = true))
        assertEquals(IslandMode.MEDIA, mode(media = true, cat = true))
        assertEquals(IslandMode.FOCUS, mode(focus = 60, media = true))
        assertEquals(IslandMode.LISTENING, mode(live = LiveState.LISTENING, focus = 60, media = true))
        assertEquals(IslandMode.SPEAKING, mode(live = LiveState.SPEAKING))
        assertEquals(IslandMode.THINKING, mode(loading = true))
        assertEquals(IslandMode.CONNECTING, mode(live = LiveState.CONNECTING))
        assertEquals(IslandMode.VOICE_ERROR, mode(live = LiveState.ERROR))
        assertEquals(IslandMode.EVENT, mode(event = true, live = LiveState.LISTENING))
        assertEquals(IslandMode.EXPANDED, mode(expanded = true, event = true))
        assertEquals(IslandMode.STATUS, mode(status = true))
    }

    @Test
    fun island_gameOwnsPlayfield_andSplitNeverStealsRecording() {
        assertEquals(IslandMode.GAME, DexIslandModel.primaryMode(
            expanded = true, hasEvent = true, liveState = LiveState.SPEAKING,
            isLoadingChat = true, focusRemainingSecs = 30, mediaPlaying = true,
            hasStatus = true, catInside = true, gameActive = true
        ))
        assertEquals(IslandMode.RECORDING, DexIslandModel.secondaryMode(
            IslandMode.LISTENING, 60, true, recordingActive = true
        ))
        assertNull(DexIslandModel.secondaryMode(IslandMode.GAME, 60, true, recordingActive = true))
    }

    @Test
    fun island_split_keepsTasbihVisibleAsSecondAndThirdActivity() {
        assertEquals(IslandMode.TASBIH, DexIslandModel.secondaryMode(
            IslandMode.LISTENING, 0, false, tasbihActive = true
        ))
        assertEquals(IslandMode.TASBIH, DexIslandModel.tertiaryMode(
            primary = IslandMode.LISTENING,
            secondary = IslandMode.MEDIA,
            focusRemainingSecs = 0,
            mediaPlaying = true,
            tasbihActive = true
        ))
        assertNull(DexIslandModel.tertiaryMode(
            primary = IslandMode.LISTENING,
            secondary = IslandMode.TASBIH,
            focusRemainingSecs = 0,
            mediaPlaying = false,
            tasbihActive = true
        ))
    }

    @Test
    fun island_split_showsSecondActivityAsBubble() {
        assertEquals(IslandMode.FOCUS, DexIslandModel.secondaryMode(IslandMode.LISTENING, 120, false))
        assertEquals(IslandMode.MEDIA, DexIslandModel.secondaryMode(IslandMode.FOCUS, 120, true))
        assertNull(DexIslandModel.secondaryMode(IslandMode.FOCUS, 120, false))
        assertNull(DexIslandModel.secondaryMode(IslandMode.EXPANDED, 120, true))
        assertNull(DexIslandModel.secondaryMode(IslandMode.EVENT, 120, true))
        assertNull(DexIslandModel.secondaryMode(IslandMode.IDLE, 120, true))
    }

    @Test
    fun islandAccessibilityLabels_coverEveryModeAndBothLanguages() {
        IslandMode.entries.forEach { mode ->
            val fa = islandAccessibilityLabel(mode, isFa = true)
            val en = islandAccessibilityLabel(mode, isFa = false)
            assertTrue("$mode Persian label is blank", fa.isNotBlank())
            assertTrue("$mode English label is blank", en.isNotBlank())
            assertTrue("$mode labels should be localized", fa != en)
        }
        assertEquals("جزیرهٔ پرسی، باز شده", islandAccessibilityLabel(IslandMode.LISTENING, true, expanded = true))
        assertEquals("Purrsi Island, expanded", islandAccessibilityLabel(IslandMode.LISTENING, false, expanded = true))
    }

    @Test
    fun island_sizes_growWithContent() {
        val idle = DexIslandModel.sizeFor(IslandMode.IDLE, false, false)
        val voice = DexIslandModel.sizeFor(IslandMode.LISTENING, false, false)
        val event = DexIslandModel.sizeFor(IslandMode.EVENT, false, false)
        val exp = DexIslandModel.sizeFor(IslandMode.EXPANDED, false, false)
        val expMedia = DexIslandModel.sizeFor(IslandMode.EXPANDED, true, true)
        assertTrue(idle.widthDp < voice.widthDp && voice.widthDp < event.widthDp)
        assertTrue(event.heightDp < exp.heightDp && exp.heightDp < expMedia.heightDp)
        assertEquals(idle.heightDp / 2f, idle.cornerDp, 0f) // compact = perfect pill
    }

    @Test
    fun island_events_haveIdsAndSaneDurations() {
        val a = IslandEvent(IslandEventKind.CHARGING, "Charging", progress = 0.5f)
        val b = IslandEvent(IslandEventKind.CHARGING, "Charging", progress = 0.5f)
        assertTrue(a.id != b.id)
        for (k in IslandEventKind.values()) {
            val d = IslandEvent.durationMsFor(k)
            assertTrue("$k lasts $d ms", d in 1_500L..8_000L)
        }
    }

    @Test
    fun focusProgress_isClampedAndVisible() {
        assertEquals(0.03f, DexIslandModel.focusProgress(25 * 60, 25), 1e-6f)
        assertEquals(1f, DexIslandModel.focusProgress(0, 25), 1e-6f)
        assertEquals(0.5f, DexIslandModel.focusProgress(750, 25), 1e-3f)
    }
}
