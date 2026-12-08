package com.purrsi.feature.settings

import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexPill
import com.purrsi.ui.skin.dexStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.diag.DexQaAgent
import com.purrsi.github.DexGitHubBridge
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted

/** v13.4 — on-device test runner + remote QA agent controls (inside the GitHub/diagnostics card). */
@Composable
internal fun DexQaAgentCard(isFa: Boolean) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(DexQaAgent.isEnabled(context)) }
    val running = DexQaAgent.isLocalTestRunning.value
    val report = DexQaAgent.lastLocalReport.value
    val status = DexQaAgent.statusText.value

    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(12.dp))
        // v14.3.6 security: the remote switch exists only in test builds; official builds have no remote channel at all
        if (com.purrsi.BuildConfig.DEX_QA_ENABLED) SettingSwitchRow(
            title = if (isFa) "حالت تست با «پرسی تستر» (۳ ساعت)" else "Test mode for Purrsi Tester (3 h)",
            subtitle = if (isFa) {
                "فقط برنامهٔ «پرسی تستر» که با همان کلید امضا شده می‌تواند دستورهای تست را اجرا کند؛ خود پرسی به اینترنت گزارش نمی‌دهد. " +
                    "فقط دستورهای تست مشخص (بدون اجرای کد دلخواه). تست صدا چند ثانیه میکروفون را باز می‌کند. کلیدها همیشه مخفی می‌مانند."
            } else {
                "Only the Purrsi Tester app signed with the same key can run test commands; Purrsi itself uploads nothing. " +
                    "Whitelisted tests only (no arbitrary code). The voice test opens the mic for a few seconds. Secrets are masked."
            },
            checked = enabled,
            onCheckedChange = { on ->
                enabled = on
                DexQaAgent.setEnabled(context, on)
            }
        )
        if (status.isNotBlank() && com.purrsi.BuildConfig.DEX_QA_ENABLED) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = status, color = if (DexQaAgent.isRunning.value) DexTealDot else DexTextMuted, fontSize = 11.sp)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallActionPill(
                label = if (running) {
                    if (isFa) "در حال تست... (حدود ۱ دقیقه)" else "Testing... (~1 min)"
                } else {
                    if (isFa) "اجرای تست کامل روی همین گوشی" else "Run full on-device test"
                },
                bgColor = DexPurple,
                textColor = Color.White,
                onClick = { if (!running) DexQaAgent.runLocalSelfTest(context) }
            )
            if (!report.isNullOrBlank() && !running) {
                SmallActionPill(
                    label = if (isFa) "کپی / اشتراک نتیجه" else "Copy / share result",
                    bgColor = DexCard,
                    textColor = Color.White,
                    onClick = { DexGitHubBridge.copyAndShareReport(context, report) }
                )
            }
        }
        if (!report.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = report,
                color = if (com.purrsi.ui.skin.DexSkinState.skin == com.purrsi.ui.skin.DexSkin.CLASSIC) Color(0xFFCBD5E1) else com.purrsi.ui.DexTextPrimary.copy(alpha = 0.85f),
                fontSize = 9.sp,
                lineHeight = 12.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .clip(dexShape(9.dp))
                    .background(Color(0xFF07070B))
                    .border(dexStroke(), DexBorder, dexShape(9.dp))
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp)
            )
        }
    }
}
