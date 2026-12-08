package com.purrsi

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.today.AdhanPrayers
import com.purrsi.feature.today.AdhanSettings
import com.purrsi.feature.today.DexAdhan
import com.purrsi.feature.today.DexCities
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.PrayerSlot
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
import java.time.ZonedDateTime

/** v13.9.0 — adhan reminders: scheduling maths, island countdown, persistence, alarm arming. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V139AdhanTest {

    private val herat = DexCities.byId("herat")!!
    private val zone = ZoneId.of("Asia/Kabul")
    private val date = LocalDate.of(2026, 12, 4)
    private val day = DexPrayerTimes.compute(herat, date)
    private val all = AdhanSettings(true, AdhanPrayers.toSet(), 10, onTime = true, voice = true, islandCountdown = true)

    private fun at(min: Int): ZonedDateTime = date.atStartOfDay(zone).plusMinutes(min.toLong())
    private fun prayerMs(slot: PrayerSlot, d: LocalDate = date): Long {
        val m = DexPrayerTimes.compute(herat, d).minutes[slot]!!
        return d.atStartOfDay(zone).plusMinutes(m.toLong()).toInstant().toEpochMilli()
    }

    @Test
    fun headsUpComesBeforeOnTime() {
        val dhuhr = day.minutes[PrayerSlot.DHUHR]!!
        val ev = DexAdhan.computeNextEvent(herat, at(dhuhr - 30), all)!!
        assertEquals(PrayerSlot.DHUHR, ev.slot)
        assertTrue(ev.isPre)
        assertEquals(prayerMs(PrayerSlot.DHUHR) - 10 * 60_000L, ev.atMs)

        val ev2 = DexAdhan.computeNextEvent(herat, at(dhuhr - 5), all)!!
        assertEquals(PrayerSlot.DHUHR, ev2.slot)
        assertFalse(ev2.isPre)
        assertEquals(prayerMs(PrayerSlot.DHUHR), ev2.atMs)
    }

    @Test
    fun skipsDisabledPrayersAndSunrise() {
        val fajr = day.minutes[PrayerSlot.FAJR]!!
        val s = all.copy(slots = setOf(PrayerSlot.ASR))
        val ev = DexAdhan.computeNextEvent(herat, at(fajr - 60), s)!!
        assertEquals(PrayerSlot.ASR, ev.slot)
        assertFalse(AdhanPrayers.contains(PrayerSlot.SUNRISE))
    }

    @Test
    fun rollsOverToTomorrowFajrAfterIsha() {
        val isha = day.minutes[PrayerSlot.ISHA]!!
        val ev = DexAdhan.computeNextEvent(herat, at(isha + 5), all.copy(leadMinutes = 0))!!
        assertEquals(PrayerSlot.FAJR, ev.slot)
        assertEquals(prayerMs(PrayerSlot.FAJR, date.plusDays(1)), ev.atMs)
    }

    @Test
    fun nothingWhenDisabledOrNoTiming() {
        assertNull(DexAdhan.computeNextEvent(herat, at(600), all.copy(enabled = false)))
        assertNull(DexAdhan.computeNextEvent(herat, at(600), all.copy(slots = emptySet())))
        assertNull(DexAdhan.computeNextEvent(herat, at(600), all.copy(leadMinutes = 0, onTime = false)))
    }

    @Test
    fun islandCountdownOnlyInLast15Minutes() {
        val maghrib = day.minutes[PrayerSlot.MAGHRIB]!!
        assertNull(DexAdhan.computeCountdown(herat, at(maghrib - 40), all, true, true))
        val cd = DexAdhan.computeCountdown(herat, at(maghrib - 12), all, true, true)
        assertNotNull(cd)
        assertEquals(PrayerSlot.MAGHRIB, cd!!.slot)
        assertEquals(12, cd.minutesLeft)
        assertEquals("اذان مغرب", cd.label)
        assertNull(DexAdhan.computeCountdown(herat, at(maghrib - 12), all.copy(islandCountdown = false), true, true))
        assertEquals("Isha", DexAdhan.computeCountdown(herat, at(day.minutes[PrayerSlot.ISHA]!! - 3), all, false, true)!!.label)
    }

    @Test
    fun spokenTextsAndAfghanIsha() {
        assertEquals("دوست من، 10 دقیقه تا اذان مغرب مانده.", DexAdhan.spokenText(PrayerSlot.MAGHRIB, true, 10, true, true))
        assertEquals("وقت نماز خفتن است، قبول باشه.", DexAdhan.spokenText(PrayerSlot.ISHA, false, 10, true, true))
        assertEquals("وقت نماز عشا است، قبول باشه.", DexAdhan.spokenText(PrayerSlot.ISHA, false, 10, true, false))
        assertEquals("It's time for Asr prayer, may it be accepted.", DexAdhan.spokenText(PrayerSlot.ASR, false, 5, false, true))
    }

    @Test
    fun settingsPersistAndArmAlarm() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DexDayPrefs.setCity(app, "herat")
        assertFalse(DexAdhan.settings(app).enabled) // off by default
        DexAdhan.save(app, all.copy(leadMinutes = 15, slots = setOf(PrayerSlot.FAJR, PrayerSlot.MAGHRIB), voice = false))
        val s = DexAdhan.settings(app)
        assertTrue(s.enabled)
        assertEquals(15, s.leadMinutes)
        assertEquals(setOf(PrayerSlot.FAJR, PrayerSlot.MAGHRIB), s.slots)
        assertFalse(s.voice)
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertNotNull(shadowOf(am).nextScheduledAlarm)

        DexAdhan.save(app, s.copy(enabled = false))
        assertNull(shadowOf(am).nextScheduledAlarm)
    }

    @Test
    fun islandPrayerModePriority() {
        fun mode(focus: Int, media: Boolean, prayer: Boolean) =
            DexIslandModel.primaryMode(false, false, LiveState.IDLE, false, focus, media, false, false, prayer)
        assertEquals(IslandMode.PRAYER, mode(0, media = true, prayer = true))
        assertEquals(IslandMode.FOCUS, mode(120, media = false, prayer = true))
        assertEquals(IslandMode.PRAYER, DexIslandModel.secondaryMode(IslandMode.FOCUS, 120, false, true))
        assertEquals(IslandMode.MEDIA, DexIslandModel.secondaryMode(IslandMode.PRAYER, 0, true, true))
        assertEquals(DexIslandModel.sizeFor(IslandMode.FOCUS, false, false), DexIslandModel.sizeFor(IslandMode.PRAYER, false, false))
    }
}
