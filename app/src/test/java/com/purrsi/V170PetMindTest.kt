package com.purrsi

import com.purrsi.feature.pet.PetAct
import com.purrsi.feature.pet.PetMindRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** v1.7.0 — the autonomous pet mind must be calm, quiet and predictable. */
class V170PetMindTest {

    @Test
    fun neverActsWhileTheUserIsBusy() {
        assertFalse(PetMindRules.mayAct(quietMs = 60_000, busy = true, calmMode = false))
        assertFalse(PetMindRules.mayAct(quietMs = 60_000, busy = false, calmMode = true))
        assertFalse(PetMindRules.mayAct(quietMs = 1_000, busy = false, calmMode = false))
        assertTrue(PetMindRules.mayAct(quietMs = PetMindRules.BUSY_QUIET_MS, busy = false, calmMode = false))
    }

    @Test
    fun napsWhenLeftAloneLongEnough() {
        val weights = PetMindRules.weights(15, PetMindRules.NAP_AFTER_MS, 70, false, 80, null).toMap()
        val rested = PetMindRules.weights(15, 30_000, 70, false, 80, null).toMap()
        assertTrue("a long-quiet pet naps more", weights.getValue(PetAct.NAP) > rested.getValue(PetAct.NAP))
    }

    @Test
    fun nightMakesItSleepyFaster() {
        val night = PetMindRules.weights(2, 120_000, 70, false, 80, null).toMap()
        assertTrue(night.getValue(PetAct.NAP) >= 40)
        assertTrue(night.getValue(PetAct.YAWN) >= 16)
    }

    @Test
    fun neverRepeatsTheSameActTwiceInARow() {
        val w = PetMindRules.weights(12, 30_000, 60, false, 60, PetAct.PLAY)
        assertTrue(w.none { it.first == PetAct.PLAY })
    }

    @Test
    fun pickIsDeterministicAndInRange() {
        val w = PetMindRules.weights(9, 30_000, 50, true, 90, null)
        val a = PetMindRules.pick(w, Random(7))
        val b = PetMindRules.pick(w, Random(7))
        assertEquals(a, b)
        assertTrue(w.any { it.first == a })
    }

    @Test
    fun loudSoundDoesNotWakeANappingCat() {
        assertNull(PetMindRules.onSound(PetAct.NAP, Random(1)))
        assertNull(PetMindRules.onSound(PetAct.HOP, Random(1)))
    }

    @Test
    fun pettingUsuallyGetsAHappyHop() {
        var hops = 0
        repeat(200) { if (PetMindRules.onPetted(Random(it.toLong())) == PetAct.HOP) hops++ }
        assertTrue("most pets should be joyful, got $hops/200", hops in 120..145)
    }

    @Test
    fun everyActHasATimeWindowAndALabel() {
        PetAct.entries.forEach {
            assertTrue(it.name, it.minMs > 0 && it.maxMs > it.minMs)
            assertTrue(it.name, it.fa.isNotBlank() && it.en.isNotBlank())
        }
    }
}
