package com.purrsi.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPreferences
import com.purrsi.feature.focus.DexAppLimits
import com.purrsi.feature.pet.CareAct
import com.purrsi.feature.pet.DexPetDay
import com.purrsi.feature.pet.DexPetIdentity
import com.purrsi.feature.pet.PetIdentity
import com.purrsi.feature.pet.PetIdentityVoice
import com.purrsi.feature.pet.PetStage
import com.purrsi.ui.skin.dexStroke
import java.util.Calendar

/**
 * v1.8.0 — the pet sheet.
 *
 * This is the answer to "the cat should feel alive": every number the pet has is visible here and
 * every one of them can be changed by the user, with a coin economy that is paid for by real focus
 * sessions instead of money. It deliberately has no subscription, no ads and no cloud: buying a scarf
 * is a subtraction in SharedPreferences.
 *
 * Layout: a hero (who he is + one line), a care bar to the next stage, the shop, the week, and the
 * two privacy/consent switches that make the rest honest.
 */
@Composable
fun DexPetSheet(
    isFa: Boolean,
    avatar: @Composable (Float) -> Unit,
    onClose: () -> Unit,
    onAccessory: (PurrsiAccessory) -> Unit
) {
    val ctx = LocalContext.current
    val haptics = rememberDexHaptics(PurrsiPreferences.isHapticsEnabled(ctx))
    var tick by remember { mutableIntStateOf(0) }
    var id by remember { mutableStateOf(DexPetIdentity.get(ctx)) }
    var accessory by remember { mutableStateOf(PurrsiPreferences.getAccessory(ctx)) }
    var toast by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        id = DexPetIdentity.get(ctx)
    }

    val day = remember(tick) { DexPetDay.today(ctx) }
    val week = remember(tick) { DexAppLimits.history(ctx, 7) }
    val hasUsage = remember(tick) { DexAppLimits.hasUsageAccess(ctx) }
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ── hero ──────────────────────────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) { avatar(1f) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (isFa) "پرسی · ${id.stage.label(true)}" else "Purrsi · ${id.stage.label(false)}",
                    color = dexInk(), fontSize = 18.sp, fontWeight = FontWeight.Black
                )
                Text(
                    id.trait.label(isFa),
                    color = DexPurpleBright, fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    PetIdentityVoice.selfLine(id, isFa, hour),
                    color = dexInk().copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ── care + coins ──────────────────────────────────────────────────────────────────────
        PetSection {
            // 1.8.1: three equal columns. Previously each stat carried its own end-padding, so at a
            // larger font scale the third number was pushed off the card and the row read as "88%".
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Stat(if (isFa) "مراقبت" else "Care", id.care.toString(), DexPurpleBright, Modifier.weight(1f))
                Stat(if (isFa) "سکه" else "Coins", id.coins.toString(), DexTealDot, Modifier.weight(1f))
                Stat(if (isFa) "پیوند" else "Bond", id.bond.toString(), DexPurple, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            val next = id.nextStage
            Text(
                if (next == null) {
                    if (isFa) "بالغ شده. از این به بعد خودش هم سر می‌کنه." else "Fully grown. He looks after himself now."
                } else {
                    if (isFa) "تا ${next.label(true)}: ${(id.progressToNext * 100).toInt()}٪" else
                        "To ${next.label(false)}: ${(id.progressToNext * 100).toInt()}%"
                },
                color = dexInk().copy(alpha = 0.72f), fontSize = 11.sp
            )
            Spacer(Modifier.height(5.dp))
            Bar(id.progressToNext, DexPurpleBright)
        }

        // ── the three actions that feed him ───────────────────────────────────────────────────
        PetSection {
            Text(
                if (isFa) "امروز باهاش چی کار کنیم؟" else "What shall we do today?",
                color = dexInk(), fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PetButton(
                    if (isFa) "نوازش" else "Pet", Modifier.weight(1f)
                ) {
                    DexPetIdentity.record(ctx, CareAct.PETTED)
                    DexPetDay.record(ctx, com.purrsi.feature.pet.DayTick.Kind.PET)
                    haptics.play(HapticKind.PET)
                    toast = if (isFa) "پرسی ذوق کرد" else "Purrsi is happy"
                    refresh()
                }
                PetButton(
                    if (isFa) "بازی" else "Play", Modifier.weight(1f)
                ) {
                    DexPetIdentity.record(ctx, CareAct.PLAYED)
                    DexPetDay.record(ctx, com.purrsi.feature.pet.DayTick.Kind.PLAY)
                    haptics.play(HapticKind.CONFIRM)
                    toast = if (isFa) "یک دقیقه دنبال توپ دوید" else "Chased the ball for a minute"
                    refresh()
                }
                PetButton(
                    if (isFa) "غذا" else "Feed", Modifier.weight(1f)
                ) {
                    if (id.coins >= 3) {
                        DexPetIdentity.buy(ctx, "feed", 3)
                        DexPetIdentity.record(ctx, CareAct.FED)
                        haptics.play(HapticKind.CONFIRM)
                        toast = if (isFa) "خوراک خورد (−۳ سکه)" else "Ate well (−3 coins)"
                    } else {
                        haptics.play(HapticKind.REJECT)
                        toast = if (isFa) "سکه کافی نیست؛ ۲۵ دقیقه تمرکز = ۴ سکه" else "Not enough coins — 25 min focus = 4 coins"
                    }
                    refresh()
                }
            }
        }

        // ── shop ──────────────────────────────────────────────────────────────────────────────
        PetSection {
            Text(
                if (isFa) "مغازهٔ پرسی" else "Purrsi's shop",
                color = dexInk(), fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            Text(
                if (isFa) "سکه فقط با تمرکز و بازی به دست می‌آید — چیزی فروخته نمی‌شود." else
                    "Coins come from focus and play. Nothing here is for sale.",
                color = dexInk().copy(alpha = 0.6f), fontSize = 10.sp
            )
            Spacer(Modifier.height(8.dp))
            val owned = remember(tick) { DexPetIdentity.owned(ctx) }
            SHOP.forEach { item ->
                val have = item.acc == PurrsiAccessory.NONE || item.acc.id in owned
                val wearing = accessory == item.acc
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (wearing) DexPurple.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable {
                            if (have) {
                                accessory = item.acc
                                PurrsiPreferences.setAccessory(ctx, item.acc)
                                onAccessory(item.acc)
                                haptics.play(HapticKind.CLICK)
                                toast = if (isFa) "پوشید" else "Wearing it"
                            } else if (DexPetIdentity.buy(ctx, item.acc.id, item.price)) {
                                haptics.play(HapticKind.CELEBRATE)
                                toast = if (isFa) "خریدی! حالا بپوشش" else "Bought! Tap again to wear"
                                refresh()
                            } else {
                                haptics.play(HapticKind.REJECT)
                                toast = if (isFa) "${item.price} سکه لازم است" else "Needs ${item.price} coins"
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Text(
                        item.acc.localized(isFa),
                        color = dexInk(), fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        when {
                            wearing -> if (isFa) "پوشیده" else "worn"
                            have -> if (isFa) "دارید" else "owned"
                            else -> "◆ ${item.price}"
                        },
                        color = if (have) DexTealDot else DexPurpleBright,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ── the week (only when the OS lets us read it) ───────────────────────────────────────
        PetSection {
            Text(
                if (isFa) "هفتهٔ تو" else "Your week",
                color = dexInk(), fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            if (!hasUsage) {
                Text(
                    if (isFa) "برای دیدن زمان صفحه و گزارش هفته، دسترسی استفاده از برنامه لازم است." else
                        "Screen-time needs the usage access permission.",
                    color = dexInk().copy(alpha = 0.65f), fontSize = 11.sp
                )
                Spacer(Modifier.height(6.dp))
                PetButton(if (isFa) "دادن دسترسی" else "Grant access") {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            } else {
                WeekChart(week.map { it.second })
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (isFa) "امروز: ${week.lastOrNull()?.second ?: 0} دقیقه" else "Today: ${week.lastOrNull()?.second ?: 0} min",
                        color = dexInk().copy(alpha = 0.75f), fontSize = 11.sp
                    )
                    Text(
                        if (isFa) "قدم‌ها: ${day.ticks.count { it.kind == com.purrsi.feature.pet.DayTick.Kind.WAKE }}" else "",
                        color = dexInk().copy(alpha = 0.55f), fontSize = 11.sp
                    )
                }
            }
        }

        // ── privacy switches ──────────────────────────────────────────────────────────────────
        PetSection {
            Text(
                if (isFa) "حس و صدا" else "Feel & sound",
                color = dexInk(), fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                label = if (isFa) "لرزش لمسی" else "Haptics",
                value = PurrsiPreferences.isHapticsEnabled(ctx)
            ) { on ->
                PurrsiPreferences.setHapticsEnabled(ctx, on)
                if (on) haptics.play(HapticKind.TICK)
            }
            ToggleRow(
                label = if (isFa) "صداهای رابط" else "Interface sounds",
                value = PurrsiPreferences.isSfxEnabled(ctx)
            ) { on -> PurrsiPreferences.setSfxEnabled(ctx, on) }
        }

        toast?.let {
            Text(
                it, color = DexTealDot, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        }

        PetButton(if (isFa) "بستن" else "Close", Modifier.fillMaxWidth()) { onClose() }
        Spacer(Modifier.height(8.dp))
    }
        // The sheet is taller than a phone screen (it is the whole animal: shop, week, switches).
        // A close control that scrolls away with the top of the list is a real dead end, so one float
        // stays in the corner regardless of scroll position.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(Color.Black.copy(alpha = 0.38f))
                .semantics { contentDescription = if (isFa) "بستن" else "Close" }
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { onClose() }
        ) {
            Text("×", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// The sheet uses the app palette rather than a theme palette: it is a system surface, like settings.
private data class ShopItem(val acc: PurrsiAccessory, val price: Int)
private val SHOP = listOf(
    ShopItem(PurrsiAccessory.NONE, 0),
    ShopItem(PurrsiAccessory.MINT_BOW, 40),
    ShopItem(PurrsiAccessory.STAR_SCARF, 80),
    ShopItem(PurrsiAccessory.MOON_COLLAR, 120),
    ShopItem(PurrsiAccessory.CYBER_VISOR, 160),
    ShopItem(PurrsiAccessory.ROYAL_CROWN, 240),
    ShopItem(PurrsiAccessory.SPACE_HELMET, 320),
    ShopItem(PurrsiAccessory.DEV_HEADSET, 400),
    ShopItem(PurrsiAccessory.SUPER_AURA, 500)
)

@Composable
private fun PetSection(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(dexInk().copy(alpha = 0.05f))
            .border(dexStroke(), dexInk().copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) { content() }
}

@Composable
private fun Stat(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = tint, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = dexInk().copy(alpha = 0.6f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Bar(value: Float, tint: Color) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(7.dp)
    ) {
        val r = size.height / 2f
        drawRoundRect(dexInk().copy(alpha = 0.12f), cornerRadius = CornerRadius(r, r))
        if (value > 0f) {
            drawRoundRect(
                tint, size = Size(size.width * value.coerceIn(0f, 1f), size.height),
                cornerRadius = CornerRadius(r, r)
            )
        }
    }
}

@Composable
private fun WeekChart(minutes: List<Int>) {
    val peak = (minutes.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        val n = minutes.size.coerceAtLeast(1)
        val gap = 6.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        minutes.forEachIndexed { i, m ->
            val frac = (m.toFloat() / peak).coerceIn(0f, 1f)
            val h = size.height * (0.10f + 0.90f * frac)
            drawRoundRect(
                color = if (i == n - 1) DexPurpleBright else DexPurple.copy(alpha = 0.55f),
                topLeft = Offset((w + gap) * i, size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 3f, w / 3f)
            )
        }
    }
}

@Composable
private fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onChange(!value) }
            .padding(vertical = 7.dp)
    ) {
        Text(label, color = dexInk(), fontSize = 12.sp, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(width = 40.dp, height = 24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (value) DexPurpleBright else dexInk().copy(alpha = 0.18f))
        ) {
            Box(
                Modifier
                    .padding(start = if (value) 18.dp else 3.dp, top = 3.dp)
                    .size(18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun PetButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DexPurple.copy(alpha = 0.20f))
            .border(dexStroke(), DexPurpleBright.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 9.dp, horizontal = 10.dp)
    ) {
        Text(
            label, color = dexInk(), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            // 1.8.1: a long Persian label ("هفته") wrapped to two lines instead of being cut.
            maxLines = 2, softWrap = true, textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}
