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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.DexNotificationListenerService
import com.purrsi.feature.island.DexLiveActivities
import com.purrsi.feature.island.DexTimers
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.delay

@Composable
private fun TChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(dexShape(9.dp))
            .background(if (active) DexPurple.copy(alpha = 0.26f) else DexCard)
            .border(dexStroke(), if (active) DexPurpleGlow.copy(alpha = 0.7f) else DexBorder, dexShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, color = if (active) dexInk() else DexTextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun faDigits(s: String, isFa: Boolean) = if (isFa) DexBidi.toPersianDigits(s).replace('.', '٫') else s

/**
 * v13.12 (wave 3) — island tools: countdown timer, stopwatch with laps, and the live-activity switches
 * (downloads + Google Maps navigation on the island).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexIslandToolsCard(isFa: Boolean) {
    val context = LocalContext.current
    remember { DexTimers.ensureLoaded(context); 0 }
    val clock by DexTimers.state.collectAsState()
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticking = (clock.timer.active && !clock.timer.paused) || clock.stopwatch.running
    LaunchedEffect(ticking) {
        now = System.currentTimeMillis()
        while (ticking) { delay(100L); now = System.currentTimeMillis() }
    }
    var custom by remember { mutableStateOf("") }
    var granted by remember { mutableStateOf(DexNotificationListenerService.isNotificationAccessGranted(context)) }
    var dlOn by remember { mutableStateOf(DexLiveActivities.downloadsOn(context)) }
    var navOn by remember { mutableStateOf(DexLiveActivities.navOn(context)) }
    LaunchedEffect(Unit) { // re-check after the user comes back from the settings screen
        while (true) { delay(2_000L); granted = DexNotificationListenerService.isNotificationAccessGranted(context) }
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
            DexIconGrid(size = 16.dp, tint = DexTealDot)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(if (isFa) "ابزارهای جزیره" else "Island tools", color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (isFa) "تایمر، کرنومتر، دانلود و مسیریابی روی جزیره" else "Timer, stopwatch, downloads and navigation on the island",
                    color = DexTextMuted, fontSize = 10.sp, style = style
                )
            }
        }

        // ------------------------------------------------------------------ timer
        Spacer(Modifier.height(10.dp))
        Section {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DexIconClock(size = 14.dp, tint = DexTextPrimary)
                Text(if (isFa) "تایمر" else "Timer", color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            val t = clock.timer
            if (t.active) {
                val left = ((t.leftMs(now) + 999L) / 1000L) * 1000L
                Text(
                    text = DexBidi.ltr(faDigits(DexTimers.clock(left), isFa)),
                    color = if (t.paused) DexTextMuted else DexTealDot, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                if (t.label.isNotBlank()) Text(t.label, color = DexTextMuted, fontSize = 11.sp, style = style,
                    modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TChip(if (t.paused) (if (isFa) "▶ ادامه" else "▶ Resume") else (if (isFa) "مکث" else "Pause"), false) { DexTimers.toggleTimer(context) }
                    TChip(if (isFa) "+۱ دقیقه" else "+1 min", false) { DexTimers.addMinute(context) }
                    TChip(if (isFa) "✕ لغو" else "✕ Cancel", false) { DexTimers.cancelTimer(context) }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DexTimers.PRESETS_MIN.forEach { m ->
                        TChip(if (isFa) "${faDigits(m.toString(), true)} دقیقه" else "$m min", false) { DexTimers.start(context, m * 60_000L) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.weight(1f).clip(dexShape(10.dp)).background(DexSurface)
                            .border(dexStroke(), DexBorder, dexShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (custom.isEmpty()) Text(
                            if (isFa) "دلخواه: مثلاً ۲۵ یا ۱:۳۰" else "Custom: e.g. 25 or 1:30",
                            color = DexTextMuted, fontSize = 12.sp, style = style
                        )
                        BasicTextField(
                            value = custom, onValueChange = { custom = it.take(8) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                            cursorBrush = SolidColor(DexTealDot), modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    val ms = DexTimers.parseDuration(custom)
                    TChip(if (isFa) "▶ شروع" else "▶ Start", ms != null) { if (ms != null) { DexTimers.start(context, ms); custom = "" } }
                }
            }
        }

        // ------------------------------------------------------------------ stopwatch
        Spacer(Modifier.height(8.dp))
        Section {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DexIconClock(size = 14.dp, tint = DexTextPrimary)
                Text(if (isFa) "کرنومتر" else "Stopwatch", color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            val sw = clock.stopwatch
            Text(
                text = DexBidi.ltr(faDigits(DexTimers.clock(sw.elapsed(now), withTenths = true), isFa)),
                color = if (sw.running) DexTealDot else DexTextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TChip(
                    if (sw.running) (if (isFa) "توقف" else "Stop") else (if (sw.accMs > 0) (if (isFa) "▶ ادامه" else "▶ Resume") else (if (isFa) "▶ شروع" else "▶ Start")),
                    sw.running
                ) { DexTimers.toggleStopwatch(context) }
                if (sw.running) TChip(if (isFa) "دور" else "Lap", false) { DexTimers.lap(context) }
                if (sw.active && !sw.running) TChip(if (isFa) "↺ صفر" else "↺ Reset", false) { DexTimers.resetStopwatch(context) }
            }
            if (sw.laps.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                sw.laps.withIndex().toList().takeLast(5).reversed().forEach { (i, at) ->
                    val prev = sw.laps.getOrNull(i - 1) ?: 0L
                    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                        Text(if (isFa) "دور ${faDigits((i + 1).toString(), true)}" else "Lap ${i + 1}", color = DexTextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(DexBidi.ltr("+" + faDigits(DexTimers.clock(at - prev, true), isFa)), color = DexTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.width(10.dp))
                        Text(DexBidi.ltr(faDigits(DexTimers.clock(at, true), isFa)), color = DexTextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (isFa) "روی جزیره: یک ضربه = مکث یا ادامه، نگه داشتن = توقف. می‌توانی به پرسی هم بگویی «تایمر ۱۰ دقیقه بذار»."
            else "On the island: tap = pause / resume, hold = stop. You can also tell Purrsi \"set a 10 minute timer\".",
            color = DexTextMuted.copy(alpha = 0.85f), fontSize = 9.5.sp, style = style
        )

        // ------------------------------------------------------------------ live activities
        Spacer(Modifier.height(10.dp))
        Section {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DexIconGlobe(size = 14.dp, tint = DexTextPrimary)
                Text(if (isFa) "از برنامه‌های دیگر" else "From other apps", color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TChip((if (dlOn) "✓ " else "") + (if (isFa) "دانلودها" else "Downloads"), dlOn) {
                    dlOn = !dlOn; DexLiveActivities.setDownloadsOn(context, dlOn)
                }
                TChip((if (navOn) "✓ " else "") + (if (isFa) "مسیریابی گوگل‌مپ" else "Maps navigation"), navOn) {
                    navOn = !navOn; DexLiveActivities.setNavOn(context, navOn)
                }
            }
            Spacer(Modifier.height(6.dp))
            if (granted) {
                Text(
                    if (isFa) "✓ دسترسی اعلان‌ها روشن است. پیشرفت دانلود و پیچ بعدی مسیر خودکار روی جزیره می‌آید."
                    else "✓ Notification access is on. Download progress and the next turn appear on the island automatically.",
                    color = DexTealDot, fontSize = 10.sp, style = style
                )
            } else {
                Text(
                    if (isFa) "برای این دو، پرسی باید اعلان‌ها را ببیند (فقط روی گوشی خودت، چیزی ارسال نمی‌شود)."
                    else "For these, Purrsi needs notification access (stays on your phone, nothing is sent).",
                    color = DexTextMuted, fontSize = 10.sp, style = style
                )
                Spacer(Modifier.height(5.dp))
                TChip(if (isFa) "دادن دسترسی اعلان‌ها" else "Grant notification access", true) {
                    DexNotificationListenerService.openNotificationAccessSettings(context)
                }
            }
        }
    }
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(dexShape(12.dp)).background(DexCard)
            .border(dexStroke(), DexBorder, dexShape(12.dp)).padding(10.dp)
    ) { content() }
}
