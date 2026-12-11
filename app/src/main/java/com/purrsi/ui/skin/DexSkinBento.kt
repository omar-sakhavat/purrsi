package com.purrsi.ui.skin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.purrsi.ui.DexBidi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp


/**
 * Purrsi 1.5 "bento": the asymmetric home block that replaces the four equal tiles.
 *
 * Why: the 2026 design research on this is consistent — a modular grid with ONE hero cell roughly 1.5× the
 * size of its neighbours scans faster than a uniform row, because the size difference itself carries the
 * hierarchy. Before this, every skin ended with the same four equal tiles, which is why the home screen read
 * as "the same app in a different colour".
 *
 * Rules kept on purpose:
 *  - One hero cell only; the rest stay equal so the block never turns into noise.
 *  - Everything is drawn through [skinSurface] / [skinContent], so the block inherits the active theme's
 *    shape language (cut corners, pixel steps, hard shadows, glass) instead of inventing a second one.
 *  - Source order == reading order. Nothing is visually reordered away from the accessibility tree.
 *  - Text is not fixed-height anywhere, so the fontScale 1.8 bug from the UI review stays fixed here.
 */
@Composable
fun ColumnScope.DexSkinBentoBlock(
    skin: DexSkin,
    s: DexHomeState,
    a: DexHomeActions,
    modifier: Modifier = Modifier
) {
    val p = skin.palette
    val fa = s.isFa
    val tiles = skinTiles(skin)
    // hero = the most important tile of this skin; the other three become the small cells
    val heroTile = tiles.first()
    val hi = tileInfo(heroTile, s, a)
    val rest = tiles.drop(1).take(3).map { tileInfo(it, s, a) }

    val fg = skinContent(skin, SkinRole.TILE)
    val muted = fg.copy(alpha = if (p.isLight) 0.62f else 0.70f)
    // A real numeric hero where the skin has one; otherwise the hero is the tile's own label.
    val heroValue: String
    val heroUnit: String?
    val heroCaption: String
    val heroProgress: Float
    when (heroTile) {
        HomeTile.FOCUS -> {
            heroValue = if (s.focusActive) DexBidi.clock(s.focusRemainingSecs / 60, s.focusRemainingSecs % 60, fa) else ""
            heroUnit = null
            heroCaption = if (fa) "تمرکز" else "FOCUS"
            heroProgress = if (s.focusActive) 1f else 0f
        }
        else -> {
            heroValue = ""
            heroUnit = null
            heroCaption = if (fa) "امروز" else "TODAY"
            heroProgress = 0.4f
        }
    }

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // ---------------------------------------------------------------- hero cell (1.5×)
        Column(
            modifier = Modifier
                .weight(1.5f)
                .defaultMinSize(minHeight = 120.dp)
                .skinSurface(skin, SkinRole.TILE, active = hi.active)
                .clickable(role = Role.Button, onClick = hi.onClick)
                .semantics(mergeDescendants = true) { contentDescription = hi.label; role = Role.Button }
                .padding(14.dp)
        ) {
            Text(
                heroCaption.uppercase(),
                color = muted,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = skinMono(skin)
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (heroValue.isNotEmpty()) {
                    Text(
                        heroValue,
                        color = fg,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        fontFamily = skinMono(skin)
                    )
                    val unitText = heroUnit
                    if (unitText != null) {
                        Text(
                            text = unitText as String,
                            color = muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = skinMono(skin),
                            modifier = Modifier.padding(start = 3.dp)
                        )
                    }
                } else {
                    Text(
                        hi.label,
                        color = fg,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = skinMono(skin)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                val on = (heroProgress.coerceIn(0f, 1f) * 5f + 0.5f).toInt()
                val tick = RoundedCornerShape(if (skin == DexSkin.ARCADE || skin == DexSkin.BRUTAL) 0.dp else 2.dp)
                repeat(5) { i ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(tick)
                            .background(if (i < on) p.primaryBright else p.border.copy(alpha = 0.45f))
                    )
                }
            }
        }
        // ---------------------------------------------------------------- small cells
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            rest.forEachIndexed { idx, ti ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .skinSurface(skin, SkinRole.TILE, active = ti.active)
                        .clickable(role = Role.Button, onClick = ti.onClick)
                        .semantics(mergeDescendants = true) { contentDescription = ti.label; role = Role.Button }
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    ti.icon(skinIconTint(skin, idx + 1, ti.active), 16.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        ti.label,
                        color = if (ti.active) skinIconTint(skin, idx + 1, true) else fg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
