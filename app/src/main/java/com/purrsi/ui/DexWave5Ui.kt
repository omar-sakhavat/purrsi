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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.DexNotificationListenerService
import com.purrsi.feature.brief.BriefPlay
import com.purrsi.feature.brief.DexMorningBrief
import com.purrsi.feature.memory.DexMemory
import com.purrsi.feature.memory.MemCat
import com.purrsi.feature.memory.MemItem
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun w5n(n: Int, isFa: Boolean) = if (isFa) DexBidi.toPersianDigits(n.toString()) else n.toString()

@Composable
internal fun W5Card(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(18.dp))
            .padding(15.dp)
    ) { content() }
}

@Composable
internal fun W5Header(title: String, trailing: String? = null, style: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            title.contains("اعلان") || title.contains("Notification", true) -> DexIconBell(size = 16.dp)
            title.contains("حافظه") || title.contains("memory", true) -> DexIconNote(size = 16.dp)
            title.contains("صفحه") || title.contains("screen", true) -> DexIconEye(size = 16.dp)
            title.contains("اسکن") || title.contains("scan", true) -> DexIconSearch(size = 16.dp)
            title.contains("صوت") || title.contains("voice", true) -> DexIconMic(size = 16.dp)
            title.contains("پرسی") || title.contains("Purrsi", true) -> DexIconPaw(size = 16.dp)
            else -> DexIconSparkle(size = 16.dp)
        }
        Spacer(Modifier.width(8.dp))
        Text(title, color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = style, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                trailing, color = DexTextPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, style = style,
                modifier = Modifier.clip(dexShape(8.dp)).background(DexCard).border(dexStroke(), DexBorder, dexShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
internal fun W5Chip(text: String, selected: Boolean, style: TextStyle, onClick: () -> Unit) {
    Text(
        text,
        color = if (selected) dexInk() else DexTextPrimary,
        fontSize = 11.5.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        style = style,
        modifier = Modifier
            .clip(dexShape(10.dp))
            .background(if (selected) DexTealDot.copy(alpha = 0.30f) else DexCard)
            .border(dexStroke(), if (selected) DexTealDot.copy(alpha = 0.8f) else DexBorder, dexShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
internal fun W5Muted(text: String, style: TextStyle, color: Color = DexTextMuted) {
    Text(text, color = color, fontSize = 11.sp, lineHeight = 17.sp, style = style)
}

// ======================================================================================= morning brief

/** v13.15 —  spoken morning brief: on/off, hour, voice, preview, play now, AI analysis. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexMorningBriefCard(isFa: Boolean, onAiBrief: () -> Unit = {}) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    var s by remember { mutableStateOf(DexMorningBrief.settings(context)) }
    var preview by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val play by DexMorningBrief.play.collectAsState()
    LaunchedEffect(isFa, refresh) {
        preview = withContext(Dispatchers.IO) { runCatching { DexMorningBrief.compose(context, isFa).text }.getOrNull() }
    }

    W5Card {
        W5Header(if (isFa) "گزارش صبحگاهی" else "Morning brief", style = style)
        Spacer(Modifier.height(6.dp))
        W5Muted(
            if (isFa) "اولین بار که بعد از ساعت ${w5n(s.hour, true)} صبح قفل گوشی را باز کنی، پرسی روزت را با صدای خودش می‌گوید: تاریخ و مناسبت، آب‌وهوا، وقت نماز، نرخ دلار، یادآورها و اعلان‌های شب."
            else "The first time you unlock after ${s.hour}:00, Purrsi tells you your day in his own voice: date & occasion, weather, prayer times, the dollar, reminders and the night's notifications.",
            style
        )
        Spacer(Modifier.height(6.dp))
        ToggleRow(
            if (isFa) "گزارش خودکار هر صبح" else "Automatic every morning",
            if (isFa) "فقط یک بار در روز، تا ${w5n(DexMorningBrief.WINDOW_HOURS, true)} ساعت بعد از ساعت انتخابی" else "Once a day, up to ${DexMorningBrief.WINDOW_HOURS} h after the chosen hour",
            s.enabled, style
        ) { DexMorningBrief.setEnabled(context, it); s = DexMorningBrief.settings(context) }
        if (s.enabled) {
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DexMorningBrief.HOURS.forEach { h ->
                    W5Chip(if (isFa) "${w5n(h, true)} صبح" else "$h:00", s.hour == h, style) {
                        DexMorningBrief.setHour(context, h); s = DexMorningBrief.settings(context)
                    }
                }
            }
            ToggleRow(
                if (isFa) "با صدای پرسی" else "In Purrsi's voice",
                if (isFa) "وقتی گوشی بی‌صدا است یا موزیک پخش می‌شود، فقط متن می‌آید" else "Text only when the phone is silent or music is playing",
                s.voice, style
            ) { DexMorningBrief.setVoice(context, it); s = DexMorningBrief.settings(context) }
        }

        preview?.let { txt ->
            Spacer(Modifier.height(8.dp))
            Text(
                txt,
                color = DexTextPrimary.copy(alpha = 0.88f), fontSize = 12.sp, lineHeight = 19.sp, style = style,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(12.dp))
                    .background(DexCard)
                    .border(dexStroke(), DexBorder, dexShape(12.dp))
                    .padding(10.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniButton(if (isFa) "▶ پخش الان" else "▶ Play now") { DexMorningBrief.runNow(context); refresh++ }
            MiniButton(if (isFa) "تحلیل هوشمند" else "AI plan") { onAiBrief() }
            Spacer(Modifier.weight(1f))
            val state = when (play) {
                BriefPlay.PREPARING -> if (isFa) "آماده‌سازی صدا…" else "Preparing voice…"
                BriefPlay.PLAYING -> if (isFa) "در حال پخش" else "Playing"
                BriefPlay.TEXT_ONLY -> if (isFa) "فقط متن" else "Text only"
                BriefPlay.IDLE -> ""
            }
            if (state.isNotBlank()) Text(state, color = DexTealDot, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, style = style)
        }
    }
}

// ======================================================================================= notification summary

/** v13.15 —  notifications grouped on the phone; smart summary only on request. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexNotifDigestCard(isFa: Boolean, onSmartSummary: (String) -> Unit = {}) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val ver by DexNotifDigest.version.collectAsState()
    var access by remember { mutableStateOf(DexNotificationListenerService.isNotificationAccessGranted(context)) }
    var enabled by remember { mutableStateOf(DexNotifDigest.isEnabled(context)) }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000L)
            access = DexNotificationListenerService.isNotificationAccessGranted(context)
            tick++
        }
    }
    val groups = remember(ver, tick, enabled) { DexNotifDigest.groups(DexNotifDigest.recent(context)) }
    val muted = remember(ver, tick) { DexNotifDigest.muted(context).toList().sorted() }
    val total = groups.sumOf { it.count }

    W5Card {
        W5Header(if (isFa) "خلاصهٔ اعلان‌ها" else "Notification summary", if (access && total > 0) w5n(total, isFa) else null, style)
        Spacer(Modifier.height(6.dp))
        if (!access) {
            W5Muted(
                if (isFa) "پرسی برای دسته‌بندی اعلان‌ها (مثلاً «تلگرام: ۵ پیام از علی و مریم») به «دسترسی اعلان‌ها» نیاز دارد. همه‌چیز روی خود گوشی می‌ماند."
                else "Purrsi needs notification access to group your notifications (e.g. \"Telegram: 5 messages from Ali and Maryam\"). Everything stays on the phone.",
                style
            )
            Spacer(Modifier.height(8.dp))
            MiniButton(if (isFa) "اجازه دادن" else "Allow access") { DexNotificationListenerService.openNotificationAccessSettings(context) }
            return@W5Card
        }
        if (!enabled) {
            W5Muted(if (isFa) "ثبت اعلان‌ها خاموش است." else "Notification summary is off.", style)
        } else if (groups.isEmpty()) {
            W5Muted(if (isFa) "از آخرین پاک کردن اعلان تازه‌ای نیامده." else "No new notifications since you last cleared.", style)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.take(6).forEach { g ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(12.dp))
                            .background(DexCard)
                            .border(dexStroke(), DexBorder, dexShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            // app name and count are separate texts so Persian / English never mix in one bidi run
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    g.app, color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = style,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${w5n(g.count, isFa)} ${if (g.messaging) (if (isFa) "پیام" else if (g.count == 1) "message" else "messages") else (if (isFa) "اعلان" else if (g.count == 1) "notification" else "notifications")}",
                                    color = DexTealDot, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = style, maxLines = 1
                                )
                            }
                            if (g.senders.isNotEmpty()) {
                                val names = g.senders.take(4).joinToString(if (isFa) "، " else ", ") + if (g.senders.size > 4) (if (isFa) " و …" else " …") else ""
                                Text(
                                    if (g.messaging) (if (isFa) "از $names" else "from $names") else names,
                                    color = DexTextMuted, fontSize = 10.5.sp, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isFa) "بی‌اهمیت" else "Mute",
                            color = DexTextMuted, fontSize = 10.sp, style = style,
                            modifier = Modifier
                                .clip(dexShape(8.dp))
                                .border(dexStroke(), DexBorder, dexShape(8.dp))
                                .clickable { DexNotifDigest.mute(context, g.pkg) }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (groups.size > 6) {
                    W5Muted(if (isFa) "و ${w5n(groups.size - 6, true)} برنامهٔ دیگر" else "and ${groups.size - 6} more apps", style)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MiniButton(if (isFa) "خلاصهٔ هوشمند" else "Smart summary") {
                    onSmartSummary(if (isFa) "اعلان‌هام رو خلاصه کن" else "Summarize my notifications")
                }
                MiniButton(if (isFa) "پاک کردن" else "Clear", danger = true) { DexNotifDigest.clear(context) }
            }
        }
        if (muted.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(if (isFa) "بی‌اهمیت‌ها (برای برگرداندن بزن):" else "Muted (tap to restore):", color = DexTextMuted, fontSize = 10.5.sp, style = style)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                muted.forEach { pkg -> W5Chip("✕ " + DexNotifDigest.labelFor(context, pkg), false, style) { DexNotifDigest.unmute(context, pkg) } }
            }
        }
        Spacer(Modifier.height(6.dp))
        ToggleRow(
            if (isFa) "ثبت اعلان‌ها روی گوشی" else "Keep notifications on the phone",
            if (isFa) "متن اعلان‌ها فقط با «خلاصهٔ هوشمند» برای هوش مصنوعی فرستاده می‌شود" else "Text goes to the AI only when you tap Smart summary",
            enabled, style
        ) { DexNotifDigest.setEnabled(context, it); enabled = it }
    }
}

// ======================================================================================= memory

/** v13.15 —  Purrsi's long-term memory: grouped facts, add / edit / delete, auto-save switch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexMemoryCard(isFa: Boolean) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val ver by DexMemory.version.collectAsState()
    var localVer by remember { mutableIntStateOf(0) }
    val items = remember(ver, localVer) { DexMemory.all(context) }
    var auto by remember { mutableStateOf(DexMemory.isAutoSave(context)) }
    var draft by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editText by remember { mutableStateOf("") }
    var editCat by remember { mutableStateOf(MemCat.OTHER) }
    var showAll by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val limit = if (showAll) Int.MAX_VALUE else 12

    W5Card {
        W5Header(if (isFa) "حافظهٔ پرسی" else "Purrsi's memory", if (isFa) "${w5n(items.size, true)} از ${w5n(DexMemory.MAX, true)}" else "${items.size} / ${DexMemory.MAX}", style)
        Spacer(Modifier.height(6.dp))
        W5Muted(
            if (isFa) "چیزهای مهمی که درباره خودت می‌گویی (اسم، خانواده، تولدها، علاقه‌ها، کار) را پرسی خودش یادش می‌ماند و روی جزیره «یادم ماند ✓» نشان می‌دهد؛ با زدن روی جزیره لغو می‌شود. همه‌چیز فقط روی گوشی است."
            else "Purrsi remembers important things you tell him (name, family, birthdays, likes, work) and shows \"Remembered ✓\" on the island — tap it to undo. Everything stays on the phone.",
            style
        )

        // add
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(dexShape(10.dp))
                    .background(DexCard)
                    .border(dexStroke(), DexBorder, dexShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (draft.isEmpty()) Text(if (isFa) "مثلاً: تولد مادرم ۱۲ حمل است" else "e.g. My mom's birthday is March 2", color = DexTextMuted, fontSize = 11.5.sp, style = style)
                BasicTextField(
                    value = draft, onValueChange = { draft = it.take(240) }, singleLine = true,
                    textStyle = TextStyle(color = dexInk(), fontSize = 11.5.sp, fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(DexPurpleGlow), modifier = Modifier.fillMaxWidth()
                )
            }
            MiniButton(if (isFa) "افزودن" else "Add") {
                if (draft.isNotBlank()) { DexMemory.add(context, draft, notify = false); draft = ""; localVer++ }
            }
        }

        // grouped list
        if (items.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            W5Muted(if (isFa) "هنوز چیزی ثبت نشده. بگو «یادت بمونه که …»." else "Nothing yet. Say \"remember that …\".", style)
        } else {
            var shown = 0
            MemCat.entries.forEach { cat ->
                val list = items.filter { it.cat == cat }.sortedByDescending { it.ts }
                if (list.isEmpty() || shown >= limit) return@forEach
                val take = list.take(limit - shown)
                shown += take.size
                Spacer(Modifier.height(10.dp))
                Text("${cat.label(isFa)} (${w5n(list.size, isFa)})", color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = style)
                take.forEach { m ->
                    Spacer(Modifier.height(5.dp))
                    if (editingId == m.id) {
                        MemEditor(isFa, style, editText, editCat, onText = { editText = it }, onCat = { editCat = it },
                            onSave = { DexMemory.update(context, m.id, editText, editCat); editingId = null; localVer++ },
                            onCancel = { editingId = null })
                    } else {
                        MemRow(m, style,
                            onEdit = { editingId = m.id; editText = m.text; editCat = m.cat },
                            onDelete = { DexMemory.remove(context, m.id); localVer++ })
                    }
                }
            }
            if (items.size > 12) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (showAll) (if (isFa) "نمایش کمتر" else "Show less") else (if (isFa) "نمایش همه (${w5n(items.size, true)})" else "Show all (${items.size})"),
                    color = DexPurpleGlow, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, style = style,
                    modifier = Modifier.clickable { showAll = !showAll }.padding(vertical = 4.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        ToggleRow(
            if (isFa) "ثبت خودکار از صحبت‌ها" else "Save from conversations automatically",
            if (isFa) "خاموش: فقط وقتی بگویی «یادت بمونه»" else "Off: only when you say \"remember\"",
            auto, style
        ) { DexMemory.setAutoSave(context, it); auto = it }
        if (items.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            MiniButton(
                if (confirmClear) (if (isFa) "مطمئنی؟ دوباره بزن" else "Sure? Tap again") else (if (isFa) "پاک کردن همه" else "Clear all"),
                danger = true
            ) {
                if (confirmClear) { DexMemory.clear(context); confirmClear = false; localVer++ } else confirmClear = true
            }
        }
    }
}

@Composable
private fun MemRow(m: MemItem, style: TextStyle, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(10.dp))
            .background(DexCard)
            .border(dexStroke(), DexBorder, dexShape(10.dp))
            .clickable(onClick = onEdit)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
    ) {
        Text(m.text, color = DexTextPrimary, fontSize = 11.5.sp, lineHeight = 17.sp, style = style, modifier = Modifier.weight(1f))
        Text(
            "✕", color = DexTextMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(dexShape(8.dp)).clickable(onClick = onDelete).padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemEditor(
    isFa: Boolean, style: TextStyle, text: String, cat: MemCat,
    onText: (String) -> Unit, onCat: (MemCat) -> Unit, onSave: () -> Unit, onCancel: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(dexShape(10.dp))
            .background(DexCard)
            .border(dexStroke(), DexPurpleGlow.copy(alpha = 0.7f), dexShape(10.dp))
            .padding(8.dp)
    ) {
        BasicTextField(
            value = text, onValueChange = { onText(it.take(240)) },
            textStyle = TextStyle(color = dexInk(), fontSize = 11.5.sp, fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content),
            cursorBrush = SolidColor(DexPurpleGlow), modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            MemCat.entries.forEach { c -> W5Chip(c.label(isFa), c == cat, style) { onCat(c) } }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniButton(if (isFa) "ذخیره" else "Save", onClick = onSave)
            MiniButton(if (isFa) "لغو" else "Cancel", danger = true, onClick = onCancel)
        }
    }
}
