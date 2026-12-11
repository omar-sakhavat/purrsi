package com.purrsi

import com.purrsi.ui.IslandActions
import com.purrsi.ui.IslandSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7.0 — the island bar must be contextual, short in compact mode and never show dead slots. */
class V170IslandActionsTest {

    private fun all() = IslandActions.slots(
        hasMedia = true, hasReplyTarget = true, torchAvailable = true,
        timerActive = false, purrsiCanSpeak = true, isExpanded = true
    )

    @Test
    fun compactShowsAtMostThree() {
        val compact = IslandActions.slots(true, true, true, false, true, isExpanded = false)
        assertTrue(compact.size <= 3)
    }

    @Test
    fun expandedShowsTheFullOrderedSet() {
        assertEquals(
            listOf(IslandSlot.MUTE, IslandSlot.SHOT, IslandSlot.TORCH, IslandSlot.TIMER, IslandSlot.MUSIC, IslandSlot.REPLY),
            all()
        )
    }

    @Test
    fun noDeadSlots() {
        val nothing = IslandActions.slots(
            hasMedia = false, hasReplyTarget = false, torchAvailable = false,
            timerActive = false, purrsiCanSpeak = false, isExpanded = true
        )
        assertFalse(nothing.contains(IslandSlot.MUSIC))
        assertFalse(nothing.contains(IslandSlot.REPLY))
        assertFalse(nothing.contains(IslandSlot.TORCH))
        assertFalse(nothing.contains(IslandSlot.MUTE))
        assertEquals(listOf(IslandSlot.SHOT, IslandSlot.TIMER), nothing)
    }

    @Test
    fun timerIsAlwaysReachableEvenWhenCompact() {
        val compact = IslandActions.slots(false, false, false, true, false, isExpanded = false)
        assertTrue(compact.contains(IslandSlot.TIMER))
    }

    @Test
    fun everySlotHasBothLanguagesAndALongPress() {
        IslandSlot.entries.forEach {
            assertTrue(it.fa.isNotBlank() && it.en.isNotBlank())
            assertTrue(IslandActions.longPressLabel(it, true).isNotBlank())
            assertTrue(IslandActions.longPressLabel(it, false).isNotBlank())
        }
    }
}
