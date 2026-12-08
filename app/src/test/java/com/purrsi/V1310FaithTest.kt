package com.purrsi

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.today.DexCities
import com.purrsi.feature.today.DexFaithAlarms
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.feature.today.DexHijri
import com.purrsi.feature.today.DexOccasions
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexQibla
import com.purrsi.feature.today.DexRamadan
import com.purrsi.feature.today.DexTasbih
import com.purrsi.feature.today.OccRegion
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.feature.today.RamadanEvent
import com.purrsi.feature.today.RamadanSettings
import com.purrsi.feature.today.TasbihState
import com.purrsi.live.LiveState
import com.purrsi.ui.DexIslandModel
import com.purrsi.ui.IslandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** v13.10.0 — faith pack: Hijri date, occasions, Ramadan, Qibla, tasbih, island TASBIH mode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1310FaithTest {
    private val herat = DexCities.byId("herat")!!
    private val tehran = DexCities.byId("tehran")!!
    private val kabulZone = ZoneId.of("Asia/Kabul")

    @Test
    fun hijriUmmAlQuraWithOffset() {
        assertEquals(listOf(1448, 6, 24), DexHijri.of(LocalDate.of(2026, 12, 4)).toList())
        assertEquals(listOf(1448, 6, 23), DexHijri.of(LocalDate.of(2026, 12, 4), -1).toList())
        assertEquals("۲۴ جمادی‌الثانی ۱۴۴۸", DexHijri.format(DexHijri.of(LocalDate.of(2026, 12, 4)), true))
        assertEquals(listOf(1448, 9, 1), DexHijri.of(LocalDate.of(2027, 2, 8)).toList())
    }

    @Test
    fun occasionsByRegion() {
        val eidFitr = LocalDate.of(2027, 3, 9)
        assertTrue(DexOccasions.on(eidFitr, OccRegion.AF).any { it.en == "Eid al-Fitr" })
        assertTrue(DexOccasions.on(eidFitr, OccRegion.IR).any { it.en == "Eid al-Fitr" })
        assertTrue(DexOccasions.on(LocalDate.of(2027, 5, 16), OccRegion.AF).any { it.en == "Eid al-Adha" })
        assertTrue(DexOccasions.on(LocalDate.of(2027, 3, 21), OccRegion.AF).any { it.en == "Nowruz" })
        assertTrue(DexOccasions.on(LocalDate.of(2027, 8, 19), OccRegion.AF).any { it.en == "Afghan Independence Day" })
        assertTrue(DexOccasions.on(LocalDate.of(2027, 8, 19), OccRegion.IR).none { it.en == "Afghan Independence Day" })
        assertTrue(DexOccasions.on(LocalDate.of(2027, 4, 2), OccRegion.IR).any { it.en.startsWith("Sizdah") })
        assertTrue(DexOccasions.on(LocalDate.of(2027, 4, 2), OccRegion.AF).isEmpty())
        // Yalda (30 Qaws / Azar) is the next one after 4 Dec 2026
        val next = DexOccasions.next(LocalDate.of(2026, 12, 4), OccRegion.AF)!!
        assertEquals(LocalDate.of(2026, 12, 21), next.first)
        assertTrue(next.second.any { it.en == "Yalda night" })
    }

    @Test
    fun occasionHeadsUpIsTheEveningBefore() {
        val now = LocalDate.of(2026, 12, 4).atTime(9, 0).atZone(kabulZone)
        val (at, date) = DexFaithAlarms.nextOccasionHeadsUp(herat, now, 0)!!
        assertEquals(LocalDate.of(2026, 12, 21), date)
        assertEquals(LocalDate.of(2026, 12, 20).atTime(20, 0).atZone(kabulZone).toInstant().toEpochMilli(), at)
    }

    @Test
    fun ramadanDetectionAndEvents() {
        val d = LocalDate.of(2027, 2, 20)
        assertTrue(DexRamadan.isRamadan(d))
        assertEquals(13, DexRamadan.dayOf(d))
        assertFalse(DexRamadan.isRamadan(LocalDate.of(2026, 12, 4)))
        assertEquals(66, DexRamadan.daysUntil(LocalDate.of(2026, 12, 4)))

        val s = RamadanSettings(auto = true, sehriLead = 30, iftarVoice = true)
        val day = DexPrayerTimes.compute(herat, d)
        val fajr = day.minutes[PrayerSlot.FAJR]!!
        val maghrib = day.minutes[PrayerSlot.MAGHRIB]!!
        val base = d.atStartOfDay(kabulZone)
        val ev = DexRamadan.nextEvent(herat, base.plusMinutes((fajr - 60).toLong()), s, 0)!!
        assertEquals(RamadanEvent.Kind.SEHRI, ev.kind)
        assertEquals(base.plusMinutes((fajr - 30).toLong()).toInstant().toEpochMilli(), ev.atMs)
        val ev2 = DexRamadan.nextEvent(herat, base.plusMinutes((fajr + 10).toLong()), s, 0)!!
        assertEquals(RamadanEvent.Kind.IFTAR, ev2.kind)
        assertEquals(base.plusMinutes(maghrib.toLong()).toInstant().toEpochMilli(), ev2.atMs)
        assertNull(DexRamadan.nextEvent(herat, base, s.copy(auto = false), 0))

        val cd = DexRamadan.computeCountdown(herat, base.plusMinutes((maghrib - 40).toLong()), s, 0, true)!!
        assertEquals("افطار", cd.label)
        assertEquals(40, cd.minutesLeft)
        assertNull(DexRamadan.computeCountdown(herat, base.plusMinutes((maghrib - 90).toLong()), s, 0, true))
        val nonRam = LocalDate.of(2026, 12, 4).atStartOfDay(kabulZone).plusMinutes(17 * 60L)
        assertNull(DexRamadan.computeCountdown(herat, nonRam, s, 0, true))
        assertTrue(DexRamadan.iftarText(true).contains("افطار"))
    }

    @Test
    fun qiblaBearings() {
        assertEquals(242.5, DexQibla.bearing(herat.lat, herat.lon), 0.6)
        assertEquals(218.4, DexQibla.bearing(tehran.lat, tehran.lon), 0.6)
        val kabul = DexCities.byId("kabul")!!
        assertEquals(250.8, DexQibla.bearing(kabul.lat, kabul.lon), 0.6)
        assertEquals(-20.0, DexQibla.delta(350.0, 10.0), 1e-9)
        assertEquals(20.0, DexQibla.delta(10.0, 350.0), 1e-9)
    }

    @Test
    fun tasbihChainAdvances() {
        val t = "2026-12-04"
        var s = TasbihState(index = 0, count = 32, todayKey = t, todayTotal = 32)
        var r = DexTasbih.advance(s, t)
        assertTrue(r.roundDone); assertFalse(r.chainDone)
        assertEquals(1, r.state.index); assertEquals(0, r.state.count); assertEquals(33, r.state.todayTotal)
        s = TasbihState(index = 2, count = 33, todayKey = t)
        r = DexTasbih.advance(s, t)
        assertTrue(r.chainDone); assertEquals(0, r.state.index); assertEquals(1, r.state.rounds)
        // non-chain preset repeats itself
        r = DexTasbih.advance(TasbihState(index = 3, count = 99, todayKey = t), t)
        assertTrue(r.chainDone); assertEquals(3, r.state.index)
        // new day resets the daily total
        r = DexTasbih.advance(TasbihState(index = 4, count = 5, todayKey = "2026-12-03", todayTotal = 500), t)
        assertEquals(1, r.state.todayTotal); assertEquals(6, r.state.count)
        // custom target
        val c = TasbihState(index = DexTasbih.CUSTOM, customText = "یا الله", customTarget = 313)
        assertEquals(313, DexTasbih.dhikr(c).target)
        assertEquals("یا الله", DexTasbih.dhikr(c).fa)
    }

    @Test
    fun islandTasbihPriority() {
        fun mode(live: LiveState, focus: Int, tasbih: Boolean) =
            DexIslandModel.primaryMode(false, false, live, false, focus, true, false, false, true, tasbih)
        assertEquals(IslandMode.TASBIH, mode(LiveState.IDLE, 300, true))
        assertEquals(IslandMode.LISTENING, mode(LiveState.LISTENING, 0, true))
        assertEquals(IslandMode.FOCUS, mode(LiveState.IDLE, 300, false))
        assertEquals(IslandMode.FOCUS, DexIslandModel.secondaryMode(IslandMode.TASBIH, 300, true, true))
        assertTrue(IslandMode.TASBIH.isCompactActivity)
    }

    @Test
    fun prefsPersistAndAlarmsArm() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(0, DexFaithPrefs.hijriOffset(app))
        assertTrue(DexFaithPrefs.occasionNotify(app))
        assertTrue(DexFaithPrefs.ramadan(app).auto)
        DexFaithPrefs.setHijriOffset(app, 5)
        assertEquals(2, DexFaithPrefs.hijriOffset(app))
        DexFaithPrefs.saveRamadan(app, RamadanSettings(true, 45, false))
        assertEquals(45, DexFaithPrefs.ramadan(app).sehriLead)
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        DexFaithAlarms.schedule(app)
        assertNotNull(shadowOf(am).nextScheduledAlarm) // occasion heads-up is always within 60 days
    }
}
