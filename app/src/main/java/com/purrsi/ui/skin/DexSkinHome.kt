package com.purrsi.ui.skin

import android.content.Context
import android.os.BatteryManager
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.R
import com.purrsi.live.LiveState
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexIconBolt
import com.purrsi.ui.DexIconChat
import com.purrsi.ui.DexIconClock
import com.purrsi.ui.DexIconCopy
import com.purrsi.ui.DexIconCrown
import com.purrsi.ui.DexIconGrid
import com.purrsi.ui.DexIconMic
import com.purrsi.ui.DexIconPause
import com.purrsi.ui.DexIconPaw
import com.purrsi.ui.DexIconPlay
import com.purrsi.ui.DexIconSearch
import com.purrsi.ui.DexIconSend
import com.purrsi.ui.DexIconSettings
import com.purrsi.ui.DexIconStop
import com.purrsi.data.PurrsiPose
import kotlinx.coroutines.delay
import java.util.Calendar

/*
 * v13.7.1 "skin fidelity": every skin now owns its header, tab bar, home layout and dock, built 1:1 from the
 * approved mockups (Purrsi-UI-Concepts.html). Latin display text uses the mockup fonts (Orbitron, Press Start 2P,
 * Space Mono); Persian always stays in Vazirmatn.
 */

object DexSkinFonts {
    val orbitron = FontFamily(
        Font(R.font.orbitron_var, FontWeight.Normal),
        Font(R.font.orbitron_var, FontWeight.Bold),
        Font(R.font.orbitron_var, FontWeight.Black)
    )
    val pixel = FontFamily(Font(R.font.press_start_2p, FontWeight.Normal))
    val mono = FontFamily(
        Font(R.font.space_mono_regular, FontWeight.Normal),
        Font(R.font.space_mono_bold, FontWeight.Bold)
    )
}

/** Everything the skinned home needs to draw. */
class DexHomeState(
    val liveState: LiveState,
    val isSpeechDetected: Boolean,
    val statusLabel: String,
    val statusIsError: Boolean,
    val speech: String?,
    val mood: String,
    val energy: Int,
    val level: Int,
    val bondPoints: Int,
    val focusRemainingSecs: Int,
    val styleLabel: String,
    val styleActive: Boolean,
    val catInsideNotch: Boolean,
    val petActive: Boolean,
    val voiceRunning: Boolean,
    val hasOverlayPermission: Boolean,
    val pose: PurrsiPose,
    val isFa: Boolean,
    val amplitude: () -> Float
) {
    val focusActive: Boolean get() = focusRemainingSecs > 0
    val live: Boolean get() = liveState == LiveState.LISTENING || liveState == LiveState.SPEAKING || liveState == LiveState.THINKING
}

class DexHomeActions(
    val onMic: () -> Unit,
    val onChat: () -> Unit,
    val onFocus: () -> Unit,
    val onStyle: () -> Unit,
    val onClipboard: () -> Unit,
    val onIsland: () -> Unit,
    val onForceSend: () -> Unit,
    val onOverlayPerm: () -> Unit,
    val onPet: () -> Unit,
    val onStudio: () -> Unit
)

enum class HomeTile { VOICE, CHAT, FOCUS, STYLE, CLIPBOARD, ISLAND }

private class TileInfo(val label: String, val active: Boolean, val onClick: () -> Unit, val icon: @Composable (Color, Dp) -> Unit)

private fun tileInfo(t: HomeTile, s: DexHomeState, a: DexHomeActions): TileInfo {
    val fa = s.isFa
    return when (t) {
        HomeTile.VOICE -> TileInfo(if (fa) "صدا" else "Voice", s.voiceRunning, a.onMic) { c, d ->
            if (s.voiceRunning) DexIconStop(size = d, tint = c) else DexIconMic(size = d, tint = c)
        }
        HomeTile.CHAT -> TileInfo(if (fa) "فرمان" else "Command", false, a.onChat) { c, d -> DexIconChat(size = d, tint = c) }
        HomeTile.FOCUS -> TileInfo(
            if (s.focusActive) DexBidi.clock(s.focusRemainingSecs / 60, s.focusRemainingSecs % 60, fa) else if (fa) "تمرکز" else "Focus",
            s.focusActive, a.onFocus
        ) { c, d -> DexIconClock(size = d, tint = c) }
        HomeTile.STYLE -> TileInfo(s.styleLabel, s.styleActive, a.onStyle) { c, d -> DexIconCrown(size = d, tint = c) }
        HomeTile.CLIPBOARD -> TileInfo(if (fa) "کلیپ‌بورد" else "Clipboard", false, a.onClipboard) { c, d -> DexIconCopy(size = d, tint = c) }
        HomeTile.ISLAND -> TileInfo(
            if (s.catInsideNotch) (if (fa) "پایین" else "Drop") else (if (fa) "جزیره" else "Island"),
            s.catInsideNotch, a.onIsland
        ) { c, d -> PillIcon(c, d) }
    }
}

/** Which quick tiles a skin shows (exactly as in its mockup). */
fun skinTiles(skin: DexSkin): List<HomeTile> = when (skin) {
    DexSkin.GLASS -> listOf(HomeTile.VOICE, HomeTile.CHAT, HomeTile.STYLE, HomeTile.CLIPBOARD)
    DexSkin.HOLO, DexSkin.SYNTHWAVE, DexSkin.MATRIX, DexSkin.SAKURA -> listOf(HomeTile.CHAT, HomeTile.FOCUS, HomeTile.STYLE, HomeTile.ISLAND)
    else -> listOf(HomeTile.VOICE, HomeTile.CHAT, HomeTile.FOCUS, HomeTile.STYLE)
}

@Composable
private fun PillIcon(c: Color, d: Dp) {
    Canvas(Modifier.size(d)) {
        val h = size.height * 0.42f
        drawRoundRect(c, topLeft = Offset(0f, (size.height - h) / 2), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2), style = Stroke(1.6.dp.toPx()))
        drawCircle(c, radius = h * 0.22f, center = Offset(size.width * 0.72f, size.height / 2))
    }
}

// ================================================================================================
// Small data helpers
// ================================================================================================
@Composable
private fun rememberBatteryPercent(): Int {
    val context = LocalContext.current
    val v by produceState(initialValue = readBattery(context)) {
        while (true) {
            delay(60_000L)
            value = readBattery(context)
        }
    }
    return v
}

/** v14.3.6: falls back to the sticky battery broadcast; -1 = unknown (shown as «–», never a fake «0»). */
private fun readBattery(context: Context): Int {
    val prop = runCatching {
        (context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    }.getOrDefault(-1)
    if (prop in 1..100) return prop
    val sticky = runCatching {
        context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.let { i ->
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (l >= 0) l * 100 / sc else -1
        } ?: -1
    }.getOrDefault(-1)
    return when {
        sticky in 0..100 -> sticky
        prop == 0 -> 0
        else -> -1
    }
}

private fun batteryLabel(b: Int, isFa: Boolean): String = if (b < 0) "–" else if (isFa) DexBidi.num(b, true) else "$b"

private val FaWeekdays = arrayOf("یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه")

/** Gregorian → Jalali (jalaali algorithm). Returns [y, m, d]. */
fun gregorianToJalali(gy: Int, gm: Int, gd: Int): IntArray {
    val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
    val gy2 = if (gm > 2) gy + 1 else gy
    var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
    var jy = -1595 + 33 * (days / 12053)
    days %= 12053
    jy += 4 * (days / 1461)
    days %= 1461
    if (days > 365) {
        jy += (days - 1) / 365
        days = (days - 1) % 365
    }
    val jm = if (days < 186) 1 + days / 31 else 7 + (days - 186) / 30
    val jd = 1 + if (days < 186) days % 31 else (days - 186) % 30
    return intArrayOf(jy, jm, jd)
}

private fun dateLine(isFa: Boolean): String {
    val c = Calendar.getInstance()
    return if (isFa) {
        val j = gregorianToJalali(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        val month = com.purrsi.feature.today.DexCalendar.monthName(j[1], com.purrsi.feature.today.DexCalendar.preferAfghan)
        "${FaWeekdays[c.get(Calendar.DAY_OF_WEEK) - 1]} · ${DexBidi.num(j[2], true)} $month"
    } else {
        java.text.SimpleDateFormat("EEE · d MMM", java.util.Locale.US).format(c.time).uppercase()
    }
}

private fun greeting(isFa: Boolean): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        h in 5..11 -> if (isFa) "صبح بخیر" else "Good morning"
        h in 12..16 -> if (isFa) "ظهر بخیر" else "Good afternoon"
        h in 17..20 -> if (isFa) "عصر بخیر" else "Good evening"
        else -> if (isFa) "شب بخیر" else "Good night"
    }
}

private fun sendMediaPlayPause(context: Context) {
    runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val now = android.os.SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
    }
}

/** What Purrsi is "saying" right now: his reply, else the live status. */
private fun DexHomeState.line(): String = speech?.takeIf { it.isNotBlank() } ?: statusLabel

// ================================================================================================
// HEADER (brand row) + TAB ROW
// ================================================================================================
@Composable
fun DexSkinHeader(
    skin: DexSkin,
    isFa: Boolean,
    level: Int,
    hasKey: Boolean,
    onSettings: () -> Unit,
    onStudio: () -> Unit
) {
    val p = skin.palette
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380 || LocalDensity.current.fontScale > 1.15f
    if (compact) {
        CompactSkinHeader(skin, isFa, onSettings, onStudio)
    } else when (skin) {
        DexSkin.CYBER -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).clip(CutCornerShape(topEnd = 12.dp, bottomStart = 12.dp)).background(p.accent2).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)
            ) { DexIconPaw(size = 20.dp, tint = Color.Black) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                GlitchTitle("PURRSI", 30, listOf(Color(0xFFFCEE0A), Color(0xFF3DFFB0), Color(0xFFFF2A6D)))
                Text("NEURAL COMPANION v${dexShortVersion()}", color = p.accent.copy(alpha = 0.75f), fontSize = 8.5.sp, letterSpacing = 3.sp, fontFamily = DexSkinFonts.mono)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).clip(CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)).background(p.accent.copy(alpha = 0.06f))
                    .border(1.5.dp, p.accent, CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
            ) { DexIconSettings(size = 19.dp, tint = p.accent) }
        }
        DexSkin.GLASS -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(greeting(isFa), color = Color.White.copy(alpha = 0.62f), fontSize = 13.sp)
                Text(if (isFa) "پرسی" else "Purrsi", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(50.dp).glassBox(CircleShape).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
            ) { DexIconSettings(size = 20.dp, tint = Color.White) }
        }
        DexSkin.NOTHING -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("PURRSI", color = Color.White, fontSize = 15.sp, letterSpacing = 3.sp, fontFamily = DexSkinFonts.mono, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text("( ${dexShortVersion()} )", color = Color(0xFF7A7A7A), fontSize = 13.sp, fontFamily = DexSkinFonts.mono)
            if (hasKey) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFD71921)))
            }
            Spacer(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).clip(CircleShape).border(1.dp, Color(0xFF3A3A3A), CircleShape).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
            ) { DexIconSettings(size = 18.dp, tint = Color.White) }
        }
        DexSkin.ARCADE -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).pixelBox(Color(0xFFB8324F)).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
            ) { DexIconSettings(size = 17.dp, tint = Color.White) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    "PURRSI", color = Color(0xFFFFD23F), fontSize = 21.sp, fontFamily = DexSkinFonts.pixel,
                    style = TextStyle(shadow = Shadow(Color(0xFFB8324F), Offset(5f, 5f), 0f))
                )
                Spacer(Modifier.height(4.dp))
                Text("QUEST", color = Color(0xFF3DDC97), fontSize = 10.sp, fontFamily = DexSkinFonts.pixel, letterSpacing = 3.sp)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).pixelBox(Color(0xFFB8324F)).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)
            ) { Text("LV" + level.coerceIn(0, 99), color = Color.White, fontSize = 8.sp, fontFamily = DexSkinFonts.pixel) }
        }
        DexSkin.BRUTAL -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 4.dp, bottom = 4.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(50.dp).brutalBox(Color.White, radius = 15.dp, offset = 4.dp).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
            ) { DexIconSettings(size = 20.dp, tint = Ink) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(if (isFa) "پرسی" else "Purrsi", color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Black)
                Text(
                    if (isFa) "آنلاین" else "ONLINE", color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = (-2).dp).graphicsLayer { rotationZ = -10f }
                        .brutalBox(Color(0xFFB8FF3C), radius = 8.dp, offset = 2.dp, stroke = 2.dp).padding(horizontal = 7.dp, vertical = 1.dp)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(50.dp).brutalBox(Color(0xFFFF5CA8), radius = 15.dp, offset = 4.dp).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)
            ) { DexIconPaw(size = 20.dp, tint = Ink) }
        }
        DexSkin.HOLO -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            HoloSquare(if (isFa) "تنظیمات" else "Settings", onSettings) { DexIconSettings(size = 18.dp, tint = p.primaryBright) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    "D·E·X·T·E·R", color = p.primaryBright, fontSize = 19.sp, fontFamily = DexSkinFonts.orbitron, fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp, style = TextStyle(shadow = Shadow(p.primaryBright.copy(alpha = 0.8f), Offset.Zero, 18f))
                )
                Text(if (isFa) "دستیار هوشمند شخصی" else "PERSONAL AI ASSISTANT", color = p.primaryBright.copy(alpha = 0.6f), fontSize = 10.sp)
            }
            HoloSquare(if (isFa) "استودیو" else "Studio", onStudio) { DexIconGrid(size = 18.dp, tint = p.primaryBright) }
        }
        DexSkin.SYNTHWAVE -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)) {
                DexIconSettings(size = 18.dp, tint = p.accent)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    "PURRSI", fontSize = 28.sp, fontFamily = DexSkinFonts.orbitron, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
                    style = TextStyle(
                        brush = Brush.verticalGradient(listOf(Color(0xFFFDE047), Color(0xFFFB923C), Color(0xFFDB2777))),
                        shadow = Shadow(Color(0xFFDB2777).copy(alpha = 0.8f), Offset.Zero, 22f)
                    )
                )
                Text("OUTRUN · 1986", color = p.accent, fontSize = 9.sp, fontFamily = DexSkinFonts.mono, letterSpacing = 4.sp)
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)) {
                DexIconPaw(size = 18.dp, tint = p.accent)
            }
        }
        DexSkin.MATRIX -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)) {
                DexIconSettings(size = 17.dp, tint = p.primaryGlow)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                val cursor = rememberPulse(DexSkinState.animatedEffects, 520, 0f, 1f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("> PURRSI", color = p.primaryGlow, fontSize = 21.sp, fontFamily = DexSkinFonts.mono, fontWeight = FontWeight.Bold,
                        style = TextStyle(shadow = Shadow(p.primaryBright, Offset.Zero, 14f)))
                    Box(Modifier.padding(start = 3.dp).size(width = 10.dp, height = 20.dp).graphicsLayer { alpha = if (cursor() > 0.5f) 1f else 0f }.background(p.primaryGlow))
                }
                Text("wake up, neo…", color = p.primaryBright.copy(alpha = 0.6f), fontSize = 10.sp, fontFamily = DexSkinFonts.mono)
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)) {
                DexIconPaw(size = 17.dp, tint = p.primaryGlow)
            }
        }
        DexSkin.SAKURA -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)) {
                DexIconSettings(size = 18.dp, tint = p.primaryGlow)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(if (isFa) "پرسی" else "Purrsi", color = Color(0xFFFCE7F3), fontSize = 28.sp, fontWeight = FontWeight.Black,
                    style = TextStyle(shadow = Shadow(Color(0xFFF472B6).copy(alpha = 0.7f), Offset.Zero, 20f)))
                Text(if (isFa) "باغ آرام" else "Quiet garden", color = p.primaryGlow.copy(alpha = 0.8f), fontSize = 11.sp)
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)) {
                DexIconPaw(size = 18.dp, tint = p.primaryGlow)
            }
        }
        DexSkin.EMBER -> WarmSkinHeader(skin, isFa, onSettings, onStudio)
        DexSkin.OCEAN -> OceanSkinHeader(skin, isFa, onSettings, onStudio)
        DexSkin.GOLD -> GoldSkinHeader(skin, isFa, onSettings, onStudio)
        DexSkin.CLASSIC -> Unit
    }
}

@Composable
private fun WarmSkinHeader(skin: DexSkin, isFa: Boolean, onSettings: () -> Unit, onStudio: () -> Unit) {
    val p = skin.palette
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(p.primaryBright.copy(alpha = 0.10f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
        ) { DexIconSettings(size = 18.dp, tint = p.primaryGlow) }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Text(
                if (isFa) "پرسی" else "PURRSI", fontSize = 27.sp, fontFamily = if (isFa) null else DexSkinFonts.orbitron, fontWeight = FontWeight.Black,
                style = TextStyle(
                    brush = Brush.verticalGradient(listOf(Color(0xFFFDBA74), Color(0xFFF97316), Color(0xFFEF4444))),
                    shadow = Shadow(Color(0xFFF97316).copy(alpha = 0.7f), Offset.Zero, 18f)
                )
            )
            Text(if (isFa) "گرم و آرام" else "SLOW BURN", color = p.primaryGlow.copy(alpha = 0.75f), fontSize = 10.sp, letterSpacing = 2.sp)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(p.primaryBright.copy(alpha = 0.10f))
                .border(1.dp, p.primaryBright.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)
        ) { DexIconPaw(size = 18.dp, tint = p.primaryGlow) }
    }
}

@Composable
private fun OceanSkinHeader(skin: DexSkin, isFa: Boolean, onSettings: () -> Unit, onStudio: () -> Unit) {
    val p = skin.palette
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.12f))
                .border(1.dp, p.accent.copy(alpha = 0.45f), CircleShape).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
        ) { DexIconSettings(size = 18.dp, tint = p.primaryGlow) }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Text(
                if (isFa) "پرسی" else "PURRSI", color = p.text, fontSize = 26.sp,
                fontFamily = if (isFa) null else DexSkinFonts.mono, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                style = TextStyle(shadow = Shadow(p.primaryBright.copy(alpha = 0.8f), Offset.Zero, 20f))
            )
            Text(if (isFa) "جریان آرام" else "DEEP CURRENT", color = p.accent.copy(alpha = 0.8f), fontSize = 10.sp, letterSpacing = 3.sp, fontFamily = DexSkinFonts.mono)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.12f))
                .border(1.dp, p.accent.copy(alpha = 0.45f), CircleShape).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)
        ) { DexIconPaw(size = 18.dp, tint = p.primaryGlow) }
    }
}

@Composable
private fun GoldSkinHeader(skin: DexSkin, isFa: Boolean, onSettings: () -> Unit, onStudio: () -> Unit) {
    val p = skin.palette
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(p.primaryBright.copy(alpha = 0.08f))
                .border(1.dp, p.primaryGlow.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).semantics { contentDescription = if (isFa) "تنظیمات" else "Settings"; role = Role.Button }.clickable(role = Role.Button, onClick = onSettings)
        ) { DexIconSettings(size = 18.dp, tint = p.primaryGlow) }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Text(
                if (isFa) "پرسی" else "PURRSI", fontSize = 24.sp, fontFamily = if (isFa) null else DexSkinFonts.orbitron, fontWeight = FontWeight.Bold,
                letterSpacing = 5.sp,
                style = TextStyle(
                    brush = Brush.verticalGradient(listOf(Color(0xFFFFF1C1), Color(0xFFE9C46A), Color(0xFFB08D57))),
                    shadow = Shadow(Color(0xFFE9C46A).copy(alpha = 0.5f), Offset.Zero, 16f)
                )
            )
            Text(if (isFa) "نسخهٔ لوکس" else "LUXE EDITION", color = p.muted, fontSize = 9.sp, letterSpacing = 3.sp, fontFamily = DexSkinFonts.mono)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(p.primaryBright.copy(alpha = 0.08f))
                .border(1.dp, p.primaryGlow.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)
        ) { DexIconPaw(size = 18.dp, tint = p.primaryGlow) }
    }
}

@Composable
private fun CompactSkinHeader(skin: DexSkin, isFa: Boolean, onSettings: () -> Unit, onStudio: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        CompactSkinHeaderAction(skin, if (isFa) "تنظیمات" else "Settings", onSettings) {
            DexIconSettings(size = 18.dp, tint = skinContent(skin, SkinRole.BUTTON))
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text(
                text = if (isFa) "پرسی" else "PURRSI",
                color = skin.palette.primaryBright,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                text = "NEURAL COMPANION · v${dexShortVersion()}",
                color = skin.palette.muted.copy(alpha = 0.82f),
                fontSize = 7.sp,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
        CompactSkinHeaderAction(skin, if (isFa) "استودیو" else "Studio", onStudio) {
            DexIconPaw(size = 18.dp, tint = skinContent(skin, SkinRole.BUTTON))
        }
    }
}

@Composable
private fun CompactSkinHeaderAction(skin: DexSkin, label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp)
            .skinSurface(skin, SkinRole.BUTTON)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button }
    ) { icon() }
}

@Composable
private fun HoloSquare(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = DexSkin.HOLO.palette
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(p.primaryBright.copy(alpha = 0.05f))
            .border(1.dp, p.primaryBright.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .semantics { contentDescription = label; role = Role.Button }
            .clickable(role = Role.Button, onClick = onClick)
    ) { content() }
}

@Composable
private fun GlitchTitle(text: String, sizeSp: Int, colors: List<Color>) {
    val fx = DexSkinState.animatedEffects
    val jitter = rememberPulse(fx, 180, -1f, 1f)
    Box {
        Text(text, color = Color(0xFFFF2A6D).copy(alpha = 0.75f), fontSize = sizeSp.sp, fontFamily = DexSkinFonts.orbitron, fontWeight = FontWeight.Black,
            letterSpacing = 3.sp, modifier = Modifier.graphicsLayer { translationX = -2.5f * density + jitter() * density })
        Text(text, color = Color(0xFF00F0FF).copy(alpha = 0.75f), fontSize = sizeSp.sp, fontFamily = DexSkinFonts.orbitron, fontWeight = FontWeight.Black,
            letterSpacing = 3.sp, modifier = Modifier.graphicsLayer { translationX = 2.5f * density - jitter() * density })
        Text(text, fontSize = sizeSp.sp, fontFamily = DexSkinFonts.orbitron, fontWeight = FontWeight.Black, letterSpacing = 3.sp,
            style = TextStyle(brush = Brush.linearGradient(colors)))
    }
}

/** Voice / Chat / Hub switcher + quick icons, styled per skin. */
@Composable
fun DexSkinTabs(
    skin: DexSkin,
    isFa: Boolean,
    mainTab: Int,
    hubDot: Boolean,
    showIslandButton: Boolean,
    catInsideNotch: Boolean,
    onTab: (Int) -> Unit,
    onSearch: () -> Unit,
    onClipboard: () -> Unit,
    onIsland: () -> Unit
) {
    val labels = if (isFa) listOf("صدا", "گفتگو", "میز کار") else listOf("Voice", "Chat", "Hub")
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380 || LocalDensity.current.fontScale > 1.15f
    val iconTint = skinContent(skin, SkinRole.BUTTON)
    val brutal = skin == DexSkin.BRUTAL

    if (compact) {
        // Give the three navigation labels the full row; keep utility actions on their own row.
        // This prevents scaled Persian labels and fixed-size icon buttons from colliding.
        Column(
            modifier = Modifier.fillMaxWidth().padding(end = if (brutal) 4.dp else 0.dp, bottom = if (brutal) 4.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            SkinTabTrack(skin, labels, mainTab, hubDot, onTab, Modifier.fillMaxWidth())
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TabIconButton(skin, if (isFa) "جستجو" else "Search", onSearch) { DexIconSearch(size = 16.dp, tint = iconTint) }
                TabIconButton(skin, if (isFa) "کلیپ‌بورد" else "Clipboard", onClipboard) { DexIconCopy(size = 16.dp, tint = iconTint) }
                if (showIslandButton) TabIconButton(skin, if (isFa) "جزیره" else "Island", onIsland, active = catInsideNotch) { PillIcon(iconTint, 17.dp) }
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (brutal) 10.dp else 7.dp),
            modifier = Modifier.fillMaxWidth().padding(end = if (brutal) 4.dp else 0.dp, bottom = if (brutal) 4.dp else 0.dp)
        ) {
            SkinTabTrack(skin, labels, mainTab, hubDot, onTab, Modifier.weight(1f))
            TabIconButton(skin, if (isFa) "جستجو" else "Search", onSearch) { DexIconSearch(size = 16.dp, tint = iconTint) }
            TabIconButton(skin, if (isFa) "کلیپ‌بورد" else "Clipboard", onClipboard) { DexIconCopy(size = 16.dp, tint = iconTint) }
            if (showIslandButton) TabIconButton(skin, if (isFa) "جزیره" else "Island", onIsland, active = catInsideNotch) { PillIcon(iconTint, 17.dp) }
        }
    }
}

@Composable
private fun SkinTabTrack(
    skin: DexSkin,
    labels: List<String>,
    mainTab: Int,
    hubDot: Boolean,
    onTab: (Int) -> Unit,
    modifier: Modifier
) {
    val fg = skinContent(skin, SkinRole.CHIP)
    val brutal = skin == DexSkin.BRUTAL
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // Fixed height avoids fillMaxHeight expanding the selected pill to the parent's full height.
        modifier = modifier.height(if (brutal) 58.dp else 54.dp)
            .tabTrack(skin).selectableGroup().padding(if (brutal) 5.dp else 3.dp)
    ) {
        labels.forEachIndexed { i, label ->
            val selected = i == mainTab
            val thumbProgress by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 620f),
                label = "tabSelection"
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .then(
                        if (selected) Modifier.tabThumb(skin).graphicsLayer {
                            val settle = 0.94f + 0.06f * thumbProgress
                            scaleX = settle
                            scaleY = settle
                            alpha = 0.88f + 0.12f * thumbProgress
                        } else Modifier
                    )
                    .selectable(selected = selected, role = Role.Tab) { onTab(i) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        label,
                        color = if (selected) tabThumbContent(skin) else fg.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (i == 2 && hubDot) {
                        Spacer(Modifier.width(4.dp))
                        Box(Modifier.size(5.dp).clip(CircleShape).background(skin.palette.accent2))
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIconButton(skin: DexSkin, label: String, onClick: () -> Unit, active: Boolean = false, content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).skinSurface(skin, SkinRole.BUTTON, active)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button }
    ) { content() }
}

private fun Modifier.tabTrack(skin: DexSkin): Modifier {
    val p = skin.palette
    return when (skin) {
        DexSkin.CYBER -> this.clip(CyberCut).background(p.accent.copy(alpha = 0.06f)).border(1.dp, p.accent.copy(alpha = 0.45f), CyberCut)
        DexSkin.GLASS -> this.glassBox(RoundedCornerShape(50))
        DexSkin.NOTHING -> this.clip(RoundedCornerShape(50)).border(1.dp, Color(0xFF2C2C2C), RoundedCornerShape(50))
        DexSkin.ARCADE -> this.pixelBox(Color(0xFF2B2A6B))
        DexSkin.BRUTAL -> this.brutalBox(Color.White, radius = 16.dp, offset = 4.dp)
        DexSkin.HOLO -> this.clip(RoundedCornerShape(12.dp)).background(p.primaryBright.copy(alpha = 0.04f)).border(1.dp, p.primaryBright.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
        DexSkin.MATRIX -> this.clip(RoundedCornerShape(3.dp)).background(Color.Black).border(1.dp, p.primaryBright.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
        else -> this.skinSurface(skin, SkinRole.CHIP)
    }
}

private fun Modifier.tabThumb(skin: DexSkin): Modifier {
    val p = skin.palette
    return when (skin) {
        DexSkin.CYBER -> this.clip(CyberSlant).background(p.accent2)
        DexSkin.GLASS -> this.clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))))
        DexSkin.NOTHING -> this.clip(RoundedCornerShape(50)).background(Color.White)
        DexSkin.ARCADE -> this.background(p.accent2)
        DexSkin.BRUTAL -> this.clip(RoundedCornerShape(11.dp)).background(Ink)
        DexSkin.HOLO -> this.clip(RoundedCornerShape(9.dp)).background(p.primaryBright.copy(alpha = 0.22f)).border(1.dp, p.primaryBright, RoundedCornerShape(9.dp))
        DexSkin.SYNTHWAVE -> this.clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0xFFDB2777), Color(0xFFF97316))))
        DexSkin.MATRIX -> this.background(p.primary.copy(alpha = 0.45f))
        DexSkin.SAKURA -> this.clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0xFFDB2777), Color(0xFFF472B6))))
        DexSkin.EMBER -> this.clip(RoundedCornerShape(14.dp)).background(Brush.horizontalGradient(listOf(Color(0xFFC2410C), Color(0xFFEF4444))))
        DexSkin.OCEAN -> this.clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0xFF0E7490), Color(0xFF22D3EE))))
        DexSkin.GOLD -> this.clip(RoundedCornerShape(10.dp)).background(Brush.horizontalGradient(listOf(Color(0xFFB08D57), Color(0xFFF4D58D))))
        else -> this.clip(RoundedCornerShape(9.dp)).background(p.primary)
    }
}

private fun tabThumbContent(skin: DexSkin): Color = when (skin) {
    DexSkin.CYBER, DexSkin.NOTHING, DexSkin.ARCADE -> Color.Black
    DexSkin.BRUTAL -> Color(0xFFFFD23F)
    DexSkin.MATRIX -> skin.palette.primaryGlow
    DexSkin.HOLO -> skin.palette.text
    DexSkin.OCEAN, DexSkin.GOLD -> Color(0xFF0A0803)
    else -> Color.White
}

// ================================================================================================
// HOME
// ================================================================================================
@Composable
fun DexSkinHome(skin: DexSkin, s: DexHomeState, a: DexHomeActions, sprite: @Composable (Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 4.dp, vertical = 10.dp)
        ) {
            HomeCommandCenter(skin, s, a)
            when (skin) {
                DexSkin.CYBER -> CyberHome(s, a, sprite)
                DexSkin.GLASS -> GlassHome(s, a, sprite)
                DexSkin.NOTHING -> NothingHome(s, a)
                DexSkin.ARCADE -> ArcadeHome(s, a)
                DexSkin.BRUTAL -> BrutalHome(s, a, sprite)
                DexSkin.HOLO -> HoloHome(s, a, sprite)
                else -> GenericHome(skin, s, a, sprite)
            }
        }
    }
}

/** "Send now" while listening / overlay-permission prompt — shared by every skin. */
@Composable
private fun HomeExtras(skin: DexSkin, s: DexHomeState, a: DexHomeActions) {
    val fg = skinContent(skin, SkinRole.CHIP)
    if (s.liveState == LiveState.LISTENING) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp).skinSurface(skin, SkinRole.CHIP).clickable(role = Role.Button, onClick = a.onForceSend).defaultMinSize(minHeight = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            DexIconSend(size = 12.dp, tint = fg)
            Spacer(Modifier.width(6.dp))
            Text(if (s.isFa) "پایان صحبت و ارسال" else "Send now", color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    } else if (!s.hasOverlayPermission) {
        Text(
            if (s.isFa) "فعال‌سازی مجوز نمایش روی برنامه‌ها" else "Enable overlay permission",
            color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(vertical = 4.dp).skinSurface(skin, SkinRole.CHIP).clickable(role = Role.Button, onClick = a.onOverlayPerm).defaultMinSize(minHeight = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
    val stateColor = when (s.liveState) {
        LiveState.LISTENING -> Color(0xFF34D399)
        LiveState.SPEAKING -> Color(0xFF60A5FA)
        LiveState.THINKING -> Color(0xFFFBBF24)
        LiveState.ERROR -> Color(0xFFF87171)
        else -> skin.palette.accent
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 3.dp)
            .skinSurface(skin, SkinRole.CHIP)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Box(
            Modifier.size(9.dp).clip(CircleShape).background(stateColor)
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                if (s.isFa) "وضعیت دستیار" else "ASSISTANT STATUS",
                color = fg.copy(alpha = 0.62f), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                letterSpacing = if (s.isFa) 0.sp else 1.1.sp
            )
            Text(
                s.statusLabel.ifBlank { if (s.isFa) "آمادهٔ فرمان" else "Ready for commands" },
                color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            when (s.liveState) {
                LiveState.LISTENING -> if (s.isFa) "در حال شنیدن" else "LISTENING"
                LiveState.SPEAKING -> if (s.isFa) "در حال پاسخ" else "SPEAKING"
                LiveState.THINKING -> if (s.isFa) "در حال پردازش" else "THINKING"
                LiveState.ERROR -> if (s.isFa) "خطا" else "ERROR"
                else -> if (s.isFa) "آماده" else "READY"
            },
            color = stateColor, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun TilesRow(skin: DexSkin, s: DexHomeState, a: DexHomeActions) {
    val tiles = skinTiles(skin)
    val largeText = LocalDensity.current.fontScale >= 1.3f
    if (skinTilesInGrid(skin) || largeText) {
        Column(Modifier.fillMaxWidth()) {
            tiles.chunked(2).forEachIndexed { r, pair ->
                if (r > 0) Spacer(Modifier.height(if (skin == DexSkin.BRUTAL) 14.dp else 9.dp))
                DexSkinTileRow(skin) {
                    pair.forEach { t ->
                        val ti = tileInfo(t, s, a)
                        DexSkinTile(skin, tiles.indexOf(t), ti.label, ti.active, Modifier.weight(1f), ti.onClick) { c -> ti.icon(c, 18.dp) }
                    }
                }
            }
        }
    } else {
        DexSkinTileRow(skin) {
            tiles.forEachIndexed { i, t ->
                val ti = tileInfo(t, s, a)
                DexSkinTile(skin, i, ti.label, ti.active, Modifier.weight(1f), ti.onClick) { c -> ti.icon(c, 20.dp) }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ CYBER
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.CyberHome(s: DexHomeState, a: DexHomeActions, sprite: @Composable (Dp) -> Unit) {
    val p = DexSkin.CYBER.palette
    // neural sync bar
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CutCornerShape(topEnd = 14.dp, bottomStart = 14.dp))
            .background(p.accent2.copy(alpha = 0.06f)).border(1.dp, p.accent2.copy(alpha = 0.55f), CutCornerShape(topEnd = 14.dp, bottomStart = 14.dp))
            .clickable(role = Role.Button, onClick = a.onStudio).padding(horizontal = 14.dp)
    ) {
        Text(if (s.isFa) "سینک عصبی" else "NEURAL SYNC", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        Canvas(Modifier.weight(1f).height(14.dp)) {
            val n = 14
            val on = (s.energy.coerceIn(0, 100) * n + 99) / 100
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                // RTL: fill from the start (right) side like the mockup
                val idx = if (layoutDirection == LayoutDirection.Rtl) n - 1 - i else i
                val x = idx * (w + gap)
                val path = Path().apply { moveTo(x + w * 0.35f, 0f); lineTo(x + w, 0f); lineTo(x + w * 0.65f, size.height); lineTo(x, size.height); close() }
                drawPath(path, if (i < on) p.accent2 else p.accent2.copy(alpha = 0.15f))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(if (s.isFa) DexBidi.num(s.energy, true) + "٪" else "${s.energy}%", color = p.accent2, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = DexSkinFonts.orbitron)
    }
    DexSkinHero(DexSkin.CYBER, s.liveState, s.focusActive, s.mood, s.energy, s.level, s.isFa) { sprite(140.dp) }
    // yellow ticker tape
    val fx = DexSkinState.animatedEffects
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).graphicsLayer { rotationZ = -2f; scaleX = 1.08f }
            .background(p.accent2).padding(vertical = 7.dp)
    ) {
        val sep = if (s.isFa) " ◢ سیستم پایدار ◣ " else " ◢ SYSTEM STABLE ◣ "
        val txt = "◢ " + s.line() + sep + (if (s.isFa) "سطح ${DexBidi.num(s.level, true)} ◢ " else "LV ${s.level} ◢ ") + s.line() + sep
        Text(
            txt, color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1,
            modifier = Modifier.fillMaxWidth().then(if (fx) Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 40.dp) else Modifier)
        )
    }
    HomeExtras(DexSkin.CYBER, s, a)
    TilesRow(DexSkin.CYBER, s, a)
}

// ------------------------------------------------------------------------------------------------ GLASS
@Composable
private fun ColumnScope.GlassHome(s: DexHomeState, a: DexHomeActions, sprite: @Composable (Dp) -> Unit) {
    val context = LocalContext.current
    // hero card
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(188.dp).clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF8B5CF6).copy(alpha = 0.55f), Color(0xFFEC4899).copy(alpha = 0.22f), Color(0xFF3B82F6).copy(alpha = 0.30f))))
            .glassBox(RoundedCornerShape(30.dp), strong = true).clickable(onClick = a.onStudio).padding(horizontal = 18.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                if (s.speech.isNullOrBlank()) (if (s.isFa) "سرحالم!" else "Feeling great!") else (if (s.isFa) "پرسی:" else "Purrsi:"),
                color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black
            )
            Text(
                s.speech?.takeIf { it.isNotBlank() } ?: (if (s.isFa) "${s.mood} · انرژی ${DexBidi.num(s.energy, true)}٪" else "${s.mood} · ${s.energy}% energy"),
                color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            GlassPill(if (s.live) s.statusLabel else if (s.isFa) "گوش به زنگ" else "On call")
            GlassPill(if (s.focusActive) (if (s.isFa) "حالت تمرکز" else "Focus mode") else (if (s.isFa) "حالت شاد" else "Happy mode"))
        }
        Box(contentAlignment = Alignment.Center) { sprite(124.dp) }
    }
    // widgets
    val battery = rememberBatteryPercent()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        GlassRingWidget(
            Modifier.weight(1f), progress = battery.coerceAtLeast(0) / 100f, color = Color(0xFF34D399),
            value = batteryLabel(battery, s.isFa), label = if (s.isFa) "باتری" else "Battery"
        )
        val mins = if (s.focusActive) (s.focusRemainingSecs + 59) / 60 else 25
        GlassRingWidget(
            Modifier.weight(1f), progress = if (s.focusActive) (s.focusRemainingSecs / 1500f).coerceIn(0.05f, 1f) else 0.35f, color = Color(0xFFFBBF24),
            value = (if (s.isFa) DexBidi.num(mins, true) else "$mins") + "′", label = if (s.isFa) "تمرکز" else "Focus", onClick = a.onFocus
        )
    }
    // media / status wide card
    val np = remember3s { com.purrsi.data.PurrsiPreferences.getNowPlaying(context) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(74.dp).glassBox(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF2563EB).copy(alpha = 0.35f), Color.Transparent)))
            .padding(horizontal = 12.dp)
    ) {
        Box(
            Modifier.size(50.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFFF59E0B), Color(0xFFA78BFA))))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(np?.title ?: (if (s.isFa) "دستیار آماده‌ست" else "Assistant ready"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(np?.let { it.artist.ifBlank { it.appName } } ?: s.statusLabel, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.White)
                .semantics {
                    contentDescription = when {
                        np?.isPlaying == true -> if (s.isFa) "مکث رسانه" else "Pause media"
                        np != null -> if (s.isFa) "پخش رسانه" else "Play media"
                        else -> if (s.isFa) "شروع فرمان صوتی" else "Start voice command"
                    }
                    role = Role.Button
                }
                .clickable(role = Role.Button) { if (np != null) sendMediaPlayPause(context) else a.onMic() }
        ) {
            when {
                np?.isPlaying == true -> DexIconPause(size = 16.dp, tint = Color(0xFF111827))
                np != null -> DexIconPlay(size = 16.dp, tint = Color(0xFF111827))
                else -> DexIconMic(size = 18.dp, tint = Color(0xFF111827))
            }
        }
    }
    HomeExtras(DexSkin.GLASS, s, a)
    TilesRow(DexSkin.GLASS, s, a)
}

@Composable
private fun <T> remember3s(read: () -> T): T {
    val v by produceState(initialValue = read()) {
        while (true) {
            delay(3000L)
            value = read()
        }
    }
    return v
}

@Composable
private fun GlassPill(text: String) {
    Text(
        text, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50)).padding(horizontal = 11.dp, vertical = 5.dp)
    )
}

@Composable
private fun GlassRingWidget(modifier: Modifier, progress: Float, color: Color, value: String, label: String, onClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(124.dp).glassBox(RoundedCornerShape(26.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3B82F6).copy(alpha = 0.22f), Color.Transparent)))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics { contentDescription = "$label: $value" }
            .padding(top = 12.dp, bottom = 8.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(74.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 8.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.16f), radius = size.minDimension / 2 - st / 2, style = Stroke(st))
                drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, style = Stroke(st, cap = StrokeCap.Round),
                    topLeft = Offset(st / 2, st / 2), size = Size(size.width - st, size.height - st))
                drawCircle(Color(0xFF1E1B3A), radius = size.minDimension / 2 - st - 2.dp.toPx())
            }
            Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.weight(1f))
        Text(label, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------------------------------------ NOTHING
@Composable
private fun ColumnScope.NothingHome(s: DexHomeState, a: DexHomeActions) {
    val blink = rememberPulse(DexSkinState.animatedEffects, 700, 0.15f, 1f)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DotMatrixText(rememberClockText(), 7.dp, Color.White, Color(0xFF1A1A1A))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            dateLine(s.isFa) + " · " + (if (s.isFa) "پرسی آنلاین" else "PURRSI ONLINE"),
            color = Color(0xFF8A8A8A), fontSize = 11.sp, fontFamily = if (s.isFa) null else DexSkinFonts.mono
        )
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(7.dp).graphicsLayer { alpha = blink() }.clip(CircleShape).background(Color(0xFFD71921)))
    }
    if (!s.speech.isNullOrBlank() || s.live || s.statusIsError) {
        Text(
            s.line(), color = if (s.statusIsError) Color(0xFFD71921) else Color.White, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
    Box(Modifier.clickable(onClick = a.onStudio)) {
        DexRetroSprite(RetroStyle.DOTS, s.pose, s.liveState, 196.dp)
    }
    // stats row with hairlines
    val battery = rememberBatteryPercent()
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF262626)))
        Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
            NothingStat(Modifier.weight(1f), "${s.energy.coerceIn(0, 999)}", if (s.isFa) "انرژی" else "ENERGY", Color.White)
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFF262626)))
            NothingStat(Modifier.weight(1f), if (battery < 0) "–" else "$battery", if (s.isFa) "باتری" else "BATTERY", Color.White)
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFF262626)))
            NothingStat(Modifier.weight(1f), "%02d".format(s.level.coerceIn(0, 99)), if (s.isFa) "سطح" else "LEVEL", Color(0xFFD71921))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF262626)))
    }
    HomeExtras(DexSkin.NOTHING, s, a)
    TilesRow(DexSkin.NOTHING, s, a)
}

@Composable
private fun NothingStat(modifier: Modifier, value: String, label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(value, color = color, fontSize = 26.sp, fontFamily = DexSkinFonts.mono, fontWeight = FontWeight.Bold)
        Text(label, color = Color(0xFF8A8A8A), fontSize = 10.sp)
    }
}

// ------------------------------------------------------------------------------------------------ ARCADE
@Composable
private fun ColumnScope.ArcadeHome(s: DexHomeState, a: DexHomeActions) {
    val twinkle = rememberPulse(DexSkinState.animatedEffects, 900, 0.2f, 1f)
    Box(
        modifier = Modifier.fillMaxWidth().height(236.dp).pixelBox(Color(0xFF2B2A6B)).padding(3.dp).clickable(onClick = a.onStudio)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val groundTop = size.height * 0.70f
            drawRect(Brush.verticalGradient(listOf(Color(0xFF2B2A6B), Color(0xFF5B3F9C)), endY = groundTop), size = Size(size.width, groundTop))
            // CRT lines over the sky
            var y = 0f
            while (y < groundTop) { drawRect(Color.Black.copy(alpha = 0.16f), Offset(0f, y), Size(size.width, 1.5f * density)); y += 4f * density }
            val tile = 10.dp.toPx()
            var gy = groundTop
            var row = 0
            while (gy < size.height) {
                var x = 0f
                var k = row
                while (x < size.width) {
                    drawRect(if (k % 2 == 0) Color(0xFF3DDC97) else Color(0xFF2FB67C), topLeft = Offset(x, gy), size = Size(tile, tile))
                    x += tile; k++
                }
                gy += tile; row++
            }
            drawRect(Color.Black, topLeft = Offset(0f, groundTop), size = Size(size.width, 3.dp.toPx()))
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = twinkle() }) {
            val px = 3.dp.toPx()
            listOf(0.12f to 0.15f, 0.70f to 0.10f, 0.86f to 0.42f, 0.30f to 0.50f, 0.55f to 0.22f).forEach { (fx, fy) ->
                drawRect(Color.White, topLeft = Offset(size.width * fx, size.height * fy), size = Size(px, px))
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp)) {
            DexRetroSprite(RetroStyle.PIXELS, s.pose, s.liveState, 150.dp)
        }
        Text(
            s.speech?.takeIf { it.isNotBlank() } ?: if (s.live) s.statusLabel else if (s.isFa) "میو! بازی کنیم؟" else "MEOW! PLAY?",
            color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).width(150.dp).pixelBox(Color.White).padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
    // HP / Joy / XP
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        ArcadeBar(if (s.isFa) "جان" else "HP", s.energy, Color(0xFFFF4F79))
        ArcadeBar(if (s.isFa) "شادی" else "JOY", (40 + (s.bondPoints % 60)).coerceIn(0, 100), Color(0xFFFFD23F))
        ArcadeBar("XP", ((s.bondPoints * 7) % 100).coerceAtLeast(10), Color(0xFF3DDC97))
    }
    HomeExtras(DexSkin.ARCADE, s, a)
    // menu 2x2
    val items = listOf(
        Triple((if (s.isFa) "▶ صحبت صوتی" else "▶ TALK"), true, a.onMic),
        Triple((if (s.isFa) "فرمان" else "COMMAND"), false, a.onChat),
        Triple(tileInfo(HomeTile.FOCUS, s, a).label, s.focusActive, a.onFocus),
        Triple((if (s.isFa) "فروشگاه لباس" else "OUTFIT SHOP"), false, a.onStudio)
    )
    Column(Modifier.fillMaxWidth()) {
        items.chunked(2).forEachIndexed { r, pair ->
            if (r > 0) Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                pair.forEach { (label, sel, click) ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.weight(1f).height(48.dp).pixelBox(if (sel) Color(0xFFFFD23F) else Color(0xFF2B2A6B)).clickable(role = Role.Button, onClick = click)
                    ) { Text(label, color = if (sel) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

@Composable
private fun ArcadeBar(label: String, value: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color.White, fontSize = if (label == "XP") 9.sp else 12.sp, fontWeight = FontWeight.Bold,
            fontFamily = if (label == "XP" || label == "HP" || label == "JOY") DexSkinFonts.pixel else null, modifier = Modifier.width(44.dp))
        Canvas(Modifier.weight(1f).height(14.dp)) {
            val n = 10
            val on = (value.coerceIn(0, 100) * n + 50) / 100
            val gap = 4.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val idx = if (layoutDirection == LayoutDirection.Rtl) n - 1 - i else i
                val x = idx * (w + gap)
                drawRect(Color.Black, Offset(x, 0f), Size(w, size.height))
                drawRect(if (i < on) color else Color(0xFF3A3970), Offset(x + 2f, 2f), Size(w - 4f, size.height - 4f))
                if (i < on) drawRect(Color.White.copy(alpha = 0.35f), Offset(x + 2f, 2f), Size(w - 4f, 2.5f))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ BRUTAL
@Composable
private fun ColumnScope.BrutalHome(s: DexHomeState, a: DexHomeActions, sprite: @Composable (Dp) -> Unit) {
    val wob = rememberPulse(DexSkinState.animatedEffects, 1200, -3f, 3f)
    Box(
        modifier = Modifier.fillMaxWidth().padding(end = 6.dp, bottom = 6.dp).height(268.dp)
            .brutalBox(Color(0xFF4D7CFE), radius = 28.dp, offset = 6.dp).clip(RoundedCornerShape(28.dp)).clickable(onClick = a.onStudio)
    ) {
        Canvas(Modifier.size(210.dp).align(Alignment.BottomCenter).offset(y = 36.dp)) {
            drawCircle(Color(0xFFFFD23F))
            drawCircle(Ink, style = Stroke(3.dp.toPx()))
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)) { sprite(176.dp) }
        Text(
            s.speech?.takeIf { it.isNotBlank() } ?: if (s.live) s.statusLabel else if (s.isFa) "امروز چی کار کنیم رفیق؟" else "What are we doing today?",
            color = Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).width(190.dp).graphicsLayer { rotationZ = wob() }
                .brutalBox(Color.White, radius = 14.dp, offset = 3.dp, stroke = 2.5.dp).padding(horizontal = 11.dp, vertical = 7.dp)
        )
        Text(
            (if (s.isFa) "انرژی ${DexBidi.num(s.energy, true)}٪ " else "Energy ${s.energy}% "),
            color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 46.dp).graphicsLayer { rotationZ = -8f }
                .brutalBox(Color(0xFFB8FF3C), radius = 10.dp, offset = 3.dp, stroke = 2.5.dp).padding(horizontal = 9.dp, vertical = 3.dp)
        )
        Text(
            "LV ${s.level}", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, top = 40.dp).graphicsLayer { rotationZ = 9f }
                .brutalBox(Color(0xFFFF5CA8), radius = 10.dp, offset = 3.dp, stroke = 2.5.dp).padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
    HomeExtras(DexSkin.BRUTAL, s, a)
    val colors = listOf(Color(0xFFFFD23F), Color(0xFFFF5CA8), Color(0xFFB8FF3C), Color.White)
    val tiles = skinTiles(DexSkin.BRUTAL)
    Column(Modifier.fillMaxWidth()) {
        tiles.chunked(2).forEachIndexed { r, pair ->
            if (r > 0) Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth().padding(end = 5.dp)) {
                pair.forEachIndexed { c, t ->
                    val ti = tileInfo(t, s, a)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.weight(1f).height(68.dp).brutalBox(colors[r * 2 + c], radius = 18.dp, offset = 5.dp).semantics { contentDescription = ti.label }.clickable(role = Role.Button, onClick = ti.onClick)
                    ) {
                        Text(ti.label, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(8.dp))
                        ti.icon(Ink, 22.dp)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ HOLO
@Composable
private fun ColumnScope.HoloHome(s: DexHomeState, a: DexHomeActions, sprite: @Composable (Dp) -> Unit) {
    val p = DexSkin.HOLO.palette
    DexSkinHero(DexSkin.HOLO, s.liveState, s.focusActive, s.mood, s.energy, s.level, s.isFa) { sprite(124.dp) }
    // voice wave
    val fx = DexSkinState.animatedEffects
    val phase = rememberSpin(fx, 2400)
    Canvas(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 10.dp)) {
        val n = 28
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val amp = s.amplitude().coerceIn(0f, 1f)
        val ph = phase() / 360f * 6.283f
        for (i in 0 until n) {
            val base = 0.25f + 0.25f * kotlin.math.sin(i * 0.55f + ph).let { (it + 1f) / 2f }
            val hgt = size.height * (base + if (s.live) amp * 0.7f * kotlin.math.abs(kotlin.math.sin(i * 1.3f + ph * 2)) else 0f).coerceIn(0.12f, 1f)
            drawRoundRect(
                Brush.verticalGradient(listOf(p.primaryBright, p.accent.copy(alpha = 0.6f))),
                topLeft = Offset(i * (w + gap), (size.height - hgt) / 2), size = Size(w, hgt), cornerRadius = CornerRadius(w / 2)
            )
        }
    }
    Text(
        "«" + (s.speech?.takeIf { it.isNotBlank() } ?: if (s.live || s.statusIsError) s.statusLabel else if (s.isFa) "بگو پرسی… گوش می‌دم" else "Say “Purrsi”… I’m listening") + "»",
        color = if (s.statusIsError) Color(0xFFF87171) else p.text.copy(alpha = 0.85f), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp)
    )
    HomeExtras(DexSkin.HOLO, s, a)
    TilesRow(DexSkin.HOLO, s, a)
}

// ------------------------------------------------------------------------------------------------ SYNTH / MATRIX / SAKURA
@Composable
private fun ColumnScope.GenericHome(skin: DexSkin, s: DexHomeState, a: DexHomeActions, sprite: @Composable (Dp) -> Unit) {
    DexSkinVitalityChip(skin, s.mood, s.energy, s.isFa, s.focusActive, a.onStudio)
    DexSkinHero(skin, s.liveState, s.focusActive, s.mood, s.energy, s.level, s.isFa) { sprite(140.dp) }
    val p = skin.palette
    when (skin) {
        DexSkin.MATRIX -> Text(
            "> " + s.line() + "_", color = if (s.statusIsError) Color(0xFFEF4444) else p.primaryGlow, fontSize = 12.sp,
            fontFamily = if (s.isFa) null else DexSkinFonts.mono, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)
        )
        else -> Text(
            s.line(), color = if (s.statusIsError) Color(0xFFF87171) else p.text.copy(alpha = 0.85f), fontSize = 12.sp, textAlign = TextAlign.Center,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
            style = TextStyle(shadow = Shadow(p.primaryBright.copy(alpha = 0.6f), Offset.Zero, 12f)),
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
    HomeExtras(skin, s, a)
    TilesRow(skin, s, a)
}

// ================================================================================================
// DOCK
// ================================================================================================
@Composable
fun DexSkinDock(
    skin: DexSkin,
    isFa: Boolean,
    voiceRunning: Boolean,
    petActive: Boolean,
    studioOpen: Boolean,
    onMic: () -> Unit,
    onPet: () -> Unit,
    onStudio: () -> Unit,
    onChat: () -> Unit = {},
    micIcon: @Composable (Color, Boolean) -> Unit,
    pawIcon: @Composable (Color) -> Unit,
    markIcon: @Composable (Color) -> Unit
) {
    val petLabel = when {
        petActive && isFa -> "فعال روی صفحه"
        petActive -> "Active on screen"
        skin == DexSkin.CYBER && isFa -> "فعال‌سازی روی صفحه"
        isFa -> "نمایش روی صفحه"
        else -> "Show on screen"
    }
    val p = skin.palette
    when (skin) {
        DexSkin.CYBER -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            CyberDockBtn(onMic, voiceRunning) { micIcon(p.primaryBright, voiceRunning) }
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f).height(56.dp).clip(CyberSlant).background(if (petActive) p.accent else p.accent2).clickable(onClick = onPet)
            ) {
                DexIconBolt(size = 18.dp, tint = Color.Black)
                Spacer(Modifier.width(8.dp))
                Text(petLabel, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            CyberDockBtn(onStudio, studioOpen) { pawIcon(p.primaryBright) }
        }
        DexSkin.GLASS -> Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.BottomCenter) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().height(64.dp).glassBox(RoundedCornerShape(40.dp))
            ) {
                GlassNavBtn(active = true, onClick = {}) { com.purrsi.ui.PixelPurrsiMark(size = 14.dp, tintWhite = Color.White, tongueColor = Color(0xFFF472B6)) }
                GlassNavBtn(active = false, onClick = onChat) { DexIconChat(size = 20.dp, tint = Color(0xFFF9A8D4)) }
                Spacer(Modifier.width(70.dp))
                GlassNavBtn(active = petActive, onClick = onPet) { pawIcon(Color.White.copy(alpha = 0.85f)) }
                GlassNavBtn(active = studioOpen, onClick = onStudio) { DexIconCrown(size = 19.dp, tint = Color.White.copy(alpha = 0.85f)) }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.align(Alignment.TopCenter).size(68.dp).clip(CircleShape)
                    .background(Brush.linearGradient(if (voiceRunning) listOf(Color(0xFF10B981), Color(0xFF06B6D4)) else listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))))
                    .border(3.dp, Color.White.copy(alpha = 0.40f), CircleShape).clickable(onClick = onMic)
            ) { micIcon(Color.White, voiceRunning) }
        }
        DexSkin.NOTHING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF1A1A1A)).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)) { pawIcon(Color.White) }
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(50)).background(Color.White).clickable(onClick = onPet)
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (petActive) Color(0xFFD71921) else Color(0xFF9A9A9A)))
                Spacer(Modifier.width(9.dp))
                Text(petLabel, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF1A1A1A)).clickable(onClick = onMic)
            ) { micIcon(if (voiceRunning) Color(0xFFD71921) else Color.White, voiceRunning) }
        }
        DexSkin.ARCADE -> ArcadePad(isFa, voiceRunning, petActive, onMic, onPet, onStudio, micIcon)
        DexSkin.BRUTAL -> Row(
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth().padding(end = 6.dp, bottom = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f).height(60.dp).brutalBox(Ink, radius = 22.dp, shadow = Color(0xFFFF5CA8), offset = 6.dp).clickable(onClick = onPet)
            ) { Text("$petLabel ", color = Color(0xFFFFD23F), fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(60.dp).brutalBox(Color(0xFFB8FF3C), radius = 20.dp, offset = 5.dp).clickable(onClick = onMic)
            ) { micIcon(Ink, voiceRunning) }
        }
        DexSkin.HOLO -> {
            val pulse = rememberPulse(DexSkinState.animatedEffects, 1600, 1f, 1.14f)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                HoloSidePill(petLabel, petActive, onPet, Modifier.weight(1f))
                Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(96.dp).graphicsLayer { scaleX = pulse(); scaleY = pulse() }.clip(CircleShape).background(p.primaryBright.copy(alpha = 0.12f)))
                    Box(Modifier.size(84.dp).clip(CircleShape).border(1.dp, p.primaryBright.copy(alpha = 0.5f), CircleShape))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(72.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF99F6E4), Color(0xFF14B8A6)))).clickable(onClick = onMic)
                    ) { micIcon(Color(0xFF020617), voiceRunning) }
                }
                HoloSidePill(if (isFa) "استودیو" else "Studio", studioOpen, onStudio, Modifier.weight(1f))
            }
        }
        else -> {
            val btnFg = skinContent(skin, SkinRole.BUTTON)
            val priFg = skinContent(skin, SkinRole.PRIMARY)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(58.dp)
                        .skinSurface(skin, SkinRole.BUTTON, voiceRunning)
                        .semantics { contentDescription = if (isFa) "فعال‌سازی صدا" else "Start voice"; role = Role.Button }
                        .clickable(role = Role.Button, onClick = onMic)
                ) { micIcon(btnFg, voiceRunning) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.weight(1f).height(60.dp)
                        .skinSurface(skin, SkinRole.PRIMARY, petActive)
                        .border(1.dp, priFg.copy(alpha = if (petActive) 0.72f else 0.28f), RoundedCornerShape(18.dp))
                        .semantics { contentDescription = petLabel; role = Role.Button }
                        .clickable(role = Role.Button, onClick = onPet)
                ) {
                    if (skin == DexSkin.MATRIX) Text(">_", color = priFg, fontSize = 13.sp, fontFamily = DexSkinFonts.mono) else markIcon(priFg)
                    Spacer(Modifier.width(9.dp))
                    Text(
                        if (skin == DexSkin.MATRIX) "[ $petLabel ]" else petLabel,
                        color = priFg, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(58.dp)
                        .skinSurface(skin, SkinRole.BUTTON, studioOpen)
                        .semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }
                        .clickable(role = Role.Button, onClick = onStudio)
                ) { pawIcon(btnFg) }
            }
        }
    }
}

@Composable
private fun CyberDockBtn(onClick: () -> Unit, active: Boolean, content: @Composable () -> Unit) {
    val p = DexSkin.CYBER.palette
    val shape = CutCornerShape(bottomEnd = 12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(56.dp).clip(shape).background(p.primaryBright.copy(alpha = if (active) 0.25f else 0.08f))
            .border(1.5.dp, p.primaryBright, shape).clickable(onClick = onClick)
    ) { content() }
}

@Composable
private fun RowScope.GlassNavBtn(active: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(CircleShape).background(if (active) Color(0xFFF472B6).copy(alpha = 0.35f) else Color.Transparent).clickable(role = Role.Button, onClick = onClick)
    ) { content() }
}

@Composable
private fun HoloSidePill(label: String, active: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val p = DexSkin.HOLO.palette
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(50)).background(p.primaryBright.copy(alpha = if (active) 0.16f else 0.04f))
            .border(1.dp, p.primaryBright.copy(alpha = if (active) 0.8f else 0.3f), RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick)
    ) { Text(label, color = if (active) p.primaryBright else p.text.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun ArcadePad(
    isFa: Boolean, voiceRunning: Boolean, petActive: Boolean,
    onMic: () -> Unit, onPet: () -> Unit, onStudio: () -> Unit, micIcon: @Composable (Color, Boolean) -> Unit
) {
    val blink = rememberPulse(DexSkinState.animatedEffects, 600, 0f, 1f)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(84.dp)) {
            // D-pad → studio
            Canvas(Modifier.size(78.dp).semantics { contentDescription = if (isFa) "استودیو" else "Studio"; role = Role.Button }.clickable(role = Role.Button, onClick = onStudio)) {
                val u = size.width / 3
                val dark = Color(0xFF15142E)
                drawRect(dark, Offset(u, 0f), Size(u, size.height))
                drawRect(dark, Offset(0f, u), Size(size.width, u))
                drawRect(Color(0xFF2E2D5A), Offset(u + 3f, 3f), Size(u - 6f, size.height - 6f))
                drawRect(Color(0xFF2E2D5A), Offset(3f, u + 3f), Size(size.width - 6f, u - 6f))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).clickable(onClick = onPet)) {
                Text(
                    if (petActive) "ON SCREEN" else "PRESS START", color = Color(0xFFFFD23F), fontSize = 9.sp, fontFamily = DexSkinFonts.pixel,
                    modifier = Modifier.graphicsLayer { alpha = if (petActive) 1f else if (blink() > 0.5f) 1f else 0.15f }
                )
                Spacer(Modifier.height(4.dp))
                Text(if (isFa) "نمایش روی صفحه" else "show on screen", color = Color.White.copy(alpha = 0.5f), fontSize = 9.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(50.dp).clip(CircleShape).background(Color.Black).padding(3.dp).clip(CircleShape)
                        .background(if (petActive) Color(0xFF7AF0BE) else Color(0xFF3DDC97)).clickable(onClick = onPet)
                ) { Text("B", color = Color.Black, fontSize = 13.sp, fontFamily = DexSkinFonts.pixel) }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.offset(y = (-12).dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(56.dp).clip(CircleShape).background(Color.Black).padding(3.dp).clip(CircleShape)
                        .background(if (voiceRunning) Color(0xFFFF8FAB) else Color(0xFFFF4F79)).clickable(onClick = onMic)
                ) {
                    if (voiceRunning) micIcon(Color.Black, true) else Text("A", color = Color.Black, fontSize = 14.sp, fontFamily = DexSkinFonts.pixel)
                }
            }
        }
    }
}

/** v14.3.6: the version shown in the skin headers comes from the build (it said «13.7» since v13.7). «14.3.6» → «14.3». */
internal fun dexShortVersion(name: String = com.purrsi.BuildConfig.VERSION_NAME): String =
    name.split('.').take(2).joinToString(".").ifBlank { name }


/**
 * Purrsi 1.5 command center: a clear, glanceable assistant overview shared by every visual skin.
 * Keeps each skin's identity while giving the home screen one consistent, useful starting point.
 */
@Composable
private fun HomeCommandCenter(skin: DexSkin, s: DexHomeState, a: DexHomeActions) {
    val p = skin.palette
    val liveColor = when (s.liveState) {
        LiveState.LISTENING -> Color(0xFF34D399)
        LiveState.SPEAKING -> Color(0xFF60A5FA)
        LiveState.THINKING -> Color(0xFFFBBF24)
        LiveState.ERROR -> Color(0xFFF87171)
        else -> p.primaryBright
    }
    val state = s.line().ifBlank {
        if (s.isFa) "آماده‌ام، چه کاری انجام بدهم؟" else "Ready when you are"
    }
    val status = when (s.liveState) {
        LiveState.LISTENING -> if (s.isFa) "در حال شنیدن" else "LISTENING"
        LiveState.SPEAKING -> if (s.isFa) "در حال پاسخ" else "SPEAKING"
        LiveState.THINKING -> if (s.isFa) "در حال فکر" else "THINKING"
        LiveState.ERROR -> if (s.isFa) "نیاز به بررسی" else "ATTENTION"
        else -> if (s.isFa) "آماده‌به‌کار" else "READY"
    }
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 1.dp, vertical = 8.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(p.surface, p.card, p.bg)))
            .border(1.dp, p.primary.copy(alpha = 0.34f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(greeting(s.isFa), color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (s.isFa) "پرسی، همراه هوشمندت" else "YOUR AI COMPANION",
                    color = p.text, fontSize = if (s.isFa) 19.sp else 16.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = if (s.isFa) 0.sp else 1.1.sp
                )
                Text(dateLine(s.isFa), color = p.muted, fontSize = 10.sp)
            }
            Box(
                Modifier.clip(CircleShape)
                    .background(liveColor.copy(alpha = 0.13f))
                    .border(1.dp, liveColor.copy(alpha = 0.48f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(liveColor))
                    Text(status, color = liveColor, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    if (s.isFa) "همه‌چیز تحت کنترله." else "Everything in sync.",
                    color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    state, color = p.muted, fontSize = 11.sp, lineHeight = 17.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(94.dp)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(liveColor.copy(alpha = 0.18f), p.bg.copy(alpha = 0.12f))))
                    .border(1.dp, liveColor.copy(alpha = 0.24f), CircleShape)
            ) {
                Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                    drawCircle(p.border.copy(alpha = 0.8f), style = Stroke(width = 5.dp.toPx()))
                    drawArc(
                        Brush.sweepGradient(listOf(p.primaryBright, liveColor, p.accent, p.primaryBright)),
                        startAngle = -90f,
                        sweepAngle = 360f * s.energy.coerceIn(0, 100) / 100f,
                        useCenter = false,
                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        if (s.isFa) DexBidi.num(s.energy.coerceIn(0, 100), true) + "٪" else "${s.energy.coerceIn(0, 100)}%",
                        color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Black
                    )
                    Text(if (s.isFa) "انرژی" else "ENERGY", color = p.muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
            CommandAction(
                label = if (s.isFa) "صحبت" else "Talk",
                color = p.primaryBright,
                foreground = p.text,
                modifier = Modifier.weight(1f),
                onClick = a.onMic
            ) { DexIconMic(size = 16.dp, tint = p.text) }
            CommandAction(
                label = if (s.isFa) "فرمان" else "Chat",
                color = p.accent,
                foreground = p.text,
                modifier = Modifier.weight(1f),
                onClick = a.onChat
            ) { DexIconChat(size = 16.dp, tint = p.text) }
            CommandAction(
                label = if (s.isFa) "استودیو" else "Studio",
                color = p.accent2,
                foreground = p.text,
                modifier = Modifier.weight(1f),
                onClick = a.onStudio
            ) { DexIconGrid(size = 16.dp, tint = p.text) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CommandMetric(if (s.isFa) "سطح" else "LEVEL", s.level.toString(), p.primaryBright, p.text, Modifier.weight(1f))
            CommandMetric(if (s.isFa) "پیوند" else "BOND XP", s.bondPoints.toString(), p.accent, p.text, Modifier.weight(1f))
            CommandMetric(if (s.isFa) "حال‌وهوا" else "MOOD", s.mood, p.accent2, p.text, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CommandMetric(label: String, value: String, accent: Color, foreground: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = 0.20f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label, color = accent, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(value, color = foreground, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun CommandAction(
    label: String,
    color: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.09f))))
            .border(1.dp, color.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 46.dp)
            .padding(horizontal = 9.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.width(6.dp))
        Text(label, color = foreground, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

