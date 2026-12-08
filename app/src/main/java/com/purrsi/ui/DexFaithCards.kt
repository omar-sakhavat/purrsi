package com.purrsi.ui

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.purrsi.feature.today.DexCity
import com.purrsi.feature.today.DexFaithPrefs
import com.purrsi.feature.today.DexHijri
import com.purrsi.feature.today.DexOccasions
import com.purrsi.feature.today.DexPrayerTimes
import com.purrsi.feature.today.DexQibla
import com.purrsi.feature.today.DexRamadan
import com.purrsi.feature.today.DexTasbih
import com.purrsi.feature.today.OccRegion
import com.purrsi.feature.today.PrayerSlot
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private fun faN(n: Int, isFa: Boolean): String =
    if (!isFa) n.toString() else n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

private fun faS(s: String, isFa: Boolean): String =
    if (!isFa) s else s.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

private fun signed(n: Int, isFa: Boolean): String = when {
    n > 0 -> "+" + faN(n, isFa)
    n < 0 -> "−" + faN(-n, isFa)
    else -> faN(0, isFa)
}

@Composable
private fun FChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(dexShape(9.dp))
            .background(if (active) DexPurple.copy(alpha = 0.26f) else DexCard)
            .border(dexStroke(), if (active) DexPurpleGlow.copy(alpha = 0.7f) else DexBorder, dexShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, color = if (active) dexInk() else DexTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun vibrate(c: Context, pattern: LongArray) {
    runCatching {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (v?.hasVibrator() == true) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}

// =====================================================================================================
// Hijri date + occasions (inside the Today card)
// =====================================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexHijriOccasionBlock(isFa: Boolean, city: DexCity, date: LocalDate) {
    val context = LocalContext.current
    var offset by remember { mutableIntStateOf(DexFaithPrefs.hijriOffset(context)) }
    var notify by remember { mutableStateOf(DexFaithPrefs.occasionNotify(context)) }
    var open by remember { mutableStateOf(false) }
    val region = OccRegion.of(city)
    val hijri = remember(date, offset) { DexHijri.of(date, offset) }
    val todays = remember(date, offset, city.id) { DexOccasions.on(date, region, offset) }
    val next = remember(date, offset, city.id) { DexOccasions.next(date, region, offset, 45) }
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { open = !open }) {
            Text(
                "" + DexHijri.format(hijri, isFa) + if (open) "  ▴" else "  ▾",
                color = DexTextMuted, fontSize = 11.sp, style = style
            )
        }
        Spacer(Modifier.height(4.dp))
        if (todays.isNotEmpty()) {
            Text(
                (if (isFa) "امروز: " else "Today: ") + todays.joinToString(" · ") { it.name(isFa) },
                color = DexTealDot, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = style
            )
        } else if (next != null) {
            val days = (next.first.toEpochDay() - date.toEpochDay()).toInt()
            val whenTxt = if (isFa) (if (days == 1) "فردا" else "${faN(days, true)} روز دیگر") else (if (days == 1) "Tomorrow" else "In $days days")
            Text(
                "$whenTxt: " + next.second.joinToString(" · ") { it.name(isFa) },
                color = DexTextPrimary.copy(alpha = 0.85f), fontSize = 11.5.sp, style = style
            )
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            Text(
                if (isFa) "تنظیم ماه قمری بر اساس رؤیت هلال در کشور شما:" else "Adjust lunar date to your local moon sighting:",
                color = DexTextMuted, fontSize = 10.5.sp, style = style
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                (-2..2).forEach { o ->
                    FChip(signed(o, isFa) + if (isFa) " روز" else "d", offset == o) {
                        offset = o
                        DexFaithPrefs.setHijriOffset(context, o)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            FChip((if (notify) "✓ " else "") + (if (isFa) "شب قبل از هر مناسبت خبرم کن" else "Tell me the evening before"), notify) {
                notify = !notify
                DexFaithPrefs.setOccasionNotify(context, notify)
            }
        }
    }
}

// =====================================================================================================
// Ramadan mode (inside the Today card)
// =====================================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexRamadanBlock(isFa: Boolean, city: DexCity, date: LocalDate) {
    val context = LocalContext.current
    var st by remember { mutableStateOf(DexFaithPrefs.ramadan(context)) }
    val offset = DexFaithPrefs.hijriOffset(context)
    val until = remember(date, offset) { DexRamadan.daysUntil(date, offset, 400) }
    if (until == null || until > 30) return
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    fun save(n: com.purrsi.feature.today.RamadanSettings) { st = n; DexFaithPrefs.saveRamadan(context, n) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(12.dp))
            .background(DexCard)
            .border(dexStroke(), if (until == 0 && st.auto) Color(0xFFF5C451).copy(alpha = 0.6f) else DexBorder, dexShape(12.dp))
            .padding(10.dp)
    ) {
        if (until == 0) {
            val day = DexPrayerTimes.compute(city, date)
            Text(
                if (isFa) "رمضان مبارک، روز ${faN(DexRamadan.dayOf(date, offset), true)}" else "Ramadan Mubarak · day ${DexRamadan.dayOf(date, offset)}",
                color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, style = style
            )
            Spacer(Modifier.height(3.dp))
            Text(
                if (isFa) "سحری تا ${faS(day.hhmm(PrayerSlot.FAJR), true)}، افطار ${faS(day.hhmm(PrayerSlot.MAGHRIB), true)}"
                else "Sehri until ${day.hhmm(PrayerSlot.FAJR)} · Iftar ${day.hhmm(PrayerSlot.MAGHRIB)}",
                color = Color(0xFFF5C451), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = style
            )
        } else {
            Text(
                if (isFa) "${faN(until, true)} روز تا ماه رمضان" else "$until days until Ramadan",
                color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = style
            )
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            FChip((if (st.auto) "✓ " else "") + (if (isFa) "حالت رمضان خودکار" else "Auto Ramadan mode"), st.auto) { save(st.copy(auto = !st.auto)) }
            if (st.auto) {
                FChip((if (st.iftarVoice) "✓ " else "") + (if (isFa) "پرسی بگوید (سحری و افطار)" else "Purrsi speaks"), st.iftarVoice) {
                    save(st.copy(iftarVoice = !st.iftarVoice))
                }
            }
        }
        if (st.auto) {
            Spacer(Modifier.height(6.dp))
            Text(if (isFa) "یادآور پیش از پایان سحری:" else "Reminder before sehri ends:", color = DexTextMuted, fontSize = 10.5.sp, style = style)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DexRamadan.SEHRI_OPTIONS.forEach { m ->
                    FChip(if (m == 0) (if (isFa) "خاموش" else "Off") else (if (isFa) "${faN(m, true)} دقیقه" else "$m min"), st.sehriLead == m) {
                        save(st.copy(sehriLead = m))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (isFa) "در ساعت آخر، شمارش سحری و افطار روی جزیره نشان داده می‌شود." else "The last hour before sehri ends / iftar counts down on the island.",
                color = DexTextMuted.copy(alpha = 0.8f), fontSize = 9.5.sp, style = style
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

// =====================================================================================================
// Qibla compass (full-screen dialog)
// =====================================================================================================
@Composable
fun DexQiblaDialog(isFa: Boolean, city: DexCity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val qibla = remember(city.id) { DexQibla.bearing(city.lat, city.lon) }
    val declination = remember(city.id) {
        runCatching { GeomagneticField(city.lat.toFloat(), city.lon.toFloat(), 900f, System.currentTimeMillis()).declination }.getOrDefault(0f)
    }
    var heading by remember { mutableStateOf<Float?>(null) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }
    var hasSensor by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rv = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val acc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val mag = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val r = FloatArray(9)
        val o = FloatArray(3)
        val grav = FloatArray(3)
        val geo = FloatArray(3)
        var haveG = false
        var haveM = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val ok = when (e.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> { SensorManager.getRotationMatrixFromVector(r, e.values); true }
                    Sensor.TYPE_ACCELEROMETER -> { System.arraycopy(e.values, 0, grav, 0, 3); haveG = true; haveM && SensorManager.getRotationMatrix(r, null, grav, geo) }
                    Sensor.TYPE_MAGNETIC_FIELD -> { System.arraycopy(e.values, 0, geo, 0, 3); haveM = true; haveG && SensorManager.getRotationMatrix(r, null, grav, geo) }
                    else -> false
                }
                if (!ok) return
                SensorManager.getOrientation(r, o)
                val az = ((Math.toDegrees(o[0].toDouble()).toFloat() + declination) % 360f + 360f) % 360f
                val prev = heading
                heading = if (prev == null) az else {
                    val d = DexQibla.delta(az.toDouble(), prev.toDouble()).toFloat()
                    ((prev + d * 0.18f) % 360f + 360f) % 360f
                }
            }
            override fun onAccuracyChanged(sensor: Sensor, a: Int) {
                if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD || sensor.type == Sensor.TYPE_ROTATION_VECTOR) accuracy = a
            }
        }
        if (sm == null || (rv == null && (acc == null || mag == null))) {
            hasSensor = false
        } else if (rv != null) {
            sm.registerListener(listener, rv, SensorManager.SENSOR_DELAY_UI)
            mag?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) } // accuracy reports only
        } else {
            sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_UI)
            sm.registerListener(listener, mag, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { runCatching { sm?.unregisterListener(listener) } }
    }

    val h = heading
    val delta = if (h == null) null else DexQibla.delta(qibla, h.toDouble())
    val aligned = delta != null && abs(delta) < 4.0
    LaunchedEffect(aligned) { if (aligned) vibrate(context, longArrayOf(0, 40, 60, 40)) }
    val green = Color(0xFF34D399)
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content, textAlign = TextAlign.Center)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xF20B0D14)).clickable(enabled = false) {},
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DexIconGlobe(size = 20.dp, tint = Color.White)
                    Text(if (isFa) "قبله‌نما" else "Qibla", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = style)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (isFa) "${city.name(true)}، ${faN(qibla.roundToInt(), true)}° از شمال" else "${city.name(false)} · ${qibla.roundToInt()}° from north",
                    color = Color(0xFFB8BCCB), fontSize = 13.sp, style = style
                )
                Spacer(Modifier.height(22.dp))

                val ring = if (aligned) green else Color(0xFF8B5CF6)
                Canvas(modifier = Modifier.size(280.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val rad = size.minDimension / 2f - 8.dp.toPx()
                    drawCircle(Color(0xFF151826), radius = rad + 6.dp.toPx(), center = Offset(cx, cy))
                    drawCircle(ring.copy(alpha = 0.85f), radius = rad + 6.dp.toPx(), center = Offset(cx, cy), style = Stroke(3.dp.toPx()))
                    val hh = h ?: 0f
                    // dial (rotates against the phone heading so N stays north)
                    rotate(-hh, Offset(cx, cy)) {
                        for (deg in 0 until 360 step 10) {
                            val major = deg % 90 == 0
                            val len = if (major) 16.dp.toPx() else if (deg % 30 == 0) 10.dp.toPx() else 6.dp.toPx()
                            val a = Math.toRadians(deg.toDouble())
                            val sx = cx + (rad * kotlin.math.sin(a)).toFloat()
                            val sy = cy - (rad * kotlin.math.cos(a)).toFloat()
                            val ex = cx + ((rad - len) * kotlin.math.sin(a)).toFloat()
                            val ey = cy - ((rad - len) * kotlin.math.cos(a)).toFloat()
                            drawLine(if (deg == 0) Color(0xFFEF4444) else Color(0xFF6B7085), Offset(sx, sy), Offset(ex, ey), strokeWidth = if (major) 3.dp.toPx() else 1.5.dp.toPx())
                        }
                        val paint = android.graphics.Paint().apply {
                            isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER; textSize = 15.sp.toPx(); isFakeBoldText = true
                        }
                        listOf(0 to "N", 90 to "E", 180 to "S", 270 to "W").forEach { (deg, l) ->
                            val a = Math.toRadians(deg.toDouble())
                            val rr = rad - 30.dp.toPx()
                            paint.color = if (deg == 0) 0xFFEF4444.toInt() else 0xFFC9CCDA.toInt()
                            drawContext.canvas.nativeCanvas.drawText(
                                l, cx + (rr * kotlin.math.sin(a)).toFloat(), cy - (rr * kotlin.math.cos(a)).toFloat() + paint.textSize / 3f, paint
                            )
                        }
                        // Kaaba marker on the dial
                        val qa = Math.toRadians(qibla)
                        val kr = rad - 2.dp.toPx()
                        paint.textSize = 22.sp.toPx()
                        drawContext.canvas.nativeCanvas.drawText(
                            "", cx + (kr * kotlin.math.sin(qa)).toFloat(), cy - (kr * kotlin.math.cos(qa)).toFloat() + 8.dp.toPx(), paint
                        )
                    }
                    // arrow: points to the qibla relative to the top of the phone
                    rotate(((delta ?: qibla).toFloat()), Offset(cx, cy)) {
                        val p = Path().apply {
                            moveTo(cx, cy - rad + 34.dp.toPx())
                            lineTo(cx - 18.dp.toPx(), cy + 12.dp.toPx())
                            lineTo(cx, cy)
                            lineTo(cx + 18.dp.toPx(), cy + 12.dp.toPx())
                            close()
                        }
                        drawPath(p, ring)
                    }
                    drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(cx, cy))
                    // fixed "phone top" notch
                    drawLine(Color.White.copy(alpha = 0.7f), Offset(cx, 0f), Offset(cx, 10.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    text = when {
                        !hasSensor -> if (isFa) "این گوشی قطب‌نما ندارد. قبله ${faN(qibla.roundToInt(), true)} درجه از شمال است."
                                      else "No compass sensor. Qibla is ${qibla.roundToInt()}° from north."
                        h == null -> if (isFa) "در حال خواندن قطب‌نما…" else "Reading compass…"
                        aligned -> if (isFa) "✓ رو به قبله هستی" else "✓ You're facing the Qibla"
                        else -> if (isFa) "گوشی را صاف بگیر و بچرخ تا فلش رو به بالا شود" else "Hold the phone flat and turn until the arrow points up"
                    },
                    color = if (aligned) green else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, style = style
                )
                if (hasSensor && accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (isFa) "قطب‌نما دقیق نیست: گوشی را چند بار در هوا به شکل ۸ بچرخان و از وسایل فلزی دور شو."
                        else "Compass needs calibration: wave the phone in a figure-8 away from metal.",
                        color = Color(0xFFF5C451), fontSize = 12.sp, style = style
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (isFa) "بر اساس مختصات شهر انتخابی، بدون اینترنت و بدون GPS" else "From the selected city's coordinates · offline, no GPS",
                    color = Color(0xFF7D8195), fontSize = 10.5.sp, style = style
                )
                Spacer(Modifier.height(18.dp))
                Box(
                    modifier = Modifier.clip(dexShape(12.dp)).background(Color(0xFF232637)).clickable(onClick = onDismiss)
                        .padding(horizontal = 26.dp, vertical = 10.dp)
                ) { Text(if (isFa) "بستن" else "Close", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

// =====================================================================================================
// Tasbih card (Hub → Today)
// =====================================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexTasbihCard(isFa: Boolean) {
    val context = LocalContext.current
    remember { DexTasbih.ensureLoaded(context); 0 }
    val st by DexTasbih.state.collectAsState()
    val d = DexTasbih.dhikr(st)
    val today = LocalDate.now().toString()
    val todayTotal = if (st.todayKey == today) st.todayTotal else 0
    val green = Color(0xFF34D399)
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    var customDraft by remember(st.index) { mutableStateOf(st.customText) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dexShape(18.dp))
            .background(DexSurface)
            .border(dexStroke(), if (st.onIsland) green.copy(alpha = 0.7f) else DexBorder, dexShape(18.dp))
            .padding(15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DexIconGrid(size = 16.dp, tint = DexPurpleGlow)
            Spacer(Modifier.width(8.dp))
            Text(if (isFa) "تسبیح‌شمار" else "Tasbih", color = DexTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                if (isFa) "امروز: ${faN(todayTotal, true)}" else "Today: $todayTotal",
                color = DexTextMuted, fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            DexTasbih.presets.forEachIndexed { i, p ->
                FChip(if (isFa) p.fa else p.en, st.index == i) { DexTasbih.select(context, i) }
            }
        }
        if (st.index == DexTasbih.CUSTOM) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier.fillMaxWidth().clip(dexShape(10.dp)).background(DexCard)
                    .border(dexStroke(), DexBorder, dexShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (customDraft.isEmpty()) Text(if (isFa) "ذکر خودت را بنویس…" else "Type your dhikr…", color = DexTextMuted, fontSize = 12.sp, style = style)
                BasicTextField(
                    value = customDraft,
                    onValueChange = { v -> customDraft = v.take(60); DexTasbih.setCustom(context, customDraft, st.customTarget) },
                    singleLine = true,
                    textStyle = style.copy(color = DexTextPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(DexTealDot),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DexTasbih.CUSTOM_TARGETS.forEach { t ->
                    FChip(faN(t, isFa), st.customTarget == t) { DexTasbih.setCustom(context, customDraft, t) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // ---- big tap button
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "tasbihPress")
        val progress = (st.count.toFloat() / d.target.coerceAtLeast(1)).coerceIn(0f, 1f)
        val progAnim by animateFloatAsState(progress, label = "tasbihProg")
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(184.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(DexCard)
                    .clickable(interactionSource = interaction, indication = null) { DexTasbih.tap(context) },
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(184.dp)) {
                    val sw = 8.dp.toPx()
                    drawArc(DexBorder, 0f, 360f, false, topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw), style = Stroke(sw))
                    drawArc(green, -90f, 360f * progAnim, false, topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (d.arabic.isNotBlank()) {
                        Text(d.arabic, color = DexTextPrimary, fontSize = if (d.arabic.length > 24) 11.sp else 15.sp,
                            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 18.dp), style = style.copy(textAlign = TextAlign.Center))
                    }
                    Text(faN(st.count, isFa), color = green, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                    Text(if (isFa) "از ${faN(d.target, true)}" else "of ${d.target}", color = DexTextMuted, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (st.index in DexTasbih.CHAIN) {
            Text(
                if (isFa) "تسبیحات بعد از نماز، مرحلهٔ ${faN(st.index + 1, true)} از ۳ (خودش می‌رود سراغ بعدی)"
                else "After-prayer tasbih · step ${st.index + 1} of 3 (auto-advances)",
                color = DexTextMuted, fontSize = 10.5.sp, style = style, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FChip(if (isFa) "↺ از نو" else "↺ Reset", false) { DexTasbih.reset(context) }
            FChip((if (st.onIsland) "✓ " else "") + (if (isFa) "شمارش با لمس جزیره" else "Count by tapping the island"), st.onIsland) {
                DexTasbih.setIsland(context, !st.onIsland)
            }
            if (st.rounds > 0) FChip(if (isFa) "دور کامل: ${faN(st.rounds, true)}" else "Rounds: ${st.rounds}", false) {}
        }
        if (st.onIsland) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (isFa) "حالا داخل هر برنامه‌ای با هر لمس جزیره یکی اضافه می‌شود. برای باز کردن جزیره آن را به پایین بکش."
                else "Now every tap on the island counts, in any app. Pull the island down to open it.",
                color = DexTextMuted.copy(alpha = 0.85f), fontSize = 10.sp, style = style
            )
        }
    }
}
