package com.purrsi.feature.today

import android.content.Context
import com.purrsi.diag.DexDiagLog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs

/**
 * v13.11 — exchange rates, free and keyless:
 *  • Da Afghanistan Bank (dab.gov.af/exchange-rates) — official AFN cash buy / sell, primary source for AFN pairs,
 *  • open.er-api.com (ExchangeRate-API free tier, daily) — every cross rate and the OFFICIAL Iranian rate,
 *  • tgju.org (free JSON, v13.11.1) — the Iranian FREE-MARKET dollar (بازار آزاد), which is what "toman" means in daily
 *    life (~1.5× the official «حواله» rate). IRT conversions use the market rate; the official one is shown beside it.
 * Everything is normalised to "AFN per 1 unit" so any pair converts through the afghani.
 */
data class DexCurrency(val code: String, val fa: String, val en: String, val flag: String, val dabLabel: String?) {
    fun name(isFa: Boolean) = if (isFa) fa else en
}

data class DabQuote(val buy: Double, val sell: Double) { val mid get() = (buy + sell) / 2.0 }

data class DexRates(
    /** AFN per 1 unit of each currency code (AFN itself = 1.0). */
    val afnPer: Map<String, Double>,
    /** Official DAB cash quotes (AFN per unit), when DAB answered. */
    val dab: Map<String, DabQuote>,
    val dabDate: String?,
    val fetchedAtMs: Long,
    /** v13.11.1 — toman per 1 USD on Tehran's free market (tgju), when it answered. */
    val irtMarketPerUsd: Double? = null,
    /** v13.11.1 — toman per 1 USD, official / «حواله» rate (er-api IRR ÷ 10). */
    val irtOfficialPerUsd: Double? = null
) {
    fun convert(amount: Double, from: String, to: String): Double? {
        val f = afnPer[from] ?: return null
        val t = afnPer[to] ?: return null
        if (t <= 0.0) return null
        return amount * f / t
    }
}

object DexRatesRepo {
    val currencies = listOf(
        DexCurrency("AFN", "افغانی", "Afghani", "🇦🇫", null),
        DexCurrency("USD", "دلار", "US Dollar", "🇺🇸", "USD"),
        DexCurrency("EUR", "یورو", "Euro", "🇪🇺", "EURO"),
        DexCurrency("IRT", "تومان", "Iranian Toman", "🇮🇷", null),
        DexCurrency("PKR", "کلدار", "Pakistani Rupee", "🇵🇰", "PAKISTAN"),
        DexCurrency("AED", "درهم", "UAE Dirham", "🇦🇪", "UAE"),
        DexCurrency("TRY", "لیر", "Turkish Lira", "🇹🇷", null),
        DexCurrency("SAR", "ریال سعودی", "Saudi Riyal", "🇸🇦", "SAUDI")
    )
    fun byCode(code: String) = currencies.firstOrNull { it.code == code } ?: currencies.first()

    private const val DAB_URL = "https://dab.gov.af/exchange-rates"
    private const val ER_URL = "https://open.er-api.com/v6/latest/USD"
    private const val TGJU_URL = "https://call1.tgju.org/ajax.json"
    private const val TGJU_URL2 = "https://api.tgju.org/v1/market/indicator/summary-table-data/price_dollar_rl"
    private const val FILE = "purr_rates"
    private const val K_JSON = "json"
    const val TTL_MS = 6 * 3_600_000L

    // ------------------------------------------------------------ parsing (pure, unit-tested)
    private val rowRx = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val cellRx = Regex("<td[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val tagRx = Regex("<[^>]+>")
    private val dateRx = Regex("Last updated:\\s*([0-9]{1,2}\\s+[A-Za-z]+\\s+[0-9]{4})")

    /** Parses the FIRST (daily) table of the DAB page → code → cash quote. Toman row is ignored (4-dp rounding). */
    fun parseDab(html: String): Pair<Map<String, DabQuote>, String?> {
        val start = html.indexOf("<table", ignoreCase = true)
        if (start < 0) return emptyMap<String, DabQuote>() to null
        val end = html.indexOf("</table>", start, ignoreCase = true).let { if (it < 0) html.length else it }
        val table = html.substring(start, end)
        val out = LinkedHashMap<String, DabQuote>()
        for (row in rowRx.findAll(table)) {
            val cells = cellRx.findAll(row.groupValues[1]).map { it.groupValues[1].replace(tagRx, "").trim() }.toList()
            if (cells.size < 3) continue
            val label = cells[0].uppercase(Locale.ROOT)
            val sell = cells[1].replace(",", "").toDoubleOrNull() ?: continue
            val buy = cells[2].replace(",", "").toDoubleOrNull() ?: continue
            if (sell <= 0.0 || buy <= 0.0) continue
            val cur = currencies.firstOrNull { c -> c.dabLabel != null && label.startsWith(c.dabLabel) } ?: continue
            out[cur.code] = DabQuote(buy = buy, sell = sell)
        }
        val date = dateRx.find(html)?.groupValues?.get(1)
        return out to date
    }

    /** open.er-api USD-based JSON → code → units per 1 USD (IRT derived from IRR / 10). */
    fun parseEr(json: String): Map<String, Double> = runCatching {
        val o = JSONObject(json)
        if (o.optString("result") != "success") return emptyMap()
        val r = o.getJSONObject("rates")
        val out = HashMap<String, Double>()
        for (c in currencies) {
            val v = when (c.code) {
                "IRT" -> r.optDouble("IRR", Double.NaN) / 10.0
                else -> r.optDouble(c.code, Double.NaN)
            }
            if (!v.isNaN() && v > 0.0) out[c.code] = v
        }
        out
    }.getOrDefault(emptyMap())

    private fun rialToToman(raw: String?): Double? {
        val v = raw?.replace(",", "")?.trim()?.toDoubleOrNull() ?: return null
        val t = v / 10.0
        return if (t in 10_000.0..50_000_000.0) t else null
    }

    /** tgju `ajax.json` → free-market toman per USD (`current.price_dollar_rl.p` is in rial, e.g. "2,940,000"). */
    fun parseTgju(json: String): Double? = runCatching {
        rialToToman(JSONObject(json).getJSONObject("current").getJSONObject("price_dollar_rl").optString("p"))
    }.getOrNull()

    /** tgju summary-table JSON (DataTables rows, newest first) → free-market toman per USD from the close column. */
    fun parseTgjuTable(json: String): Double? = runCatching {
        val row = JSONObject(json).getJSONArray("data").getJSONArray(0)
        rialToToman(row.optString(3)) ?: rialToToman(row.optString(0))
    }.getOrNull()

    /**
     * Combine the sources. DAB wins for the currencies it quotes; er-api fills the rest (scaled by DAB's USD).
     * IRT uses the free-market toman when [irtMarket] is known, otherwise the official one from er-api.
     */
    fun merge(
        dab: Map<String, DabQuote>, dabDate: String?, perUsd: Map<String, Double>, now: Long,
        irtMarket: Double? = null
    ): DexRates? {
        val afnPerUsd = dab["USD"]?.mid ?: perUsd["AFN"] ?: return null
        val afnPer = LinkedHashMap<String, Double>()
        afnPer["AFN"] = 1.0
        for (c in currencies) {
            if (c.code == "AFN") continue
            val v = if (c.code == "IRT" && irtMarket != null && irtMarket > 0.0) afnPerUsd / irtMarket
            else dab[c.code]?.mid ?: perUsd[c.code]?.let { if (it > 0.0) afnPerUsd / it else null }
            if (v != null && v > 0.0) afnPer[c.code] = v
        }
        if (afnPer.size < 2) return null
        return DexRates(afnPer, dab, dabDate, now, irtMarketPerUsd = irtMarket, irtOfficialPerUsd = perUsd["IRT"])
    }

    // ------------------------------------------------------------ cache
    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun cached(c: Context): DexRates? = runCatching {
        val s = p(c).getString(K_JSON, null) ?: return null
        val o = JSONObject(s)
        val afn = o.getJSONObject("afn").let { j -> j.keys().asSequence().associateWith { j.getDouble(it) } }
        val dab = o.optJSONObject("dab")?.let { j ->
            j.keys().asSequence().associateWith { k -> j.getJSONArray(k).let { a -> DabQuote(a.getDouble(0), a.getDouble(1)) } }
        } ?: emptyMap()
        DexRates(
            afn, dab, o.optString("dabDate").ifBlank { null }, o.getLong("at"),
            irtMarketPerUsd = o.optDouble("irtM", Double.NaN).takeIf { !it.isNaN() && it > 0.0 },
            irtOfficialPerUsd = o.optDouble("irtO", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
        )
    }.getOrNull()

    private fun store(c: Context, r: DexRates) {
        val o = JSONObject()
            .put("afn", JSONObject(r.afnPer as Map<*, *>))
            .put("dab", JSONObject().apply { r.dab.forEach { (k, q) -> put(k, org.json.JSONArray().put(q.buy).put(q.sell)) } })
            .put("dabDate", r.dabDate ?: "")
            .put("at", r.fetchedAtMs)
            .apply { r.irtMarketPerUsd?.let { put("irtM", it) }; r.irtOfficialPerUsd?.let { put("irtO", it) } }
        p(c).edit().putString(K_JSON, o.toString()).apply()
    }

    fun isFresh(r: DexRates?, now: Long = System.currentTimeMillis()) = r != null && now - r.fetchedAtMs < TTL_MS

    private fun get(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 9_000; readTimeout = 12_000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Purrsi")
            setRequestProperty("Accept", "*/*")
        }
        try {
            if (conn.responseCode !in 200..299) null else conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }.getOrNull()

    /** Blocking — call off the main thread. Returns fresh rates or the cache when both sources fail. */
    fun fetch(c: Context): DexRates? {
        val (dab, dabDate) = get(DAB_URL)?.let { parseDab(it) } ?: (emptyMap<String, DabQuote>() to null)
        val er = get(ER_URL)?.let { parseEr(it) } ?: emptyMap()
        val market = get(TGJU_URL)?.let { parseTgju(it) } ?: get(TGJU_URL2)?.let { parseTgjuTable(it) }
        val merged = merge(dab, dabDate, er, System.currentTimeMillis(), irtMarket = market)
        DexDiagLog.record("RATES", "dab=${dab.size} er=${er.size} irtMarket=$market merged=${merged?.afnPer?.size}")
        if (merged != null) { store(c, merged); return merged }
        return cached(c)
    }

    // ------------------------------------------------------------ formatting
    fun faDigits(s: String): String = s.map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else if (it == ',') '٬' else it }.joinToString("")

    /** Human number: ≥1000 → grouped no decimals; ≥10 → 2 dp; smaller → up to 4 significant decimals. */
    fun fmt(v: Double, isFa: Boolean): String {
        val a = abs(v)
        val s = when {
            a >= 1000 -> String.format(Locale.US, "%,.0f", v)
            a >= 10 -> String.format(Locale.US, "%,.2f", v)
            a >= 1 -> String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')
            a == 0.0 -> "0"
            else -> String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
        }
        return if (isFa) faDigits(s) else s
    }

    /** Accepts Persian / Arabic digits and separators from the keyboard. */
    fun parseAmount(s: String): Double? {
        val norm = s.trim().map {
            when (it) {
                in '۰'..'۹' -> '0' + (it - '۰')
                in '٠'..'٩' -> '0' + (it - '٠')
                '٫', '/' -> '.'
                '٬', ',' -> ' '
                else -> it
            }
        }.joinToString("").replace(" ", "")
        return norm.toDoubleOrNull()
    }

    /** Short line for the widget / AI prompt, e.g. "1 USD = 66.45 AFN · 1 AFN = 2,883 IRT". */
    fun summary(r: DexRates, base: String, isFa: Boolean, codes: List<String> = listOf("USD")): String =
        codes.mapNotNull { code ->
            val v = r.convert(1.0, code, base) ?: return@mapNotNull null
            if (isFa) "${byCode(code).fa} ${fmt(v, true)} ${byCode(base).fa}" else "1 $code = ${fmt(v, false)} $base"
        }.joinToString(" · ")

    /** True when the IRT figures come from the free market (tgju) rather than the official rate. */
    fun irtIsMarket(r: DexRates) = r.irtMarketPerUsd != null
}
