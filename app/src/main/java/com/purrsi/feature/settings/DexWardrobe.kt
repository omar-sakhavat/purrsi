package com.purrsi.feature.settings

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.R
import com.purrsi.data.PurrsiAccessory
import com.purrsi.ui.AtlasClipSpec
import com.purrsi.ui.DexBgBlack
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.Purrsi3DAtlasEngine
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke

/** Purrsi 1.1 (s3) — wardrobe: every accessory is shown on Purrsi himself; the one he wears is animated. */
@Composable
internal fun DexWardrobe(isFa: Boolean, current: PurrsiAccessory, onSelect: (PurrsiAccessory) -> Unit) {
    // v14.3.8: a fixed grid. Fixed-width cards used to leave a wide empty strip on one side.
    // v14.5: four columns on a tablet so the cards do not grow huge.
    val cols = if (com.purrsi.ui.LocalDexWindow.current.isTablet) 4 else 3
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PurrsiAccessory.entries.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { acc ->
                    val sel = acc == current
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(dexShape(12.dp))
                            .background(if (sel) DexPurple.copy(alpha = 0.22f) else DexBgBlack)
                            .border(dexStroke(), if (sel) DexPurpleBright else DexBorder, dexShape(12.dp))
                            .clickable { onSelect(acc) }
                            .padding(6.dp)
                    ) {
                        WardrobeCat(acc, animate = sel)
                        Text(
                            text = acc.localized(isFa), color = if (sel) com.purrsi.ui.dexInk() else DexTextMuted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun WardrobeCat(acc: PurrsiAccessory, animate: Boolean) {
    val context = LocalContext.current
    // draw3DAccessory pulses with sin(now / 210): one loop = 2π·210 ms
    val t by if (animate) rememberInfiniteTransition(label = "wardrobe")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1319, easing = LinearEasing), RepeatMode.Restart), label = "w")
    else androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.25f) }
    val spec = androidx.compose.runtime.remember { AtlasClipSpec(resId = R.drawable.atlas_sit, totalFrames = 16) }
    Canvas(Modifier.size(72.dp)) {
        drawIntoCanvas { c ->
            runCatching {
                Purrsi3DAtlasEngine.drawAtlasFrame(context, c.nativeCanvas, spec, 0, size.width, size.height)
                Purrsi3DAtlasEngine.draw3DAccessory(c.nativeCanvas, size.width, size.height, (t * 1319f).toLong(), acc)
            }
        }
    }
}
