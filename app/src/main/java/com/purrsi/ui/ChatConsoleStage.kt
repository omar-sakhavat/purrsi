package com.purrsi.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.DexChatDraft
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.diag.DexDiagLog
import com.purrsi.encodeUriToJpegBase64
import com.purrsi.feature.chat.DexSuggest
import com.purrsi.feature.notifs.DexNotifDigest
import com.purrsi.live.ChatMessage
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.LiveState
import com.purrsi.ui.skin.DexRetroSprite
import com.purrsi.ui.skin.DexSkinState
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import com.purrsi.ui.skin.skinBubble
import com.purrsi.ui.skin.skinBubbleText
import kotlinx.coroutines.launch

@Composable
internal fun PurrsiChatConsoleStage(
    chatClient: GeminiChatClient,
    apiKey: String,
    activePose: PurrsiPose,
    accessory: PurrsiAccessory,
    beatSyncActive: Boolean,
    isFa: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    // v14.3.6: text another app handed to Purrsi waits in the box (never auto-sent)
    val draft = DexChatDraft.value
    LaunchedEffect(draft) { if (!draft.isNullOrBlank()) { input = draft; DexChatDraft.value = null } }
    var attachedImageB64 by remember { mutableStateOf<String?>(null) }
    var isEncodingImg by remember { mutableStateOf(false) }

    val messages = chatClient.messages
    val isLoading = chatClient.isLoading.value
    val activeRoute = chatClient.activeRouteLabel.value
    val listState = rememberLazyListState()

    val pickerCtx = androidx.compose.ui.platform.LocalContext.current
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            isEncodingImg = true
            scope.launch {
                val b64 = encodeUriToJpegBase64(context, uri)
                isEncodingImg = false
                if (b64 != null) {
                    attachedImageB64 = b64
                }
            }
        }
    }

    LaunchedEffect(messages.size, isLoading) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }
    // v14.3.4: keep the streaming reply in view as it grows
    val streamLen = chatClient.streamingText.value?.length ?: 0
    LaunchedEffect(streamLen / 120) {
        if (streamLen > 0 && isLoading) listState.scrollToItem(messages.size, 100_000)
    }

    // v14.3.5: suggestions that fit the moment (who just wrote, who is waiting, morning brief, evening plan…)
    val suggestCtx = androidx.compose.ui.platform.LocalContext.current
    val digestVer by com.purrsi.feature.notifs.DexNotifDigest.version.collectAsState()
    val starterChips = remember(isFa, digestVer, messages.isEmpty()) {
        com.purrsi.feature.chat.DexSuggest.forNow(suggestCtx, isFa)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 10.dp)
    ) {
        if (messages.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Text(
                    text = activeRoute,
                    color = DexTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(dexShape(8.dp))
                        .background(DexSurface)
                        .border(dexStroke(), DexBorder, dexShape(8.dp))
                        .clickable { chatClient.clearHistory() }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    DexIconTrash(size = 11.dp, tint = DexTextMuted)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isFa) "پاک کردن" else "Clear",
                        color = DexTextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (messages.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val chatSkin = com.purrsi.ui.skin.DexSkinState.skin
                if (chatSkin == com.purrsi.ui.skin.DexSkin.NOTHING || chatSkin == com.purrsi.ui.skin.DexSkin.ARCADE) {
                    com.purrsi.ui.skin.DexRetroSprite(
                        if (chatSkin == com.purrsi.ui.skin.DexSkin.NOTHING) com.purrsi.ui.skin.RetroStyle.DOTS else com.purrsi.ui.skin.RetroStyle.PIXELS,
                        if (isLoading) PurrsiPose.LAPTOP else activePose, LiveState.IDLE, 108.dp
                    )
                } else RealPurrsiSprite(
                    freezeWhenCalm = true,
                    pose = if (isLoading) PurrsiPose.LAPTOP else activePose,
                    liveState = LiveState.IDLE,
                    amplitude = 0f,
                    isLoadingChat = isLoading,
                    sizeDp = 108.dp,
                    accessory = accessory,
                    beatSyncActive = beatSyncActive
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (isFa) "چطور کمکت کنم؟" else "How can I help?",
                    color = DexTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isFa) "سؤال بپرسید، فرمان سیستمی بدهید یا تصویر ارسال کنید."
                    else "Ask a question, run a phone command, or attach an image.",
                    color = DexTextMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                Spacer(modifier = Modifier.height(18.dp))
                // v14.3.6: chips wrap onto a second line and stay centred (the 4th chip used to be cut at the screen edge)
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    starterChips.forEach { (label, prompt) ->
                        Box(
                            modifier = Modifier
                                .clip(dexShape(10.dp))
                                .background(DexSurface)
                                .border(dexStroke(), DexBorder, dexShape(10.dp))
                                .clickable { chatClient.sendMessage(prompt, apiKey) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = label,
                                color = DexTextPrimary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                items(messages, key = { it.id }, contentType = { "ChatMessage" }) { msg ->
                    ChatBubbleItem(msg = msg, isFa = isFa)
                }
                val streamingNow = chatClient.streamingText.value
                if (isLoading && !streamingNow.isNullOrBlank()) {
                    // v14.3.4: the reply appears word by word while it streams in
                    item(key = "purr_streaming", contentType = "ChatMessage") {
                        ChatBubbleItem(msg = remember(streamingNow) { ChatMessage(id = "purr_streaming", isUser = false, text = streamingNow) }, isFa = isFa)
                    }
                } else if (isLoading) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            RealPurrsiSprite(
                                freezeWhenCalm = true,
                                pose = PurrsiPose.LAPTOP,
                                liveState = LiveState.THINKING,
                                amplitude = 0f,
                                isLoadingChat = true,
                                sizeDp = 38.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = DexStrings.cookingReply(isFa),
                                color = DexTextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        if (attachedImageB64 != null || isEncodingImg) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(dexShape(10.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexPurple.copy(alpha = 0.65f), dexShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = if (isEncodingImg) {
                        if (isFa) "در حال آماده‌سازی تصویر..." else "Preparing image..."
                    } else {
                        if (isFa) "تصویر پیوست شد" else "Image attached"
                    },
                    color = DexTextPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                if (!isEncodingImg) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DexCard)
                            .clickable { attachedImageB64 = null }
                            .padding(4.dp)
                    ) {
                        DexIconClose(size = 11.dp, tint = DexTextMuted)
                    }
                }
            }
        }

        val canSend = (input.isNotBlank() || attachedImageB64 != null) && !isLoading && !isEncodingImg
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(14.dp))
                .background(DexSurface)
                .border(dexStroke(), DexBorder, dexShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(48.dp)
                    .clip(dexShape(9.dp))
                    .background(if (attachedImageB64 != null) DexPurple.copy(alpha = 0.30f) else DexCard)
                    .border(
                        1.dp,
                        if (attachedImageB64 != null) DexPurpleGlow else DexBorder,
                        dexShape(9.dp)
                    )
                    .clickable(role = Role.Button) {
                        // v14.3.5: phones with the Files / Documents app disabled have no GET_CONTENT handler (crash found on ATD)
                        runCatching { imagePickerLauncher.launch("image/*") }.onFailure {
                            com.purrsi.diag.DexDiagLog.record("CHAT", "image picker missing: ${it.javaClass.simpleName}")
                            android.widget.Toast.makeText(
                                pickerCtx,
                                if (isFa) "برنامه‌ای برای انتخاب عکس پیدا نشد (Files / Gallery)." else "No app found to pick a photo (Files / Gallery).",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    .padding(horizontal = 10.dp)
                    .semantics { contentDescription = if (isFa) "افزودن تصویر" else "Attach image" }
            ) {
                Text(
                    text = if (isFa) "+ تصویر" else "+ Image",
                    color = if (attachedImageB64 != null) Color.White else DexTextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (input.isEmpty()) {
                    Text(
                        text = if (isFa) "پیام خود را بنویسید..." else "Write a message...",
                        color = DexTextMuted,
                        fontSize = 13.sp
                    )
                }
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    textStyle = TextStyle(
                        color = DexTextPrimary,
                        fontSize = 13.sp,
                        fontFamily = dexFontFamily(isFa),
                        textDirection = TextDirection.Content
                    ),
                    cursorBrush = SolidColor(DexPurpleBright),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (canSend) {
                                val q = input.trim()
                                val img = attachedImageB64
                                input = ""
                                attachedImageB64 = null
                                chatClient.sendMessage(q, apiKey, img)
                            }
                        }
                    ),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(48.dp)
                    .clip(dexShape(9.dp))
                    .background(if (canSend) DexPurple else DexCard)
                    .clickable(enabled = canSend, role = Role.Button) {
                        val q = input.trim()
                        val img = attachedImageB64
                        input = ""
                        attachedImageB64 = null
                        chatClient.sendMessage(q, apiKey, img)
                    }
                    .padding(horizontal = 12.dp)
                    .semantics { contentDescription = if (isFa) "ارسال پیام" else "Send message" }
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = DexPurpleGlow,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DexIconSend(size = 12.dp, tint = Color.White)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isFa) "ارسال" else "Send",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatBubbleItem(msg: ChatMessage, isFa: Boolean) {
    val context = LocalContext.current
    val clipboard = rememberDexClipboard()

    Row(
        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (!msg.isUser) {
            when (com.purrsi.ui.skin.DexSkinState.skin) {
                com.purrsi.ui.skin.DexSkin.NOTHING -> com.purrsi.ui.skin.DexRetroSprite(
                    com.purrsi.ui.skin.RetroStyle.DOTS, PurrsiPose.IDLE, LiveState.IDLE, 34.dp
                )
                com.purrsi.ui.skin.DexSkin.ARCADE -> com.purrsi.ui.skin.DexRetroSprite(
                    com.purrsi.ui.skin.RetroStyle.PIXELS, PurrsiPose.IDLE, LiveState.IDLE, 34.dp
                )
                else -> RealPurrsiSprite(
                    freezeWhenCalm = true,
                    pose = PurrsiPose.IDLE,
                    liveState = LiveState.IDLE,
                    amplitude = 0f,
                    isLoadingChat = false,
                    sizeDp = 34.dp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(
                max = com.purrsi.ui.LocalDexWindow.current.bubbleMaxWidth(0.80f, 460.dp)
            )
        ) {
            if (msg.hasImageAttachment) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .clip(dexShape(6.dp))
                        .background(DexCard)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isFa) "تصویر پیوست‌شده" else "Attached image",
                        color = DexTealDot,
                        fontSize = 10.sp
                    )
                }
            }

            if (!msg.actionBadge.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .clip(dexShape(6.dp))
                        .background(DexPurple.copy(alpha = 0.18f))
                        .border(dexStroke(), DexPurple.copy(alpha = 0.65f), dexShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    DexIconSparkle(size = 10.dp, tint = DexPurpleGlow)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = msg.actionBadge,
                        color = DexPurpleGlow,
                        fontSize = 11.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .skinBubble(msg.isUser, msg.isError)
                    .padding(horizontal = 13.dp, vertical = 9.dp)
            ) {
                Text(
                    text = msg.text,
                    color = com.purrsi.ui.skin.skinBubbleText(msg.isUser),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    style = TextStyle(
                        fontFamily = dexFontFamily(isFa),
                        textDirection = TextDirection.Content
                    )
                )
            }

            if (!msg.isUser && !msg.isError && msg.text.isNotBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(dexShape(6.dp))
                            .clickable {
                                clipboard.setText(msg.text)
                                Toast.makeText(
                                    context,
                                    if (isFa) "پاسخ کپی شد" else "Copied",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        DexIconCopy(size = 10.dp, tint = DexTextMuted)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isFa) "کپی" else "Copy",
                            color = DexTextMuted,
                            fontSize = 10.sp
                        )
                    }

                    msg.sources.forEach { src ->
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(dexShape(7.dp))
                                    .background(DexCard)
                                    .border(dexStroke(), DexBorder, dexShape(7.dp))
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(src.url)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                            )
                                        }
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                DexIconGlobe(size = 10.dp, tint = DexTealDot)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = src.domain.ifBlank { src.title }.take(24),
                                    color = DexTextPrimary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
