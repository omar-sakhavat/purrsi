package com.purrsi.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.purrsi.feature.translate.DexTranslate
import com.purrsi.feature.vision.DexCameraOcr
import com.purrsi.feature.vision.DexOcr
import com.purrsi.feature.vision.DexScreenSee
import com.purrsi.feature.vision.OcrScript
import com.purrsi.feature.vision.SeePhase
import com.purrsi.feature.voicenotes.DexVoiceNotes
import com.purrsi.feature.voicenotes.NoteStatus
import com.purrsi.feature.voicenotes.VoiceNote
import com.purrsi.net.DexConnectivity
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

private fun w6n(n: Int, isFa: Boolean) = if (isFa) DexBidi.toPersianDigits(n.toString()) else n.toString()

internal fun dexCopy(c: Context, text: String) {
    runCatching { c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Purrsi", text)) }
}

/** "۲:۰۵" / "2:05". */
internal fun w6Clock(ms: Long, isFa: Boolean): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    val txt = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    return if (isFa) DexBidi.toPersianDigits(txt) else txt
}

@Composable
private fun W6TextBox(text: String, style: TextStyle, accent: Color = DexBorder) {
    SelectionContainer {
        Text(
            text, color = DexTextPrimary, fontSize = 12.5.sp, lineHeight = 20.sp, style = style,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(12.dp))
                .background(DexCard)
                .border(dexStroke(), accent, dexShape(12.dp))
                .padding(10.dp)
        )
    }
}

// ======================================================================================= look at my screen

/** v14.0 — 👁 «صفحه‌ام را ببین»: how to use it + the last answer. */
@Composable
fun DexScreenSeeCard(isFa: Boolean) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val st by DexScreenSee.state.collectAsState()
    val scope = rememberCoroutineScope()

    W5Card {
        W5Header("👁", if (isFa) "صفحه‌ام را ببین" else "Look at my screen", style = style)
        Spacer(Modifier.height(6.dp))
        W5Muted(
            if (isFa) "در هر برنامه‌ای بگو «صفحه‌ام رو ببین» (یا «این چیه؟ به صفحه نگاه کن») یا دکمهٔ 👁 زیر پرسی را بزن. اندروید یک بار اجازه می‌پرسد، پرسی فقط یک عکس از صفحه می‌گیرد و جواب می‌دهد. عکس جایی ذخیره نمی‌شود."
            else "In any app say \"look at my screen\" (or \"what's this?\"), or tap 👁 under Purrsi. Android asks once, Purrsi takes a single screenshot and answers. The picture is never saved.",
            style
        )
        Spacer(Modifier.height(4.dp))
        W5Muted(
            if (isFa) "با اینترنت: جمنای خودِ تصویر را می‌بیند. بدون جمنای: متن صفحه روی گوشی خوانده می‌شود و هوش مصنوعی رایگان کلودفلر جواب می‌دهد. بدون اینترنت: متن صفحه (و ترجمه‌اش) را نشان می‌دهد."
            else "Online: Gemini sees the picture. Without Gemini: the screen text is read on the phone and the free Cloudflare AI answers. Offline: Purrsi shows the screen text (and its translation).",
            style, DexTextMuted.copy(alpha = 0.8f)
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniButton(if (isFa) "👁 صفحهٔ قبلی را ببین" else "👁 See the previous screen") {
                // leave Purrsi's app first so the picture shows what you were looking at
                (context as? Activity)?.moveTaskToBack(true)
                scope.launch {
                    delay(700L)
                    DexScreenSee.start(context.applicationContext, null)
                }
            }
            Spacer(Modifier.weight(1f))
            val phase = when (st.phase) {
                SeePhase.ASKING -> if (isFa) "منتظر اجازه…" else "Waiting for permission…"
                SeePhase.CAPTURING -> if (isFa) "📸 عکس…" else "📸 Capturing…"
                SeePhase.THINKING -> if (isFa) "دارم نگاه می‌کنم…" else "Looking…"
                else -> ""
            }
            if (phase.isNotBlank()) Text(phase, color = DexTealDot, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, style = style)
        }
        if (st.phase == SeePhase.DONE && st.answer.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                (if (isFa) "آخرین جواب" else "Last answer") + (if (st.route.isNotBlank()) (if (isFa) "، " else " · ") + st.route else ""),
                color = DexTextMuted, fontSize = 10.5.sp, style = style
            )
            Spacer(Modifier.height(4.dp))
            W6TextBox(st.answer, style, DexPurpleGlow.copy(alpha = 0.5f))
            Spacer(Modifier.height(6.dp))
            MiniButton(if (isFa) "کپی" else "Copy") { dexCopy(context, st.answer) }
        } else if (st.phase == SeePhase.ERROR && !st.error.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(st.error.orEmpty(), color = Color(0xFFF5A524), fontSize = 11.sp, style = style)
        }
    }
}

// ======================================================================================= camera text + translation

/** v14.0 — 📷 picture → text (on the phone) → translation; optional ✨ AI reading. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexCameraTranslateCard(
    isFa: Boolean,
    autoCamera: Boolean = false,
    onClose: (() -> Unit)? = null,
    /** Screenshot tests / previews: a result already on screen (text, its language, translation). */
    preview: Triple<String, String, String>? = null
) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    val scope = rememberCoroutineScope()
    val pack by DexOcr.pack.collectAsState()
    var script by remember { mutableStateOf(OcrScript.AUTO) }
    var target by remember { mutableStateOf(if (isFa) "fa" else "en") }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var text by remember { mutableStateOf(preview?.first.orEmpty()) }
    var srcLang by remember { mutableStateOf(preview?.second.orEmpty()) }
    var translation by remember { mutableStateOf(preview?.third.orEmpty()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var engine by remember { mutableStateOf(if (preview != null) "Tesseract" else "") }

    LaunchedEffect(Unit) { DexOcr.refresh(context) }

    fun translateNow() {
        val t = text.trim()
        if (t.isBlank()) return
        scope.launch {
            busy = if (isFa) "ترجمه…" else "Translating…"
            val r = DexTranslate.translateText(context, t, target)
            translation = r.getOrNull().orEmpty()
            if (r.isFailure) err = DexTranslate.friendlyError(context, r.exceptionOrNull()?.message ?: "ERR")
            busy = null
        }
    }

    fun readPicture(b: Bitmap) {
        bmp = b
        text = ""; translation = ""; err = null; engine = ""
        scope.launch {
            val t0 = System.currentTimeMillis()
            // v14.0.3: Tesseract is poor on real Persian photos (light, angle, fonts) — online, the AI reads
            // the picture (free Gemini key, same as «✨»); English found by ML Kit stays on the phone.
            val online = DexConnectivity.isOnline(context)
            if (online && script != OcrScript.LATIN) {
                busy = if (isFa) "در حال خواندن عکس…" else "Reading the picture…"
                val latin = if (script == OcrScript.AUTO) DexOcr.mlKitLatin(b) else null
                if (!DexCameraOcr.looksLikeLatinText(latin)) {
                    busy = if (isFa) "هوش مصنوعی در حال خواندن…" else "AI is reading…"
                    val ai = DexCameraOcr.aiReadAndTranslate(context, b, target, isFa)
                    val got = ai.getOrNull()
                    com.purrsi.diag.DexDiagLog.record(
                        "OCR", if (got != null) "camera ai ${got.first.length}ch in ${System.currentTimeMillis() - t0}ms" else "camera ai failed ${ai.exceptionOrNull()?.message} → on phone"
                    )
                    if (got != null && got.first.isNotBlank()) {
                        busy = null
                        text = got.first; translation = got.second; engine = "Gemini"
                        srcLang = com.purrsi.feature.offline.DexOfflineTranslate.guessSource(got.first)
                        if (srcLang == target) translation = ""
                        return@launch
                    }
                }
            }
            busy = if (isFa) "خواندن متن روی گوشی…" else "Reading text on the phone…"
            val r = DexOcr.recognize(context, b, script, photo = true)
            busy = null
            com.purrsi.diag.DexDiagLog.record(
                "OCR", r.fold({ "camera ${it.text.length}ch ${it.engine} lang=${it.lang} conf=${it.confidence} in ${System.currentTimeMillis() - t0}ms precise=${DexOcr.isPreciseInstalled(context)}" }, { "camera failed ${it.message}" })
            )
            r.onSuccess {
                text = it.text
                srcLang = it.lang
                engine = when {
                    it.engine == "mlkit" -> "ML Kit"
                    online -> "Tesseract"
                    isFa -> "روی گوشی، بدون اینترنت (تقریبی)"
                    else -> "on the phone, offline (approximate)"
                }
                if (srcLang != target) translateNow()
            }.onFailure { err = DexOcr.friendlyError(it.message, isFa) }
        }
    }

    val shotUri = remember {
        runCatching { FileProvider.getUriForFile(context, context.packageName + ".fileprovider", DexCameraOcr.shotFile(context)) }.getOrNull()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = shotUri
        if (ok && u != null) scope.launch { DexCameraOcr.decode(context, u)?.let { readPicture(it) } ?: run { err = DexOcr.friendlyError("ENGINE", isFa) } }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { DexCameraOcr.decode(context, uri)?.let { readPicture(it) } ?: run { err = DexOcr.friendlyError("ENGINE", isFa) } }
    }
    fun openCamera() {
        val u = shotUri ?: return
        runCatching { camera.launch(u) }.onFailure { err = if (isFa) "برنامهٔ دوربین پیدا نشد؛ از گالری انتخاب کنید." else "No camera app found — pick from the gallery." }
    }
    LaunchedEffect(autoCamera) { if (autoCamera) openCamera() }

    W5Card {
        W5Header("📷", if (isFa) "اسکن متن و ترجمه" else "Scan text & translate", style = style)
        Spacer(Modifier.height(6.dp))
        W5Muted(
            if (isFa) "از تابلو، منو، نامه یا کتاب عکس بگیرید؛ متن روی خود گوشی و بدون اینترنت خوانده می‌شود (فارسی، عربی و انگلیسی) و به زبانی که بخواهید ترجمه می‌شود."
            else "Take a photo of a sign, menu, letter or book — the text is read on the phone without internet (Persian, Arabic, English) and translated into any language.",
            style
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MiniButton(if (isFa) "📷 عکس بگیر" else "📷 Take photo") { openCamera() }
            MiniButton(if (isFa) "🖼 از گالری" else "🖼 Gallery") {
                runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }
            if (onClose != null) {
                Spacer(Modifier.weight(1f))
                MiniButton(if (isFa) "بستن" else "Close", danger = true) { onClose() }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(if (isFa) "خط متن" else "Script", color = DexTextMuted, fontSize = 10.5.sp, style = style)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            W5Chip(if (isFa) "خودکار" else "Auto", script == OcrScript.AUTO, style) { script = OcrScript.AUTO }
            W5Chip(if (isFa) "فارسی / عربی" else "Persian / Arabic", script == OcrScript.FA, style) { script = OcrScript.FA }
            W5Chip(if (isFa) "انگلیسی / لاتین" else "English / Latin", script == OcrScript.LATIN, style) { script = OcrScript.LATIN }
        }
        Spacer(Modifier.height(8.dp))
        Text(if (isFa) "ترجمه به" else "Translate to", color = DexTextMuted, fontSize = 10.5.sp, style = style)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DexCameraOcr.TARGETS.forEach { code ->
                W5Chip(DexTranslate.langName(code, isFa), target == code, style) {
                    target = code
                    if (text.isNotBlank()) translateNow()
                }
            }
        }

        bmp?.let { b ->
            Spacer(Modifier.height(10.dp))
            Image(
                bitmap = remember(b) { b.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(130.dp).clip(dexShape(12.dp)).border(dexStroke(), DexBorder, dexShape(12.dp))
            )
        }
        busy?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = DexTealDot, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = style)
        }
        err?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Color(0xFFF5A524), fontSize = 11.sp, style = style)
        }
        if (text.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                listOf(if (isFa) "متن خوانده‌شده" else "Text found", DexTranslate.langName(srcLang, isFa), engine)
                    .filter { it.isNotBlank() }.joinToString(if (isFa) "، " else " · "),
                color = DexTextMuted, fontSize = 10.5.sp, style = style
            )
            Spacer(Modifier.height(4.dp))
            BasicTextField(
                value = text, onValueChange = { text = it.take(6_000) },
                textStyle = TextStyle(color = dexInk(), fontSize = 12.5.sp, lineHeight = 20.sp, fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content),
                cursorBrush = SolidColor(DexPurpleGlow),
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(dexShape(12.dp)).background(DexCard)
                    .border(dexStroke(), DexBorder, dexShape(12.dp)).padding(10.dp)
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniButton(if (isFa) "ترجمه" else "Translate") { translateNow() }
                MiniButton(if (isFa) "کپی متن" else "Copy text") { dexCopy(context, text) }
            }
        }
        if (translation.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text((if (isFa) "ترجمه به " else "Translation · ") + DexTranslate.langName(target, isFa), color = DexTextMuted, fontSize = 10.5.sp, style = style)
            Spacer(Modifier.height(4.dp))
            W6TextBox(translation, style, DexTealDot.copy(alpha = 0.55f))
            Spacer(Modifier.height(6.dp))
            MiniButton(if (isFa) "کپی ترجمه" else "Copy translation") { dexCopy(context, translation) }
        }
        val b = bmp
        if (b != null && DexConnectivity.isOnline(context)) {
            Spacer(Modifier.height(8.dp))
            MiniButton(if (isFa) "✨ دقیق‌تر با هوش مصنوعی" else "✨ More precise with AI") {
                scope.launch {
                    busy = if (isFa) "جمنای در حال خواندن…" else "Gemini is reading…"
                    err = null
                    DexCameraOcr.aiReadAndTranslate(context, b, target, isFa)
                        .onSuccess { (t, tr) -> text = t; translation = tr; engine = "Gemini"; srcLang = com.purrsi.feature.offline.DexOfflineTranslate.guessSource(t) }
                        .onFailure { err = if (isFa) "هوش مصنوعی در دسترس نبود؛ نتیجهٔ خواندن روی گوشی باقی ماند." else "AI unavailable — the on-phone result is kept." }
                    busy = null
                }
            }
        }

        // precise pack
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().clip(dexShape(12.dp)).background(DexCard)
                .border(dexStroke(), if (pack.installed) DexTealDot.copy(alpha = 0.6f) else DexBorder, dexShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (isFa) "بستهٔ دقیق (فارسی، عربی، انگلیسی)" else "Precise pack (Persian, Arabic, English)", color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = style)
                    Text(
                        when {
                            pack.installed -> if (isFa) "✓ نصب شده؛ خواندن دقیق‌تر و انگلیسی بدون خدمات گوگل" else "✓ Installed — sharper reading, English without Google services"
                            pack.downloading -> (if (isFa) "در حال دانلود… " else "Downloading… ") + w6n((pack.progress * 100).toInt(), isFa) + (if (isFa) "٪" else "%")
                            else -> if (isFa) "اختیاری، ۸٫۹ مگابایت، یک بار" else "Optional, 8.9 MB, once"
                        },
                        color = if (pack.installed) DexTealDot else DexTextMuted, fontSize = 10.5.sp, style = style
                    )
                }
                when {
                    pack.downloading -> Unit
                    pack.installed -> MiniButton(if (isFa) "حذف" else "Remove", danger = true) { DexOcr.deletePrecise(context) }
                    else -> MiniButton(if (isFa) "دانلود" else "Download") { DexOcr.downloadPrecise(context, isFa) }
                }
            }
            if (pack.downloading) {
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(DexBorder)) {
                    Box(Modifier.fillMaxWidth(pack.progress.coerceIn(0.02f, 1f)).height(4.dp).clip(CircleShape).background(DexTealDot))
                }
            }
            pack.error?.let { Text(it, color = Color(0xFFF5A524), fontSize = 10.5.sp, style = style) }
        }
    }
}

// ======================================================================================= voice notes

/** v14.0 — 🎙 voice notes: record, automatic text + one-line summary, search, playback. */
@Composable
fun DexVoiceNotesCard(isFa: Boolean) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    LaunchedEffect(Unit) { DexVoiceNotes.ensureLoaded(context) }
    val notes by DexVoiceNotes.notes.collectAsState()
    val rec by DexVoiceNotes.rec.collectAsState()
    val playing by DexVoiceNotes.playing.collectAsState()
    val error by DexVoiceNotes.error.collectAsState()
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<Long?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) DexVoiceNotes.start(context)
    }

    W5Card {
        W5Header("🎙", if (isFa) "یادداشت صوتی" else "Voice notes", trailing = if (notes.isNotEmpty()) w6n(notes.size, isFa) else null, style = style)
        Spacer(Modifier.height(6.dp))
        W5Muted(
            if (isFa) "حرف بزنید، پرسی ضبط می‌کند، متنش را می‌نویسد و یک خلاصهٔ یک‌خطی می‌سازد. در هر جای گوشی بگویید «یادداشت صوتی بگیر»؛ روی جزیره تایمر قرمز می‌آید و با زدن روی جزیره تمام می‌شود."
            else "Talk — Purrsi records, writes the text and a one-line summary. Anywhere, say \"take a voice note\"; a red timer appears on the island, tap it to finish.",
            style
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rec.recording) {
                MiniButton(if (isFa) "■ پایان و ذخیره" else "■ Stop & save") { DexVoiceNotes.stop() }
                MiniButton(if (isFa) "لغو" else "Cancel", danger = true) { DexVoiceNotes.cancel() }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFEF4444)))
                Spacer(Modifier.width(6.dp))
                Text(w6Clock(rec.elapsedMs, isFa), color = Color(0xFFEF4444), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            } else {
                MiniButton(if (isFa) "● ضبط یادداشت" else "● Record") {
                    if (DexVoiceNotes.hasMicPermission(context)) DexVoiceNotes.start(context) else mic.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Color(0xFFF5A524), fontSize = 10.5.sp, style = style)
        }
        if (notes.size > 3) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().clip(dexShape(10.dp)).background(DexCard).border(dexStroke(), DexBorder, dexShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (query.isEmpty()) Text(if (isFa) "🔎 جستجو در یادداشت‌ها…" else "🔎 Search notes…", color = DexTextMuted, fontSize = 11.5.sp, style = style)
                BasicTextField(
                    value = query, onValueChange = { query = it.take(60) }, singleLine = true,
                    textStyle = TextStyle(color = dexInk(), fontSize = 11.5.sp, fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(DexPurpleGlow), modifier = Modifier.fillMaxWidth()
                )
            }
        }
        val list = DexVoiceNotes.search(notes, query)
        val shown = if (showAll || query.isNotBlank()) list else list.take(4)
        if (shown.isNotEmpty()) Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { n ->
                VoiceNoteRow(
                    n, isFa, style, playing == n.id, expanded == n.id,
                    onPlay = { DexVoiceNotes.togglePlay(context, n.id) },
                    onToggle = { expanded = if (expanded == n.id) null else n.id },
                    onCopy = { dexCopy(context, n.text) },
                    onRetry = { DexVoiceNotes.retry(context, n.id) },
                    onDelete = { DexVoiceNotes.delete(context, n.id) }
                )
            }
        }
        if (notes.isEmpty() && !rec.recording) {
            Spacer(Modifier.height(6.dp))
            W5Muted(if (isFa) "هنوز یادداشتی ندارید." else "No notes yet.", style)
        }
        if (list.size > shown.size) {
            Spacer(Modifier.height(6.dp))
            MiniButton(if (isFa) "نمایش همه (${w6n(list.size, true)})" else "Show all (${list.size})") { showAll = true }
        }
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            MiniButton(if (confirmClear) (if (isFa) "مطمئنید؟ همه پاک شوند" else "Sure? Delete all") else (if (isFa) "پاک کردن همه" else "Delete all"), danger = true) {
                if (confirmClear) { DexVoiceNotes.clearAll(context); confirmClear = false } else confirmClear = true
            }
        }
    }
}

private fun noteWhen(ts: Long, isFa: Boolean): String {
    val c = Calendar.getInstance().apply { timeInMillis = ts }
    val now = Calendar.getInstance()
    val hm = "${c.get(Calendar.HOUR_OF_DAY)}:${c.get(Calendar.MINUTE).toString().padStart(2, '0')}"
    val sameDay = c.get(Calendar.YEAR) == now.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
    val day = when {
        sameDay -> if (isFa) "امروز" else "Today"
        else -> {
            val days = ((now.timeInMillis - ts) / 86_400_000L).toInt().coerceAtLeast(1)
            if (isFa) "${DexBidi.toPersianDigits(days.toString())} روز پیش" else "${days}d ago"
        }
    }
    return day + (if (isFa) "، " else ", ") + if (isFa) DexBidi.toPersianDigits(hm) else hm
}

@Composable
private fun VoiceNoteRow(
    n: VoiceNote, isFa: Boolean, style: TextStyle, isPlaying: Boolean, isOpen: Boolean,
    onPlay: () -> Unit, onToggle: () -> Unit, onCopy: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clip(dexShape(12.dp)).background(DexCard)
            .border(dexStroke(), if (isPlaying) DexTealDot.copy(alpha = 0.8f) else DexBorder, dexShape(12.dp))
            .clickable(onClick = onToggle)
            .padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(30.dp).clip(CircleShape)
                    .background(if (isPlaying) DexTealDot.copy(alpha = 0.3f) else DexPurpleGlow.copy(alpha = 0.18f))
                    .clickable(onClick = onPlay)
            ) { Text(if (isPlaying) "■" else "▶", color = DexTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                val title = when (n.status) {
                    NoteStatus.TRANSCRIBING -> if (isFa) "در حال نوشتن متن…" else "Writing the text…"
                    NoteStatus.PENDING -> if (isFa) "متن هنوز ساخته نشده" else "No text yet"
                    NoteStatus.NO_TEXT -> if (isFa) "صحبتی شنیده نشد" else "No speech heard"
                    NoteStatus.READY -> n.summary.ifBlank { n.text }
                }
                Text(
                    title, color = if (n.status == NoteStatus.READY) DexTextPrimary else DexTextMuted, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, style = style, maxLines = if (isOpen) 4 else 1, overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(noteWhen(n.createdAt, isFa), color = DexTextMuted, fontSize = 10.sp, style = style)
                    Spacer(Modifier.width(8.dp))
                    Text(w6Clock(n.durationMs, isFa), color = DexTextMuted, fontSize = 10.sp)
                }
            }
            Text(
                "✕", color = DexTextMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(dexShape(8.dp)).clickable(onClick = onDelete).padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        if (isOpen) {
            // short notes use their own text as the title — don't print the same line twice
            if (n.text.isNotBlank() && n.text.trim() != n.summary.trim()) {
                Spacer(Modifier.height(6.dp))
                SelectionContainer {
                    Text(n.text, color = DexTextPrimary.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 19.sp, style = style, modifier = Modifier.padding(horizontal = 6.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                if (n.text.isNotBlank()) MiniButton(if (isFa) "کپی متن" else "Copy text", onClick = onCopy)
                if (n.status == NoteStatus.PENDING || n.status == NoteStatus.NO_TEXT) MiniButton(if (isFa) "ساخت دوبارهٔ متن" else "Make text again", onClick = onRetry)
                if (n.engine.isNotBlank()) Text(n.engine, color = DexTextMuted, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
    }
}
