package com.purrsi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.PurrsiPreferences
import com.purrsi.feature.pet.DexPetLife
import com.purrsi.feature.pet.DexStarGame

/** v14.0 (wave 7) — Purrsi's mood, the «ستاره بگیر» game and one switch per pet behaviour. */
@Composable
fun DexPetCard(isFa: Boolean) {
    val context = LocalContext.current
    val style = TextStyle(fontFamily = dexFontFamily(isFa), textDirection = TextDirection.Content)
    LaunchedEffect(Unit) {
        DexPetLife.settings(context)
        DexPetLife.refreshFromDevice(context)
    }
    val s by DexPetLife.settingsFlow.collectAsState()
    val mood by DexPetLife.mood.collectAsState()
    val game by DexStarGame.state.collectAsState()
    var note by remember { mutableStateOf<String?>(null) }
    val best = remember(game.best, game.active) { maxOf(game.best, DexStarGame.best(context)) }

    W5Card {
        W5Header(if (isFa) "حال و بازیِ پرسی" else "Purrsi's mood & games", style = style)
        Spacer(Modifier.height(8.dp))
        if (s.moods) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DexIconPaw(size = 22.dp, tint = DexTealDot)
                Spacer(Modifier.width(8.dp))
                Text(if (isFa) "الان:" else "Right now:", color = DexTextMuted, fontSize = 12.sp, style = style)
                Spacer(Modifier.width(5.dp))
                Text(mood.label(isFa), color = DexTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, style = style)
            }
            Spacer(Modifier.height(4.dp))
            W5Muted(
                if (isFa) "حالش از ساعت روز، باتری، شارژ و نوازش‌های تو عوض می‌شود. سه بار پشت هم رویش بزن تا ذوق کند."
                else "His mood follows the time of day, battery, charging and your pets. Tap him three times to make his day.",
                style, DexTextMuted.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(10.dp))
        }

        // ---- «ستاره بگیر»
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DexIconSparkle(size = 16.dp, tint = Color(0xFFFFC53D))
            Text(if (isFa) "ستاره بگیر" else "Catch the stars", color = DexTextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = style)
            Spacer(Modifier.weight(1f))
            Text(if (isFa) "رکورد:" else "Best:", color = DexTextMuted, fontSize = 11.sp, style = style)
            Text(if (isFa) DexBidi.toPersianDigits(best.toString()) else best.toString(), color = Color(0xFFFFC53D), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        W5Muted(
            if (isFa) "۳۰ ثانیه ستاره‌ها را روی جزیره بزن؛ ستارهٔ طلایی ۳ امتیاز دارد. نگه داشتن روی جزیره بازی را تمام می‌کند. یا بگو «بیا بازی کنیم»."
            else "30 seconds: tap the stars on the island; golden ones are worth 3. Long-press the island to stop. Or say \"let's play\".",
            style
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.game && !game.active) {
                MiniButton(if (isFa) "شروع بازی" else "Play") {
                    note = when {
                        !PurrsiPreferences.isServiceEnabled(context) || !PurrsiPreferences.isDynamicNotchEnabled(context) ->
                            if (isFa) "اول پرسی شناور و جزیره‌اش را روشن کنید." else "Turn on floating Purrsi and its island first."
                        else -> {
                            DexStarGame.start(context.applicationContext)
                            if (isFa) "بازی روی جزیره شروع شد — از برنامه بیرون بروید." else "Started on the island — leave the app to play."
                        }
                    }
                }
            } else if (game.active) {
                Text(if (isFa) "در حال بازی…" else "Playing…", color = DexTealDot, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = style)
            }
        }
        note?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = Color(0xFFF5A524), fontSize = 10.5.sp, style = style)
        }

        Spacer(Modifier.height(10.dp))
        SectionTitle(if (isFa) "رفتارها" else "Behaviours", style)
        Spacer(Modifier.height(2.dp))
        ToggleRow(
            if (isFa) "حال و هوا" else "Moods",
            if (isFa) "خواب‌آلود شب‌ها، پرانرژی موقع شارژ، کم‌جان با باتری کم" else "Sleepy at night, energetic on the charger, tired on low battery",
            s.moods, style
        ) { v -> DexPetLife.update(context) { it.copy(moods = v) } }
        ToggleRow(
            if (isFa) "واکنش به اعلان‌ها" else "React to notifications",
            if (isFa) "پرسی گوشی‌اش را نگاه می‌کند و پیام را می‌گوید" else "Purrsi checks his phone and reads the alert",
            s.reactNotifs, style
        ) { v -> DexPetLife.update(context) { it.copy(reactNotifs = v) } }
        ToggleRow(
            if (isFa) "واکنش به شارژر" else "React to the charger",
            if (isFa) "وصل و جدا کردن شارژر" else "Plugging in and unplugging",
            s.reactCharging, style
        ) { v -> DexPetLife.update(context) { it.copy(reactCharging = v) } }
        ToggleRow(
            if (isFa) "واکنش به تکان دادن" else "React to shaking",
            if (isFa) "گوشی را تکان بدهی، سرش گیج می‌رود" else "Shake the phone and he gets dizzy",
            s.reactShake, style
        ) { v -> DexPetLife.update(context) { it.copy(reactShake = v) } }
        ToggleRow(
            if (isFa) "قدم زدن دور صفحه" else "Walk along the edges",
            if (isFa) "هر ۲۰ تا ۴۰ دقیقه یک دور؛ وسط ویدیو و بازیِ تمام‌صفحه نه" else "One stroll every 20–40 min; never over full-screen video or games",
            s.edgeWalk, style
        ) { v -> DexPetLife.update(context) { it.copy(edgeWalk = v) } }
        ToggleRow(
            if (isFa) "بازی «ستاره بگیر»" else "Star game",
            if (isFa) "روی جزیره، با صدا یا دکمهٔ بالا" else "On the island, by voice or the button above",
            s.game, style
        ) { v -> DexPetLife.update(context) { it.copy(game = v) } }
    }
}
