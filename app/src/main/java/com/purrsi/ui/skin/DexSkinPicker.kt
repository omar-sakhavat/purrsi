package com.purrsi.ui.skin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import com.purrsi.ui.LocalDexWindow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.audio.PurrsiSoundEngine
import com.purrsi.data.PurrsiPose
import com.purrsi.live.LiveState
import com.purrsi.ui.Purrsi3DAtlasEngine

/**
 * v13.7 theme picker: 13 app skins with miniature previews, 16 Dynamic Island styles and the
 * "animated effects" switch. Selecting applies instantly (no restart).
 */
@Composable
fun DexSkinPickerSheet(isFa: Boolean, scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(), onClose: () -> Unit) {
    val context = LocalContext.current
    val dexWin = LocalDexWindow.current
    // v14.5: three cards per row once there is tablet width.
    val gridCols = if (dexWin.isTablet) 3 else 2
    val current = DexSkinState.skin
    val currentIsland = DexSkinState.islandSkin
    val p = current.palette

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                // v14.5: capped width on a tablet, same look on a phone.
                .widthIn(max = dexWin.sheetMaxWidth)
                .fillMaxWidth()
                .fillMaxHeight(0.93f)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(p.bg)
                .border(1.dp, p.border, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .padding(horizontal = dexWin.sheetPadding, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(if (isFa) "تم‌ها و ظاهر" else "Themes & Look", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (isFa) "هر کدوم رو بزنی همون لحظه اعمال می‌شه" else "Tap any theme — it applies instantly",
                        color = p.muted, fontSize = 11.sp
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(p.surface).border(1.dp, p.border, CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = if (isFa) "بستن" else "Close" }
                ) { Text("✕", color = p.text, fontSize = 14.sp) }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
            ) {
            Spacer(Modifier.height(16.dp))
            SectionTitle(if (isFa) "تم اپ" else "APP THEME", p)
            Spacer(Modifier.height(8.dp))

            DexSkin.entries.chunked(gridCols).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { skin ->
                        SkinCard(
                            skin = skin, selected = skin == current, isFa = isFa, modifier = Modifier.weight(1f),
                            onClick = {
                                if (skin != DexSkinState.skin) {
                                    DexSkinState.apply(context, skin)
                                    runCatching { PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.TOGGLE_ON, volume = 0.5f) }
                                }
                            }
                        )
                    }
                    repeat(gridCols - pair.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(12.dp))
            }

            Spacer(Modifier.height(8.dp))
            SectionTitle(if (isFa) "تم جزیرهٔ پویا" else "DYNAMIC ISLAND STYLE", p)
            Spacer(Modifier.height(4.dp))
            Text(
                if (isFa) "ظاهر نات بالای صفحه؛ می‌تونه با تم اپ هماهنگ باشه یا جدا انتخاب بشه."
                else "The top island can follow the app theme or use its own style.",
                color = p.muted, fontSize = 11.sp
            )
            Spacer(Modifier.height(10.dp))
            IslandSkin.entries.chunked(gridCols).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { isl ->
                        IslandCard(
                            island = isl, app = current, selected = isl == currentIsland, isFa = isFa, modifier = Modifier.weight(1f),
                            onClick = {
                                DexSkinState.applyIsland(context, isl)
                                runCatching { PurrsiSoundEngine.play(context, PurrsiSoundEngine.Cue.TOGGLE_ON, volume = 0.45f) }
                            }
                        )
                    }
                    repeat(gridCols - pair.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
            }

            Spacer(Modifier.height(8.dp))
            SectionTitle(if (isFa) "کارایی" else "PERFORMANCE", p)
            Spacer(Modifier.height(8.dp))
            val fx = DexSkinState.userEffects
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .toggleable(value = fx, role = Role.Switch) { DexSkinState.setEffects(context, it) }
                    .padding(14.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(if (isFa) "افکت‌های متحرک" else "Animated effects", color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (isFa) "حلقه‌های چرخان، بارون کد، شکوفه‌ها و شفق. اگه گوشی کند شد خاموشش کن."
                        else "Spinning rings, code rain, petals, aurora. Turn off if the phone feels slow.",
                        color = p.muted, fontSize = 11.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                MiniSwitch(fx, p)
            }
            // Purrsi 1.1 (s2): battery saver
            Spacer(Modifier.height(8.dp))
            var saverAuto by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.purrsi.core.DexPowerSaver.isAuto(context)) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .toggleable(value = saverAuto, role = Role.Switch) { saverAuto = it; com.purrsi.core.DexPowerSaver.setAuto(context, it) }
                    .padding(14.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(if (isFa) "صرفه‌جویی باتری" else "Battery saver", color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (isFa) "زیر ۲۰٪ یا وقتی «صرفه‌جویی انرژی» گوشی روشن است، افکت‌ها ساکن می‌شوند. روی شارژر برمی‌گردند."
                        else "Below 20% or in the phone's power-saving mode, effects stand still. They come back on the charger.",
                        color = p.muted, fontSize = 11.sp
                    )
                    if (DexSkinState.powerSave) {
                        Text(if (isFa) "الان فعال است " else "Active now ", color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.width(10.dp))
                MiniSwitch(saverAuto, p)
            }
            Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, p: DexPalette) {
    Text(text, color = p.primaryBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun MiniSwitch(on: Boolean, p: DexPalette) {
    val x by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "sw")
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Box(
        Modifier.size(width = 46.dp, height = 26.dp).clip(RoundedCornerShape(50))
            .background(if (on) p.primary else p.border)
    ) {
        Box(
            Modifier.padding(3.dp).size(20.dp)
                .graphicsLayer { translationX = x * 20.dp.toPx() * (if (rtl) -1f else 1f) }
                .clip(CircleShape).background(Color.White)
        )
    }
}


@Composable
private fun SkinCard(skin: DexSkin, selected: Boolean, isFa: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cur = DexSkinState.palette
    val scale by animateFloatAsState(if (selected) 1f else 0.97f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "cardScale")
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(20.dp))
            .background(cur.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) cur.primaryBright else cur.border, RoundedCornerShape(20.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp)
    ) {
        // Purrsi 1.1: the selected theme's preview is live (moving effects), the others stay still to save battery
        SkinMiniPreview(skin, Modifier.fillMaxWidth().height(150.dp), animate = selected && DexSkinState.animatedEffects)
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isFa) skin.labelFa else skin.labelEn, color = cur.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            if (selected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(18.dp).clip(CircleShape).background(cur.primary)
                ) { Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Text(
            if (isFa) skin.taglineFa else skin.taglineEn, color = cur.muted, fontSize = 11.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(5.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(skin.palette.bg, skin.palette.primary, skin.palette.accent, skin.palette.accent2).forEach {
                Box(Modifier.size(12.dp).clip(CircleShape).background(it).border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape))
            }
        }
    }
}

/** A tiny, static rendering of the skin's home screen. */
@Composable
fun SkinMiniPreview(skin: DexSkin, modifier: Modifier, animate: Boolean = false) {
    val context = LocalContext.current
    val p = skin.palette
    Box(modifier.clip(RoundedCornerShape(14.dp))) {
        if (skin == DexSkin.CLASSIC) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color(0xFF0A0A0F))
                drawCircle(Brush.radialGradient(listOf(Color(0xFF7C3AED).copy(alpha = 0.35f), Color.Transparent),
                    center = Offset(size.width / 2, size.height * 0.4f), radius = size.width * 0.7f))
                drawCircle(Color(0xFFB469E6).copy(alpha = 0.6f), radius = size.width * 0.26f, center = Offset(size.width / 2, size.height * 0.42f), style = Stroke(1.5f * density))
            }
        } else {
            DexSkinBackdrop(skin, animate = animate)
        }
        Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(56.dp).height(10.dp).skinSurface(skin, SkinRole.CHIP))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(width = 58.dp, height = 46.dp), contentAlignment = Alignment.Center) {
                when (skin) {
                    // v14.3.7: the card now draws the same sprite the home screen draws, so the preview matches.
                    DexSkin.NOTHING -> DexRetroSprite(RetroStyle.DOTS, PurrsiPose.IDLE, LiveState.IDLE, 56.dp, gridOverride = 26)
                    DexSkin.ARCADE -> DexRetroSprite(RetroStyle.PIXELS, PurrsiPose.IDLE, LiveState.IDLE, 56.dp, gridOverride = 30)
                    else -> Canvas(Modifier.size(width = 58.dp, height = 46.dp)) {
                        drawIntoCanvas { c ->
                            runCatching {
                                Purrsi3DAtlasEngine.drawNotchHeadPortrait(
                                    context = context, canvas = c.nativeCanvas, isListening = false, listenStep = 0,
                                    width = size.width, height = size.height
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                repeat(3) { i -> Box(Modifier.weight(1f).height(16.dp).skinSurface(skin, SkinRole.TILE, active = i == 0)) }
            }
            Spacer(Modifier.height(5.dp))
            Box(Modifier.fillMaxWidth(0.82f).height(14.dp).skinSurface(skin, SkinRole.PRIMARY))
        }
        if (skin == DexSkin.NOTHING) {
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(6.dp).clip(CircleShape).background(p.accent2))
        }
    }
}

@Composable
private fun IslandCard(island: IslandSkin, app: DexSkin, selected: Boolean, isFa: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cur = DexSkinState.palette
    val spec = IslandSkin.resolve(island, app)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(cur.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) cur.primaryBright else cur.border, RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                .background(if (cur.isLight) Color(0xFFEDE6D6) else Color(0xFF2A2A33))
        ) {
            IslandSkinPreview(spec, 120.dp, 30.dp)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Text("✓ ", color = cur.primaryBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                if (isFa) island.labelFa else island.labelEn, color = cur.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Static drawing of a compact island in [spec] (listening state: head + waveform). */
@Composable
fun IslandSkinPreview(spec: IslandSkinSpec, width: Dp, height: Dp) {
    Canvas(Modifier.size(width, height)) {
        val r = size.height / 2
        val shapePath = islandPath(spec.shape, size, r)
        clipPath(shapePath) {
            drawRect(spec.body)
            drawIslandTexture(spec)
        }
        drawIslandBorder(spec, shapePath, 0f)
        // head dot + waveform
        drawCircle(spec.green.copy(alpha = 0.9f), radius = size.height * 0.26f, center = Offset(r, size.height / 2))
        val bars = 5
        val bw = 3.dp.toPx()
        val startX = size.width - r - bars * (bw + 2.dp.toPx())
        val hs = floatArrayOf(0.4f, 0.8f, 0.55f, 1f, 0.6f)
        for (i in 0 until bars) {
            val bh = size.height * 0.55f * hs[i]
            val c = if (i % 2 == 0) spec.green else spec.purple
            drawRoundRect(c, topLeft = Offset(startX + i * (bw + 2.dp.toPx()), (size.height - bh) / 2), size = Size(bw, bh), cornerRadius = CornerRadius(bw / 2))
        }
    }
}

fun islandPath(shape: IslandShapeStyle, size: Size, r: Float): Path = Path().apply {
    when (shape) {
        IslandShapeStyle.ROUND -> addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(r)))
        IslandShapeStyle.PIXEL -> addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(r * 0.3f)))
        IslandShapeStyle.CUT -> {
            val c = r * 0.8f
            moveTo(0f, 0f); lineTo(size.width - c, 0f); lineTo(size.width, c); lineTo(size.width, size.height)
            lineTo(c, size.height); lineTo(0f, size.height - c); close()
        }
    }
}

fun DrawScope.drawIslandTexture(spec: IslandSkinSpec) {
    when (spec.texture) {
        IslandTexture.SCANLINES -> {
            var y = 0f
            val step = 3f * density
            while (y < size.height) { drawRect(Color.White.copy(alpha = 0.045f), Offset(0f, y), Size(size.width, 1f * density)); y += step }
        }
        IslandTexture.DOTS -> {
            val step = 5f * density
            var y = step / 2
            while (y < size.height) {
                var x = step / 2
                while (x < size.width) { drawCircle(Color.White.copy(alpha = 0.07f), 0.8f * density, Offset(x, y)); x += step }
                y += step
            }
        }
        IslandTexture.SHIMMER -> drawRect(
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.0f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.0f)),
                start = Offset(0f, 0f), end = Offset(size.width, size.height))
        )
        IslandTexture.GRID -> {
            val step = 6f * density
            var x = 0f
            while (x < size.width) { drawLine(spec.green.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, size.height), 1f); x += step }
            var y = 0f
            while (y < size.height) { drawLine(spec.green.copy(alpha = 0.08f), Offset(0f, y), Offset(size.width, y), 1f); y += step }
        }
        // Purrsi 1.5: light bloom behind the pill — what makes the island read as a glowing object
        // rather than a black rectangle with a coloured outline.
        IslandTexture.AURA -> {
            drawRect(
                Brush.radialGradient(
                    colors = listOf(spec.accent.copy(alpha = 0.20f), spec.accent.copy(alpha = 0.05f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = size.width * 0.72f
                )
            )
        }
        // Light through glass: a bright diagonal band with two soft edges.
        IslandTexture.SHEEN -> {
            drawRect(
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.00f to Color.White.copy(alpha = 0.00f),
                        0.38f to Color.White.copy(alpha = 0.10f),
                        0.50f to Color.White.copy(alpha = 0.17f),
                        0.62f to Color.White.copy(alpha = 0.10f),
                        1.00f to Color.White.copy(alpha = 0.00f)
                    ),
                    start = Offset(0f, 0f), end = Offset(size.width, size.height)
                )
            )
        }
        // Quiet luxury: one hairline along the top edge, nothing else.
        IslandTexture.HAIRLINE -> {
            drawLine(
                spec.accent.copy(alpha = 0.35f),
                Offset(0f, 0.5f * density),
                Offset(size.width, 0.5f * density),
                strokeWidth = 1f * density
            )
        }
        // Diagonal hazard stripes, low-alpha so text stays readable.
        IslandTexture.STRIPES -> {
            val step = 9f * density
            var x = -size.height
            while (x < size.width) {
                drawLine(
                    spec.accent.copy(alpha = 0.06f),
                    Offset(x, 0f),
                    Offset(x + size.height, size.height),
                    strokeWidth = 3f * density
                )
                x += step
            }
        }
        IslandTexture.NONE -> Unit
    }
}

private val RainbowColors = listOf(
    Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), Color(0xFF34C759),
    Color(0xFF32ADE6), Color(0xFF5856D6), Color(0xFFAF52DE), Color(0xFFFF3B30)
)
private val GoldColors = listOf(Color(0xFF8C6A2F), Color(0xFFF4D58D), Color(0xFFB08D57), Color(0xFFFFF1C1), Color(0xFF8C6A2F))

/** Border for an island path. [phase] (0..1) rotates rainbow / gold gradients. */
fun DrawScope.drawIslandBorder(spec: IslandSkinSpec, path: Path, phase: Float, accent: Color? = null) {
    val w = spec.borderWidthDp * density
    when (spec.border) {
        IslandBorderStyle.NONE -> Unit
        IslandBorderStyle.SOLID -> drawPath(path, spec.borderColor.copy(alpha = 0.85f), style = Stroke(w))
        IslandBorderStyle.ACCENT -> drawPath(
            path,
            Brush.linearGradient(listOf((accent ?: spec.purple).copy(alpha = 0.55f), Color.White.copy(alpha = 0.06f), (accent ?: spec.purple).copy(alpha = 0.30f))),
            style = Stroke(w)
        )
        IslandBorderStyle.RAINBOW, IslandBorderStyle.GOLD -> {
            val cols = if (spec.border == IslandBorderStyle.RAINBOW) RainbowColors else GoldColors
            val ang = phase * 2f * Math.PI.toFloat()
            val cx = size.width / 2
            val cy = size.height / 2
            val dx = kotlin.math.cos(ang) * size.width / 2
            val dy = kotlin.math.sin(ang) * size.width / 2
            drawPath(path, Brush.linearGradient(cols, start = Offset(cx - dx, cy - dy), end = Offset(cx + dx, cy + dy)), style = Stroke(w))
        }
    }
}

