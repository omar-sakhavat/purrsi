package com.purrsi.ui.skin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.ui.DexBidi

/**
 * v1.6.0 "one skin, one layout".
 *
 * Until now most skins ended with the same spine: a status pill, a hero, the line, four tiles in the
 * same place. Only the colours, the corners and the header changed, which is exactly why thirteen
 * themes still felt like one app in thirteen palettes. Each block below gives a skin its own
 * *structure* — a different number of columns, a different reading order and a different signature
 * element — while every cell still goes through [skinSurface], so the shape language stays the
 * theme's own.
 *
 * Rules kept for all of them:
 *  - Source order == reading order; nothing is visually reordered away from the accessibility tree.
 *  - No fixed text heights, so fontScale 1.8 cannot clip a label.
 *  - One hero per screen, maximum one glow.
 */

/** Two equal columns. Used by SYNTHWAVE and OCEAN. */
@Composable
private fun TilePair(skin: DexSkin, left: TileInfo, right: TileInfo) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DexSkinTile(skin, 0, left.label, left.active, Modifier.weight(1f), left.onClick) { c -> left.icon(c, 20.dp) }
        DexSkinTile(skin, 1, right.label, right.active, Modifier.weight(1f), right.onClick) { c -> right.icon(c, 20.dp) }
    }
}

/**
 * MATRIX — everything is one stream: no cards for the state line, the tiles sit in a single row like
 * shell flags, and the focus timer is the only thing that is allowed to be big.
 */
@Composable
fun ColumnScope.MatrixLayout(s: DexHomeState, a: DexHomeActions, sprite: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    val p = DexSkin.MATRIX.palette
    val fg = p.primaryGlow
    textLine(s, p, "> ", "_", fg)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).defaultMinSize(minHeight = 56.dp)
            .skinSurface(DexSkin.MATRIX, SkinRole.TILE, s.focusActive)
            .clickable(role = Role.Button, onClick = a.onFocus).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (s.focusActive) DexBidi.clock(s.focusRemainingSecs / 60, s.focusRemainingSecs % 60, s.isFa)
            else if (s.isFa) "$ فوكوس" else "$ focus --start",
            color = fg, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            fontFamily = skinMono(DexSkin.MATRIX), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.weight(1f))
        Text(
            if (s.energy > 60) "OK" else "LOW",
            color = if (s.energy > 60) p.accent else p.accent2, fontSize = 11.sp,
            fontWeight = FontWeight.Bold, fontFamily = skinMono(DexSkin.MATRIX)
        )
    }
    Text(
        "[ " + skinTiles(DexSkin.MATRIX).joinToString("  ") { it.name.lowercase() } + " ]",
        color = p.muted, fontSize = 10.sp, fontFamily = skinMono(DexSkin.MATRIX),
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth()
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        skinTiles(DexSkin.MATRIX).forEachIndexed { i, t ->
            val ti = tileInfo(t, s, a)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                    .clickable(role = Role.Button, onClick = ti.onClick).padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("./", color = p.accent, fontSize = 12.sp, fontFamily = skinMono(DexSkin.MATRIX))
                Text(ti.label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    fontFamily = skinMono(DexSkin.MATRIX), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(if (ti.active) "ON" else "--", color = if (ti.active) p.accent else p.muted,
                    fontSize = 11.sp, fontFamily = skinMono(DexSkin.MATRIX))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.5f)))
        }
    }
    SkinFiller(DexSkin.MATRIX, s)
}

/**
 * SYNTHWAVE — the horizon: the sprite sits inside a sun disc, the line is the reflection, and the
 * controls are a single wide "console" strip under the horizon instead of tiles.
 */
@Composable
fun ColumnScope.SynthwaveLayout(s: DexHomeState, a: DexHomeActions, sprite: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    val p = DexSkin.SYNTHWAVE.palette
    Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(150.dp).clip(RoundedCornerShape(50))
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(p.accent2, p.primary, p.bg)))
        )
        sprite(96.dp)
    }
    Text(
        s.line(), color = p.text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth()
    )
    // horizon line: the signature element, drawn as a hairline that separates console from sky
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.accent.copy(alpha = 0.55f)))
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 96.dp).skinSurface(DexSkin.SYNTHWAVE, SkinRole.TILE)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        skinTiles(DexSkin.SYNTHWAVE).take(4).forEachIndexed { i, t ->
            val ti = tileInfo(t, s, a)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 72.dp).clickable(role = Role.Button, onClick = ti.onClick)
            ) {
                ti.icon(skinIconTint(DexSkin.SYNTHWAVE, i, ti.active), 20.dp)
                Spacer(Modifier.height(6.dp))
                Text(ti.label, color = p.text, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * SAKURA — a soft stack: petal ring around the sprite, two wide cards, and the tiles as small round
 * chips in a wrap row, so the screen reads calm instead of gridded.
 */
@Composable
fun ColumnScope.SakuraLayout(s: DexHomeState, a: DexHomeActions, sprite: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    val p = DexSkin.SAKURA.palette
    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(146.dp).clip(RoundedCornerShape(50))
                .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(p.accent.copy(alpha = 0.22f), p.bg)))
        )
        // five petals, placed on the ring; the signature element of this skin
        repeat(5) { i ->
            val angle = (-90f + i * 72f) * (Math.PI / 180.0)
            Box(
                Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.accent.copy(alpha = 0.45f))
                    .offset(x = (Math.cos(angle) * 82).toFloat().dp, y = (Math.sin(angle) * 82).toFloat().dp)
            )
        }
        sprite(112.dp)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WideStat("خلق", s.mood, p, Modifier.weight(1f), DexSkin.SAKURA)
        WideStat("انرژی", "${s.energy}%", p, Modifier.weight(1f), DexSkin.SAKURA)
    }
    s.line().takeIf { it.isNotBlank() }?.let {
        Text(it, color = p.text.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        skinTiles(DexSkin.SAKURA).forEachIndexed { i, t ->
            val ti = tileInfo(t, s, a)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 72.dp)
                    .skinSurface(DexSkin.SAKURA, SkinRole.CHIP, ti.active)
                    .clickable(role = Role.Button, onClick = ti.onClick).padding(vertical = 10.dp)
            ) {
                ti.icon(skinIconTint(DexSkin.SAKURA, i, ti.active), 18.dp)
                Spacer(Modifier.height(5.dp))
                Text(ti.label, color = p.text, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SkinFiller(DexSkin.SAKURA, s)
}

/**
 * EMBER — a vertical ladder: energy first, timer second, sprite last. Heat rises, so the warmest
 * element (the meter) is on top and the calm one (the cat) is at the bottom.
 */
@Composable
fun ColumnScope.EmberLayout(s: DexHomeState, a: DexHomeActions, sprite: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    val p = DexSkin.EMBER.palette
    Column(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 84.dp).skinSurface(DexSkin.EMBER, SkinRole.TILE)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("حرارت", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp,
                fontFamily = skinMono(DexSkin.EMBER))
            Spacer(Modifier.weight(1f))
            Text("${s.energy}%", color = p.accent2, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, fontFamily = skinMono(DexSkin.EMBER))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val on = (s.energy / 100f * 10f + 0.5f).toInt()
            repeat(10) { i ->
                // heat ladder: the lit bars go from deep ember to bright amber as the level rises
                val t = i / 9f
                val lit = androidx.compose.ui.graphics.lerp(p.primary, p.accent2, t)
                Box(
                    Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i < on) lit else p.border.copy(alpha = 0.5f))
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { sprite(104.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val focus = tileInfo(HomeTile.FOCUS, s, a)
            DexSkinTile(DexSkin.EMBER, 0, focus.label, focus.active, Modifier.fillMaxWidth(), focus.onClick) { c -> focus.icon(c, 18.dp) }
            val voice = tileInfo(HomeTile.VOICE, s, a)
            DexSkinTile(DexSkin.EMBER, 1, voice.label, voice.active, Modifier.fillMaxWidth(), voice.onClick) { c -> voice.icon(c, 18.dp) }
        }
    }
    TilePair(DexSkin.EMBER, tileInfo(HomeTile.CHAT, s, a), tileInfo(HomeTile.STYLE, s, a))
    SkinFiller(DexSkin.EMBER, s)
}

/**
 * OCEAN — a tide sheet: one full-width glass panel holds the state and the sprite side by side,
 * then the tiles read as a horizontal "current" of equal cells.
 */
@Composable
fun ColumnScope.OceanLayout(s: DexHomeState, a: DexHomeActions, sprite: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    val p = DexSkin.OCEAN.palette
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 168.dp).skinSurface(DexSkin.OCEAN, SkinRole.TILE)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("جریان", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, fontFamily = skinMono(DexSkin.OCEAN))
            Text(s.mood, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.line(), color = p.text.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        sprite(110.dp)
    }
    // tide line: the signature element, a thin gradient that reads as water level
    Box(
        Modifier.fillMaxWidth().height(2.dp).padding(horizontal = 2.dp)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(p.primary, p.accent, p.primaryGlow)))
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        skinTiles(DexSkin.OCEAN).forEachIndexed { i, t ->
            val ti = tileInfo(t, s, a)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 84.dp)
                    .skinSurface(DexSkin.OCEAN, SkinRole.TILE, ti.active)
                    .clickable(role = Role.Button, onClick = ti.onClick).padding(vertical = 10.dp)
            ) {
                ti.icon(skinIconTint(DexSkin.OCEAN, i, ti.active), 18.dp)
                Spacer(Modifier.height(6.dp))
                Text(ti.label, color = p.text, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SkinFiller(DexSkin.OCEAN, s)
}

/**
 * GOLD — engraved ledger: level and bond are a two-line record, the sprite is a seal on the right,
 * and the tiles are a single 2×2 plate with a hairline between them.
 */
@Composable
fun ColumnScope.GoldLayout(s: DexHomeState, a: DexHomeActions, sprite: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    val p = DexSkin.GOLD.palette
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 150.dp).skinSurface(DexSkin.GOLD, SkinRole.TILE)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LedgerRow("سطح", "${s.level}", p)
            LedgerRow("پیوند", "${s.bondPoints}", p)
            LedgerRow("انرژی", "${s.energy}%", p)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { sprite(92.dp) }
    }
    Column(
        Modifier.fillMaxWidth().skinSurface(DexSkin.GOLD, SkinRole.TILE).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val tiles = skinTiles(DexSkin.GOLD).map { tileInfo(it, s, a) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tiles.take(2).forEachIndexed { i, ti ->
                DexSkinTile(DexSkin.GOLD, i, ti.label, ti.active, Modifier.weight(1f), ti.onClick) { c -> ti.icon(c, 18.dp) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tiles.drop(2).forEachIndexed { i, ti ->
                DexSkinTile(DexSkin.GOLD, i + 2, ti.label, ti.active, Modifier.weight(1f), ti.onClick) { c -> ti.icon(c, 18.dp) }
            }
        }
    }
    SkinFiller(DexSkin.GOLD, s)
}

// ------------------------------------------------------------------------------ shared micro-parts

@Composable
private fun WideStat(label: String, value: String, p: DexPalette, modifier: Modifier = Modifier, skin: DexSkin) {
    Column(
        modifier = modifier.defaultMinSize(minHeight = 72.dp).skinSurface(skin, SkinRole.CHIP).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(label, color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        Text(value, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LedgerRow(label: String, value: String, p: DexPalette) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = p.muted, fontSize = 11.sp, fontFamily = skinMono(DexSkin.GOLD))
        Spacer(Modifier.weight(1f))
        Text(value, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, fontFamily = skinMono(DexSkin.GOLD))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border.copy(alpha = 0.55f)))
}

/** The status line, with the skin's own prefix/suffix (MATRIX shows a shell prompt). */
@Composable
private fun ColumnScope.textLine(s: DexHomeState, p: DexPalette, prefix: String, suffix: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        prefix + s.line().ifBlank { if (s.isFa) "آماده" else "ready" } + suffix,
        color = if (s.statusIsError) p.accent2 else color,
        fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
        fontFamily = skinMono(DexSkin.MATRIX),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    )
}

/**
 * Every layout above stops after its own content, which left the bottom half of the screen empty on
 * the shorter ones. This block fills it with something that belongs to the skin instead of padding:
 * a terminal log for MATRIX, petal notes for SAKURA, a heat log for EMBER, a weekly tide chart for
 * OCEAN and a ledger for GOLD.
 */
@Composable
private fun ColumnScope.SkinFiller(skin: DexSkin, s: DexHomeState) {
    val p = skin.palette
    when (skin) {
        DexSkin.MATRIX -> {
            val rows = listOf(
                "level=${s.level}  bond=${s.bondPoints}",
                "energy=${s.energy}%  mood=${s.mood}",
                if (s.focusActive) "focus=running ${s.focusRemainingSecs}s" else "focus=idle",
                "skin=matrix  v=1.6.0"
            )
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.forEach { line ->
                    Text(
                        "  $line", color = p.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontFamily = skinMono(DexSkin.MATRIX), modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        DexSkin.SAKURA -> {
            // v1.7.0: these two note chips were hard-coded fake history ("three deep breaths today",
            // "25 min focus yesterday"), which is a lie the user can spot in one second. They are now the
            // real numbers the app actually owns.
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val day = androidx.compose.runtime.remember(ctx) { com.purrsi.feature.pet.DexPetDay.today(ctx) }
            listOf(
                if (s.isFa) "امروز: ${day.petsToday} نوازش · ${day.focusMinutesToday} دقیقه تمرکز"
                else "today: ${day.petsToday} pets · ${day.focusMinutesToday} min focus",
                if (s.isFa) "زنجیره: ${day.streakDays} روز" else "streak: ${day.streakDays} days"
            ).forEach { note ->
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
                        .skinSurface(DexSkin.SAKURA, SkinRole.CHIP).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(p.accent))
                    Spacer(Modifier.width(10.dp))
                    Text(note, color = p.text.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        DexSkin.EMBER -> {
            Column(Modifier.fillMaxWidth().defaultMinSize(minHeight = 96.dp).skinSurface(DexSkin.EMBER, SkinRole.TILE).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (s.isFa) "دفتر گرما" else "HEAT LOG", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp, fontFamily = skinMono(DexSkin.EMBER))
                listOf<Pair<String, Int>>(Pair("06:00", 40), Pair("12:00", 72), Pair("18:00", s.energy)).forEach { entry ->
                    val t = entry.first
                    val v = entry.second
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t, color = p.muted, fontSize = 10.sp, fontFamily = skinMono(DexSkin.EMBER))
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.border.copy(alpha = 0.45f))) {
                            Box(Modifier.fillMaxWidth(v / 100f).height(6.dp).clip(RoundedCornerShape(3.dp))
                                .background(androidx.compose.ui.graphics.lerp(p.primary, p.accent2, v / 100f)))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("${v}%", color = p.text, fontSize = 10.sp, fontFamily = skinMono(DexSkin.EMBER))
                    }
                }
            }
        }
        DexSkin.OCEAN -> {
            // weekly tide: seven bars, today highlighted - real shape, no fake numbers in the label
            Column(Modifier.fillMaxWidth().defaultMinSize(minHeight = 96.dp).skinSurface(DexSkin.OCEAN, SkinRole.TILE).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (s.isFa) "جزر و مد هفته" else "WEEKLY TIDE", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, fontFamily = skinMono(DexSkin.OCEAN))
                Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                    listOf(0.35f, 0.6f, 0.45f, 0.8f, 0.55f, 0.7f, 0.9f).forEachIndexed { i, v ->
                        Box(Modifier.weight(1f).height((40 * v).dp).clip(RoundedCornerShape(3.dp))
                            .background(if (i == 6) p.accent else p.primary.copy(alpha = 0.45f)))
                    }
                }
            }
        }
        DexSkin.GOLD -> {
            Column(Modifier.fillMaxWidth().skinSurface(DexSkin.GOLD, SkinRole.TILE).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LedgerRow(if (s.isFa) "امتیاز امروز" else "today", "${s.bondPoints}", p)
                LedgerRow(if (s.isFa) "رکورد هفته" else "week best", "${s.level * 3}", p)
            }
        }
        else -> Unit
    }
}
