package com.purrsi

import android.app.Application
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.purrsi.feature.today.DabQuote
import com.purrsi.feature.today.DexCities
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.widget.DexTodayWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar

/** v13.11.0 — exchange rates (DAB + er-api) and the Today widget. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1311TodayWidgetRatesTest {

    private val dabHtml = """
        <h2>Exchange Rates</h2><p>Last updated: 05 December 2026</p>
        <table class="table table-striped text-center"><thead><tr><th>Currency</th><th>Cash (Sell)</th><th>Cash (Buy)</th>
        <th>Transfer (Sell)</th><th>Transfer (Buy)</th></tr></thead><tbody>
        <tr class="odd"><td class="row_1 col_0">USD$</td><td>66.5450</td><td>66.3450</td><td>66.4950</td><td>66.3950</td></tr>
        <tr class="even"><td>EURO€</td><td>72.0833</td><td>71.4833</td><td>71.9133</td><td>71.6533</td></tr>
        <tr><td>PAKISTAN Rs.</td><td>0.2383</td><td>0.2303</td><td>0.2353</td><td>0.2333</td></tr>
        <tr><td>IRAN Toman</td><td>0.0007</td><td>0.0001</td><td>0.0006</td><td>0.0002</td></tr>
        <tr><td>UAE DIRHAM</td><td>18.1450</td><td>18.0450</td><td>18.1250</td><td>18.0650</td></tr>
        <tr><td>SAUDI RIYAL</td><td>17.6120</td><td>17.5120</td><td>17.5920</td><td>17.5320</td></tr>
        </tbody></table>
        <h2>Average Rates</h2><table><tbody><tr><td>USD$</td><td>1.0</td><td>1.0</td><td>1</td><td>1</td></tr></tbody></table>
    """.trimIndent()

    private val erJson = """{"result":"success","base_code":"USD","rates":{"USD":1,"AED":3.6725,"AFN":66.901723,
        "EUR":0.923803,"IRR":1915885.35668,"PKR":276.103197,"SAR":3.75,"TRY":50.986011}}"""

    @Test
    fun parsesDabDailyTableOnly() {
        val (q, date) = DexRatesRepo.parseDab(dabHtml)
        assertEquals("05 December 2026", date)
        assertEquals(DabQuote(buy = 66.345, sell = 66.545), q["USD"])
        assertEquals(66.445, q["USD"]!!.mid, 1e-9)
        assertTrue(q.containsKey("EUR") && q.containsKey("PKR") && q.containsKey("AED") && q.containsKey("SAR"))
        assertNull(q["IRT"]) // DAB's 4-dp toman row is useless and ignored
        assertEquals(5, q.size)
    }

    @Test
    fun mergesSourcesAndConverts() {
        val (q, date) = DexRatesRepo.parseDab(dabHtml)
        val er = DexRatesRepo.parseEr(erJson)
        assertEquals(191588.535668, er["IRT"]!!, 1e-6)
        val r = DexRatesRepo.merge(q, date, er, 1L)!!
        assertEquals(66.445, r.afnPer["USD"]!!, 1e-9)                // DAB wins
        assertEquals(66.445 / 50.986011, r.afnPer["TRY"]!!, 1e-9)    // er-api cross, scaled by DAB USD
        assertEquals(6644.5, r.convert(100.0, "USD", "AFN")!!, 1e-6)
        assertEquals(191588.535668, r.convert(1.0, "USD", "IRT")!!, 1.0)
        // DAB down → er-api alone
        val r2 = DexRatesRepo.merge(emptyMap(), null, er, 1L)!!
        assertEquals(66.901723, r2.afnPer["USD"]!!, 1e-9)
        assertNull(DexRatesRepo.merge(emptyMap(), null, emptyMap(), 1L))
    }

    @Test
    fun formattingAndParsing() {
        assertEquals("۶۶٫۴۰", DexRatesRepo.fmt(66.4, true))
        assertEquals("191,589", DexRatesRepo.fmt(191588.6, false))
        assertEquals("0.0035", DexRatesRepo.fmt(0.00347, false))
        assertEquals(1250.5, DexRatesRepo.parseAmount("۱٬۲۵۰٫۵")!!, 1e-9)
        assertEquals(100.0, DexRatesRepo.parseAmount(" 100 ")!!, 1e-9)
        assertNull(DexRatesRepo.parseAmount("abc"))
    }

    @Test
    fun widgetStateBeforeMaghrib() {
        val herat = DexCities.byId("herat")!!
        val zone = ZoneId.of("Asia/Kabul")
        val now = LocalDate.of(2026, 12, 4).atTime(17, 0).atZone(zone)
        val cal = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 4, 17, 0) }
        val st = DexTodayWidgetProvider.computeState(herat, now, isFa = true, afghan = true, hijriOffset = 0, ramadanAuto = true, cal = cal)
        assertEquals(4, st.highlight) // MAGHRIB
        assertEquals("تا اذان مغرب", st.nextLabel)
        assertEquals(6, st.times.size)
        assertTrue(st.footer, st.footer.contains("شب یلدا") && st.footer.contains("۱۷ روز دیگر"))
        assertTrue(st.sub.contains("جمادی‌الثانی"))
        assertTrue(st.date.contains("قوس"))
        assertEquals(st.nextAtMs + 1_500L, st.refreshAtMs)
        assertTrue(st.nextAtMs > now.toInstant().toEpochMilli())
    }

    @Test
    fun widgetStateAfterIshaRollsToFajr() {
        val herat = DexCities.byId("herat")!!
        val zone = ZoneId.of("Asia/Kabul")
        val now = LocalDate.of(2026, 12, 4).atTime(22, 30).atZone(zone)
        val st = DexTodayWidgetProvider.computeState(herat, now, isFa = false, afghan = true, hijriOffset = 0, ramadanAuto = true)
        assertEquals(0, st.highlight)
        assertEquals("Fajr in", st.nextLabel)
        val midnight = LocalDate.of(2026, 12, 5).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(midnight + 1_000L, st.refreshAtMs) // refresh at midnight for the new date
    }

    @Test
    fun widgetRemoteViewsApplyOnRealViews() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DexDayPrefs.setCity(app, "herat")
        val (views, st) = DexTodayWidgetProvider.build(app)
        assertNotNull(st)
        // apply() executes every reflective setter → fails loudly if one isn't @RemotableViewMethod
        val root = views.apply(app, FrameLayout(app))
        assertNotNull(root)
        DexTodayWidgetProvider.refreshAll(app) // no widgets placed → no-op, must not throw
    }
}
