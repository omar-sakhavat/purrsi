package com.purrsi.feature.settings

import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.purrsi.ui.rememberDexClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.data.GeminiChatModel
import com.purrsi.data.GeminiVoiceOption
import com.purrsi.ui.DexBgBlack
import com.purrsi.ui.LocalDexWindow
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexIconClose
import com.purrsi.ui.DexIconEye
import com.purrsi.ui.DexIconShieldBolt
import com.purrsi.ui.DexIconTrash
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexPurpleGlow
import com.purrsi.ui.DexSurface
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary
import com.purrsi.ui.VazirmatnFontFamily
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.purrsi.live.GeminiRegionCloakEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import com.purrsi.DexNotificationListenerService
import com.purrsi.ui.dexFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PurrsiSettingsSheet(
    apiKey: String,
    noVpnAltKey: String,
    relayUrl: String,
    customProxy: String,
    regionCloak: Boolean,
    webSearchGrounding: Boolean,
    memories: List<String>,
    voiceOption: GeminiVoiceOption,
    chatModel: GeminiChatModel,
    petSizeDp: Int,
    autonomousLife: Boolean,
    smartQuietMode: Boolean,
    phoneControl: Boolean,
    dynamicNotch: Boolean,
    gyroPhysics: Boolean,
    sfxEnabled: Boolean,
    accessory: PurrsiAccessory,
    beatSync: Boolean,
    notifReaderEnabled: Boolean,
    isFa: Boolean,
    onToggleLanguage: () -> Unit,
    onToggleWebSearchGrounding: (Boolean) -> Unit,
    onVaultRestored: () -> Unit,
    onSelectAccessory: (PurrsiAccessory) -> Unit,
    onToggleBeatSync: (Boolean) -> Unit,
    onToggleNotifReader: (Boolean) -> Unit,
    onToggleSmartQuietMode: (Boolean) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onSaveNoVpnAltKey: (String) -> Unit,
    onSaveRelayUrl: (String) -> Unit,
    onSaveCustomProxy: (String) -> Unit,
    onToggleRegionCloak: (Boolean) -> Unit,
    onAddMemory: (String) -> Unit,
    onRemoveMemory: (String) -> Unit,
    onSelectVoice: (GeminiVoiceOption) -> Unit,
    onSelectModel: (GeminiChatModel) -> Unit,
    onChangePetSize: (Int) -> Unit,
    onToggleAutonomous: (Boolean) -> Unit,
    onTogglePhoneControl: (Boolean) -> Unit,
    onToggleDynamicNotch: (Boolean) -> Unit,
    onToggleGyroPhysics: (Boolean) -> Unit,
    onToggleSfx: (Boolean) -> Unit,
    onTriggerPose: (PurrsiPose) -> Unit,
    onOpenThemes: () -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = rememberDexClipboard()
    val scope = rememberCoroutineScope()
    val aiAnchor = remember { BringIntoViewRequester() }
    val appearanceAnchor = remember { BringIntoViewRequester() }
    val memoryAnchor = remember { BringIntoViewRequester() }
    val updatesAnchor = remember { BringIntoViewRequester() }

    var draftKey by remember(apiKey) { mutableStateOf(apiKey) }
    var draftAltKey by remember(noVpnAltKey) { mutableStateOf(noVpnAltKey) }
    var draftRelay by remember(relayUrl) { mutableStateOf(relayUrl) }
    var draftProxy by remember(customProxy) { mutableStateOf(customProxy) }
    var draftMemory by rememberSaveable { mutableStateOf("") }
    var showKeyPlain by rememberSaveable { mutableStateOf(false) }

    var showAdvancedNetwork by rememberSaveable { mutableStateOf(false) }
    var showPosePreview by rememberSaveable { mutableStateOf(false) }

    var isTestingConn by rememberSaveable { mutableStateOf(false) }
    var connTestOk by rememberSaveable { mutableStateOf(false) }
    var connTestMessage by rememberSaveable { mutableStateOf<String?>(null) }

    val dexWin = LocalDexWindow.current
    // Keep option labels readable when Android's accessibility font scale grows.
    val gridCols = when {
        dexWin.fontScale >= 1.5f -> 1
        dexWin.fontScale >= 1.25f -> if (dexWin.isTablet) 2 else 1
        dexWin.isTablet -> 3
        else -> 2
    }
    val pasteTxt = if (isFa) "چسباندن" else "Paste"
    val saveTxt = if (isFa) "ذخیره" else "Save"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.76f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                // v14.5: the sheet no longer spans a whole tablet screen and the padding follows the width.
                .widthIn(max = dexWin.sheetMaxWidth)
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(DexBgBlack)
                .border(dexStroke(), DexBorder, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(horizontal = dexWin.sheetPadding, vertical = 12.dp)
        ) {
            // Fixed sheet header: remains available while the settings content scrolls.

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isFa) "تنظیمات" else "Settings",
                    color = DexTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(dexShape(8.dp))
                        .background(DexSurface)
                        .border(dexStroke(), DexBorder, dexShape(8.dp))
                        .clickable(role = Role.Button, onClick = onToggleLanguage)
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = if (isFa) "English" else "فارسی",
                        color = DexTextPrimary,
                        fontSize = 11.sp,
                        fontFamily = if (isFa) FontFamily.SansSerif else VazirmatnFontFamily,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DexSurface)
                        .clickable(role = Role.Button, onClick = onClose)
                        .semantics { contentDescription = if (isFa) "بستن تنظیمات" else "Close settings" }
                ) {
                    DexIconClose(size = 13.dp, tint = DexTextMuted)
                }
            }

            // v14.3.8: the jump chips were a scrolling row, so the last chip was cut at the screen edge.
            // They now wrap onto a new line when they do not fit (large font / small screen).
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsJumpChip(if (isFa) "هوش مصنوعی" else "AI") { scope.launch { aiAnchor.bringIntoView() } }
                SettingsJumpChip(if (isFa) "ظاهر و دسترسی" else "Look & access") { scope.launch { appearanceAnchor.bringIntoView() } }
                SettingsJumpChip(if (isFa) "حافظه" else "Memory") { scope.launch { memoryAnchor.bringIntoView() } }
                SettingsJumpChip(if (isFa) "نسخه" else "Version") { scope.launch { updatesAnchor.bringIntoView() } }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(DexBorder))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
            Spacer(modifier = Modifier.height(14.dp))

            // ================= 1) هوش مصنوعی و اتصال =================
            SectionLabel(if (isFa) "هوش مصنوعی و اتصال" else "AI & CONNECTION", Modifier.bringIntoViewRequester(aiAnchor))
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(14.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexBorder, dexShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = if (isFa) "کلید API گوگل جمنای" else "Google Gemini API Key",
                    color = DexTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(6.dp))

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(10.dp))
                            .background(DexBgBlack)
                            .border(dexStroke(), DexBorder, dexShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (draftKey.isEmpty()) {
                                Text("AIzaSy...", color = DexTextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            }
                            BasicTextField(
                                value = draftKey,
                                onValueChange = { draftKey = it },
                                singleLine = true,
                                visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                                textStyle = TextStyle(color = DexTextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                                cursorBrush = SolidColor(DexPurpleBright),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable(role = Role.Button) { showKeyPlain = !showKeyPlain }
                                .semantics { contentDescription = if (showKeyPlain) (if (isFa) "پنهان کردن کلید" else "Hide API key") else (if (isFa) "نمایش کلید" else "Show API key") }
                        ) {
                            DexIconEye(size = 15.dp, off = showKeyPlain, tint = DexTextMuted)
                        }
                        SmallActionPill(pasteTxt, DexCard, DexTextMuted) {
                            val pasted = clipboard.getText().orEmpty()
                            if (com.purrsi.data.DexKeyGuard.isForeignText(pasted)) {
                                Toast.makeText(
                                    context,
                                    if (isFa) "متن کلیپ‌بورد کلید API نیست. ابتدا کلید را از Google AI Studio کپی کنید." else "Clipboard doesn't contain an API key.",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else if (pasted.isNotBlank()) {
                                draftKey = com.purrsi.data.DexKeyGuard.sanitize(pasted)
                            }
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        SmallActionPill(saveTxt, DexPurple, Color.White) {
                            onSaveApiKey(draftKey)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Clean Connection Check Button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(dexShape(10.dp))
                        .background(DexCard)
                        .border(dexStroke(), DexBorder, dexShape(10.dp))
                        .clickable(enabled = !isTestingConn) {
                            if (com.purrsi.data.DexKeyGuard.isForeignText(draftKey)) {
                                connTestOk = false
                                connTestMessage = if (isFa) "این متن کلید API نیست؛ کلید جمنای معمولاً با AIza شروع می‌شود." else "That text is not an API key."
                                return@clickable
                            }
                            val keyToTest = com.purrsi.data.DexKeyGuard.sanitize(draftKey)
                            if (keyToTest.isNotBlank()) {
                                PurrsiPreferences.setApiKey(context, keyToTest)
                            }
                            isTestingConn = true
                            connTestMessage = null
                            scope.launch {
                                val res = runCatching {
                                    withContext(Dispatchers.IO) {
                                        GeminiRegionCloakEngine.testLiveRegionCloak(context, keyToTest, isFa)
                                    }
                                }
                                isTestingConn = false
                                res.onSuccess {
                                    connTestOk = it.ok
                                    connTestMessage = it.message
                                }.onFailure { e ->
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    connTestOk = false
                                    connTestMessage = (if (isFa) "خطای بررسی اتصال: " else "Check failed: ") + (e.message ?: e.javaClass.simpleName)
                                }
                            }
                        }
                        .padding(vertical = 9.dp, horizontal = 12.dp)
                ) {
                    if (isTestingConn) {
                        CircularProgressIndicator(
                            color = DexPurpleGlow,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isFa) "در حال بررسی اتصال..." else "Checking connection...",
                            color = DexTextPrimary,
                            fontSize = 12.sp
                        )
                    } else {
                        DexIconShieldBolt(size = 13.dp, tint = DexTealDot)
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = if (isFa) "بررسی وضعیت اتصال" else "Test Connection",
                            color = DexTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (!connTestMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = connTestMessage.orEmpty(),
                        color = if (connTestOk) DexTealDot else Color(0xFFF87171),
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = if (isFa) "مدل پردازشی" else "Model",
                    color = DexTextMuted,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                // v14.3.8: a steady two-column grid instead of a ragged flow — the rows line up now.
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().selectableGroup()
                ) {
                    GeminiChatModel.entries.chunked(gridCols).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { m ->
                                val sel = m == chatModel
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(dexShape(9.dp))
                                        .background(if (sel) DexPurple.copy(alpha = 0.24f) else DexBgBlack)
                                        .border(dexStroke(), if (sel) DexPurpleBright else DexBorder, dexShape(9.dp))
                                        .selectable(selected = sel, role = Role.RadioButton, onClick = { onSelectModel(m) })
                                        .padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = if (isFa) m.titleFa else m.titleEn,
                                        color = if (sel) com.purrsi.ui.dexInk() else DexTextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            repeat(gridCols - pair.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }

                // v14.3.0: how much of today's free Gemini quota is left (estimate from this phone's own requests)
                val quotaLine = remember(chatModel, isFa) { com.purrsi.live.DexQuotaMeter.line(context, isFa) }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = quotaLine,
                    color = DexTextMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                // v14.3.1: free web search with the user's own Tavily key (1,000 searches / month, no card)
                run {
                    var tavDraft by remember { mutableStateOf("") }
                    var tavLine by remember(isFa) { mutableStateOf(com.purrsi.live.DexWebSearch.usageLine(context, isFa)) }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isFa) "کلید جستجوی وب Tavily (رایگان، اختیاری) — برای اخبار، قیمت‌ها و چیزهای تازه" else "Tavily web-search key (free, optional) — for news, prices and fresh facts",
                        color = DexTextMuted,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(dexShape(9.dp))
                                .background(DexBgBlack)
                                .border(dexStroke(), DexBorder, dexShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (tavDraft.isEmpty()) {
                                    Text(if (com.purrsi.live.DexWebSearch.hasKey(context)) "tvly-•••• (saved)" else "tvly-...", color = DexTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                                BasicTextField(
                                    value = tavDraft,
                                    onValueChange = { tavDraft = it },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    textStyle = TextStyle(color = DexTextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                    cursorBrush = SolidColor(DexTealDot),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            SmallActionPill(saveTxt, DexPurple, Color.White) {
                                // an empty box + Save removes the saved key
                                com.purrsi.live.DexWebSearch.setKey(context, tavDraft)
                                tavDraft = ""
                                tavLine = com.purrsi.live.DexWebSearch.usageLine(context, isFa)
                                Toast.makeText(context, if (com.purrsi.live.DexWebSearch.hasKey(context)) (if (isFa) "کلید Tavily ذخیره شد" else "Tavily key saved") else (if (isFa) "کلید Tavily پاک شد" else "Tavily key removed"), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(text = tavLine, color = DexTextMuted, fontSize = 11.sp, lineHeight = 16.sp)
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (isFa) "صدای پرسی" else "Voice",
                    color = DexTextMuted,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                // v14.3.8: 17 voices in a ragged flow became a tidy two-column grid.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    GeminiVoiceOption.entries.chunked(gridCols).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { v ->
                                VoiceChoiceTile(
                                    selected = v == voiceOption,
                                    v = v,
                                    isFa = isFa,
                                    onPick = onSelectVoice,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(gridCols - pair.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                DexVoicePreview.error.value?.let { err ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(text = err, color = Color(0xFFF87171), fontSize = 10.sp)
                }
                Text(
                    text = if (isFa) "▶ = شنیدن نمونه (یک بار ساخته می‌شود و بعد آفلاین می‌ماند)" else "▶ = hear a sample (made once, then kept offline)",
                    color = DexTextMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                SettingSwitchRow(
                    title = if (isFa) "جستجوی زنده وب در پاسخ‌ها" else "Live Google Search Grounding",
                    subtitle = if (isFa) "دریافت اطلاعات به‌روز از گوگل همراه با لینک منابع معتبر"
                    else "Grounds chat answers with live Google Search results and source links",
                    checked = webSearchGrounding,
                    onCheckedChange = onToggleWebSearchGrounding
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Collapsible Advanced Network Controls (keeps main card uncluttered!)
                Text(
                    text = if (showAdvancedNetwork) {
                        if (isFa) "بستن تنظیمات پیشرفته شبکه" else "Hide advanced network settings"
                    } else {
                        if (isFa) "تنظیمات پیشرفته شبکه (پروکسی / کلودفلر)" else "Advanced network settings (Proxy / Relay)"
                    },
                    color = DexPurpleGlow,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(dexShape(6.dp))
                        .clickable { showAdvancedNetwork = !showAdvancedNetwork }
                        .padding(vertical = 4.dp)
                )

                AnimatedVisibility(visible = showAdvancedNetwork) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        SettingSwitchRow(
                            title = if (isFa) "استفاده از رلهٔ شخصی" else "Use Personal Relay",
                            subtitle = if (isFa) "در صورت تنظیم، اول رلهٔ خودت و بعد اتصال مستقیم گوگل؛ بدون پروکسی عمومی"
                            else "Try your configured relay, then Google directly. Never uses public proxies.",
                            checked = regionCloak,
                            onCheckedChange = onToggleRegionCloak
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = if (isFa) "پروکسی شخصی (SOCKS5 یا HTTP)" else "Custom Proxy (SOCKS5 or HTTP)",
                            color = DexTextMuted,
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(dexShape(9.dp))
                                    .background(DexBgBlack)
                                    .border(dexStroke(), DexBorder, dexShape(9.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    if (draftProxy.isEmpty()) {
                                        Text("socks5://127.0.0.1:10808", color = DexTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
                                    BasicTextField(
                                        value = draftProxy,
                                        onValueChange = { draftProxy = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = DexTextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                        cursorBrush = SolidColor(DexTealDot),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                SmallActionPill(saveTxt, DexPurple, Color.White) {
                                    onSaveCustomProxy(draftProxy)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (isFa) "ورکر اختصاصی Cloudflare" else "Personal Cloudflare Worker URL",
                                color = DexTextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            SmallActionPill(
                                label = if (isFa) "کپی اسکریپت ورکر" else "Copy Worker Script",
                                bgColor = DexCard,
                                textColor = DexTextPrimary
                            ) {
                                clipboard.setText(PurrsiPreferences.CLOUDFLARE_WORKER_SCRIPT)
                                Toast.makeText(
                                    context,
                                    if (isFa) "اسکریپت ورکر کپی شد" else "Worker script copied",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        Spacer(modifier = Modifier.height(5.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(dexShape(9.dp))
                                    .background(DexBgBlack)
                                    .border(dexStroke(), DexBorder, dexShape(9.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    if (draftRelay.isEmpty()) {
                                        Text("https://your-worker.workers.dev", color = DexTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
                                    BasicTextField(
                                        value = draftRelay,
                                        onValueChange = { draftRelay = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = DexTextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                        cursorBrush = SolidColor(DexTealDot),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                SmallActionPill(saveTxt, DexPurple, Color.White) {
                                    onSaveRelayUrl(draftRelay)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = if (isFa) "کلید جایگزین (Groq یا OpenRouter)" else "Fallback Key (Groq or OpenRouter)",
                            color = DexTextMuted,
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(dexShape(9.dp))
                                    .background(DexBgBlack)
                                    .border(dexStroke(), DexBorder, dexShape(9.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    if (draftAltKey.isEmpty()) {
                                        Text("gsk_... / sk-or-...", color = DexTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
                                    BasicTextField(
                                        value = draftAltKey,
                                        onValueChange = { draftAltKey = it },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        textStyle = TextStyle(color = DexTextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                        cursorBrush = SolidColor(DexTealDot),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                SmallActionPill(saveTxt, DexPurple, Color.White) {
                                    onSaveNoVpnAltKey(draftAltKey)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // ================= 2) ظاهر و رفتار پرسی =================
            SectionLabel(if (isFa) "ظاهر و رفتار پرسی" else "APPEARANCE & BEHAVIOR", Modifier.bringIntoViewRequester(appearanceAnchor))
            Spacer(modifier = Modifier.height(8.dp))

            // v13.7: theme gallery entry
            run {
                val curSkin = com.purrsi.ui.skin.DexSkinState.skin
                val curIsland = com.purrsi.ui.skin.DexSkinState.islandSkin
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(dexShape(14.dp))
                        .background(DexCard)
                        .border(dexStroke(), DexPurpleBright.copy(alpha = 0.55f), dexShape(14.dp))
                        .clickable(onClick = onOpenThemes)
                        .padding(10.dp)
                ) {
                    com.purrsi.ui.skin.SkinMiniPreview(curSkin, Modifier.size(width = 54.dp, height = 72.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isFa) "تم‌ها و جزیرهٔ پویا" else "Themes & Dynamic Island",
                            color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isFa) "تم فعلی: ${curSkin.labelFa} · جزیره: ${curIsland.labelFa}"
                            else "Theme: ${curSkin.labelEn} · Island: ${curIsland.labelEn}",
                            color = DexTextMuted, fontSize = 11.sp
                        )
                    }
                    Text(if (isFa) "‹" else "›", color = DexPurpleGlow, fontSize = 20.sp)
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(14.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexBorder, dexShape(14.dp))
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (isFa) "اندازه روی صفحه" else "On-screen size",
                        color = DexTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (isFa) DexBidi.ltr("${petSizeDp}dp") else "${petSizeDp}dp",
                        color = DexPurpleGlow,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Slider(
                    value = petSizeDp.toFloat(),
                    onValueChange = { onChangePetSize(it.toInt()) },
                    valueRange = 76f..168f,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = DexPurpleBright,
                        activeTrackColor = DexPurple,
                        inactiveTrackColor = DexCard
                    )
                )
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                    Text(if (isFa) "کوچک" else "Small", color = DexTextMuted, fontSize = 10.sp)
                    Spacer(Modifier.weight(1f))
                    Text(if (isFa) "بزرگ" else "Large", color = DexTextMuted, fontSize = 10.sp)
                }

                Text(
                    text = if (isFa) "کمد لباس پرسی" else "Purrsi's wardrobe",
                    color = DexTextMuted,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                DexWardrobe(isFa = isFa, current = accessory, onSelect = onSelectAccessory)

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (showPosePreview) {
                        if (isFa) "بستن پیش‌نمایش حرکت‌ها" else "Hide pose preview"
                    } else {
                        if (isFa) "پیش‌نمایش حرکت‌ها و واکنش‌ها" else "Preview animations & poses"
                    },
                    color = DexPurpleGlow,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(dexShape(6.dp))
                        .clickable { showPosePreview = !showPosePreview }
                        .padding(vertical = 4.dp)
                )

                AnimatedVisibility(visible = showPosePreview) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .horizontalScroll(rememberScrollState())
                    ) {
                        PurrsiPose.entries.forEach { p ->
                            Box(
                                modifier = Modifier
                                    .clip(dexShape(8.dp))
                                    .background(DexBgBlack)
                                    .border(dexStroke(), DexBorder, dexShape(8.dp))
                                    .clickable { onTriggerPose(p) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = p.localized(isFa),
                                    color = DexTextPrimary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SettingSwitchRow(
                title = if (isFa) "رفتار زنده و خودکار" else "Autonomous Life",
                subtitle = if (isFa) "قدم‌زدن، استراحت، مطالعه و واکنش طبیعی روی صفحه"
                else "Natural walking, resting, reading, and subtle idle habits",
                checked = autonomousLife,
                onCheckedChange = onToggleAutonomous
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = if (isFa) "حالت آرام هوشمند" else "Smart Quiet Mode",
                subtitle = if (isFa) "رفتار آرام‌تر هنگام بی‌صدا بودن گوشی، تایمر تمرکز و ساعات پایانی شب"
                else "Keeps Purrsi calm when phone is muted, in Focus mode, or late at night",
                checked = smartQuietMode,
                onCheckedChange = onToggleSmartQuietMode
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = if (isFa) "کپسول بالای صفحه" else "Top Capsule Bar",
                subtitle = if (isFa) "دسترسی سریع بالای نمایشگر بدون پوشاندن ساعت و باتری"
                else "Compact top bar positioned cleanly below status bar icons",
                checked = dynamicNotch,
                onCheckedChange = onToggleDynamicNotch
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = if (isFa) "واکنش به چرخش و تکان گوشی" else "Motion & Tilt Physics",
                subtitle = if (isFa) "عمق سه‌بعدی با چرخش دست، سر خوردن در شیب تند و واکنش به تکان شدید"
                else "Subtle 3D tilt perspective, steep-angle sliding, and shake reactions",
                checked = gyroPhysics,
                onCheckedChange = onToggleGyroPhysics
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = if (isFa) "افکت‌های صوتی" else "Sound Effects",
                subtitle = if (isFa) "صداهای کوتاه هنگام تعامل، فرود و واکنش‌ها"
                else "Subtle sound cues on touch and motion",
                checked = sfxEnabled,
                onCheckedChange = onToggleSfx
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = if (isFa) "کنترل ابزارهای گوشی" else "Device Actions",
                subtitle = if (isFa) "اجرای فرمان‌های باز کردن برنامه، چراغ‌قوه، پخش موزیک و تایمر"
                else "Allow Purrsi to toggle flashlight, media playback, timers, and apps",
                checked = phoneControl,
                onCheckedChange = onTogglePhoneControl
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = if (isFa) "هماهنگی با ریتم موزیک" else "Beat-Sync Visuals",
                subtitle = if (isFa) "حرکت موزون هنگام پخش موسیقی"
                else "Subtle rhythm ring when music mode is enabled",
                checked = beatSync,
                onCheckedChange = onToggleBeatSync
            )

            Spacer(modifier = Modifier.height(8.dp))

            val hasNotifPerm = remember(notifReaderEnabled) {
                DexNotificationListenerService.isNotificationAccessGranted(context)
            }
            SettingSwitchRow(
                title = if (isFa) "اطلاع از پیام‌های دریافتی" else "Notification Awareness",
                subtitle = if (isFa) "واکنش به پیام‌های جدید و امکان خلاصه‌سازی آن‌ها"
                else "Lets Purrsi notice incoming messages locally on device",
                checked = notifReaderEnabled,
                onCheckedChange = onToggleNotifReader
            )
            if (notifReaderEnabled && !hasNotifPerm) {
                Spacer(modifier = Modifier.height(6.dp))
                SmallActionPill(
                    label = if (isFa) "اعطای مجوز دسترسی به اعلان‌ها" else "Grant Notification Access",
                    bgColor = DexPurple,
                    textColor = Color.White,
                    onClick = { DexNotificationListenerService.openNotificationAccessSettings(context) }
                )
            }

            val pmForOpt = remember { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
            var batteryOptIgnored by remember {
                mutableStateOf(pmForOpt?.isIgnoringBatteryOptimizations(context.packageName) ?: true)
            }
            if (!batteryOptIgnored) {
                Spacer(modifier = Modifier.height(8.dp))
                SmallActionPill(
                    label = if (isFa) "بهینه‌سازی فعالیت پس‌زمینه در اندروید" else "Allow Unrestricted Background Activity",
                    bgColor = DexCard,
                    textColor = DexTextPrimary,
                    onClick = {
                        runCatching {
                            val intent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                            batteryOptIgnored = true
                        }
                    }
                )
            }

            // v14.1: phone access (voice control, lock screen, settings, calls / SMS / calendar / location)
            Spacer(modifier = Modifier.height(16.dp))
            DexPhoneAccessCard(isFa = isFa)

            Spacer(modifier = Modifier.height(20.dp))

            // ================= 2.5) تمرکز واقعی (v1.8.0) =================
            SectionLabel(if (isFa) "تمرکز واقعی" else "REAL FOCUS")
            Spacer(modifier = Modifier.height(6.dp))
            DexFocusSettingsCard(isFa = isFa)

            Spacer(modifier = Modifier.height(20.dp))

            // ================= 3) حافظه شخصی =================
            SectionLabel(if (isFa) "حافظه شخصی" else "PERSONAL MEMORY", Modifier.bringIntoViewRequester(memoryAnchor))
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(14.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexBorder, dexShape(14.dp))
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(dexShape(9.dp))
                            .background(DexBgBlack)
                            .border(dexStroke(), DexBorder, dexShape(9.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        if (draftMemory.isEmpty()) {
                            Text(
                                text = if (isFa) "نکته‌ای که پرسی باید به خاطر بسپارد..." else "Add a note for Purrsi to remember...",
                                color = DexTextMuted,
                                fontSize = 11.sp
                            )
                        }
                        BasicTextField(
                            value = draftMemory,
                            onValueChange = { draftMemory = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = DexTextPrimary,
                                fontSize = 12.sp,
                                fontFamily = dexFontFamily(isFa),
                                textDirection = TextDirection.Content
                            ),
                            cursorBrush = SolidColor(DexPurpleBright),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    SmallActionPill(
                        label = if (isFa) "افزودن" else "Add",
                        bgColor = DexPurple,
                        textColor = Color.White
                    ) {
                        if (draftMemory.isNotBlank()) {
                            onAddMemory(draftMemory.trim())
                            draftMemory = ""
                        }
                    }
                }

                if (memories.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    memories.forEach { fact ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(dexShape(8.dp))
                                .background(DexBgBlack)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = fact,
                                color = DexTextPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onRemoveMemory(fact) }
                                    .padding(4.dp)
                            ) {
                                DexIconTrash(size = 12.dp, tint = DexTextMuted)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Vault Backup & Restore (.purrvault; old .dexvault files still import)
                var vaultStatusMsg by remember { mutableStateOf<String?>(null) }
                val exportVaultLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json")
                ) { uri ->
                    if (uri != null) {
                        val ok = runCatching {
                            val json = PurrsiPreferences.exportVaultJson(context)
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(json.toByteArray(Charsets.UTF_8))
                            }
                            true
                        }.getOrDefault(false)
                        vaultStatusMsg = if (ok) {
                            if (isFa) "فایل پشتیبان ذخیره شد (بدون کلیدهای محرمانه)." else "Vault backup saved (secrets excluded)."
                        } else {
                            if (isFa) "ذخیره فایل پشتیبان انجام نشد." else "Could not write backup file."
                        }
                    }
                }
                val importVaultLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        val importedOk = runCatching {
                            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                            PurrsiPreferences.importVaultJson(context, raw)
                        }.getOrDefault(false)
                        if (importedOk) {
                            onVaultRestored()
                            vaultStatusMsg = if (isFa) {
                                "داده‌ها با موفقیت از فایل پشتیبان بازیابی شدند."
                            } else {
                                "Vault data restored successfully."
                            }
                        } else {
                            vaultStatusMsg = if (isFa) "فایل پشتیبان معتبر نبود." else "Invalid vault backup file."
                        }
                    }
                }

                Text(
                    text = if (isFa) "پشتیبان‌گیری از حافظه، یادداشت‌ها و روتین‌ها" else "Vault Backup & Restore (Memories, Notes & Routines)",
                    color = DexTextMuted,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(7.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmallActionPill(
                        label = if (isFa) "ذخیره فایل پشتیبان" else "Export .purrvault",
                        bgColor = DexCard,
                        textColor = DexTextPrimary
                    ) {
                        exportVaultLauncher.launch("purrsi-backup.purrvault")
                    }
                    SmallActionPill(
                        label = if (isFa) "بازیابی از فایل" else "Import backup",
                        bgColor = DexCard,
                        textColor = DexTextPrimary
                    ) {
                        importVaultLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                    }
                    SmallActionPill(
                        label = if (isFa) "کپی پشتیبان" else "Copy Vault",
                        bgColor = DexBgBlack,
                        textColor = DexPurpleGlow
                    ) {
                        val copied = runCatching {
                            clipboard.setText(PurrsiPreferences.exportVaultJson(context))
                            true
                        }.getOrDefault(false)
                        vaultStatusMsg = if (copied) {
                            if (isFa) "متن پشتیبان در کلیپ‌بورد کپی شد." else "Vault JSON copied to clipboard."
                        } else {
                            if (isFa) "ساخت نسخه پشتیبان ممکن نشد؛ حافظه رمزگذاری‌شده قابل خواندن نیست." else "Could not export: encrypted memory is unavailable."
                        }
                    }
                    SmallActionPill(
                        label = if (isFa) "بازیابی از کلیپ‌بورد" else "Restore Clipboard",
                        bgColor = DexBgBlack,
                        textColor = DexTealDot
                    ) {
                        val raw = clipboard.getText().orEmpty()
                        val importedOk = PurrsiPreferences.importVaultJson(context, raw)
                        if (importedOk) {
                            onVaultRestored()
                            vaultStatusMsg = if (isFa) {
                                "داده‌ها با موفقیت بازیابی شدند."
                            } else {
                                "Vault data restored."
                            }
                        } else {
                            vaultStatusMsg = if (isFa) "کلیپ‌بورد شامل پشتیبان معتبر نیست." else "No valid vault JSON in clipboard."
                        }
                    }
                }
                if (!vaultStatusMsg.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = vaultStatusMsg!!,
                        color = DexTealDot,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // ================= 4) نسخه، به‌روزرسانی و گزارش مشکل (Purrsi 1.1: own update server, no GitHub) =================
            SectionLabel(if (isFa) "نسخه و به‌روزرسانی" else "VERSION & UPDATES", Modifier.bringIntoViewRequester(updatesAnchor))
            Spacer(modifier = Modifier.height(8.dp))
            DexUpdateCard(isFa = isFa)
            Spacer(modifier = Modifier.height(10.dp))
            DexProblemReportCard(isFa = isFa)
            // test builds only (src/qa); official builds compile an empty stand-in
            com.purrsi.diag.DexTestBuild.SettingsCard(isFa = isFa)

            Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }
}

@Composable
internal fun SmallActionPill(
    label: String,
    bgColor: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(dexShape(8.dp))
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SettingsJumpChip(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Text(label, color = DexTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One voice: tap the name to pick it, tap ▶ to hear a sample (made once, then kept offline). */
@Composable
private fun VoiceChoiceTile(
    selected: Boolean,
    v: GeminiVoiceOption,
    isFa: Boolean,
    onPick: (GeminiVoiceOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isLoading = DexVoicePreview.loading.value == v.voiceName
    val isPlaying = DexVoicePreview.playing.value == v.voiceName
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(dexShape(9.dp))
            .background(if (selected) DexPurple.copy(alpha = 0.24f) else DexBgBlack)
            .border(dexStroke(), if (selected) DexPurpleBright else DexBorder, dexShape(9.dp))
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clickable {
                    if (isPlaying || isLoading) DexVoicePreview.stop()
                    else DexVoicePreview.play(context, v.voiceName, isFa)
                }
                .padding(start = 9.dp, end = 4.dp, top = 7.dp, bottom = 7.dp)
        ) {
            Text(
                text = when { isLoading -> "…"; isPlaying -> "■"; else -> "▶" },
                color = if (isPlaying || isLoading) DexTealDot else DexPurpleGlow,
                fontSize = 11.sp
            )
        }
        Text(
            text = if (isFa) v.titleFa else v.titleEn,
            color = if (selected) com.purrsi.ui.dexInk() else DexTextMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable { onPick(v); DexVoicePreview.play(context, v.voiceName, isFa) }
                .padding(start = 3.dp, end = 9.dp, top = 10.dp, bottom = 10.dp)
        )
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    val hasPersian = text.any { it.code in 0x0600..0x06FF }
    Text(
        text = text,
        color = DexTextMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = if (hasPersian) 0.sp else 0.4.sp,
        modifier = modifier
    )
}

@Composable
internal fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    expandable: Boolean = false
) {
    var detailsExpanded by rememberSaveable(title) { mutableStateOf(false) }
    val isFa = title.any { it.code in 0x0600..0x06FF }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(12.dp))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(12.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 13.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = subtitle,
                    color = DexTextMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    maxLines = if (expandable && !detailsExpanded) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.clearAndSetSemantics { },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = DexPurple,
                    uncheckedThumbColor = DexTextMuted,
                    uncheckedTrackColor = DexCard
                )
            )
        }
        if (expandable) {
            Text(
                text = if (detailsExpanded) {
                    if (isFa) "نمایش کمتر" else "Show less"
                } else {
                    if (isFa) "نمونه‌ها و جزئیات بیشتر" else "Examples & details"
                },
                color = DexPurpleGlow,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.End)
                    .clickable(role = Role.Button) { detailsExpanded = !detailsExpanded }
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)
            )
        }
    }
}
