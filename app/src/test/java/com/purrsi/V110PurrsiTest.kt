package com.purrsi

import com.purrsi.feature.cat.DexCatMood
import com.purrsi.feature.cat.DexCatMood.Battery
import com.purrsi.feature.cat.DexCatMood.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Purrsi 1.1 — daily rhythm, widgets, pickers. */
class V110PurrsiTest {
    private val now = 1_800_000_000_000L
    private val ok = Battery(80, false)

    @Test fun moodFollowsTheDay() {
        assertEquals(Mood.SLEEPY, DexCatMood.decide(2, ok, now, 0, now))
        assertEquals(Mood.SLEEPY, DexCatMood.decide(23, ok, now, 0, now))
        assertEquals(Mood.LIVELY, DexCatMood.decide(7, ok, now, 0, now))
        assertEquals(Mood.CALM, DexCatMood.decide(14, ok, now, 0, now - 3_600_000L))
        assertEquals(Mood.BORED, DexCatMood.decide(14, ok, now, 0, now - 7 * 3_600_000L))
    }

    @Test fun playAndBatteryWin() {
        assertEquals(Mood.HAPPY, DexCatMood.decide(2, ok, now, now - 60_000L, now))           // remembers play, even at night
        assertEquals(Mood.CALM, DexCatMood.decide(14, ok, now, now - 20 * 60_000L, now))      // …for ~10 minutes
        assertEquals(Mood.LOW_BATTERY, DexCatMood.decide(14, Battery(12, false), now, now - 60_000L, now))
        assertEquals(Mood.CHARGING, DexCatMood.decide(14, Battery(12, true), now, 0, now))
    }

    @Test fun energyIsLowAtNight() {
        assertTrue(DexCatMood.energy(3) < DexCatMood.energy(14))
        assertTrue(DexCatMood.energy(8) > DexCatMood.energy(14))
    }

    @Test fun everyMoodHasAValidFrame() {
        Mood.entries.forEach { assertTrue(it.name, it.frame in 0..15 && it.fa.isNotBlank() && it.en.isNotBlank()) }
    }

    @Test fun batterySaverRule() {
        val ps = com.purrsi.core.DexPowerSaver
        assertTrue(ps.shouldSave(auto = true, pct = 15, charging = false, systemSaver = false))
        assertTrue(!ps.shouldSave(auto = true, pct = 15, charging = true, systemSaver = false))
        assertTrue(ps.shouldSave(auto = true, pct = 90, charging = true, systemSaver = true))
        assertTrue(!ps.shouldSave(auto = false, pct = 5, charging = false, systemSaver = true))
        assertTrue(!ps.shouldSave(auto = true, pct = 20, charging = false, systemSaver = false))
    }
}
