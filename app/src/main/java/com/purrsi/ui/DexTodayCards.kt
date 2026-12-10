package com.purrsi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.today.CalendarStyle
import com.purrsi.feature.today.DexCalendar
import com.purrsi.feature.today.DexCities
import com.purrsi.feature.today.DexDayPrefs
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexTranslatorLangs
import com.purrsi.feature.today.DexWeather
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar
import kotlin.math.roundToInt

private fun fa(n: Int, isFa: Boolean): String =
    if (!isFa) n.toString() else n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

private fun faTime(hhmm: String, isFa: Boolean): String =
    if (!isFa) hhmm else hhmm.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

@Composable
private fun SmallChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(dexShape(9.dp))
            .background(if (active) DexPurple.copy(alpha = 0.26f) else DexCard)
            .border(dexStroke(), if (active) DexPurpleGlow.copy(alpha = 0.7f) else DexBorder, dexShape(9.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (active) dexInk() else DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * v13.8 — Today card: Solar Hijri date (Afghan or Iranian month names), free Open-Meteo weather and offline prayer
 * times for the chosen city, with a live countdown to the next one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexDayCard(isFa: Boolean) {
    val context = LocalContext.current
    var city by remember { mutableStateOf(DexDayPrefs.city(context)) }
    var calStyle by remember { mutableStateOf(DexDayPrefs.calendarStyle(context)) }
    var showCities by remember { mutableStateOf(false) }
    var showQibla by remember { mutableStateOf(false) }
    var weather by remember(city.id) { mutableStateOf<DexWeather?>(DexDayPrefs.cachedWeather(context, city)) }
    var weatherFailed by remember(city.id) { mutableStateOf(false) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) { delay(30_000L); tick++ }
    }
    LaunchedEffect(city.id, retryNonce) {
        if (!DexDayPrefs.isFresh(weather)) {
            weatherFailed = false
            val w = withContext(Dispatchers.IO) { DexDayPrefs.fetchWeather(context, city) }
            if (w != null) weather = w else weatherFailed = weather == null
            if (w != null) runCatching { com.purrsi.widget.DexTodayWidgetProvider.refreshAll(context) }
        }
    }

    val afghan = DexCalendar.isAfghan(calStyle)
    val zone = remember(city.tz) { ZoneId.of(city.tz) }
    val now = remember(tick, city.id) { ZonedDateTime.now(zone) }
    val today = remember(now.toLocalDate(), city.id) { DexPrayerTimes.compute(city, now.toLocalDate()) }
    val nowMin = now.hour * 60 + now.minute
    val nextToday = today.next(nowMin)
    val (nextSlot, nextMin, nextIsTomorrow) = if (nextToday != null) {
        Triple(nextToday, today.minutes[nextToday] ?: 0, false)
    } else {
        val tmr = DexPrayerTimes.compute(city, now.toLocalDate().plusDays(1))
        Triple(PrayerSlot.FAJR, tmr.minutes[PrayerSlot.FAJR] ?: 0, true)
    }
    val minsLeft = (if (nextIsTomorrow) nextMin + 1440 else nextMin) - nowMin

    val cal = remember(tick) { Calendar.getInstance() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(Brush.verticalGradient(listOf(dexSurf(Color(0xFF14202A)), dexSurf(Color(0xFF12141C)))))
            .border(dexStroke(), DexTealDot.copy(alpha = 0.40f), dexShape(18.dp))
            .padding(15.dp)
    ) {
        // ---- header: date + city
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = if (isFa) DexCalendar.fullDate(cal, afghan) else java.text.SimpleDateFormat("EEEE, d MMMM yyyy", java.util.Locale.US).format(cal.time),
                color = DexTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
            )
            Text(
                text = if (isFa) {
                    // the Latin date must stay one LTR run, or bidi shows «Dec 2026 9» on a Persian screen
                    "${DexCalendar.weekdays[cal.get(Calendar.DAY_OF_WEEK) - 1]} · " +
                        DexBidi.ltr(java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.US).format(cal.time))
                } else {
                    DexCalendar.fullDate(cal, afghan, isFa)
                },
                color = DexTextMuted, fontSize = 11.sp,
                style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            SmallChip(text = city.name(isFa), active = showCities) { showCities = !showCities }
            SmallChip(text = if (isFa) "قبله" else "Qibla", active = showQibla) { showQibla = true }
        }
        if (showQibla) DexQiblaDialog(isFa = isFa, city = city, onDismiss = { showQibla = false })

        // v13.10: lunar Hijri date + occasions for the city's country
        Spacer(Modifier.height(6.dp))
        DexHijriOccasionBlock(isFa = isFa, city = city, date = now.toLocalDate())

        if (showCities) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DexCities.all.forEach { c ->
                    SmallChip(text = c.name(isFa), active = c.id == city.id) {
                        DexDayPrefs.setCity(context, c.id)
                        city = c
                        com.purrsi.feature.today.DexAdhan.schedule(context)
                        com.purrsi.feature.today.DexFaithAlarms.schedule(context)
                        showCities = false
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isFa) "نام ماه‌ها:" else "Month names:", color = DexTextMuted, fontSize = 11.sp)
                Spacer(Modifier.width(6.dp))
                listOf(
                    CalendarStyle.AUTO to (if (isFa) "خودکار" else "Auto"),
                    CalendarStyle.AFGHAN to (if (isFa) "افغانی (حمل…)" else "Afghan"),
                    CalendarStyle.IRANIAN to (if (isFa) "ایرانی (فروردین…)" else "Iranian")
                ).forEach { (st, label) ->
                    SmallChip(label, calStyle == st) {
                        DexDayPrefs.setCalendarStyle(context, st)
                        calStyle = st
                        runCatching { com.purrsi.widget.DexTodayWidgetProvider.refreshAll(context) }
                    }
                    Spacer(Modifier.width(5.dp))
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ---- weather
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            val w = weather
            if (w != null) {
                DexWeatherIcon(code = w.code, isDay = w.isDay, size = 26.dp, tint = DexTealDot)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${fa(w.tempC.roundToInt(), isFa)}° · ${w.label(isFa)}",
                        color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                    )
                    if (w.maxC != null && w.minC != null) {
                        Text(
                            text = if (isFa) "بیشینه ${fa(w.maxC.roundToInt(), true)}° · کمینه ${fa(w.minC.roundToInt(), true)}°"
                            else "H ${w.maxC.roundToInt()}° · L ${w.minC.roundToInt()}°",
                            color = DexTextMuted, fontSize = 11.sp
                        )
                    }
                    // v13.14: cached weather shown offline → say how old it is
                    val netOnline by com.purrsi.net.DexConnectivity.online.collectAsState()
                    dexAgeLabel(w.fetchedAtMs, System.currentTimeMillis(), isFa, netOnline)?.let {
                        Text(it, color = DexTextMuted, fontSize = 11.sp)
                    }
                }
            } else {
                Text(
                    text = if (weatherFailed) {
                        if (isFa) "آب‌وهوا دریافت نشد — لمس برای تلاش دوباره" else "Weather unavailable — tap to retry"
                    } else {
                        if (isFa) "در حال دریافت آب‌وهوا…" else "Loading weather…"
                    },
                    color = DexTextMuted, fontSize = 12.sp,
                    modifier = Modifier.weight(1f).clickable(enabled = weatherFailed) { retryNonce++ }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // ---- next prayer countdown
        val h = minsLeft / 60
        val m = minsLeft % 60
        val left = if (isFa) {
            if (h > 0) "${fa(h, true)} ساعت و ${fa(m, true)} دقیقه" else "${fa(m, true)} دقیقه"
        } else {
            if (h > 0) "${h}h ${m}m" else "${m}m"
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(14.dp))
                .background(DexTealDot.copy(alpha = 0.12f))
                .border(dexStroke(), DexTealDot.copy(alpha = 0.42f), dexShape(14.dp))
                .padding(horizontal = 13.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (nextSlot == PrayerSlot.SUNRISE) {
                        if (isFa) "رویداد بعدی" else "Next event"
                    } else {
                        if (isFa) "نماز بعدی" else "Next prayer"
                    },
                    color = DexTextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium
                )
                Text(
                    nextSlot.label(isFa, afghan),
                    color = DexTealDot, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
                )
                Text(
                    text = if (isFa) {
                        val dayPrefix = if (nextIsTomorrow) "فردا · " else ""
                        if (nextSlot == PrayerSlot.SUNRISE) "${dayPrefix}تا طلوع آفتاب $left"
                        else "${dayPrefix}تا اذان $left"
                    } else {
                        val dayPrefix = if (nextIsTomorrow) "Tomorrow · " else ""
                        if (nextSlot == PrayerSlot.SUNRISE) "${dayPrefix}Sunrise in $left" else "${dayPrefix}in $left"
                    },
                    color = DexTextPrimary.copy(alpha = 0.82f), fontSize = 12.sp,
                    style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = faTime("%02d:%02d".format(nextMin / 60, nextMin % 60), isFa),
                color = DexTealDot, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
            )
        }
        Spacer(Modifier.height(8.dp))

        // ---- prayer times row
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            PrayerSlot.entries.forEach { slot ->
                val isNext = slot == nextSlot && !nextIsTomorrow || (nextIsTomorrow && slot == PrayerSlot.FAJR)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(dexShape(10.dp))
                        .background(if (isNext) DexTealDot.copy(alpha = 0.20f) else DexCard)
                        .border(dexStroke(), if (isNext) DexTealDot.copy(alpha = 0.75f) else DexBorder, dexShape(10.dp))
                        .padding(vertical = 7.dp)
                ) {
                    Text(slot.label(isFa, afghan), color = if (isNext) DexTealDot else DexTextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(2.dp))
                    Text(faTime(today.hhmm(slot), isFa), color = DexTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        DexRamadanBlock(isFa = isFa, city = city, date = now.toLocalDate())
        DexAdhanSettingsBlock(isFa = isFa, afghan = afghan, cityId = city.id)

        Spacer(Modifier.height(6.dp))
        Text(
            text = if (isFa) {
                if (city.method == com.purrsi.feature.today.PrayerMethod.TEHRAN_JAFARI) "روش محاسبه: مؤسسه ژئوفیزیک تهران · بدون اینترنت"
                else "روش محاسبه: کراچی · عصر حنفی · بدون اینترنت"
            } else {
                "Offline calculation · ${city.method.name.lowercase().replace('_', ' ')}"
            },
            color = DexTextMuted.copy(alpha = 0.85f), fontSize = 11.sp
        )
    }
}

/**
 * v13.8 — two-way voice interpreter card. Speak your language → Purrsi says it in the other language; the other
 * person answers → Purrsi says it in yours. Runs on the free Gemini tier through the normal voice route.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexTranslatorCard(
    isFa: Boolean,
    runningLang: String?,
    lastLine: String?,
    onStart: (String) -> Unit,
    onStop: () -> Unit
) {
    val context = LocalContext.current
    var lang by remember { mutableStateOf(DexDayPrefs.translatorLang(context)) }
    val running = runningLang != null
    val home = if (isFa) "فارسی" else "English"
    val other = DexTranslatorLangs.byCode(lang)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(DexSurface)
            .border(dexStroke(), if (running) DexTealDot.copy(alpha = 0.8f) else DexBorder, dexShape(18.dp))
            .padding(15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DexIconGlobe(size = 16.dp, tint = DexTealDot)
            Spacer(Modifier.width(8.dp))
            Text(
                if (isFa) "مترجم زندهٔ صوتی" else "Live voice interpreter",
                color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            Text(if (isFa) "رایگان" else "FREE", color = DexTealDot, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (isFa) "$home حرف بزن ← پرسی به ${other.fa} می‌گوید. طرف مقابل ${other.fa} جواب بدهد ← به $home می‌شنوی."
            else "Speak $home → Purrsi says it in ${other.en}. They answer in ${other.en} → you hear $home.",
            color = DexTextMuted, fontSize = 11.sp, lineHeight = 17.sp,
            style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DexTranslatorLangs.all.filter { it.code != (if (isFa) "fa" else "en") }.forEach { l ->
                SmallChip(if (isFa) l.fa else l.en, l.code == lang) {
                    lang = l.code
                    DexDayPrefs.setTranslatorLang(context, l.code)
                    if (running && runningLang != l.code) onStart(l.code)
                }
            }
        }
        // v13.13: quick typed translation (same free Gemini route)
        Spacer(Modifier.height(10.dp))
        DexQuickTranslateBox(isFa = isFa, lang = lang)
        if (running && !lastLine.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = lastLine,
                color = DexTextPrimary, fontSize = 13.sp, lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(12.dp))
                    .background(DexTealDot.copy(alpha = 0.10f))
                    .padding(10.dp),
                style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(12.dp))
                .background(if (running) Color(0xFFE5484D).copy(alpha = 0.22f) else DexPurple.copy(alpha = 0.30f))
                .border(dexStroke(), if (running) Color(0xFFE5484D).copy(alpha = 0.7f) else DexPurpleGlow.copy(alpha = 0.7f), dexShape(12.dp))
                .clickable { if (running) onStop() else onStart(lang) }
                .padding(vertical = 11.dp)
        ) {
            Text(
                text = if (running) {
                    if (isFa) "■ توقف ترجمه" else "■ Stop interpreter"
                } else {
                    if (isFa) "شروع ترجمه با ${other.fa}" else "Start with ${other.en}"
                },
                color = dexInk(), fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
        }
    }
}


/** v13.9 — adhan reminder settings (inside the Today card). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DexAdhanSettingsBlock(isFa: Boolean, afghan: Boolean, cityId: String) {
    val context = LocalContext.current
    var st by remember { mutableStateOf(com.purrsi.feature.today.DexAdhan.settings(context)) }
    var open by remember { mutableStateOf(false) }
    var nextEv by remember { mutableStateOf<com.purrsi.feature.today.AdhanEvent?>(null) }

    fun apply(n: com.purrsi.feature.today.AdhanSettings) {
        st = n
        com.purrsi.feature.today.DexAdhan.save(context, n)
    }
    LaunchedEffect(st, cityId) {
        nextEv = com.purrsi.feature.today.DexAdhan.computeNextEvent(DexDayPrefs.city(context), ZonedDateTime.now(), st)
    }
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { /* reminders still show on the island if denied */ }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(12.dp))
            .background(DexCard)
            .border(dexStroke(), if (st.enabled) DexTealDot.copy(alpha = 0.55f) else DexBorder, dexShape(12.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { open = !open }) {
            DexIconBell(size = 13.dp, tint = DexTealDot)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(if (isFa) "یادآور اذان" else "Adhan reminders", color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                val ev = nextEv
                if (st.enabled && ev != null) {
                    val t = java.time.Instant.ofEpochMilli(ev.atMs).atZone(java.time.ZoneId.of(DexDayPrefs.city(context).tz))
                    val hhmm = faTime("%02d:%02d".format(t.hour, t.minute), isFa)
                    Text(
                        text = if (isFa) "بعدی: ${ev.slot.label(true, afghan)}، ساعت $hhmm" + (if (ev.isPre) " (${fa(st.leadMinutes, true)} دقیقه قبل)" else "")
                        else "Next: ${ev.slot.en} · $hhmm" + (if (ev.isPre) " (${st.leadMinutes} min before)" else ""),
                        color = DexTextMuted, fontSize = 10.sp,
                        style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
                    )
                }
            }
            SmallChip(
                text = if (st.enabled) (if (isFa) "روشن" else "ON") else (if (isFa) "خاموش" else "OFF"),
                active = st.enabled
            ) {
                val turningOn = !st.enabled
                if (turningOn && android.os.Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                apply(st.copy(enabled = turningOn))
                if (turningOn) open = true
            }
        }
        if (open && st.enabled) {
            Spacer(Modifier.height(8.dp))
            Text(if (isFa) "نمازها:" else "Prayers:", color = DexTextMuted, fontSize = 10.5.sp)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                com.purrsi.feature.today.AdhanPrayers.forEach { slot ->
                    val on = slot in st.slots
                    SmallChip((if (on) "✓ " else "") + slot.label(isFa, afghan), on) {
                        apply(st.copy(slots = if (on) st.slots - slot else st.slots + slot))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(if (isFa) "یادآور قبل از اذان:" else "Heads-up before adhan:", color = DexTextMuted, fontSize = 10.5.sp)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                com.purrsi.feature.today.DexAdhan.LEAD_OPTIONS.forEach { m ->
                    val label = if (m == 0) (if (isFa) "خاموش" else "Off") else (if (isFa) "${fa(m, true)} دقیقه" else "$m min")
                    SmallChip(label, st.leadMinutes == m) { apply(st.copy(leadMinutes = m)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SmallChip((if (st.onTime) "✓ " else "") + (if (isFa) "سر وقت اذان" else "At adhan time"), st.onTime) {
                    apply(st.copy(onTime = !st.onTime))
                }
                SmallChip((if (st.voice) "✓ " else "") + (if (isFa) "پرسی با صدا بگوید" else "Purrsi speaks"), st.voice) {
                    apply(st.copy(voice = !st.voice))
                }
                SmallChip((if (st.islandCountdown) "✓ " else "") + (if (isFa) "شمارش روی جزیره" else "Island countdown"), st.islandCountdown) {
                    apply(st.copy(islandCountdown = !st.islandCountdown))
                }
            }
            if (st.voice) {
                // v13.11.1: Purrsi's own voice clips, recorded once while online
                var clipStatus by remember { mutableStateOf(0 to 0) }
                LaunchedEffect(st) {
                    com.purrsi.feature.today.DexVoiceClips.ensureAsync(context, force = true)
                    repeat(40) {
                        clipStatus = withContext(Dispatchers.IO) { com.purrsi.feature.today.DexVoiceClips.status(context) }
                        if (clipStatus.first >= clipStatus.second) return@LaunchedEffect
                        delay(3_000)
                    }
                }
                val (ready, total) = clipStatus
                if (total > 0) {
                    Spacer(Modifier.height(6.dp))
                    val hasKey = remember { com.purrsi.feature.today.DexVoiceClips.hasKey(context) }
                    Text(
                        text = when {
                            ready >= total -> if (isFa) "صدای پرسی آماده است و بدون اینترنت پخش می‌شود." else "Purrsi's voice is ready and plays offline."
                            !hasKey -> if (isFa) "برای صدای پرسی، کلید Gemini را در تنظیمات وارد کن. تا آن وقت صدای گوشی یا زنگ پخش می‌شود."
                            else "Add your Gemini key in Settings for Purrsi's voice. Until then the phone voice or a chime plays."
                            else -> if (isFa) "در حال ضبط صدای پرسی: ${fa(ready, true)} از ${fa(total, true)} (اینترنت لازم است، فقط یک بار)"
                            else "Recording Purrsi's voice: $ready of $total (needs internet once)"
                        },
                        color = if (ready >= total) DexTealDot else DexTextMuted, fontSize = 10.sp,
                        style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (isFa) "صدا فقط وقتی گوشی در حالت زنگ باشد پخش می‌شود. صدای پرسی یک بار با اینترنت ضبط می‌شود و بعد بدون اینترنت کار می‌کند."
                else "Voice plays only when the ringer is on. Purrsi's voice is recorded once online, then works offline.",
                color = DexTextMuted.copy(alpha = 0.8f), fontSize = 9.5.sp,
                style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
            )
        }
    }
}
