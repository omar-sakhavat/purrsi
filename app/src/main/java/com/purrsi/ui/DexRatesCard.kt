package com.purrsi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexRates
import com.purrsi.feature.today.DexRatesRepo
import com.purrsi.feature.today.OccRegion
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun RChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(dexShape(9.dp))
            .background(if (active) DexPurple.copy(alpha = 0.26f) else DexCard)
            .border(dexStroke(), if (active) DexPurpleGlow.copy(alpha = 0.7f) else DexBorder, dexShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(text, color = if (active) dexInk() else DexTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** v13.11 — exchange rates (DAB official + free cross rates) with a quick converter. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexRatesCard(isFa: Boolean) {
    val context = LocalContext.current
    var rates by remember { mutableStateOf<DexRates?>(DexRatesRepo.cached(context)) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var nonce by remember { mutableIntStateOf(0) }
    val region = remember { OccRegion.of(DexDayPrefs.city(context)) }
    var base by remember { mutableStateOf(if (region == OccRegion.IR) "IRT" else "AFN") }
    var amountTxt by remember { mutableStateOf("100") }
    var from by remember { mutableStateOf("USD") }
    var to by remember { mutableStateOf(if (region == OccRegion.IR) "IRT" else "AFN") }
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)

    LaunchedEffect(nonce) {
        if (nonce > 0 || !DexRatesRepo.isFresh(rates)) {
            loading = true
            failed = false
            val r = withContext(Dispatchers.IO) { DexRatesRepo.fetch(context) }
            if (r != null) rates = r
            failed = r == null || (nonce > 0 && !DexRatesRepo.isFresh(r))
            loading = false
            runCatching { com.purrsi.widget.DexTodayWidgetProvider.refreshAll(context) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(18.dp))
            .padding(15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("💱", fontSize = 16.sp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(if (isFa) "نرخ ارز" else "Exchange rates", color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                val r = rates
                val src = when {
                    r == null -> ""
                    r.dab.isNotEmpty() -> if (isFa) "د افغانستان بانک (رسمی)" + (r.dabDate?.let { "، $it" } ?: "") else "Da Afghanistan Bank (official)" + (r.dabDate?.let { " · $it" } ?: "")
                    else -> if (isFa) "نرخ جهانی روزانه" else "Daily global rates"
                }
                if (src.isNotEmpty()) Text(src, color = DexTextMuted, fontSize = 10.sp, style = style)
                // v13.14: how old the saved rates are (they keep working offline)
                val netOnline by com.purrsi.net.DexConnectivity.online.collectAsState()
                if (r != null) dexAgeLabel(r.fetchedAtMs, System.currentTimeMillis(), isFa, netOnline, freshMs = 6 * 3_600_000L)?.let {
                    Text(it, color = DexTextMuted, fontSize = 10.sp, style = style)
                }
            }
            RChip(if (loading) "…" else "↻", false) { if (!loading) nonce++ }
        }
        Spacer(Modifier.height(10.dp))

        val r = rates
        if (r == null) {
            Text(
                if (loading) (if (isFa) "در حال دریافت نرخ‌ها…" else "Loading rates…")
                else (if (isFa) "نرخ‌ها دریافت نشد. اینترنت را چک کن و ↻ را بزن." else "Couldn't load rates. Check the connection and tap ↻."),
                color = DexTextMuted, fontSize = 12.sp, style = style
            )
            return@Column
        }

        // ---- base chooser + list
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (isFa) "بر حسب:" else "In:", color = DexTextMuted, fontSize = 10.5.sp)
            Spacer(Modifier.width(6.dp))
            listOf("AFN", "IRT", "USD").forEach { c ->
                RChip(DexRatesRepo.byCode(c).name(isFa), base == c) { base = c }
                Spacer(Modifier.width(5.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        DexRatesRepo.currencies.filter { it.code != base && r.afnPer.containsKey(it.code) }.forEach { cur ->
            val one = r.convert(1.0, cur.code, base) ?: return@forEach
            // tiny units read better inverted ("1 afghani = 2,883 toman") or per 100
            val (lhs, rhs) = when {
                one < 0.01 -> {
                    val inv = r.convert(1.0, base, cur.code) ?: return@forEach
                    (if (isFa) "۱ ${DexRatesRepo.byCode(base).fa}" else "1 $base") to
                        (if (isFa) "${DexRatesRepo.fmt(inv, true)} ${cur.fa}" else "${DexRatesRepo.fmt(inv, false)} ${cur.code}")
                }
                one < 1 -> (if (isFa) "۱۰۰ ${cur.fa}" else "100 ${cur.code}") to
                    (if (isFa) "${DexRatesRepo.fmt(one * 100, true)} ${DexRatesRepo.byCode(base).fa}" else "${DexRatesRepo.fmt(one * 100, false)} $base")
                else -> (if (isFa) "۱ ${cur.fa}" else "1 ${cur.code}") to
                    (if (isFa) "${DexRatesRepo.fmt(one, true)} ${DexRatesRepo.byCode(base).fa}" else "${DexRatesRepo.fmt(one, false)} $base")
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(cur.flag, fontSize = 14.sp)
                Spacer(Modifier.width(6.dp))
                Text(lhs, color = DexTextMuted, fontSize = 12.sp, modifier = Modifier.weight(1f), style = style)
                Column(horizontalAlignment = Alignment.End) {
                    Text(rhs, color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, style = style)
                    val q = r.dab[cur.code]
                    if (base == "AFN" && q != null) {
                        Text(
                            if (isFa) "خرید ${DexRatesRepo.fmt(q.buy, true)}، فروش ${DexRatesRepo.fmt(q.sell, true)}"
                            else "buy ${DexRatesRepo.fmt(q.buy, false)} · sell ${DexRatesRepo.fmt(q.sell, false)}",
                            color = DexTextMuted, fontSize = 9.5.sp, style = style
                        )
                    }
                }
            }
        }

        // ---- v13.11.1: the two Iranian dollar rates side by side (free market vs official «حواله»)
        val irtM = r.irtMarketPerUsd
        val irtO = r.irtOfficialPerUsd
        if (irtM != null || irtO != null) {
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier.fillMaxWidth().clip(dexShape(12.dp)).background(DexCard)
                    .border(dexStroke(), DexBorder, dexShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    if (isFa) "🇮🇷 یک دلار در ایران" else "🇮🇷 1 US dollar in Iran",
                    color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = style
                )
                Spacer(Modifier.height(4.dp))
                if (irtM != null) IrtRow(
                    if (isFa) "بازار آزاد" else "Free market",
                    if (isFa) "${DexRatesRepo.fmt(irtM, true)} تومان" else "${DexRatesRepo.fmt(irtM, false)} IRT",
                    strong = true, style = style
                )
                if (irtO != null) IrtRow(
                    if (isFa) "رسمی (حواله)" else "Official",
                    if (isFa) "${DexRatesRepo.fmt(irtO, true)} تومان" else "${DexRatesRepo.fmt(irtO, false)} IRT",
                    strong = irtM == null, style = style
                )
            }
        }

        // ---- converter
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier.fillMaxWidth().clip(dexShape(12.dp)).background(DexCard)
                .border(dexStroke(), DexBorder, dexShape(12.dp)).padding(10.dp)
        ) {
            Text(if (isFa) "تبدیل‌گر" else "Converter", color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier.fillMaxWidth().clip(dexShape(10.dp)).background(DexSurface)
                    .border(dexStroke(), DexBorder, dexShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                BasicTextField(
                    value = amountTxt,
                    onValueChange = { amountTxt = it.take(18) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = TextStyle(color = DexTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    cursorBrush = SolidColor(DexTealDot),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(if (isFa) "از:" else "From:", color = DexTextMuted, fontSize = 10.5.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DexRatesRepo.currencies.forEach { c -> RChip(c.flag + " " + c.name(isFa), from == c.code) { from = c.code } }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isFa) "به:" else "To:", color = DexTextMuted, fontSize = 10.5.sp, modifier = Modifier.weight(1f))
                RChip("⇅", false) { val t = from; from = to; to = t }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DexRatesRepo.currencies.forEach { c -> RChip(c.flag + " " + c.name(isFa), to == c.code) { to = c.code } }
            }
            Spacer(Modifier.height(8.dp))
            val amt = DexRatesRepo.parseAmount(amountTxt)
            val res = amt?.let { r.convert(it, from, to) }
            Text(
                text = if (res == null || amt == null) (if (isFa) "عدد معتبر بنویس" else "Enter a valid amount")
                else if (isFa) "${DexRatesRepo.fmt(amt, true)} ${DexRatesRepo.byCode(from).fa} = ${DexRatesRepo.fmt(res, true)} ${DexRatesRepo.byCode(to).fa}"
                else "${DexRatesRepo.fmt(amt, false)} $from = ${DexRatesRepo.fmt(res, false)} $to",
                color = DexTealDot, fontSize = 15.sp, fontWeight = FontWeight.Bold, style = style
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (isFa) {
                "افغانی از نرخ رسمی بانک است و ممکن است با صرافی کمی فرق کند. " +
                    if (DexRatesRepo.irtIsMarket(r)) "تومان با نرخ بازار آزاد ایران حساب می‌شود." else "تومان فعلاً با نرخ رسمی حساب شده است."
            } else {
                "Afghani uses official bank rates; exchangers may differ slightly. " +
                    if (DexRatesRepo.irtIsMarket(r)) "Toman uses Iran's free-market rate." else "Toman currently uses the official rate."
            },
            color = DexTextMuted.copy(alpha = 0.8f), fontSize = 9.5.sp, style = style
        )
        if (failed) {
            Text(
                if (isFa) "به‌روزرسانی نشد، نرخ ذخیره‌شدهٔ قبلی نشان داده می‌شود." else "Refresh failed, showing the saved rates.",
                color = DexTextMuted, fontSize = 9.5.sp, style = style
            )
        }
    }
}

@Composable
private fun IrtRow(label: String, value: String, strong: Boolean, style: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = DexTextMuted, fontSize = 11.5.sp, modifier = Modifier.weight(1f), style = style)
        Text(
            value, color = if (strong) DexTextPrimary else DexTextMuted, fontSize = if (strong) 12.5.sp else 11.5.sp,
            fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal, style = style
        )
    }
}
