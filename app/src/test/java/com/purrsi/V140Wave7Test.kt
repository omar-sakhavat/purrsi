package com.purrsi

import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPose
import com.purrsi.feature.pet.DexPetLife
import com.purrsi.feature.pet.DexStarGame
import com.purrsi.feature.pet.PetMood
import com.purrsi.feature.pet.PetMoodRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/** v14.0 (wave 7) — pet moods, reactions, the edge walk and the per-feature switches. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V140Wave7Test {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun reset() {
        ctx.getSharedPreferences("purr_pet", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        DexPetLife.resetForTest()
    }

    @Test
    fun moodPriority() {
        assertEquals(PetMood.LOVED, PetMoodRules.moodFor(2, 5, false, 3, 500))
        assertEquals(PetMood.ENERGETIC, PetMoodRules.moodFor(2, 5, true, 0, 0))
        assertEquals(PetMood.TIRED, PetMoodRules.moodFor(14, 12, false, 0, 0))
        assertEquals(PetMood.SLEEPY, PetMoodRules.moodFor(23, 80, false, 0, 0))
        assertEquals(PetMood.SLEEPY, PetMoodRules.moodFor(3, -1, false, 0, 0)) // unknown battery
        assertEquals(PetMood.BORED, PetMoodRules.moodFor(15, 80, false, 0, 120))
        assertEquals(PetMood.HAPPY, PetMoodRules.moodFor(8, 80, false, 0, 10))
        assertEquals(PetMood.CALM, PetMoodRules.moodFor(16, 80, false, 2, 10))
    }

    @Test
    fun moodBoundariesDoNotTreatUnknownBatteryAsDead() {
        assertEquals(PetMood.SLEEPY, PetMoodRules.moodFor(0, -1, false, 0, 0))
        assertEquals(PetMood.TIRED, PetMoodRules.moodFor(12, 15, false, 0, 0))
        assertEquals(PetMood.CALM, PetMoodRules.moodFor(12, 16, false, 0, 0))
        assertEquals(PetMood.BORED, PetMoodRules.moodFor(12, 80, false, 0, PetMoodRules.BORED_AFTER_MIN))
    }

    @Test
    fun edgeWalkNeverLeavesDisplayBoundsOnSmallOrLargeDisplays() {
        for ((w, h, size) in listOf(Triple(320, 568, 96), Triple(1080, 2400, 220), Triple(1440, 3200, 300))) {
            val path = PetMoodRules.edgeWalkPath(w, h, size, startX = w / 2, startY = h / 2,
                margin = 8, topY = 100, bottomPad = 160)
            assertTrue(path.isNotEmpty())
            path.forEach { point ->
                assertTrue("x=${point.x} width=$w", point.x in 0..(w - size).coerceAtLeast(0))
                assertTrue("y=${point.y} height=$h", point.y in 0..(h - size).coerceAtLeast(0))
            }
        }
    }

    @Test
    fun everyMoodHasAPoseAndLines() {
        for (m in PetMood.values()) {
            assertTrue(m.label(true).isNotBlank() && m.label(false).isNotBlank())
            assertTrue(PetMoodRules.lineFor(m, true, 0) != PetMoodRules.lineFor(m, true, 1))
            assertEquals(PetMoodRules.lineFor(m, false, 0), PetMoodRules.lineFor(m, false, 2))
            assertTrue(PetMoodRules.lineFor(m, true, -1).isNotBlank())
            PetMoodRules.poseFor(m)
        }
        assertEquals(PurrsiPose.SLEEP, PetMoodRules.poseFor(PetMood.SLEEPY))
        assertEquals(PurrsiPose.CONFUSED, PetMoodRules.notificationPose(PetMood.SLEEPY))
        assertEquals(PurrsiPose.PHONE, PetMoodRules.notificationPose(null))
    }

    @Test
    fun pettingMakesPurrsiLoved_andFadesAfterTenMinutes() {
        val t = 1_000_000L
        assertEquals(1, DexPetLife.onPetted(t))
        assertEquals(2, DexPetLife.onPetted(t + 1_000))
        assertEquals(3, DexPetLife.onPetted(t + 2_000))
        assertEquals(PetMood.LOVED, DexPetLife.refresh(16, 80, false, t + 3_000))
        assertEquals(PetMood.LOVED, DexPetLife.mood.value)
        assertEquals(0, DexPetLife.petsRecent(t + 2_000 + PetMoodRules.PET_WINDOW_MS + 1))
        assertEquals(PetMood.CALM, DexPetLife.refresh(16, 80, false, t + 2_000 + PetMoodRules.PET_WINDOW_MS + 1))
    }

    @Test
    fun edgeWalkTiming() {
        val r = Random(3)
        repeat(200) {
            val d = PetMoodRules.nextEdgeWalkDelayMs(r)
            assertTrue(d in 20 * 60_000L..40 * 60_000L)
        }
    }

    @Test
    fun edgeWalkPath_staysOnScreenAndHugsTheEdges() {
        val w = 1080; val h = 2400; val pet = 260
        val p = PetMoodRules.edgeWalkPath(w, h, pet, startX = 200, startY = 600, margin = 10, topY = 200, bottomPad = 300)
        assertEquals(3, p.size)
        assertEquals(10, p[0].x) // nearest side = left
        assertEquals(600, p[0].y)
        assertEquals(PurrsiPose.CLIMB, p[1].pose)
        assertEquals(h - pet - 300, p[1].y) // upper half → walks down
        assertEquals(w - pet - 10, p[2].x)
        p.forEach { assertTrue(it.x in 0..(w - pet) && it.y in 0..(h - pet)) }
        val q = PetMoodRules.edgeWalkPath(w, h, pet, startX = 900, startY = 2000, margin = 10, topY = 200, bottomPad = 300)
        assertEquals(w - pet - 10, q[0].x)
        assertEquals(h - pet - 300, q[0].y) // clamped
        assertEquals(200, q[1].y) // lower half → climbs up
        // tiny screens never produce inverted ranges
        PetMoodRules.edgeWalkPath(100, 100, 300, 0, 0, 10, 50, 50).forEach { assertTrue(it.x >= 0 && it.y >= 0) }
    }

    @Test
    fun edgeWalkNeverOverFullscreenOrWhileBusy() {
        fun may(full: Boolean = false, app: Boolean = false, idle: Boolean = true, game: Boolean = false, enabled: Boolean = true) =
            PetMoodRules.mayEdgeWalk(enabled, true, full, app, idle, false, game, false)
        assertTrue(may())
        assertFalse(may(full = true))
        assertFalse(may(app = true))
        assertFalse(may(idle = false))
        assertFalse(may(game = true))
        assertFalse(may(enabled = false))
        assertFalse(PetMoodRules.mayEdgeWalk(true, false, false, false, true, false, false, false))
        assertFalse(PetMoodRules.mayEdgeWalk(true, true, false, false, true, false, false, true))
    }

    @Test
    fun switchesPersist_andGameSwitchBlocksTheGame() {
        assertTrue(DexPetLife.settings(ctx).let { it.moods && it.reactNotifs && it.reactCharging && it.reactShake && it.game })
        assertFalse(DexPetLife.settings(ctx).edgeWalk) // off by default (user's choice)
        DexPetLife.update(ctx) { it.copy(edgeWalk = true) }
        DexPetLife.resetForTest()
        assertTrue(DexPetLife.settings(ctx).edgeWalk)
        DexPetLife.update(ctx) { it.copy(edgeWalk = false, game = false, reactShake = false) }
        DexPetLife.resetForTest() // forces a reload from prefs
        val s = DexPetLife.settings(ctx)
        assertFalse(s.edgeWalk); assertFalse(s.game); assertFalse(s.reactShake)
        assertTrue(s.moods && s.reactNotifs && s.reactCharging)
        DexStarGame.start(ctx)
        assertFalse(DexStarGame.isPlaying())
        DexPetLife.update(ctx) { it.copy(game = true) }
        DexStarGame.start(ctx)
        assertTrue(DexStarGame.isPlaying())
        DexStarGame.stop(ctx)
        assertFalse(DexStarGame.isPlaying())
    }

    @Test
    fun deviceMoodWorksWithoutTheService() {
        val m = DexPetLife.refreshFromDevice(ctx)
        assertEquals(m, DexPetLife.mood.value)
    }
}
