package com.purrsi.update

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import kotlinx.coroutines.launch

/** Purrsi 1.1 — small dialog opened from the «new version» notification: notes → download → verify → system installer. */
class DexUpdateInstallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fa = runCatching { PurrsiPreferences.getUiLanguage(this) == UiLanguage.FA }.getOrDefault(true)
        setContent {
            val scope = rememberCoroutineScope()
            val rel = DexUpdater.latest.value
            val phase = DexUpdater.phase.value
            val pct = DexUpdater.progress.intValue
            LaunchedEffect(Unit) { if (DexUpdater.latest.value == null) DexUpdater.check(this@DexUpdateInstallActivity, fromUser = true) }
            CompositionLocalProvider(LocalLayoutDirection provides if (fa) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable { finish() },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        Modifier.padding(24.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1A1730))
                            .clickable(enabled = false) {}.padding(20.dp)
                    ) {
                        Text(
                            when {
                                rel != null -> if (fa) "پرسی ${rel.versionName} آمده 🐾" else "Purrsi ${rel.versionName} is here 🐾"
                                phase == DexUpdater.Phase.CHECKING -> if (fa) "در حال بررسی…" else "Checking…"
                                else -> if (fa) "به‌روزرسانی پرسی" else "Purrsi update"
                            },
                            color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(10.dp))
                        val notes = rel?.let { if (fa) it.notesFa.ifBlank { it.notesEn } else it.notesEn.ifBlank { it.notesFa } }.orEmpty()
                        Text(
                            notes.ifBlank { DexUpdater.message.value },
                            color = Color(0xFFD7D3F0), fontSize = 13.sp, lineHeight = 20.sp,
                            modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                        )
                        if (phase == DexUpdater.Phase.DOWNLOADING) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(progress = { pct.coerceAtLeast(0) / 100f }, modifier = Modifier.fillMaxWidth(), color = Color(0xFF2DD4BF))
                        }
                        if (phase == DexUpdater.Phase.ERROR && notes.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(DexUpdater.message.value, color = Color(0xFFF87171), fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val busy = phase == DexUpdater.Phase.DOWNLOADING || phase == DexUpdater.Phase.CHECKING
                            Pill(if (fa) "بعداً" else "Later", Color(0xFF2E2A4A)) { finish() }
                            if (rel != null) {
                                Pill(
                                    if (busy) (if (fa) "صبر کن…" else "Wait…") else (if (fa) "دانلود و نصب" else "Download & install"),
                                    if (busy) Color(0xFF2E2A4A) else Color(0xFF6D4AFF)
                                ) {
                                    if (!busy) scope.launch {
                                        val ready = DexUpdater.readyApk(this@DexUpdateInstallActivity, rel)
                                            ?: DexUpdater.download(this@DexUpdateInstallActivity, rel).getOrNull()
                                        if (ready != null && DexUpdater.startInstall(this@DexUpdateInstallActivity, ready)) finish()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // back from «allow from this source» → continue the install
        DexUpdater.resumePendingInstall(this)
    }
}

@androidx.compose.runtime.Composable
private fun Pill(text: String, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(12.dp)).background(bg).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)
    ) { Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}
