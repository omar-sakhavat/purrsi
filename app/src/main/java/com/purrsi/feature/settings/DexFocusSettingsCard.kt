package com.purrsi.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiPreferences
import com.purrsi.feature.focus.DexAppLimits
import com.purrsi.feature.clipboard.DexShotLibrary
import com.purrsi.ui.DexBgBlack
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.dexInk
import com.purrsi.ui.rememberDexHaptics
import com.purrsi.ui.HapticKind
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke

/**
 * v1.8.0 — the consent surface for the two features that need a permission.
 *
 * Two rules shaped this card:
 *  1. never ask for a permission before the user has seen what it buys (Digital Wellbeing's usage
 *     access is alarming if you do not know it is local-only), and
 *  2. always show the true state — "off because you did not grant it" is different from "off because
 *     it is broken", and mixing the two is how apps lose trust.
 */
@Composable
internal fun DexFocusSettingsCard(isFa: Boolean) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val haptics = rememberDexHaptics(PurrsiPreferences.isHapticsEnabled(ctx))
    val hasUsage = remember(tick) { DexAppLimits.hasUsageAccess(ctx) }
    val blocked = remember(tick) { DexAppLimits.blockedApps(ctx) }
    val installed = remember(tick) { DexAppLimits.installedBlockable(ctx) }
    val week = remember(tick) { DexAppLimits.history(ctx, 7) }
    var showAll by remember { mutableStateOf(false) }
    var retention by remember(tick) { mutableStateOf(DexShotLibrary.retentionDays(ctx)) }
    val shots = remember(tick) { DexShotLibrary.all(ctx).size }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(dexShape(14.dp))
            .background(DexBgBlack)
            .border(dexStroke(), DexBorder, dexShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            if (isFa) "در حالت تمرکز، این اپ‌ها بسته می‌شوند" else "These apps are paused during focus",
            color = dexInk(), fontSize = 12.sp, fontWeight = FontWeight.Bold
        )
        Text(
            if (isFa) "فقط با ۲۵ دقیقه تمرکز فعال می‌شود. برای بستن اپ‌ها به سرویس دسترس‌پذیری پرسس نیاز است."
            else "Active only inside a 25-minute focus session. Blocking needs Purrsi's accessibility service.",
            color = DexTextMuted, fontSize = 10.sp
        )

        val list = if (showAll) installed else installed.take(6)
        list.forEach { (pkg, label) ->
            val on = pkg in blocked
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(9.dp))
                    .clickable {
                        val next = if (on) blocked - pkg else blocked + pkg
                        DexAppLimits.setBlockedApps(ctx, next)
                        haptics.play(if (on) HapticKind.TICK else HapticKind.CLICK)
                        tick++
                    }
                    .padding(vertical = 5.dp, horizontal = 4.dp)
            ) {
                Text(
                    label, color = dexInk(), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Text(
                    if (on) (if (isFa) "بسته" else "paused") else (if (isFa) "باز" else "open"),
                    color = if (on) DexPurpleBright else DexTextMuted,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold
                )
            }
        }
        if (installed.size > 6) {
            Text(
                if (showAll) (if (isFa) "کمتر" else "Less") else (if (isFa) "${installed.size - 6} اپ دیگر" else "${installed.size - 6} more"),
                color = DexTealDot, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { showAll = !showAll }.padding(vertical = 3.dp)
            )
        }

        // usage access: the honest switch
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dexShape(9.dp))
                .background(if (hasUsage) DexPurple.copy(alpha = 0.10f) else DexBgBlack)
                .clickable {
                    if (!hasUsage) runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                .padding(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (isFa) "گزارش هفته (زمان صفحه)" else "Weekly report (screen time)",
                    color = dexInk(), fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    if (hasUsage) {
                        val total = week.sumOf { it.second } / 60
                        if (isFa) "فعال — این هفته $total ساعت. داده روی گوشی می‌ماند." else "On — $total h this week. Data stays on the phone."
                    } else {
                        if (isFa) "دسترسی استفاده از برنامه لازم است (فقط محلی)" else "Needs usage access (local only)"
                    },
                    color = DexTextMuted, fontSize = 10.sp
                )
            }
            Text(
                if (hasUsage) "✓" else (if (isFa) "دادن" else "Grant"),
                color = if (hasUsage) DexTealDot else DexPurpleBright,
                fontSize = 11.sp, fontWeight = FontWeight.Black
            )
        }

        // screenshot library retention
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (isFa) "کتابخانهٔ اسکرین‌شات" else "Screenshot library",
                    color = dexInk(), fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    if (isFa) "$shots مورد ذخیره شده · پاک‌سازی خودکار بعد از $retention روز" else "$shots saved · auto-deleted after $retention days",
                    color = DexTextMuted, fontSize = 10.sp
                )
            }
            listOf(30, 90, 365).forEach { d ->
                Text(
                    if (d == 365) "۱سال" else "$d",
                    color = if (retention == d) DexPurpleBright else DexTextMuted,
                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .clip(dexShape(7.dp))
                        .clickable {
                            DexShotLibrary.setRetentionDays(ctx, d)
                            retention = d
                            haptics.play(HapticKind.TICK)
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
        Text(
            if (isFa) "هیچ اسکرین‌شاتی خودکار خوانده نمی‌شود — فقط آن‌هایی که خودت با «ببین و بپرس» اضافه می‌کنی."
            else "No screenshot is read automatically — only the ones you add with “See & ask”.",
            color = DexTextMuted, fontSize = 9.sp
        )
    }
}
