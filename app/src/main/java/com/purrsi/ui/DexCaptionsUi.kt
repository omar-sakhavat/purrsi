package com.purrsi.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.translate.CaptionSource
import com.purrsi.feature.translate.CaptionState
import com.purrsi.feature.translate.DexCaptions
import com.purrsi.feature.translate.DexTranslate
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.launch

private val CapTeal = Color(0xFF2DD4BF)
private val CapMuted = Color(0xFFA1A1AA)

/**
 * v13.13 — floating two-line caption bubble shown under the island: original speech (small, muted) and the
 * translation (big, white). Fixed colours: it floats over any app, so it must not follow the app skin.
 */
@Composable
fun DexCaptionBubble(state: CaptionState, isFa: Boolean, modifier: Modifier = Modifier) {
    val font = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val pulse = rememberInfiniteTransition(label = "capPulse")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "capA")
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xE60A0A0F))
            .border(1.dp, CapTeal.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(CapTeal).padding(horizontal = 5.dp, vertical = 1.dp)
            ) { Text("CC", color = Color(0xFF04201C), fontSize = 9.sp, fontWeight = FontWeight.Black) }
            Spacer(Modifier.width(7.dp))
            Text(
                text = if (state.source == CaptionSource.MEDIA) (if (isFa) "🔊 صدای گوشی" else "🔊 Phone audio")
                else (if (isFa) "🎙 میکروفون" else "🎙 Microphone"),
                color = CapMuted, fontSize = 10.sp, style = font
            )
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .alpha(if (state.hearing || state.busy) a else 1f)
                    .background(if (state.hearing || state.busy) CapTeal else CapMuted.copy(alpha = 0.45f))
            )
            Spacer(Modifier.weight(1f))
            Text(if (isFa) "ضربه = بستن" else "tap = close", color = CapMuted.copy(alpha = 0.7f), fontSize = 9.sp, style = font)
        }
        Spacer(Modifier.height(5.dp))
        val last = state.last
        when {
            state.error != null && last == null -> Text(
                state.error, color = Color(0xFFFCA5A5), fontSize = 12.5.sp, lineHeight = 18.sp, style = font, maxLines = 3
            )
            last == null -> Text(
                if (isFa) "در حال گوش دادن… (حدود ۵ ثانیه بعد از شروع صحبت، زیرنویس می‌آید)"
                else "Listening… (captions appear ~5 s after speech starts)",
                color = CapMuted, fontSize = 12.sp, lineHeight = 18.sp, style = font, maxLines = 2
            )
            else -> {
                if (last.translated.isNotBlank()) {
                    Text(
                        last.original, color = CapMuted, fontSize = 11.sp, lineHeight = 15.sp, style = font,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    last.translated.ifBlank { last.original }, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold, style = font, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CapButton(text: String, active: Boolean, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val accent = if (danger) Color(0xFFE5484D) else DexPurpleGlow
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(dexShape(12.dp))
            .background(if (active) accent.copy(alpha = 0.26f) else DexCard)
            .border(dexStroke(), if (active) accent.copy(alpha = 0.75f) else DexBorder, dexShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp)
    ) {
        Text(text, color = if (active) dexInk() else DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** v13.13 — Hub card for live captions (mic or phone audio → original + translation). */
@Composable
fun DexLiveCaptionsCard(isFa: Boolean) {
    val context = LocalContext.current
    val st by DexCaptions.state.collectAsState()
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(DexSurface)
            .border(dexStroke(), if (st.active) DexTealDot.copy(alpha = 0.8f) else DexBorder, dexShape(18.dp))
            .padding(15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("💬", fontSize = 16.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                if (isFa) "زیرنویس زنده" else "Live captions",
                color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            Text(if (isFa) "رایگان" else "FREE", color = DexTealDot, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (isFa) "حرف‌های اطرافت یا صدای ویدیوها را می‌نویسد و به زبان دلخواهت ترجمه می‌کند؛ در حبابی زیر جزیره (با کشیدن جابه‌جا، با ضربه بسته می‌شود). بدون اینترنت هم با «بستهٔ گفتار آفلاین» (فارسی/انگلیسی) کار می‌کند."
            else "Writes what people around you or videos say and translates it, in a bubble under the island (drag to move, tap to close). Works offline too with the offline speech pack (Persian/English).",
            color = DexTextMuted, fontSize = 11.sp, lineHeight = 17.sp, style = style
        )
        Spacer(Modifier.height(10.dp))
        // v13.13: which language the captions are translated INTO (applies to the next chunk, even while running)
        var target by remember { mutableStateOf(DexCaptions.target(context)) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            Text(if (isFa) "ترجمه به:" else "Into:", color = DexTextMuted, fontSize = 11.sp, style = style)
            DexCaptions.TARGETS.forEach { code ->
                val sel = code == target
                Text(
                    DexTranslate.langName(code, isFa),
                    color = if (sel) dexInk() else DexTextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    style = style,
                    modifier = Modifier
                        .clip(dexShape(10.dp))
                        .background(if (sel) DexTealDot.copy(alpha = 0.30f) else DexCard)
                        .border(dexStroke(), if (sel) DexTealDot.copy(alpha = 0.8f) else DexBorder, dexShape(10.dp))
                        .clickable {
                            target = code
                            DexCaptions.setTarget(context, code)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CapButton(
                if (isFa) "🎙 میکروفون" else "🎙 Microphone",
                st.active && st.source == CaptionSource.MIC, Modifier.weight(1f)
            ) { DexCaptions.toggle(context, CaptionSource.MIC) }
            CapButton(
                if (isFa) "🔊 صدای ویدیو" else "🔊 Video audio",
                st.active && st.source == CaptionSource.MEDIA, Modifier.weight(1f)
            ) { DexCaptions.toggle(context, CaptionSource.MEDIA) }
        }
        st.error?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(err, color = Color(0xFFE5484D), fontSize = 11.5.sp, lineHeight = 17.sp, style = style)
        }
        if (st.lines.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(12.dp))
                    .background(DexTealDot.copy(alpha = 0.08f))
                    .padding(10.dp)
            ) {
                st.lines.takeLast(3).forEach { l ->
                    Column {
                        if (l.translated.isNotBlank()) Text(l.original, color = DexTextMuted, fontSize = 10.5.sp, lineHeight = 15.sp, style = style)
                        Text(l.translated.ifBlank { l.original }, color = DexTextPrimary, fontSize = 13.sp, lineHeight = 19.sp, style = style)
                    }
                }
            }
        }
        if (st.active) {
            Spacer(Modifier.height(10.dp))
            CapButton(if (isFa) "■ توقف زیرنویس" else "■ Stop captions", true, Modifier.fillMaxWidth(), danger = true) {
                DexCaptions.stop(context)
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Text(
                if (isFa) "صدای ویدیو به اندروید ۱۰+ و یک بار تأیید «شروع ضبط» نیاز دارد؛ بعضی برنامه‌ها اجازه نمی‌دهند."
                else "Video audio needs Android 10+ and a one-time \"start recording\" consent; some apps block it.",
                color = DexTextMuted.copy(alpha = 0.8f), fontSize = 9.5.sp, lineHeight = 14.sp, style = style
            )
        }
    }
}

/**
 * v13.13 — quick typed translation inside the interpreter card (same free Gemini route).
 * [lang] is the chosen partner language: Persian text → [lang], anything else → Persian.
 */
@Composable
fun DexQuickTranslateBox(isFa: Boolean, lang: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val home = if (isFa) "fa" else "en"

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(dexShape(10.dp))
                    .background(DexCard)
                    .border(dexStroke(), DexBorder, dexShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp)
            ) {
                if (text.isEmpty()) Text(
                    if (isFa) "✍️ متن را بنویس تا ترجمه کنم…" else "✍️ Type text to translate…",
                    color = DexTextMuted, fontSize = 12.sp, style = style
                )
                BasicTextField(
                    value = text, onValueChange = { text = it.take(2_000); result = null; error = null },
                    textStyle = style.copy(color = DexTextPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(DexTealDot), maxLines = 4, modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(6.dp))
            CapButton(if (busy) "…" else (if (isFa) "ترجمه" else "Go"), text.isNotBlank() && !busy) {
                if (text.isBlank() || busy) return@CapButton
                // the user's own language → partner language; anything else → the user's language
                val typedHome = if (isFa) text.any { it.code in 0x0600..0x06FF } else text.none { it.code in 0x0600..0x06FF }
                val target = if (typedHome) lang else home
                busy = true
                error = null
                scope.launch {
                    val r = DexTranslate.translateText(context, text, target)
                    busy = false
                    r.onSuccess { out ->
                        result = out
                        if (out.isNotBlank()) DexTranslate.announce(context, target, out)
                    }
                    r.onFailure { e -> error = DexTranslate.friendlyError(context, e.message.orEmpty()) }
                }
            }
        }
        result?.takeIf { it.isNotBlank() }?.let { out ->
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(12.dp))
                    .background(DexTealDot.copy(alpha = 0.10f))
                    .padding(10.dp)
            ) {
                Text(out, color = DexTextPrimary, fontSize = 13.sp, lineHeight = 20.sp, style = style, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (isFa) "کپی" else "Copy", color = DexTealDot, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(dexShape(8.dp)).clickable { clipboard.setText(AnnotatedString(out)) }.padding(6.dp)
                )
            }
        }
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Color(0xFFE5484D), fontSize = 11.sp, lineHeight = 16.sp, style = style)
        }
    }
}
