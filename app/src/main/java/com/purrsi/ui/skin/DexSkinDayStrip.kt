package com.purrsi.ui.skin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.pet.DexPetDay
import com.purrsi.feature.pet.PetDay
import kotlinx.coroutines.delay

/**
 * v1.7.0 — «روزِ پرسی» on the home screen.
 *
 * The diary existed only as data before, which is exactly the kind of change a user cannot see. This
 * strip renders it in every theme: a 24-hour sparkline of what actually happened today (pets, focus,
 * voice, reminders), the streak, and one plain sentence. It is the same information Apple's fitness
 * rings and Duolingo's streak use — a life you can look back on is what makes a companion feel alive —
 * but it is built only from what the phone already knows, and it never leaves the device.
 */
@Composable
fun DexSkinDayStrip(
    skin: DexSkin,
    isFa: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val ctx = LocalContext.current
    // Refreshes once a minute; cheap and it keeps the sentence honest ("2 minutes ago").
    val day by produceState(initialValue = null as PetDay?, ctx) {
        while (true) {
            value = runCatching { DexPetDay.today(ctx) }.getOrNull()
            delay(60_000)
        }
    }
    val d = day ?: return
    val p = skin.palette
    val fg = skinContent(skin, SkinRole.CHIP)
    val accent = p.accent
    val line = DexPetDay.summary(d, isFa)
    val label = if (isFa) "روزِ پرسی" else "Purrsi's day"

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (p.isLight) Color.White.copy(alpha = 0.72f) else fg.copy(alpha = 0.07f))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // The sparkline: 24 thin bars, one per hour of the day so far. Empty hours stay as a hairline,
        // so the row reads as a timeline and not as a random bar chart.
        Canvas(Modifier.width(74.dp).height(34.dp)) {
            val slots = 24
            val gap = 1.6.dp.toPx()
            val w = (size.width - gap * (slots - 1)) / slots
            val hourBuckets = d.ticks.groupBy { hourOf(it.atMs) }
            val peak = (hourBuckets.maxOfOrNull { it.value.size } ?: 1).coerceAtLeast(1)
            for (h in 0 until slots) {
                val n = hourBuckets[h]?.size ?: 0
                val frac = if (n == 0) 0.10f else 0.28f + (n.toFloat() / peak) * 0.72f
                val hPx = size.height * frac
                drawRoundRect(
                    color = if (n == 0) fg.copy(alpha = 0.16f) else accent.copy(alpha = 0.35f + 0.5f * frac),
                    topLeft = Offset((w + gap) * h, size.height - hPx),
                    size = Size(w, hPx),
                    cornerRadius = CornerRadius(w / 2f, w / 2f)
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (d.streakDays > 1) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        (if (isFa) "${d.streakDays} روز" else "${d.streakDays}d"),
                        color = accent, fontSize = 10.sp, fontWeight = FontWeight.Black
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                line, color = fg.copy(alpha = 0.78f), fontSize = 10.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        // a tiny paw badge that also makes the strip tappable-looking
        Canvas(Modifier.size(16.dp)) {
            drawCircle(accent.copy(alpha = 0.9f), radius = size.minDimension * 0.32f, center = Offset(size.width * 0.5f, size.height * 0.62f))
            repeat(3) { i ->
                drawCircle(
                    accent.copy(alpha = 0.8f), size.minDimension * 0.13f,
                    Offset(size.width * (0.26f + i * 0.24f), size.height * 0.30f)
                )
            }
        }
    }
}

private fun hourOf(ms: Long): Int =
    java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.HOUR_OF_DAY)
