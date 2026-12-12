package com.purrsi.ui.skin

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.focus.DexAppLimits
import com.purrsi.feature.pet.DexPetDay
import com.purrsi.feature.pet.DexPetIdentity
import com.purrsi.feature.pet.PetIdentityVoice
import com.purrsi.ui.skin.DexSkin
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * v1.8.0 — «روزِ پرسی» turned into something worth opening.
 *
 * The 1.7.x strip was a sparkline and one sentence. Two findings from the research changed it:
 * Finch's weakest point was *thin analytics* (you could not see a week, a streak or a pattern), and
 * the pet products that stick all answer the same question on the home screen — "how are we doing?".
 * So the card now shows: who Purrsi is (stage + trait), what he is worth (care + coins), your real
 * week (screen minutes from the OS with usage access), and one honest sentence.
 *
 * Everything is silent-fail: no usage permission → the week block simply is not drawn, never a
 * "permission required" wall in the middle of the home screen.
 */
@Composable
fun DexSkinPetCard(
    skin: DexSkin,
    isFa: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val reduced = com.purrsi.data.PurrsiPreferences.isReducedMotion(ctx)

    data class PetSnap(
        val id: com.purrsi.feature.pet.PetIdentity?,
        val day: com.purrsi.feature.pet.PetDay?,
        val week: List<Pair<String, Int>>
    )
    val snap by produceState(initialValue = null as PetSnap?, ctx) {
        while (true) {
            val id = runCatching { DexPetIdentity.get(ctx) }.getOrNull()
            val day = runCatching { DexPetDay.today(ctx) }.getOrNull()
            val week = runCatching { DexAppLimits.history(ctx, 7) }.getOrDefault(emptyList())
            value = PetSnap(id, day, week)
            delay(60_000)
        }
    }
    val id = snap?.id
    val day = snap?.day
    val week = snap?.week ?: emptyList()

    if (id == null || day == null) return

    val p = skin.palette
    val fg = skinContent(skin, SkinRole.CHIP)
    val accent = p.accent
    val accent2 = p.accent2
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val line = PetIdentityVoice.selfLine(id, isFa, hour)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 1.8.2: one card radius and one padding value from the design standard, not a local pair.
            .clip(RoundedCornerShape(com.purrsi.ui.DexMetrics.radius(glass = skin == DexSkin.GLASS)))
            .background(if (p.isLight) Color.White.copy(alpha = 0.78f) else fg.copy(alpha = 0.07f))
            .border(
                dexStroke(),
                if (p.isLight) fg.copy(alpha = 0.14f) else fg.copy(alpha = 0.10f),
                RoundedCornerShape(com.purrsi.ui.DexMetrics.radius(glass = skin == DexSkin.GLASS))
            )
            .clickable { onClick() }
            .padding(horizontal = com.purrsi.ui.DexMetrics.Card.padding, vertical = com.purrsi.ui.DexMetrics.Space.m)
    ) {
        // ── row 1: who he is + what he is worth ────────────────────────────────────────────────
        // 1.8.1: the badge used to be a Chip whose text was "$stage · $trait" — a transparent pill with
        // Persian text that ran into the title next to it and read as "این چیه؟". The stage and the trait
        // are separate facts and get separate, labelled lines; the badge is now just the stage number.
        Row(verticalAlignment = Alignment.Top) {
            StageBadge(id.stage, isFa, accent, fg)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (isFa) "روزِ پرسی" else "Purrsi's day",
                    color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1
                )
                Text(
                    id.trait.label(isFa),
                    color = accent2, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1
                )
                // The pet's own sentence is a *quotation*. Without the «» and the name in front of it,
                // "این چیه؟" sat in the card as a loose line under the trait and read as a broken label
                // (exactly the "این چیه؟" in the screenshot) instead of something Purrsi said.
                Text(
                    (if (isFa) "پرسی: «$line»" else "Purrsi: \u201C$line\u201D"),
                    color = fg.copy(alpha = 0.62f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            CoinPill(id.coins, accent2, fg)
        }

        Spacer(Modifier.height(10.dp))

        // ── row 2: care progress to the next stage ─────────────────────────────────────────────
        val next = id.nextStage
        val progress = id.progressToNext
        // The care line states two real numbers. (An earlier draft interpolated the pet's own line here,
        // which produced the nonsense "این چیه‌ها تا نوجوان" — caught in the rendered screenshot.)
        val careLine = if (next == null) {
            if (isFa) "بالغ شده — دیگه تنها هم می‌تونه سر کنه" else "Fully grown — he can look after himself now"
        } else {
            if (isFa) "${faNum(id.care)} از ${faNum(next.minCare)} مراقبت تا ${next.label(true)}"
            else "${id.care} of ${next.minCare} care to ${next.label(false)}"
        }
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    careLine, color = fg.copy(alpha = 0.85f), fontSize = 10.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Text(
                    if (isFa) "${(progress * 100).toInt()}٪" else "${(progress * 100).toInt()}%",
                    color = accent, fontSize = 10.sp, fontWeight = FontWeight.Black
                )
            }
            Spacer(Modifier.height(4.dp))
            CareBar(progress, accent, fg, reduced)
        }

        // ── row 3: the week, only when the phone lets us read it ───────────────────────────────
        if (week.any { it.second > 0 }) {
            Spacer(Modifier.height(10.dp))
            WeekBars(week.map { it.second }, accent, accent2, fg)
        }
    }
}

/**
 * The stage as a number, not as a word in a pill.
 *
 * The old chip repeated the stage *and* the trait as one string inside a transparent box, which on a
 * dark theme read as floating text over the card ("این چیه؟" in the shop screenshot). A stage is an
 * ordinal, so it is drawn as roman-ish level badge (LV.2 / بچه‌گربه above it) which is legible at 9sp and
 * does not compete with the sentence next to it.
 */
@Composable
private fun StageBadge(stage: com.purrsi.feature.pet.PetStage, isFa: Boolean, accent: Color, fg: Color) {
    // A level badge over the stage name: two short, centred lines that read at a glance and cannot
    // collide with the sentence beside them.
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(46.dp)) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.18f))
                .border(dexStroke(), accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (isFa) "${faNum(stage.level)}" else "LV.${stage.level}",
                color = fg, fontSize = 11.sp, fontWeight = FontWeight.Black
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            stage.label(isFa), color = fg.copy(alpha = 0.62f), fontSize = 8.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Coins are drawn as a small svg-free glyph so the card needs no image assets per theme. */
/** Persian digits for the two numbers on this card, so it matches the rest of the UI. */
private fun faNum(n: Int): String {
    val s = n.toString()
    val sb = StringBuilder(s.length)
    for (ch in s) sb.append(if (ch in '0'..'9') '\u06F0' + (ch - '0') else ch)
    return sb.toString()
}

@Composable
private fun CoinPill(coins: Int, accent2: Color, fg: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(accent2.copy(alpha = 0.16f))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Canvas(Modifier.size(8.dp)) {
            // a coin: filled disc with a lighter inner ring, drawn small so it reads as a unit, not a dot
            drawCircle(accent2.copy(alpha = 0.9f), radius = size.minDimension * 0.46f)
            drawCircle(
                color = accent2.copy(alpha = 0.30f),
                radius = size.minDimension * 0.24f,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.minDimension * 0.10f)
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            if (coins > 999) "999+" else coins.toString(),
            color = fg, fontSize = 10.sp, fontWeight = FontWeight.Black
        )
    }
}

@Composable
private fun CareBar(progress: Float, accent: Color, fg: Color, reduced: Boolean) {
    val value = if (reduced) progress else progress
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
    ) {
        val r = size.height / 2f
        drawRoundRect(fg.copy(alpha = 0.12f), cornerRadius = CornerRadius(r, r))
        if (value > 0f) {
            drawRoundRect(
                accent.copy(alpha = 0.9f),
                size = Size(size.width * value.coerceIn(0f, 1f), size.height),
                cornerRadius = CornerRadius(r, r)
            )
        }
    }
}

/** Seven bars, the last one is today. Height is minutes of screen time. */
@Composable
private fun WeekBars(minutes: List<Int>, accent: Color, accent2: Color, fg: Color) {
    val peak = (minutes.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Canvas(Modifier.height(26.dp).weight(1f)) {
            val n = minutes.size.coerceAtLeast(1)
            val gap = 4.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            minutes.forEachIndexed { i, m ->
                val frac = (m.toFloat() / peak).coerceIn(0f, 1f)
                val h = (size.height * (0.14f + 0.86f * frac))
                drawRoundRect(
                    color = if (i == n - 1) accent.copy(alpha = 0.95f) else accent2.copy(alpha = 0.55f),
                    topLeft = Offset((w + gap) * i, size.height - h),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(w / 2.5f, w / 2.5f)
                )
            }
        }
        val total = minutes.sum() / 60
        Text(
            if (total > 0) "${total}h" else "",
            color = fg.copy(alpha = 0.6f), fontSize = 9.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End
        )
    }
}
