package com.purrsi

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.GeminiChatModel
import com.purrsi.data.GeminiVoiceOption
import com.purrsi.feature.today.CalendarStyle
import com.purrsi.feature.today.DexCalendar
import com.purrsi.feature.today.DexCities
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexTodayContext
import com.purrsi.feature.today.DexTranslatorLangs
import com.purrsi.feature.today.DexWeatherCodes
import com.purrsi.feature.today.PrayerMethod
import com.purrsi.feature.today.PrayerSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.abs

/** v13.8.0 — Today card (calendar, prayer times, weather), interpreter, voices, model cleanup. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V138FeaturesTest {

    private fun minutes(hhmm: String): Int = hhmm.substring(0, 2).toInt() * 60 + hhmm.substring(3).toInt()

    private fun assertNear(label: String, expected: String, actual: String, tolMin: Int = 2) {
        assertTrue("$label expected≈$expected got $actual", abs(minutes(expected) - minutes(actual)) <= tolMin)
    }

    @Test
    fun heratPrayerTimesMatchReference() {
        val day = DexPrayerTimes.compute(DexCities.byId("herat")!!, LocalDate.of(2026, 12, 4))
        // reference values from the praytimes.org algorithm (Karachi 18°/18°, Hanafi Asr, UTC+4:30)
        assertNear("fajr", "05:42", day.hhmm(PrayerSlot.FAJR))
        assertNear("sunrise", "07:12", day.hhmm(PrayerSlot.SUNRISE))
        assertNear("dhuhr", "12:11", day.hhmm(PrayerSlot.DHUHR))
        assertNear("asr", "15:33", day.hhmm(PrayerSlot.ASR))
        assertNear("maghrib", "17:11", day.hhmm(PrayerSlot.MAGHRIB))
        assertNear("isha", "18:40", day.hhmm(PrayerSlot.ISHA))
    }

    @Test
    fun tehranJafariMatchesOfficialTimetable() {
        val day = DexPrayerTimes.compute(DexCities.byId("tehran")!!, LocalDate.of(2026, 12, 4))
        assertNear("sunrise", "06:58", day.hhmm(PrayerSlot.SUNRISE))
        assertNear("dhuhr", "11:55", day.hhmm(PrayerSlot.DHUHR))
        assertNear("maghrib", "17:11", day.hhmm(PrayerSlot.MAGHRIB))
    }

    @Test
    fun prayerOrderIsMonotonicForEveryCityAllYear() {
        for (city in DexCities.all) {
            var d = LocalDate.of(2026, 1, 1)
            while (d.year == 2026) {
                val p = DexPrayerTimes.compute(city, d)
                val seq = PrayerSlot.entries.map { p.minutes[it]!! }
                assertEquals("${city.id} $d $seq", seq.sorted(), seq)
                d = d.plusDays(15)
            }
        }
    }

    @Test
    fun nextSlotLogic() {
        val p = DexPrayerTimes.compute(DexCities.byId("kabul")!!, LocalDate.of(2026, 6, 21))
        assertEquals(PrayerSlot.FAJR, p.next(0))
        assertEquals(PrayerSlot.DHUHR, p.next(p.minutes[PrayerSlot.SUNRISE]!!))
        assertNull(p.next(23 * 60 + 59))
    }

    @Test
    fun solarHijriAndAfghanMonths() {
        val j = DexCalendar.toSolarHijri(2026, 12, 4)
        assertEquals(listOf(1405, 9, 13), j.toList())
        assertEquals("قوس", DexCalendar.monthName(9, afghan = true))
        assertEquals("آذر", DexCalendar.monthName(9, afghan = false))
        assertEquals("حمل", DexCalendar.monthName(1, true))
        assertEquals("حوت", DexCalendar.monthName(12, true))
        // Nowruz 1405 = 2026-03-21
        assertEquals(listOf(1405, 1, 1), DexCalendar.toSolarHijri(2026, 3, 21).toList())
        val c = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 4) }
        assertEquals("۱۳ قوس ۱۴۰۵", DexCalendar.fullDate(c, true))
        assertTrue(DexCalendar.isAfghan(CalendarStyle.AUTO, "Asia/Kabul"))
        assertFalse(DexCalendar.isAfghan(CalendarStyle.AUTO, "Asia/Tehran"))
        assertTrue(DexCalendar.isAfghan(CalendarStyle.AFGHAN, "Asia/Tehran"))
    }

    @Test
    fun calendarPreferencePropagatesToHomeLine() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DexDayPrefs.setCalendarStyle(app, CalendarStyle.IRANIAN)
        assertFalse(DexCalendar.preferAfghan)
        DexDayPrefs.setCalendarStyle(app, CalendarStyle.AFGHAN)
        assertTrue(DexCalendar.preferAfghan)
        assertEquals(CalendarStyle.AFGHAN, DexDayPrefs.calendarStyle(app))
    }

    @Test
    fun cityDefaultsAndPersistence() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("kabul", DexCities.defaultFor("Asia/Kabul").id)
        assertEquals("tehran", DexCities.defaultFor("Asia/Tehran").id)
        assertEquals(PrayerMethod.KARACHI_HANAFI, DexCities.byId("herat")!!.method)
        DexDayPrefs.setCity(app, "herat")
        assertEquals("herat", DexDayPrefs.city(app).id)
    }

    @Test
    fun openMeteoParsing() {
        val json = """{"current":{"time":"2026-12-04T10:00","temperature_2m":7.4,"weather_code":3,"is_day":1},
            "daily":{"temperature_2m_max":[11.2],"temperature_2m_min":[-1.6]}}"""
        val w = DexDayPrefs.parseOpenMeteo(json, 123L)
        assertNotNull(w)
        assertEquals(7.4, w!!.tempC, 0.01)
        assertEquals(3, w.code)
        assertEquals(11.2, w.maxC!!, 0.01)
        assertEquals(-1.6, w.minC!!, 0.01)
        assertEquals("ابری", w.label(true))
        assertNull(DexDayPrefs.parseOpenMeteo("not json", 0L))
        assertEquals("برف", DexWeatherCodes.label(73, true))
        assertEquals("Clear", DexWeatherCodes.label(0, false))
    }

    @Test
    fun todayContextForAi() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DexDayPrefs.setCity(app, "herat")
        val line = DexTodayContext.promptLine(app)
        assertTrue(line, line.contains("Herat") && line.contains("Maghrib") && line.contains("Solar Hijri"))
    }

    @Test
    fun interpreterPromptIsTwoWayAndTranslationOnly() {
        val p = DexTranslatorLangs.interpreterPrompt(DexTranslatorLangs.byCode("fa"), DexTranslatorLangs.byCode("ps"))
        assertTrue(p.contains("Persian") && p.contains("Pashto"))
        assertTrue(p.contains("[SILENCE]"))
        assertTrue(p.contains("ONLY the translation"))
        assertEquals("en", DexTranslatorLangs.byCode("nope").code)
        assertTrue(DexTranslatorLangs.all.any { it.code == "ps" })
    }

    @Test
    fun voicesAndModels() {
        assertTrue(GeminiVoiceOption.entries.size >= 15)
        assertEquals(GeminiVoiceOption.PUCK, GeminiVoiceOption.fromName(null))
        assertEquals(GeminiVoiceOption.SULAFAT, GeminiVoiceOption.fromName("sulafat"))
        assertEquals(GeminiVoiceOption.entries.size, GeminiVoiceOption.entries.map { it.voiceName }.toSet().size)
        assertFalse(GeminiChatModel.entries.any { it.modelId == "gemini-3.5-flash" })
        assertEquals(GeminiChatModel.FLASH_3_6, GeminiChatModel.fromId("gemini-3.5-flash"))
    }

    @Test
    fun liveModelCandidatesUseDocumentedModelsAndAvoidUnknownGemini4LiveId() {
        val src = java.io.File(System.getProperty("user.dir") ?: ".", "src/main/java/com/purrsi/live/GeminiLiveClient.kt")
        if (!src.exists()) return
        val text = src.readText()
        val i4 = text.indexOf("\"models/gemini-4-live\"")
        val i38 = text.indexOf("\"models/gemini-3.8-live\"")
        val i25 = text.indexOf("\"models/gemini-live-2.5-flash-native-audio\"")
        assertEquals(-1, i4)
        assertTrue(i38 >= 0)
        assertTrue(i25 > i38)
    }
}
