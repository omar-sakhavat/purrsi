package com.purrsi

import com.purrsi.feature.island.ClockState
import com.purrsi.feature.island.DexDownload
import com.purrsi.feature.island.DexLiveActivities
import com.purrsi.feature.island.DexTimers
import com.purrsi.feature.island.StopwatchState
import com.purrsi.feature.island.TimerState
import com.purrsi.live.LiveState
import com.purrsi.ui.DexIslandModel
import com.purrsi.ui.IslandEvent
import com.purrsi.ui.IslandEventKind
import com.purrsi.ui.IslandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v13.12 (wave 3) — island timer / stopwatch, downloads and Google Maps navigation. */
class V1312IslandToolsTest {

    @Test
    fun timerPauseResumeAddTime() {
        val t0 = DexTimers.startTimer(600_000L, " چای ", now = 1_000L)
        assertTrue(t0.active && !t0.paused)
        assertEquals("چای", t0.label)
        assertEquals(600_000L, t0.leftMs(1_000L))
        assertEquals(0.5f, t0.progress(301_000L), 1e-6f)
        val p = DexTimers.pause(t0, now = 101_000L)
        assertTrue(p.paused)
        assertEquals(500_000L, p.leftMs(999_999L)) // frozen while paused
        val r = DexTimers.resume(p, now = 200_000L)
        assertFalse(r.paused)
        assertEquals(700_000L, r.endAtMs)
        assertEquals(760_000L, DexTimers.addTime(r, 60_000L, 200_000L).endAtMs)
        assertEquals(0L, r.leftMs(9_999_999L))
        assertEquals(DexTimers.MAX_MS, DexTimers.startTimer(Long.MAX_VALUE / 2, "", 0L).totalMs)
    }

    @Test
    fun stopwatchAndLaps() {
        var s = DexTimers.swStart(StopwatchState(), now = 10_000L)
        assertEquals(5_000L, s.elapsed(15_000L))
        s = DexTimers.swLap(s, now = 15_000L)
        s = DexTimers.swPause(s, now = 22_000L)
        assertFalse(s.running)
        assertEquals(12_000L, s.elapsed(99_999L))
        assertEquals(listOf(5_000L), s.laps)
        s = DexTimers.swStart(s, now = 30_000L)
        assertEquals(15_000L, s.elapsed(33_000L))
        val c = ClockState(TimerState(), s)
        assertTrue(c.active && !c.showsTimer)
        assertTrue(ClockState(DexTimers.startTimer(60_000L, "", 0L), s).showsTimer)
    }

    @Test
    fun formattingAndParsing() {
        assertEquals("1:01", DexTimers.clock(61_000L))
        assertEquals("9:41", DexTimers.clock(581_000L))
        assertEquals("1:01:01", DexTimers.clock(3_661_000L))
        assertEquals("0:05.4", DexTimers.clock(5_430L, withTenths = true))
        assertEquals(1_500_000L, DexTimers.parseDuration("25"))
        assertEquals(90_000L, DexTimers.parseDuration("1:30"))
        assertEquals(3_600_000L, DexTimers.parseDuration("۱:۰۰:۰۰"))
        assertNull(DexTimers.parseDuration("abc"))
        assertNull(DexTimers.parseDuration("0"))
        assertNull(DexTimers.parseDuration(""))
    }

    @Test
    fun spokenDurations() {
        assertEquals(600_000L, DexTimers.parseSpoken("تایمر ۱۰ دقیقه‌ای بذار"))
        assertEquals(1_500_000L, DexTimers.parseSpoken("بیست و پنج دقیقه"))
        assertEquals(5_400_000L, DexTimers.parseSpoken("یک ساعت و نیم تایمر"))
        assertEquals(1_800_000L, DexTimers.parseSpoken("نیم ساعت"))
        assertEquals(90_000L, DexTimers.parseSpoken("۹۰ ثانیه"))
        assertEquals(900_000L, DexTimers.parseSpoken("یه ربع"))
        assertEquals(300_000L, DexTimers.parseSpoken("timer for 5 minutes"))
        assertEquals(3_600_000L, DexTimers.parseSpoken("set a timer for an hour"))
        assertEquals(180_000L, DexTimers.parseSpoken("تایمر 3"))
        assertNull(DexTimers.parseSpoken("تایمر بذار"))
    }

    @Test
    fun downloadProgressAndCompletion() {
        assertEquals(45, DexLiveActivities.progressPct(45, 100, false))
        assertEquals(50, DexLiveActivities.progressPct(512, 1024, false))
        assertEquals(-1, DexLiveActivities.progressPct(0, 0, true))
        assertNull(DexLiveActivities.progressPct(0, 0, false))

        val a = DexDownload("k1", "Chrome", "movie.mp4", 40, 1_000L)
        var (list, done) = DexLiveActivities.applyDownload(emptyList(), a, "k1", 1_000L)
        assertEquals(1, list.size); assertNull(done)
        val b = DexDownload("k2", "Telegram", "doc.pdf", 10, 2_000L)
        DexLiveActivities.applyDownload(list, b, "k2", 2_000L).let { list = it.first }
        assertEquals("k2", list.first().key) // newest first
        // finished with 100 % → removed + done
        DexLiveActivities.applyDownload(list, a.copy(pct = 100), "k1", 3_000L).let { (l, d) -> list = l; done = d }
        assertEquals(listOf("k2"), list.map { it.key }); assertEquals("movie.mp4", done?.title)
        // removed at 10 % → cancelled, no "done"
        DexLiveActivities.applyDownload(list, null, "k2", 4_000L).let { (l, d) -> list = l; done = d }
        assertTrue(list.isEmpty()); assertNull(done)
        // removed at 97 % → counts as done (apps drop the bar right before 100)
        val c = DexDownload("k3", "Play Store", "Game", 97, 5_000L)
        assertNotNull(DexLiveActivities.applyDownload(listOf(c), null, "k3", 6_000L).second)
        // stale entries are dropped on the next update
        assertTrue(DexLiveActivities.applyDownload(listOf(c), null, "zz", 5_000L + 200_000L).first.isEmpty())
    }

    @Test
    fun navigationParsing() {
        assertEquals("↱", DexLiveActivities.glyphFor("Turn right onto Jada-e-Mukhabirat"))
        assertEquals("↰", DexLiveActivities.glyphFor("به چپ بپیچید"))
        assertEquals("↖", DexLiveActivities.glyphFor("Keep left at the fork"))
        assertEquals("↶", DexLiveActivities.glyphFor("Make a U-turn"))
        assertEquals("⟳", DexLiveActivities.glyphFor("At the roundabout, take the 2nd exit"))
        assertEquals("↑", DexLiveActivities.glyphFor("Head north"))
        assertEquals("10:45", DexLiveActivities.etaFrom("12 min · 4.3 km · 10:45 ETA"))
        assertEquals("۱۰:۴۵", DexLiveActivities.etaFrom("۱۲ دقیقه · ۴٫۳ کیلومتر · ۱۰:۴۵"))
        assertEquals("12 min", DexLiveActivities.etaFrom("12 min · 4.3 km"))
        assertEquals("", DexLiveActivities.etaFrom(""))
        val n = DexLiveActivities.parseNav("200 m", "Turn right onto Main St", "5 min · 1.2 km · 18:02 ETA", "", 1L, null, null)!!
        assertEquals("200 m", n.primary)
        assertEquals("Turn right onto Main St", n.secondary)
        assertEquals("18:02", n.eta)
        assertEquals("↱", n.glyph)
        assertNull(DexLiveActivities.parseNav("", "", "", "", 1L, null, null))
    }

    @Test
    fun islandPriorities() {
        fun primary(nav: Boolean = false, clock: Boolean = false, dl: Boolean = false, media: Boolean = false, focus: Int = 0, live: LiveState = LiveState.IDLE) =
            DexIslandModel.primaryMode(false, false, live, false, focus, media, false, false, false, false, nav, clock, dl)
        assertEquals(IslandMode.NAV, primary(nav = true, clock = true, dl = true, media = true))
        assertEquals(IslandMode.CLOCK, primary(clock = true, focus = 300, media = true))
        assertEquals(IslandMode.DOWNLOAD, primary(dl = true, media = true))
        assertEquals(IslandMode.LISTENING, primary(nav = true, live = LiveState.LISTENING))
        assertEquals(IslandMode.MEDIA, primary(media = true)) // old behaviour untouched
        // the next activity detaches into the bubble
        assertEquals(IslandMode.CLOCK, DexIslandModel.secondaryMode(IslandMode.NAV, 0, true, false, navActive = true, clockActive = true))
        assertEquals(IslandMode.MEDIA, DexIslandModel.secondaryMode(IslandMode.DOWNLOAD, 0, true, downloadActive = true))
        assertEquals(IslandMode.NAV, DexIslandModel.secondaryMode(IslandMode.LISTENING, 0, false, navActive = true))
        assertEquals(IslandMode.DOWNLOAD, DexIslandModel.secondaryMode(IslandMode.CLOCK, 0, false, clockActive = true, downloadActive = true))
        assertTrue(IslandMode.NAV.isCompactActivity && IslandMode.CLOCK.isCompactActivity && IslandMode.DOWNLOAD.isCompactActivity)
        assertTrue(DexIslandModel.sizeFor(IslandMode.NAV, false, false).widthDp > DexIslandModel.sizeFor(IslandMode.CLOCK, false, false).widthDp)
        assertEquals(3_600L, IslandEvent.durationMsFor(IslandEventKind.DOWNLOAD_DONE))
    }
}
