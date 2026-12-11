package com.purrsi.ui

import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexPill
import com.purrsi.ui.skin.dexStroke
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.DexNotificationListenerService
import com.purrsi.DexReminderReceiver
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.audio.FocusSoundscapeEngine
import com.purrsi.data.AmbientSoundscape
import com.purrsi.data.CompanionNotifItem
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.CustomRoutineItem
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.data.QuickNoteItem
import com.purrsi.data.SmartModePreset
import com.purrsi.data.SmartReminderItem
import com.purrsi.live.GeminiChatClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PurrsiWorkspaceHub(
    focusRemainingSecs: Int,
    focusDurationMins: Int,
    focusLabel: String,
    focusSessionsCount: Int,
    focusTotalMinutes: Int,
    quickNotes: List<QuickNoteItem>,
    recentNotifs: List<CompanionNotifItem>,
    memoriesCount: Int,
    accessory: PurrsiAccessory,
    isFa: Boolean,
    initialSubTab: Int = 0,
    onStartFocusPreset: (Int, String) -> Unit,
    onStopFocus: () -> Unit,
    onAddNote: (String) -> Unit,
    onToggleNoteDone: (Long) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onClearDoneNotes: () -> Unit,
    onAskPurrsiAboutNote: (String) -> Unit,
    onSummarizeNotifs: (List<CompanionNotifItem>) -> Unit,
    onRunSmartBriefInChat: () -> Unit = {},
    /** v13.15: « خلاصهٔ هوشمند» in the notification card → this text is sent in chat (the digest is attached). */
    onSmartNotifSummary: (String) -> Unit = {},
    onRoutineExecuted: (String) -> Unit = {},
    interpreterLang: String? = null,
    interpreterLine: String? = null,
    onStartInterpreter: (String) -> Unit = {},
    onStopInterpreter: () -> Unit = {},
    onOpenStudio: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hubTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab.coerceIn(0, 2)) }

    // Shared reactive states inside Hub
    val activeSoundscape by FocusSoundscapeEngine.activeSoundscape
    var reminders by remember { mutableStateOf(PurrsiPreferences.getSmartReminders(context)) }
    var customRoutines by remember { mutableStateOf(PurrsiPreferences.getCustomRoutines(context)) }
    // Keep the dashboard indicator tied to the executor's authoritative state, including voice/agent changes.
    val torchOn by produceState(initialValue = PurrsiActionExecutor.isTorchCurrentlyOn) {
        while (true) {
            delay(500L)
            value = PurrsiActionExecutor.isTorchCurrentlyOn
        }
    }
    val batteryPct by produceState(initialValue = PurrsiActionExecutor.getBatteryPercent(context)) {
        while (true) {
            delay(60_000L)
            value = PurrsiActionExecutor.getBatteryPercent(context)
        }
    }

    val topics = remember(isFa) {
        if (isFa) listOf("کار عمیق", "کدنویسی", "مطالعه", "مرور سریع")
        else listOf("Deep Work", "Coding", "Reading", "Quick Sprint")
    }
    var selectedTopic by remember(isFa) { mutableStateOf(topics.first()) }
    var noteDraft by remember { mutableStateOf("") }

    // Reminder builder state
    var reminderDraft by remember { mutableStateOf("") }
    var selectedReminderMins by remember { mutableIntStateOf(15) }

    // Notification quick-reply state
    var replyingNotifKey by remember { mutableStateOf<String?>(null) }
    var replyDraftText by remember { mutableStateOf("") }
    var isGeneratingReply by remember { mutableStateOf(false) }

    // Custom routine builder state
    var routinePhraseDraft by remember { mutableStateOf("") }
    var routineFocusMins by remember { mutableIntStateOf(25) }
    var routineSound by remember { mutableStateOf(AmbientSoundscape.SOFT_RAIN) }

    val openRemindersCount = reminders.count { !it.fired }
    val openNotesCount = quickNotes.count { !it.done }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp)
    ) {
        // ================= SLEEK 3-WAY HUB SUB-SWITCHER =================
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(13.dp))
                .background(dexSurf(Color(0xFF12121A)))
                .border(dexStroke(), DexBorder, dexShape(13.dp))
                .selectableGroup()
                .padding(4.dp)
        ) {
            HubSubTabPill(
                label = if (isFa) "امروز" else "Today",
                active = hubTab == 0,
                showDot = recentNotifs.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = { hubTab = 0 }
            )
            HubSubTabPill(
                label = if (isFa) "تمرکز و کارها" else "Focus & Tasks",
                active = hubTab == 1,
                showDot = focusRemainingSecs > 0 || openNotesCount > 0 || openRemindersCount > 0,
                modifier = Modifier.weight(1f),
                onClick = { hubTab = 1 }
            )
            HubSubTabPill(
                label = if (isFa) "روتین‌ها" else "Routines",
                active = hubTab == 2,
                showDot = customRoutines.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = { hubTab = 2 }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            when (hubTab) {
                // =========================================================================
                // SUB-TAB 0: TODAY (Smart Daily Brief + Device Pulse + Quick-Reply Digest)
                // =========================================================================
                0 -> {
                    // v13.8: date (Afghan/Iranian months) + free weather + offline prayer times
                    DexDayCard(isFa = isFa)

                    // v13.15 (wave 5): spoken morning brief (replaces the old text brief), notification summary, memory
                    DexMorningBriefCard(isFa = isFa, onAiBrief = onRunSmartBriefInChat)
                    DexNotifDigestCard(isFa = isFa, onSmartSummary = onSmartNotifSummary)
                    DexMemoryCard(isFa = isFa)

                    // v14.0 (wave 6): voice notes (record → text + one-line summary, search, playback)
                    DexVoiceNotesCard(isFa = isFa)

                    // v13.10: tasbih counter (also countable by tapping the island)
                    DexTasbihCard(isFa = isFa)

                    // v13.11: exchange rates (Da Afghanistan Bank + free cross rates) + converter
                    DexRatesCard(isFa = isFa)

                    // v13.12: island timer / stopwatch + downloads & Maps navigation on the island
                    DexIslandToolsCard(isFa = isFa)

                    // v13.8: two-way live voice interpreter
                    DexTranslatorCard(
                        isFa = isFa,
                        runningLang = interpreterLang,
                        lastLine = interpreterLine,
                        onStart = onStartInterpreter,
                        onStop = onStopInterpreter
                    )

                    // v13.13: live captions (mic / phone audio → original + translation in a bubble under the island)
                    DexLiveCaptionsCard(isFa = isFa)

                    // v14.0 (wave 6): camera / gallery text → translation, and «صفحه‌ام را ببین»
                    DexCameraTranslateCard(isFa = isFa)
                    DexScreenSeeCard(isFa = isFa)

                    // v14.0 (wave 7): Purrsi's moods, reactions, edge walk and the «ستاره بگیر» island game
                    DexPetCard(isFa = isFa)

                    // v13.14: offline & free — offline packs (speech, translation), offline voice lines, local-first
                    DexOfflineCard(isFa = isFa)

                    // 2. Device Pulse & Notification Digest with Direct RemoteInput Reply
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(18.dp))
                            .background(DexSurface)
                            .border(dexStroke(), DexBorder, dexShape(18.dp))
                            .padding(15.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DexIconBolt(size = 15.dp, tint = Color(0xFFFBBF24))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isFa) "نبض گوشی و پیام‌ها" else "Device Pulse & Messages",
                                color = DexTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )

                            if (recentNotifs.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .clip(dexShape(8.dp))
                                        .background(DexPurple.copy(alpha = 0.18f))
                                        .border(dexStroke(), DexPurple.copy(alpha = 0.50f), dexShape(8.dp))
                                        .clickable { onSummarizeNotifs(recentNotifs) }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (isFa) "خلاصه‌سازی" else "Summarize",
                                        color = DexPurpleGlow,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            maxItemsInEachRow = 2,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            HubStatusTile(
                                title = if (isFa) "باتری" else "Battery",
                                value = if (batteryPct in 0..100) {
                                    if (isFa) "${DexBidi.num(batteryPct, true)}٪" else "$batteryPct%"
                                } else "–",
                                active = batteryPct in 30..100,
                                modifier = Modifier.weight(1f),
                                onClick = null
                            ) {
                                DexIconBattery(levelPercent = batteryPct, size = 14.dp, tint = DexTealDot)
                            }

                            HubStatusTile(
                                title = if (isFa) "چراغ‌قوه" else "Flashlight",
                                value = if (torchOn) {
                                    if (isFa) "روشن" else "ON"
                                } else {
                                    if (isFa) "خاموش" else "OFF"
                                },
                                active = torchOn,
                                modifier = Modifier.weight(1f),
                                onClick = { PurrsiActionExecutor.toggleTorchDirect(context) }
                            ) {
                                DexIconTorch(size = 14.dp, tint = if (torchOn) Color(0xFFFBBF24) else DexTextMuted)
                            }

                            HubStatusTile(
                                title = if (isFa) "ظاهر فعال" else "Active Style",
                                value = accessory.localized(isFa),
                                active = accessory != PurrsiAccessory.NONE,
                                modifier = Modifier.weight(1f),
                                onClick = onOpenStudio
                            ) {
                                DexIconCrown(size = 13.dp, tint = Color(0xFFFBBF24))
                            }

                            HubStatusTile(
                                title = if (isFa) "صدای محیط" else "Soundscape",
                                value = activeSoundscape.localized(isFa),
                                active = activeSoundscape != AmbientSoundscape.OFF,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val all = AmbientSoundscape.entries
                                    val next = all[(all.indexOf(activeSoundscape) + 1) % all.size]
                                    PurrsiPreferences.setPreferredSoundscape(context, next)
                                    FocusSoundscapeEngine.setSoundscape(next)
                                }
                            ) {
                                DexIconMusicNote(
                                    size = 13.dp,
                                    tint = if (activeSoundscape != AmbientSoundscape.OFF) Color(0xFF38BDF8) else DexTextMuted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (recentNotifs.isEmpty()) {
                            Text(
                                text = if (isFa) "اعلان جدیدی ثبت نشده است." else "No recent notifications captured.",
                                color = DexTextMuted,
                                fontSize = 11.sp
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                recentNotifs.takeLast(4).asReversed().forEach { n ->
                                    val canReply = n.notifKey.isNotBlank() &&
                                        DexNotificationListenerService.canReplyDirect(n.notifKey)
                                    val isReplyingThis = replyingNotifKey == n.notifKey && canReply

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(dexShape(11.dp))
                                            .background(dexSurf(Color(0xFF111117)))
                                            .border(
                                                1.dp,
                                                if (isReplyingThis) DexPurpleGlow else DexBorder,
                                                dexShape(11.dp)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            DexIconBell(size = 13.dp, tint = Color(0xFF38BDF8))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (n.appName.isNotBlank()) "${n.appName} · ${n.title}" else n.title,
                                                    color = DexTextPrimary,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    style = TextStyle(
                                                        fontFamily = dexFontFamily(isFa),
                                                        textDirection = TextDirection.Content
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (n.text.isNotBlank()) {
                                                    Text(
                                                        text = n.text,
                                                        color = DexTextMuted,
                                                        fontSize = 11.sp,
                                                        style = TextStyle(
                                                            fontFamily = dexFontFamily(isFa),
                                                            textDirection = TextDirection.Content
                                                        ),
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            if (canReply) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .clip(dexShape(7.dp))
                                                        .background(DexPurple.copy(alpha = 0.20f))
                                                        .border(dexStroke(), DexPurple.copy(alpha = 0.50f), dexShape(7.dp))
                                                        .clickable {
                                                            if (isReplyingThis) {
                                                                replyingNotifKey = null
                                                                replyDraftText = ""
                                                            } else {
                                                                replyingNotifKey = n.notifKey
                                                                replyDraftText = ""
                                                            }
                                                        }
                                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                                ) {
                                                    Text(
                                                        text = if (isFa) "پاسخ سریع" else "Reply",
                                                        color = DexPurpleGlow,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                            }
                                        }

                                        if (isReplyingThis) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(dexShape(9.dp))
                                                        .background(DexCard)
                                                        .border(dexStroke(), DexBorder, dexShape(9.dp))
                                                        .padding(horizontal = 9.dp, vertical = 7.dp)
                                                ) {
                                                    if (replyDraftText.isEmpty()) {
                                                        Text(
                                                            text = if (isFa) "متن پاسخ..." else "Write reply...",
                                                            color = DexTextMuted,
                                                            fontSize = 11.sp
                                                        )
                                                    }
                                                    BasicTextField(
                                                        value = replyDraftText,
                                                        onValueChange = { replyDraftText = it },
                                                        singleLine = true,
                                                        textStyle = TextStyle(
                                                            color = dexInk(),
                                                            fontSize = 11.sp,
                                                            fontFamily = dexFontFamily(isFa),
                                                            textDirection = TextDirection.Content
                                                        ),
                                                        cursorBrush = SolidColor(DexPurpleBright),
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }

                                                Box(
                                                    modifier = Modifier
                                                        .clip(dexShape(8.dp))
                                                        .background(Color(0xFF1E2233))
                                                        .border(dexStroke(), Color(0xFF38BDF8).copy(alpha = 0.45f), dexShape(8.dp))
                                                        .clickable {
                                                            if (!isGeneratingReply) {
                                                                isGeneratingReply = true
                                                                scope.launch {
                                                                    val p = if (isFa) {
                                                                        "یک پاسخ بسیار کوتاه، مودبانه و طبیعی (فقط خود متن پاسخ بدون توضیح اضافه) برای این پیام بنویس:\nفرستنده: ${n.title}\nپیام: ${n.text}"
                                                                    } else {
                                                                        "Write a short, natural direct reply (reply text only, no quotes) to this message from ${n.title}: ${n.text}"
                                                                    }
                                                                    val r = GeminiChatClient.runQuickPrompt(context, p)
                                                                    isGeneratingReply = false
                                                                    r.onSuccess { (txt, _) -> replyDraftText = txt.trim() }
                                                                        .onFailure {
                                                                            replyDraftText = if (isFa) "دریافت شد، به‌زودی بررسی می‌کنم." else "Got it, will check shortly."
                                                                        }
                                                                }
                                                            }
                                                        }
                                                        .padding(horizontal = 8.dp, vertical = 7.dp)
                                                ) {
                                                    Text(
                                                        text = if (isGeneratingReply) "..." else if (isFa) "پیشنهاد" else "AI Draft",
                                                        color = Color(0xFF7DD3FC),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }

                                                Box(
                                                    modifier = Modifier
                                                        .clip(dexShape(8.dp))
                                                        .background(DexPurple)
                                                        .clickable {
                                                            val ok = DexNotificationListenerService.sendDirectReply(
                                                                context,
                                                                n.notifKey,
                                                                replyDraftText
                                                            )
                                                            Toast.makeText(
                                                                context,
                                                                if (ok) {
                                                                    if (isFa) "پاسخ ارسال شد" else "Reply sent"
                                                                } else {
                                                                    if (isFa) "امکان ارسال مستقیم نبود" else "Could not send reply"
                                                                },
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                            if (ok) {
                                                                replyingNotifKey = null
                                                                replyDraftText = ""
                                                            }
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                                ) {
                                                    Text(
                                                        text = if (isFa) "ارسال" else "Send",
                                                        color = dexInk(),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // SUB-TAB 1: FOCUS & TASKS (Focus + Soundscape + Reminders + Quick Notes)
                // =========================================================================
                1 -> {
                    val presets = remember { listOf(15, 25, 45, 60) }

                    // 1. Focus Studio + Procedural Soundscape
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(18.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(dexSurf(Color(0xFF1A1925)), dexSurf(Color(0xFF13131A)))
                                )
                            )
                            .border(
                                width = 1.dp,
                                color = if (focusRemainingSecs > 0) Color(0xFFF59E0B).copy(alpha = 0.55f) else DexBorder,
                                shape = dexShape(18.dp)
                            )
                            .padding(15.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DexIconClock(
                                size = 16.dp,
                                tint = if (focusRemainingSecs > 0) Color(0xFFF59E0B) else DexPurpleGlow
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isFa) "استودیو تمرکز" else "Focus Studio",
                                color = DexTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )

                            Box(
                                modifier = Modifier
                                    .clip(dexShape(8.dp))
                                    .background(DexCard)
                                    .border(dexStroke(), DexBorder, dexShape(8.dp))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (isFa) {
                                        "${DexBidi.num(focusSessionsCount, true)} جلسه · ${DexBidi.num(focusTotalMinutes, true)} دقیقه"
                                    } else {
                                        val sWord = if (focusSessionsCount == 1) "session" else "sessions"
                                        "$focusSessionsCount $sWord · ${focusTotalMinutes}m"
                                    },
                                    color = DexTextMuted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(11.dp))

                        if (focusRemainingSecs > 0) {
                            val totalSecs = (focusDurationMins * 60).coerceAtLeast(60)
                            val progress = (1f - (focusRemainingSecs.toFloat() / totalSecs)).coerceIn(0.04f, 1f)

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    Text(
                                        text = DexBidi.clock(focusRemainingSecs / 60, focusRemainingSecs % 60, isFa),
                                        color = dexInk(),
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = focusLabel.ifBlank { selectedTopic },
                                        color = Color(0xFFFBBF24),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(dexShape(10.dp))
                                        .background(Color(0xFF2B191E))
                                        .border(dexStroke(), Color(0xFFEF4444).copy(alpha = 0.55f), dexShape(10.dp))
                                        .clickable {
                                            FocusSoundscapeEngine.stop()
                                            onStopFocus()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = if (isFa) "پایان تمرکز" else "End Session",
                                        color = Color(0xFFFCA5A5),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(dexInk().copy(alpha = 0.08f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress)
                                        .height(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(Color(0xFFF59E0B), DexPurpleBright)
                                            )
                                        )
                                )
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                topics.forEach { topic ->
                                    val active = selectedTopic == topic
                                    Box(
                                        modifier = Modifier
                                            .clip(dexShape(8.dp))
                                            .background(if (active) DexPurple.copy(alpha = 0.22f) else DexCard)
                                            .border(
                                                1.dp,
                                                if (active) DexPurpleGlow else DexBorder,
                                                dexShape(8.dp)
                                            )
                                            .clickable { selectedTopic = topic }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = topic,
                                            color = if (active) dexInk() else DexTextMuted,
                                            fontSize = 11.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(9.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                presets.forEach { mins ->
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .clip(dexShape(11.dp))
                                            .background(DexCard)
                                            .border(dexStroke(), DexBorder, dexShape(11.dp))
                                            .clickable { onStartFocusPreset(mins, selectedTopic) }
                                    ) {
                                        Text(
                                            text = if (isFa) "${DexBidi.num(mins, true)} دقیقه" else "${mins}m",
                                            color = dexInk(),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        // Procedural Ambient Soundscape Bar (Offline DSP)
                        Spacer(modifier = Modifier.height(11.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AmbientSoundscape.entries.forEach { mode ->
                                val sel = activeSoundscape == mode
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                        .clip(dexShape(9.dp))
                                        .background(
                                            if (sel && mode != AmbientSoundscape.OFF) dexSurf(Color(0xFF172738))
                                            else if (sel) DexCard
                                            else dexSurf(Color(0xFF101016))
                                        )
                                        .border(
                                            1.dp,
                                            if (sel && mode != AmbientSoundscape.OFF) Color(0xFF38BDF8).copy(alpha = 0.7f)
                                            else if (sel) dexInk().copy(alpha = 0.25f)
                                            else DexBorder,
                                            dexShape(9.dp)
                                        )
                                        .clickable {
                                            PurrsiPreferences.setPreferredSoundscape(context, mode)
                                            FocusSoundscapeEngine.setSoundscape(mode)
                                        }
                                ) {
                                    Text(
                                        text = mode.localized(isFa),
                                        color = if (sel) dexInk() else DexTextMuted,
                                        fontSize = 10.sp,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // 2. Smart Scheduled Reminders Card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(18.dp))
                            .background(DexSurface)
                            .border(dexStroke(), DexBorder, dexShape(18.dp))
                            .padding(15.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DexIconBell(size = 15.dp, tint = Color(0xFFFBBF24))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isFa) "یادآورهای زمان‌دار" else "Smart Reminders",
                                color = DexTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            val reminderDelays = listOf(15 to (if (isFa) "+۱۵د" else "+15m"), 60 to (if (isFa) "+۱س" else "+1h"), 180 to (if (isFa) "+۳س" else "+3h"))
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                reminderDelays.forEach { (mins, lbl) ->
                                    val active = selectedReminderMins == mins
                                    Box(
                                        modifier = Modifier
                                            .clip(dexShape(7.dp))
                                            .background(if (active) DexPurple.copy(alpha = 0.24f) else DexCard)
                                            .border(dexStroke(), if (active) DexPurpleGlow else DexBorder, dexShape(7.dp))
                                            .clickable { selectedReminderMins = mins }
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = lbl,
                                            color = if (active) dexInk() else DexTextMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(9.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(dexShape(11.dp))
                                    .background(dexSurf(Color(0xFF111117)))
                                    .border(dexStroke(), DexBorder, dexShape(11.dp))
                                    .padding(horizontal = 12.dp)
                            ) {
                                if (reminderDraft.isBlank()) {
                                    Text(
                                        text = if (isFa) "موضوع یادآور..." else "Reminder title...",
                                        color = DexTextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                BasicTextField(
                                    value = reminderDraft,
                                    onValueChange = { reminderDraft = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = dexInk(),
                                        fontSize = 12.sp,
                                        fontFamily = dexFontFamily(isFa),
                                        textDirection = TextDirection.Content
                                    ),
                                    cursorBrush = SolidColor(DexPurpleBright),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(dexShape(11.dp))
                                    .background(if (reminderDraft.isNotBlank()) DexPurple else DexCard)
                                    .border(
                                        1.dp,
                                        if (reminderDraft.isNotBlank()) DexPurpleGlow else DexBorder,
                                        dexShape(11.dp)
                                    )
                                    .clickable {
                                        if (reminderDraft.isNotBlank()) {
                                            DexReminderReceiver.scheduleInMinutes(context, selectedReminderMins, reminderDraft)
                                            reminderDraft = ""
                                            reminders = PurrsiPreferences.getSmartReminders(context)
                                        }
                                    }
                                    .padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = if (isFa) "تنظیم" else "Schedule",
                                    color = if (reminderDraft.isNotBlank()) dexInk() else DexTextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        val upcoming = reminders.filterNot { it.fired }
                        if (upcoming.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(9.dp))
                            val tf = remember { SimpleDateFormat("HH:mm", Locale.US) }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                upcoming.take(4).forEach { r ->
                                    val timeFormatted = tf.format(Date(r.triggerAtMs))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(dexShape(10.dp))
                                            .background(dexSurf(Color(0xFF111117)))
                                            .border(dexStroke(), DexBorder, dexShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(dexShape(6.dp))
                                                .background(Color(0xFF282012))
                                                .border(dexStroke(), Color(0xFFF59E0B).copy(alpha = 0.45f), dexShape(6.dp))
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (isFa) DexBidi.ltr(DexBidi.toPersianDigits(timeFormatted)) else timeFormatted,
                                                color = Color(0xFFFBBF24),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = r.title,
                                            color = DexTextPrimary,
                                            fontSize = 12.sp,
                                            style = TextStyle(
                                                fontFamily = dexFontFamily(isFa),
                                                textDirection = TextDirection.Content
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(DexCard)
                                                .clickable {
                                                    DexReminderReceiver.cancelScheduled(context, r.id, r.title)
                                                    reminders = PurrsiPreferences.getSmartReminders(context)
                                                }
                                        ) {
                                            DexIconClose(size = 10.dp, tint = DexTextMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Quick Notes & Tasks Card
                    QuickNotesPinboardCard(
                        quickNotes = quickNotes,
                        noteDraft = noteDraft,
                        onDraftChange = { noteDraft = it },
                        isFa = isFa,
                        onAddNote = {
                            if (noteDraft.isNotBlank()) {
                                onAddNote(noteDraft.trim())
                                noteDraft = ""
                            }
                        },
                        onToggleNoteDone = onToggleNoteDone,
                        onDeleteNote = onDeleteNote,
                        onClearDoneNotes = onClearDoneNotes,
                        onAskPurrsiAboutNote = onAskPurrsiAboutNote
                    )
                }

                // =========================================================================
                // SUB-TAB 2: ROUTINES (Bixby Smart Modes + Siri Custom Quick Commands)
                // =========================================================================
                else -> {
                    // 1. 4 Built-in Smart Modes (2x2 Grid)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(18.dp))
                            .background(DexSurface)
                            .border(dexStroke(), DexBorder, dexShape(18.dp))
                            .padding(15.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DexIconSparkle(size = 15.dp, tint = DexPurpleGlow)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isFa) "حالت‌های هوشمند آماده" else "One-Tap Smart Modes",
                                color = DexTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            maxItemsInEachRow = 2,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SmartModePreset.entries.forEach { preset ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(dexShape(13.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(dexSurf(Color(0xFF1C1929)), dexSurf(Color(0xFF13131C)))
                                            )
                                        )
                                        .border(dexStroke(), DexPurple.copy(alpha = 0.36f), dexShape(13.dp))
                                        .clickable {
                                            val res = PurrsiActionExecutor.executeSmartModePreset(context, preset)
                                            onRoutineExecuted(res.cleanReply)
                                        }
                                        .padding(11.dp)
                                ) {
                                    Text(
                                        text = preset.title(isFa),
                                        color = dexInk(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = preset.subtitle(isFa),
                                        color = DexTextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                        }
                    }

                    // 2. Custom Quick Commands (Bixby Quick Commands / Siri Shortcuts)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(18.dp))
                            .background(DexSurface)
                            .border(dexStroke(), DexBorder, dexShape(18.dp))
                            .padding(15.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DexIconBolt(size = 15.dp, tint = Color(0xFFFBBF24))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isFa) "فرمان‌های ترکیبی شخصی" else "Custom Quick Commands",
                                    color = DexTextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isFa) "با گفتن یا نوشتن عبارت کلیدی، چند عملیات هم‌زمان اجرا می‌شود."
                                    else "Trigger multiple focus, sound, and companion actions with one phrase.",
                                    color = DexTextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(0, 25, 45).forEach { fm ->
                                val sel = routineFocusMins == fm
                                Box(
                                    modifier = Modifier
                                        .clip(dexShape(8.dp))
                                        .background(if (sel) DexPurple.copy(alpha = 0.24f) else DexCard)
                                        .border(dexStroke(), if (sel) DexPurpleGlow else DexBorder, dexShape(8.dp))
                                        .clickable { routineFocusMins = fm }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = when {
                                            fm == 0 -> if (isFa) "بدون تایمر" else "No Timer"
                                            isFa -> "تمرکز ${DexBidi.num(fm, true)}د"
                                            else -> "Focus ${fm}m"
                                        },
                                        color = if (sel) dexInk() else DexTextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            listOf(
                                AmbientSoundscape.OFF,
                                AmbientSoundscape.SOFT_RAIN,
                                AmbientSoundscape.BROWN_NOISE,
                                AmbientSoundscape.NIGHT_ZEN
                            ).forEach { snd ->
                                val sel = routineSound == snd
                                Box(
                                    modifier = Modifier
                                        .clip(dexShape(8.dp))
                                        .background(if (sel) dexSurf(Color(0xFF172738)) else DexCard)
                                        .border(
                                            1.dp,
                                            if (sel) Color(0xFF38BDF8).copy(alpha = 0.7f) else DexBorder,
                                            dexShape(8.dp)
                                        )
                                        .clickable { routineSound = snd }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = snd.localized(isFa),
                                        color = if (sel) dexInk() else DexTextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(dexShape(11.dp))
                                    .background(dexSurf(Color(0xFF111117)))
                                    .border(dexStroke(), DexBorder, dexShape(11.dp))
                                    .padding(horizontal = 12.dp)
                            ) {
                                if (routinePhraseDraft.isBlank()) {
                                    Text(
                                        text = if (isFa) "عبارت فراخوانی (مثلاً: نوبت کدنویسی)" else "Trigger phrase (e.g. Coding Sprint)",
                                        color = DexTextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = routinePhraseDraft,
                                    onValueChange = { routinePhraseDraft = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = dexInk(),
                                        fontSize = 12.sp,
                                        fontFamily = dexFontFamily(isFa),
                                        textDirection = TextDirection.Content
                                    ),
                                    cursorBrush = SolidColor(DexPurpleBright),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(dexShape(11.dp))
                                    .background(if (routinePhraseDraft.isNotBlank()) DexPurple else DexCard)
                                    .border(
                                        1.dp,
                                        if (routinePhraseDraft.isNotBlank()) DexPurpleGlow else DexBorder,
                                        dexShape(11.dp)
                                    )
                                    .clickable {
                                        if (routinePhraseDraft.isNotBlank()) {
                                            PurrsiPreferences.addCustomRoutine(
                                                context = context,
                                                triggerPhrase = routinePhraseDraft,
                                                title = routinePhraseDraft,
                                                focusMins = routineFocusMins,
                                                soundscape = routineSound,
                                                accessory = PurrsiAccessory.DEV_HEADSET,
                                                pose = if (routineFocusMins > 0) PurrsiPose.LAPTOP else PurrsiPose.IDEA
                                            )
                                            routinePhraseDraft = ""
                                            customRoutines = PurrsiPreferences.getCustomRoutines(context)
                                        }
                                    }
                                    .padding(horizontal = 13.dp)
                            ) {
                                Text(
                                    text = if (isFa) "ذخیره" else "Save",
                                    color = if (routinePhraseDraft.isNotBlank()) dexInk() else DexTextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (customRoutines.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                customRoutines.forEach { item ->
                                    CustomRoutineRow(
                                        item = item,
                                        isFa = isFa,
                                        onRun = {
                                            val r = PurrsiActionExecutor.executeCustomRoutine(context, item)
                                            onRoutineExecuted(r.cleanReply)
                                        },
                                        onDelete = {
                                            PurrsiPreferences.removeCustomRoutine(context, item.id)
                                            customRoutines = PurrsiPreferences.getCustomRoutines(context)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun HubSubTabPill(
    label: String,
    active: Boolean,
    showDot: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(dexShape(10.dp))
            .background(
                if (active) Brush.horizontalGradient(
                    listOf(DexPurple.copy(alpha = 0.34f), dexSurf(Color(0xFF282042)))
                ) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .border(
                1.dp,
                if (active) DexPurpleGlow.copy(alpha = 0.65f) else Color.Transparent,
                dexShape(10.dp)
            )
            .selectable(selected = active, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (active) dexInk() else DexTextMuted,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showDot && !active) {
            Spacer(modifier = Modifier.width(5.dp))
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF59E0B))
            )
        }
    }
}

@Composable
private fun CustomRoutineRow(
    item: CustomRoutineItem,
    isFa: Boolean,
    onRun: () -> Unit,
    onDelete: () -> Unit
) {
    val sound = AmbientSoundscape.fromId(item.soundscapeId)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(11.dp))
            .background(dexSurf(Color(0xFF111117)))
            .border(dexStroke(), DexBorder, dexShape(11.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "«${item.triggerPhrase}»",
                color = dexInk(),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(
                    fontFamily = dexFontFamily(isFa),
                    textDirection = TextDirection.Content
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                if (item.focusMins > 0) {
                    append(if (isFa) "تمرکز ${DexBidi.num(item.focusMins, true)}د" else "${item.focusMins}m Focus")
                }
                if (sound != AmbientSoundscape.OFF) {
                    if (isNotEmpty()) append(" · ")
                    append(sound.localized(isFa))
                }
            }
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = DexTextMuted,
                    fontSize = 10.sp
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(dexShape(8.dp))
                .background(DexPurple.copy(alpha = 0.24f))
                .border(dexStroke(), DexPurpleGlow.copy(alpha = 0.55f), dexShape(8.dp))
                .clickable(onClick = onRun)
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = if (isFa) "اجرا" else "Run",
                color = dexInk(),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(DexCard)
                .clickable(onClick = onDelete)
        ) {
            DexIconClose(size = 10.dp, tint = DexTextMuted)
        }
    }
}

@Composable
private fun QuickNotesPinboardCard(
    quickNotes: List<QuickNoteItem>,
    noteDraft: String,
    onDraftChange: (String) -> Unit,
    isFa: Boolean,
    onAddNote: () -> Unit,
    onToggleNoteDone: (Long) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onClearDoneNotes: () -> Unit,
    onAskPurrsiAboutNote: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(18.dp))
            .padding(15.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            DexIconNote(size = 15.dp, tint = DexTealDot)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isFa) "یادداشت و کارهای سریع" else "Quick Notes & Tasks",
                color = DexTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (quickNotes.any { it.done }) {
                Text(
                    text = if (isFa) "حذف انجام‌شده‌ها" else "Clear done",
                    color = DexTextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(dexShape(6.dp))
                        .clickable(onClick = onClearDoneNotes)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(9.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(dexShape(11.dp))
                    .background(dexSurf(Color(0xFF111117)))
                    .border(dexStroke(), DexBorder, dexShape(11.dp))
                    .padding(horizontal = 12.dp)
            ) {
                if (noteDraft.isBlank()) {
                    Text(
                        text = if (isFa) "یادداشت یا کار جدید..." else "Add a note or task...",
                        color = DexTextMuted,
                        fontSize = 12.sp
                    )
                }
                BasicTextField(
                    value = noteDraft,
                    onValueChange = onDraftChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = dexInk(),
                        fontSize = 12.sp,
                        fontFamily = dexFontFamily(isFa),
                        textDirection = TextDirection.Content
                    ),
                    cursorBrush = SolidColor(DexPurpleBright),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddNote() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(40.dp)
                    .clip(dexShape(11.dp))
                    .background(if (noteDraft.isNotBlank()) DexPurple else DexCard)
                    .border(
                        1.dp,
                        if (noteDraft.isNotBlank()) DexPurpleGlow else DexBorder,
                        dexShape(11.dp)
                    )
                    .clickable(onClick = onAddNote)
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    text = if (isFa) "ثبت" else "Add",
                    color = if (noteDraft.isNotBlank()) dexInk() else DexTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (quickNotes.isNotEmpty()) {
            Spacer(modifier = Modifier.height(9.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                quickNotes.take(6).forEach { item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(10.dp))
                            .background(dexSurf(Color(0xFF111117)))
                            .border(dexStroke(), DexBorder, dexShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(dexShape(6.dp))
                                .background(if (item.done) DexTealDot.copy(alpha = 0.22f) else DexCard)
                                .border(
                                    1.dp,
                                    if (item.done) DexTealDot else DexBorder,
                                    dexShape(6.dp)
                                )
                                .clickable { onToggleNoteDone(item.id) }
                        ) {
                            if (item.done) {
                                DexIconCheck(size = 11.dp, tint = DexTealDot)
                            }
                        }

                        Spacer(modifier = Modifier.width(9.dp))

                        Text(
                            text = item.text,
                            color = if (item.done) DexTextMuted else DexTextPrimary,
                            fontSize = 12.sp,
                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                            style = TextStyle(
                                fontFamily = dexFontFamily(isFa),
                                textDirection = TextDirection.Content
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onToggleNoteDone(item.id) }
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        Box(
                            modifier = Modifier
                                .clip(dexShape(7.dp))
                                .background(DexCard)
                                .clickable { onAskPurrsiAboutNote(item.text) }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (isFa) "بررسی" else "Ask AI",
                                color = DexPurpleGlow,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(DexCard)
                                .clickable { onDeleteNote(item.id) }
                        ) {
                            DexIconClose(size = 10.dp, tint = DexTextMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubStatusTile(
    title: String,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
    icon: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(48.dp)
            .clip(dexShape(12.dp))
            .background(if (active) dexSurf(Color(0xFF1B1926)) else DexCard)
            .border(
                1.dp,
                if (active) DexPurple.copy(alpha = 0.45f) else DexBorder,
                dexShape(12.dp)
            )
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp)
    ) {
        icon()
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = DexTextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                color = dexInk(),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
