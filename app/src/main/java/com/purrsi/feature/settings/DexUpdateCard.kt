package com.purrsi.feature.settings

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.diag.DexDiagLog
import com.purrsi.diag.DexReportShare
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexBgBlack
import com.purrsi.ui.rememberDexClipboard
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexSurface
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import com.purrsi.update.DexUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Purrsi 1.1 — «Version & updates» card (own update server, no GitHub in the app). */
@Composable
internal fun DexUpdateCard(isFa: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed = remember { DexUpdater.installedVersionName(context) }
    var auto by remember { mutableStateOf(DexUpdater.isAutoCheck(context)) }
    val phase = DexUpdater.phase.value
    val rel = DexUpdater.latest.value
    val pct = DexUpdater.progress.intValue
    val msg = DexUpdater.message.value

    // opening Settings = a quiet check (at most once per 30 min)
    LaunchedEffect(Unit) {
        if (DexUpdater.isConfigured() && System.currentTimeMillis() - DexUpdater.lastCheckMs(context) > 30 * 60_000L &&
            phase != DexUpdater.Phase.DOWNLOADING
        ) DexUpdater.check(context, fromUser = false)
    }

    CardBox {
        Text(
            text = if (isFa) "نسخهٔ نصب‌شده: ${DexBidi.ltr("v$installed")}" else "Installed: v$installed",
            color = DexTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
        if (!DexUpdater.isConfigured()) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (isFa) "به‌روزرسانی داخل برنامه در این نسخه فعال نیست؛ نسخهٔ تازه را از صفحهٔ گیت‌هاب پرسی بگیر."
                else "In-app updates are not enabled in this build; get new versions from Purrsi's GitHub page.",
                color = DexTextMuted, fontSize = 12.sp
            )
        } else {
            DexUpdateControls(isFa, auto, onAuto = { auto = it; DexUpdater.setAutoCheck(context, it) })
        }
    }
}

@Composable
private fun DexUpdateControls(isFa: Boolean, auto: Boolean, onAuto: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val phase = DexUpdater.phase.value
    val rel = DexUpdater.latest.value
    val pct = DexUpdater.progress.intValue
    val msg = DexUpdater.message.value
    Column {
        Spacer(Modifier.height(4.dp))
        SettingSwitchRow(
            title = if (isFa) "بررسی خودکار (هر ۶ ساعت)" else "Check automatically (every 6 h)",
            subtitle = if (isFa) "اگر نسخهٔ تازه بیاید اعلان می‌دهد. فقط شمارهٔ نسخه پرسیده می‌شود؛ هیچ اطلاعاتی از تو فرستاده نمی‌شود."
            else "Notifies you when a new version is out. Only the version number is asked; nothing about you is sent.",
            checked = auto,
            onCheckedChange = onAuto
        )
        Spacer(Modifier.height(8.dp))

        val busy = phase == DexUpdater.Phase.CHECKING || phase == DexUpdater.Phase.DOWNLOADING
        val ready = DexUpdater.readyApk(context, rel)
        val (label, action) = when {
            rel != null && ready != null -> (if (isFa) "نصب نسخهٔ ${rel.versionName}" else "Install ${rel.versionName}") to {
                (context as? Activity)?.let { DexUpdater.startInstall(it, ready) }; Unit
            }
            rel != null -> (if (isFa) "دانلود و نصب ${rel.versionName} (${rel.size / 1_048_576} MB)" else "Download & install ${rel.versionName} (${rel.size / 1_048_576} MB)") to {
                scope.launch {
                    val f = DexUpdater.download(context, rel).getOrNull()
                    if (f != null) (context as? Activity)?.let { DexUpdater.startInstall(it, f) }
                }; Unit
            }
            else -> (if (isFa) "بررسی به‌روزرسانی" else "Check for updates") to {
                scope.launch { DexUpdater.check(context, fromUser = true) }; Unit
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().clip(dexShape(10.dp))
                .background(if (busy) DexCard else DexPurple)
                .clickable(enabled = !busy) { action() }
                .padding(vertical = 11.dp)
        ) {
            Text(
                text = when (phase) {
                    DexUpdater.Phase.CHECKING -> if (isFa) "در حال بررسی…" else "Checking…"
                    DexUpdater.Phase.DOWNLOADING -> (if (isFa) "در حال دانلود… " else "Downloading… ") + DexBidi.ltr("${pct.coerceAtLeast(0)}%")
                    else -> label
                },
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium
            )
        }
        if (phase == DexUpdater.Phase.DOWNLOADING && pct >= 0) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth(), color = DexTealDot)
        }
        if (msg.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(msg, color = if (phase == DexUpdater.Phase.ERROR) Color(0xFFF87171) else DexTealDot, fontSize = 12.sp)
        }
        val notes = rel?.let { if (isFa) it.notesFa.ifBlank { it.notesEn } else it.notesEn.ifBlank { it.notesFa } }.orEmpty()
        if (notes.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text((if (isFa) "تازه‌ها:\n" else "What's new:\n") + notes, color = DexTextPrimary.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 18.sp)
        }
        val last = DexUpdater.lastCheckMs(context)
        if (last > 0) {
            Spacer(Modifier.height(6.dp))
            val t = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(last))
            Text((if (isFa) "آخرین بررسی: " else "Last checked: ") + DexBidi.ltr(t), color = DexTextMuted, fontSize = 11.sp)
        }
    }
}

/** Purrsi 1.1 — private problem report: built on the phone (secrets masked), sent only by the user from an app they pick. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DexProblemReportCard(isFa: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = rememberDexClipboard()
    var note by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<String?>(null) }
    var copiedReport by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }

    CardBox {
        Text(if (isFa) "گزارش مشکل" else "Report a problem", color = DexTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (isFa) "پرسی گزارش فنی می‌سازد و کلیدها و نشانی‌های خصوصی را می‌پوشاند. اول گزارش را می‌بینی؛ فقط اگر خودت بخواهی با تلگرام یا ایمیل می‌فرستی. هیچ چیز خودکار فرستاده نمی‌شود."
            else "Purrsi prepares a technical report and masks keys and private addresses. Review it first; share it through Telegram or email only if you choose. Nothing is sent automatically.",
            color = DexTextMuted, fontSize = 13.sp, lineHeight = 20.sp
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier.fillMaxWidth().clip(dexShape(9.dp)).background(DexCard)
                .border(dexStroke(), DexBorder, dexShape(9.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (note.isEmpty()) Text(if (isFa) "چه اتفاقی افتاد؟ (اختیاری)" else "What happened? (optional)", color = DexTextMuted, fontSize = 12.sp)
            BasicTextField(
                value = note, onValueChange = { note = it.take(600) },
                textStyle = TextStyle(color = DexTextPrimary, fontSize = 14.sp, textDirection = TextDirection.Content),
                cursorBrush = SolidColor(DexTealDot), modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 5
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallActionPill(
                label = if (building) (if (isFa) "در حال ساخت…" else "Building…") else (if (isFa) "ساخت گزارش" else "Build report"),
                bgColor = DexPurple, textColor = Color.White,
                onClick = {
                    if (!building) {
                        building = true
                        copiedReport = false
                        scope.launch {
                            report = withContext(Dispatchers.Default) {
                                runCatching { DexDiagLog.buildFullPhoneReportMarkdown(context, note.trim(), null) }.getOrElse { "report failed: ${it.javaClass.simpleName}" }
                            }
                            building = false
                        }
                    }
                }
            )
        }
        report?.let { r ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = r, color = DexTextPrimary.copy(alpha = 0.92f), fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(dexShape(9.dp)).background(DexBgBlack)
                    .border(dexStroke(), DexBorder, dexShape(9.dp)).verticalScroll(rememberScrollState())
                    .padding(10.dp)
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallActionPill(
                    label = if (copiedReport) (if (isFa) "کپی شد ✓" else "Copied ✓") else (if (isFa) "کپی گزارش" else "Copy report"),
                    bgColor = DexCard,
                    textColor = DexTextPrimary
                ) {
                    clipboard.setText(r)
                    copiedReport = true
                }
                if (DexReportShare.hasTelegram(context)) {
                    SmallActionPill(label = if (isFa) "تلگرام" else "Telegram", bgColor = DexPurple, textColor = Color.White) { DexReportShare.shareTelegram(context, r) }
                }
                SmallActionPill(label = if (isFa) "ایمیل" else "Email", bgColor = DexCard, textColor = Color.White) { DexReportShare.shareEmail(context, r) }
                SmallActionPill(label = if (isFa) "اشتراک‌گذاری…" else "Share…", bgColor = DexCard, textColor = Color.White) { DexReportShare.share(context, r) }
            }
        }
    }
}

@Composable
private fun CardBox(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(dexShape(14.dp)).background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(14.dp)).padding(14.dp)
    ) { content() }
}
