package com.purrsi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.clipboard.DexShotLibrary
import com.purrsi.ui.skin.dexStroke

/**
 * v1.8.0 — «ببین و بپرس» + the screenshot library, in one surface.
 *
 * The loop, and why each step exists:
 *  1. three plain-language questions that cover most real use ("what does this page say", "translate
 *     it", "summarise it") — typing a question on a phone is the usual reason people stop using an
 *     AI-overlay feature at all;
 *  2. the answer, kept on screen with a copy action;
 *  3. the same screen is the *library*: anything previously captured is searchable, and the search is
 *     Persian-aware (see [DexShotLibrary.normalize]), which is the part no other app does.
 *
 * Everything here runs against [DexScreenSee] which already handles consent, the accessibility fast
 * path and the offline fallback, so this file adds no new permission of its own.
 */
@Composable
fun DexSeeAskSheet(
    isFa: Boolean,
    onAsk: (String) -> Unit,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val haptics = rememberDexHaptics(com.purrsi.data.PurrsiPreferences.isHapticsEnabled(ctx))
    val state by com.purrsi.feature.vision.DexScreenSee.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    val results = remember(query, tick) {
        if (query.isBlank()) DexShotLibrary.all(ctx).take(12) else DexShotLibrary.search(ctx, query, limit = 12)
    }
    var lastAnswer by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }

    val answer = lastAnswer ?: state.answer
    val busy = state.phase.name in setOf("ASKING", "CAPTURING", "THINKING")

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            if (isFa) "ببین و بپرس" else "See & ask",
            color = dexInk(), fontSize = 17.sp, fontWeight = FontWeight.Black
        )
        Text(
            if (isFa) "یک عکس از صفحه گرفته می‌شود، بعد پرسشت را می‌پرسم. هیچ‌چیز خودکار خوانده نمی‌شود."
            else "One screenshot, then your question. Nothing is read automatically.",
            color = dexInk().copy(alpha = 0.62f), fontSize = 11.sp
        )

        // ── the three questions ───────────────────────────────────────────────────────────────
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            SeeChip(if (isFa) "این صفحه چی می‌گه؟" else "What does this say?", Modifier.weight(1f)) {
                onAsk(if (isFa) "این صفحه چی می‌گه؟ کوتاه و روشن بگو." else "What does this screen say? Be brief.")
                haptics.play(HapticKind.TICK)
            }
            SeeChip(if (isFa) "ترجمه کن" else "Translate", Modifier.weight(1f)) {
                onAsk(if (isFa) "این متن را به فارسی روان ترجمه کن." else "Translate this text.")
                haptics.play(HapticKind.TICK)
            }
            SeeChip(if (isFa) "خلاصه کن" else "Summarise", Modifier.weight(1f)) {
                onAsk(if (isFa) "این صفحه را در سه خط خلاصه کن." else "Summarise this screen in three lines.")
                haptics.play(HapticKind.TICK)
            }
        }

        // ── the answer ────────────────────────────────────────────────────────────────────────
        if (busy) {
            Text(
                if (isFa) "دارم نگاه می‌کنم…" else "Looking…",
                color = DexPurpleBright, fontSize = 12.sp, fontWeight = FontWeight.Bold
            )
        }
        answer?.let { text ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(dexInk().copy(alpha = 0.05f))
                    .border(dexStroke(), dexInk().copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                    .padding(12.dp)
            ) {
                Text(text, color = dexInk(), fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(8.dp))
                Row {
                    SmallPill(if (copied) (if (isFa) "کپی شد" else "Copied") else (if (isFa) "کپی" else "Copy")) {
                        runCatching {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Purrsi", text))
                        }
                        copied = true
                        haptics.play(HapticKind.CONFIRM)
                    }
                    if (isFa) Unit
                    Spacer(Modifier.width(8.dp))
                    SmallPill(if (isFa) "بستن" else "Close") { onClose() }
                }
            }
        }

        // ── the library ──────────────────────────────────────────────────────────────────────
        Spacer(Modifier.height(4.dp))
        Text(
            if (isFa) "کتابخانهٔ اسکرین‌شات‌ها" else "Screenshot library",
            color = dexInk(), fontSize = 13.sp, fontWeight = FontWeight.Bold
        )
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(dexInk().copy(alpha = 0.05f))
                .border(dexStroke(), dexInk().copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (query.isEmpty()) {
                Text(
                    if (isFa) "جست‌وجو در آن‌چه دیدی…" else "Search what you saw…",
                    color = dexInk().copy(alpha = 0.40f), fontSize = 12.sp
                )
            }
            androidx.compose.foundation.text.BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = dexInk(), fontSize = 12.sp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (results.isEmpty()) {
            Text(
                if (isFa) "هنوز چیزی ذخیره نشده. با «ببین و بپرس» شروع کن." else "Nothing saved yet. Start with See & ask.",
                color = dexInk().copy(alpha = 0.5f), fontSize = 11.sp
            )
        }
        results.forEach { shot ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(dexInk().copy(alpha = 0.04f))
                    .clickable {
                        query = shot.text.take(60)
                        haptics.play(HapticKind.TICK)
                    }
                    .padding(10.dp)
            ) {
                Text(
                    DexShotLibrary.snippet(shot, query),
                    color = dexInk(), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    java.text.SimpleDateFormat("d MMM · HH:mm", java.util.Locale.getDefault()).format(java.util.Date(shot.at)),
                    color = dexInk().copy(alpha = 0.45f), fontSize = 9.sp
                )
            }
        }
        SmallPill(if (isFa) "بستن" else "Close") { onClose() }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun SeeChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DexPurple.copy(alpha = 0.16f))
            .border(dexStroke(), DexPurpleBright.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 6.dp)
    ) {
        Text(label, color = dexInk(), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2)
    }
}

@Composable
private fun SmallPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = dexInk(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
