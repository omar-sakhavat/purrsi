package com.purrsi.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiPreferences
import com.purrsi.feature.offline.DexOfflinePacks
import com.purrsi.feature.offline.DexOfflineTranslate
import com.purrsi.feature.offline.OfflinePack
import com.purrsi.feature.offline.PackState
import com.purrsi.feature.today.DexVoiceClips
import com.purrsi.feature.translate.DexTranslate
import com.purrsi.net.DexConnectivity
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.delay

private fun faNum(n: Int, isFa: Boolean) = if (isFa) DexBidi.toPersianDigits(n.toString()) else n.toString()

/**
 * v13.14 — "updated 3 h ago" for cached data (null while it's fresh). [online] false adds "offline".
 * Pure (unit-tested).
 */
fun dexAgeLabel(fetchedAtMs: Long, nowMs: Long, isFa: Boolean, online: Boolean, freshMs: Long = 90 * 60_000L): String? {
    val age = nowMs - fetchedAtMs
    if (fetchedAtMs <= 0L || (age < freshMs && online)) return null
    val min = (age / 60_000L).coerceAtLeast(0L).toInt()
    val ago = when {
        min < 60 -> if (isFa) "${faNum(min.coerceAtLeast(1), true)} دقیقه پیش" else "${min.coerceAtLeast(1)} min ago"
        min < 48 * 60 -> if (isFa) "${faNum(min / 60, true)} ساعت پیش" else "${min / 60} h ago"
        else -> if (isFa) "${faNum(min / 1440, true)} روز پیش" else "${min / 1440} days ago"
    }
    return if (isFa) "🕘 به‌روزرسانی: $ago" + (if (!online) "، آفلاین" else "")
    else "🕘 Updated $ago" + (if (!online) " · offline" else "")
}

/** "45%" / "۴۵٪" */
internal fun offlinePercent(p: Float, isFa: Boolean): String {
    val n = (p.coerceIn(0f, 1f) * 100).toInt()
    return if (isFa) faNum(n, true) + "٪" else "$n%"
}

/**
 * v13.14 — Hub card "Offline & free": download the free offline packs once (speech, translation), see how many
 * of Purrsi's offline voice lines are ready, and choose local-first / the free Cloudflare backup.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun DexOfflineCard(isFa: Boolean) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val online by DexConnectivity.online.collectAsState()
    val packs by DexOfflinePacks.states.collectAsState()
    val mlHave by DexOfflineTranslate.downloaded.collectAsState()
    val mlBusy by DexOfflineTranslate.busy.collectAsState()
    val mlErr by DexOfflineTranslate.error.collectAsState()
    var localFirst by remember { mutableStateOf(PurrsiPreferences.isLocalFirstEnabled(context)) }
    var cfBackup by remember { mutableStateOf(PurrsiPreferences.isCloudBackupEnabled(context)) }
    var clips by remember { mutableStateOf(0 to 0) }
    LaunchedEffect(Unit) {
        DexConnectivity.init(context)
        DexOfflinePacks.refresh(context)
        DexOfflineTranslate.refresh()
        while (true) {
            clips = runCatching { DexVoiceClips.status(context) }.getOrDefault(0 to 0)
            delay(4_000L)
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
            Text("📴", fontSize = 16.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                if (isFa) "آفلاین و رایگان" else "Offline & free",
                color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (online) DexTealDot else Color(0xFFF5A524)))
            Spacer(Modifier.width(5.dp))
            Text(
                if (online) (if (isFa) "آنلاین" else "Online") else (if (isFa) "آفلاین" else "Offline"),
                color = if (online) DexTealDot else Color(0xFFF5A524), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, style = style
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (isFa) "بدون اینترنت هم پرسی تایمر، کرنومتر، ساعت و تاریخ، وقت اذان، قبله، چراغ‌قوه، یادآور، باز کردن برنامه‌ها و آخرین آب‌وهوا و نرخ ارز را انجام می‌دهد. بسته‌های زیر را یک بار وقتی آنلاین هستید بگیرید."
            else "Without internet Purrsi still does timers, stopwatch, time & date, prayer times, Qibla, flashlight, reminders, opening apps and the last weather & rates. Get the packs below once while online.",
            color = DexTextMuted, fontSize = 11.sp, lineHeight = 17.sp, style = style
        )

        // --- speech packs
        Spacer(Modifier.height(12.dp))
        SectionTitle(if (isFa) "🎙 فرمان صوتی آفلاین" else "🎙 Offline voice commands", style)
        OfflinePack.entries.forEach { p ->
            Spacer(Modifier.height(6.dp))
            PackRow(isFa, p, packs[p] ?: PackState(installed = DexOfflinePacks.isInstalled(context, p)), online, style)
        }

        // --- offline translation
        Spacer(Modifier.height(12.dp))
        SectionTitle(if (isFa) "🌍 ترجمهٔ آفلاین (هر زبان حدود ۳۰ مگ)" else "🌍 Offline translation (~30 MB each)", style)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DexOfflineTranslate.SUPPORTED.filter { it != "en" }.forEach { code ->
                val have = code in mlHave
                val busy = code in mlBusy
                val label = (if (have) "✓ " else if (busy) "… " else "⬇ ") + DexTranslate.langName(code, isFa)
                Text(
                    label,
                    color = if (have) dexInk() else DexTextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = if (have) FontWeight.Bold else FontWeight.Medium,
                    style = style,
                    modifier = Modifier
                        .clip(dexShape(10.dp))
                        .background(if (have) DexTealDot.copy(alpha = 0.30f) else DexCard)
                        .border(dexStroke(), if (have) DexTealDot.copy(alpha = 0.8f) else DexBorder, dexShape(10.dp))
                        .combinedClickable(
                            onClick = { if (!have && !busy) DexOfflineTranslate.download(code, isFa) },
                            onLongClick = { if (have) DexOfflineTranslate.delete(code) }
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            mlErr ?: if (isFa) "انگلیسی همیشه آماده است. پشتو آفلاین ندارد (آنلاین ترجمه می‌شود). برای حذف، نگه دارید."
            else "English is built in. Pashto has no offline pack (translated online). Long-press to remove.",
            color = if (mlErr != null) Color(0xFFF5A524) else DexTextMuted, fontSize = 10.5.sp, lineHeight = 15.sp, style = style
        )

        // --- offline voice lines
        Spacer(Modifier.height(12.dp))
        SectionTitle(if (isFa) "🔊 صدای آفلاین پرسی" else "🔊 Purrsi's offline voice", style)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isFa) "${faNum(clips.first, true)} از ${faNum(clips.second, true)} جملهٔ آماده با صدای خود پرسی؛ بقیهٔ جواب‌های آفلاین نوشته می‌شوند."
                else "${clips.first} of ${clips.second} lines ready in Purrsi's own voice; other offline answers are shown as text.",
                color = DexTextMuted, fontSize = 11.sp, lineHeight = 16.sp, style = style, modifier = Modifier.weight(1f)
            )
            if (clips.first < clips.second && online) {
                Spacer(Modifier.width(8.dp))
                MiniButton(if (isFa) "ساخت" else "Make") { DexVoiceClips.ensureAsync(context, force = true) }
            }
        }

        // --- switches
        Spacer(Modifier.height(10.dp))
        ToggleRow(
            if (isFa) "کارهای ساده روی خود گوشی" else "Simple commands on the phone",
            if (isFa) "فوری و بدون مصرف سهمیهٔ جمنای" else "Instant, no Gemini quota",
            localFirst, style
        ) { localFirst = it; PurrsiPreferences.setLocalFirstEnabled(context, it) }
        ToggleRow(
            if (isFa) "پشتیبان رایگان کلودفلر" else "Free Cloudflare backup",
            if (isFa) "وقتی سهمیهٔ جمنای تمام شد، چت و گفتار از سرور شخصی شما" else "When Gemini's quota runs out, chat & speech via your own relay",
            cfBackup, style
        ) { cfBackup = it; PurrsiPreferences.setCloudBackupEnabled(context, it) }
    }
}

@Composable
internal fun SectionTitle(text: String, style: TextStyle) {
    Text(text, color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = style)
}

@Composable
internal fun MiniButton(text: String, danger: Boolean = false, onClick: () -> Unit) {
    val accent = if (danger) Color(0xFFE5484D) else DexPurpleGlow
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(dexShape(10.dp))
            .background(accent.copy(alpha = 0.22f))
            .border(dexStroke(), accent.copy(alpha = 0.7f), dexShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text, color = DexTextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun PackRow(isFa: Boolean, p: OfflinePack, st: PackState, online: Boolean, style: TextStyle) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(dexShape(12.dp))
            .background(DexCard)
            .border(dexStroke(), if (st.installed) DexTealDot.copy(alpha = 0.6f) else DexBorder, dexShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.label(isFa), color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, style = style)
                Text(
                    when {
                        st.installed -> if (isFa) "✓ نصب شده؛ بدون اینترنت حرف بزنید" else "✓ Installed — speak without internet"
                        st.downloading -> (if (isFa) "در حال دانلود… " else "Downloading… ") + offlinePercent(st.progress, isFa)
                        else -> if (isFa) "${faNum(p.megabytes, true)} مگابایت، یک بار" else "${p.megabytes} MB, once"
                    },
                    color = if (st.installed) DexTealDot else DexTextMuted, fontSize = 10.5.sp, style = style
                )
            }
            when {
                st.downloading -> Unit
                st.installed -> MiniButton(if (isFa) "حذف" else "Remove", danger = true) { DexOfflinePacks.delete(context, p) }
                online -> MiniButton(if (isFa) "دانلود" else "Download") { DexOfflinePacks.download(context, p) }
            }
        }
        if (st.downloading) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(DexBorder)) {
                Box(Modifier.fillMaxWidth(st.progress.coerceIn(0.02f, 1f)).height(4.dp).clip(CircleShape).background(DexTealDot))
            }
        }
        st.error?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = Color(0xFFF5A524), fontSize = 10.5.sp, style = style)
        }
    }
}

@Composable
internal fun ToggleRow(title: String, sub: String, value: Boolean, style: TextStyle, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = style)
            Text(sub, color = DexTextMuted, fontSize = 10.5.sp, lineHeight = 15.sp, style = style)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = value,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = DexTealDot.copy(alpha = 0.6f), checkedThumbColor = Color.White)
        )
    }
}
