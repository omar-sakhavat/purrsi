package com.purrsi.feature.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.purrsi.R
import com.purrsi.data.DexKeyGuard
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.ui.AtlasClipSpec
import com.purrsi.ui.Purrsi3DAtlasEngine

/**
 * Purrsi 1.1 (s1) — first-run guide: language → free Gemini key → permissions (all optional) → done.
 * Shown once; skipped automatically for people who already have a key (upgrades from 1.0).
 */
class DexOnboardingActivity : ComponentActivity() {

    companion object {
        private const val K_DONE = "purr_onboarding_done"
        /** Purrsi 1.2: set when onboarding has shown the notification-permission row, so MainActivity
         *  doesn't prompt a second time right after the user has just answered (or skipped) it. */
        private const val K_NOTIF_ASKED = "purr_notif_perm_asked"

        fun isDone(c: Context): Boolean = PurrsiPreferences.getPrefs(c).getBoolean(K_DONE, false)
        fun markDone(c: Context) { PurrsiPreferences.getPrefs(c).edit().putBoolean(K_DONE, true).apply() }
        fun notifAsked(c: Context): Boolean = PurrsiPreferences.getPrefs(c).getBoolean(K_NOTIF_ASKED, false)

        /** Called from MainActivity.onCreate. */
        fun maybeShow(from: android.app.Activity) {
            if (isDone(from)) return
            if (PurrsiPreferences.getApiKey(from).isNotBlank()) { markDone(from); return } // existing user
            // Onboarding will ask for notifications itself — record that so MainActivity doesn't re-prompt.
            PurrsiPreferences.getPrefs(from).edit().putBoolean(K_NOTIF_ASKED, true).apply()
            runCatching { from.startActivity(Intent(from, DexOnboardingActivity::class.java)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Onboarding(onFinish = { markDone(this); finish() }) }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        markDone(this) // back = skip (can always be done later in Settings)
        @Suppress("DEPRECATION") super.onBackPressed()
    }
}

private val resumeTick = mutableIntStateOf(0)
private val Bg = Color(0xFF0E0E12)
private val Card = Color(0xFF1A1A22)
private val Line = Color(0xFF2A2A36)
private val Violet = Color(0xFF9850C2)
private val VioletBright = Color(0xFFB469E6)
private val Teal = Color(0xFF2DD4BF)
private val Ink = Color(0xFFF5F5F7)
private val Muted = Color(0xFF9A9AA8)

@Composable
private fun Onboarding(onFinish: () -> Unit) {
    val context = LocalContext.current
    var lang by rememberSaveable { mutableStateOf(PurrsiPreferences.getUiLanguage(context)) }
    val fa = lang == UiLanguage.FA
    var page by rememberSaveable { mutableIntStateOf(0) }
    val pages = 4

    CompositionLocalProvider(LocalLayoutDirection provides if (fa) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(
            Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    repeat(pages) { i ->
                        Box(Modifier.size(width = if (i == page) 22.dp else 8.dp, height = 8.dp).clip(CircleShape).background(if (i <= page) VioletBright else Line))
                    }
                }
                if (page < pages - 1) {
                    Text(if (fa) "رد کردن" else "Skip", color = Muted, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onFinish() }.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 10.dp, vertical = 14.dp))
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(18.dp))
                when (page) {
                    0 -> WelcomePage(fa, onLang = { l -> lang = l; PurrsiPreferences.setUiLanguage(context, l) })
                    1 -> KeyPage(fa)
                    2 -> PermissionsPage(fa)
                    else -> DonePage(fa)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (page > 0) Button(if (fa) "قبلی" else "Back", Card, Modifier.weight(1f)) { page-- }
                Button(
                    text = when (page) { pages - 1 -> if (fa) "شروع کنیم 🐾" else "Let's go 🐾"; else -> if (fa) "بعدی" else "Next" },
                    bg = Violet, modifier = Modifier.weight(2f)
                ) { if (page < pages - 1) page++ else onFinish() }
            }
        }
    }
}

@Composable
private fun CatPicture(atlas: Int, frame: Int, sizeDp: Int = 150) {
    val context = LocalContext.current
    val spec = remember(atlas) { AtlasClipSpec(resId = atlas, totalFrames = 16) }
    Canvas(Modifier.size(sizeDp.dp)) {
        drawIntoCanvas { c -> runCatching { Purrsi3DAtlasEngine.drawAtlasFrame(context, c.nativeCanvas, spec, frame, size.width, size.height) } }
    }
}

@Composable
private fun Title(t: String) = Text(t, color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

@Composable
private fun Body(t: String) = Text(t, color = Muted, fontSize = 15.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun WelcomePage(fa: Boolean, onLang: (UiLanguage) -> Unit) {
    CatPicture(R.drawable.atlas_thumbs_up, 6)
    Title(if (fa) "سلام! من پرسی‌ام 🐾" else "Hi! I'm Purrsi 🐾")
    Body(
        if (fa) "گربهٔ دستیارت روی گوشی: حرف می‌زنیم، کارهات رو یادم می‌مونه، روی صفحه کنارت راه می‌رم و کمکت می‌کنم. چند قدم کوتاه تا شروع."
        else "Your assistant cat: we talk, I remember your stuff, I walk around your screen and help out. A few short steps to start."
    )
    Spacer(Modifier.height(22.dp))
    Text(if (fa) "زبان" else "Language", color = Muted, fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Chip("فارسی", fa) { onLang(UiLanguage.FA) }
        Chip("English", !fa) { onLang(UiLanguage.EN) }
    }
}

@Composable
private fun KeyPage(fa: Boolean) {
    val context = LocalContext.current
    // Never save a raw API key in Android saved-instance state.
    var key by remember { mutableStateOf("") }
    var saved by rememberSaveable { mutableStateOf(PurrsiPreferences.getApiKey(context).isNotBlank()) }
    var err by rememberSaveable { mutableStateOf<String?>(null) }
    CatPicture(R.drawable.atlas_idea, 8, 120)
    Title(if (fa) "کلید رایگان Gemini" else "Free Gemini key")
    Body(
        if (fa) "مغز پرسی هوش مصنوعی رایگان گوگل است. کلیدش مجانی است و فقط روی همین گوشی (رمزگذاری‌شده) می‌ماند.\n۱) دکمهٔ زیر را بزن و با حساب گوگل وارد شو\n۲) «Create API key» را بزن و کپی کن\n۳) برگرد و این‌جا بچسبان"
        else "Purrsi's brain is Google's free AI. The key costs nothing and stays only on this phone (encrypted).\n1) Tap the button and sign in with Google\n2) Tap «Create API key» and copy it\n3) Come back and paste it here"
    )
    Spacer(Modifier.height(14.dp))
    Button(if (fa) "باز کردن Google AI Studio ↗" else "Open Google AI Studio ↗", Card, Modifier.fillMaxWidth()) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    Spacer(Modifier.height(10.dp))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).border(1.dp, if (saved) Teal else Line, RoundedCornerShape(12.dp)).padding(14.dp)) {
        if (key.isEmpty()) Text(if (saved) (if (fa) "کلید ذخیره شده ✓" else "Key saved ✓") else "AIza…", color = if (saved) Teal else Muted, fontSize = 14.sp)
        BasicTextField(
            value = key, onValueChange = { key = it.trim(); err = null }, singleLine = true,
            textStyle = TextStyle(color = Ink, fontSize = 14.sp, textDirection = TextDirection.Ltr),
            cursorBrush = SolidColor(Teal), modifier = Modifier.fillMaxWidth()
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Button(if (fa) "چسباندن" else "Paste", Card, Modifier.weight(1f)) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            key = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        }
        Button(if (fa) "ذخیره" else "Save", Violet, Modifier.weight(1f)) {
            when {
                key.isBlank() -> err = if (fa) "اول کلید را بچسبان." else "Paste the key first."
                DexKeyGuard.isForeignText(key) || !PurrsiPreferences.isGoogleGeminiKey(key) ->
                    err = if (fa) "این شبیه کلید Gemini نیست (معمولاً با AIza شروع می‌شود)." else "That doesn't look like a Gemini key (usually starts with AIza)."
                else -> { PurrsiPreferences.setApiKey(context, DexKeyGuard.sanitize(key)); key = ""; saved = true; err = null }
            }
        }
    }
    err?.let { Text(it, color = Color(0xFFF87171), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
    Text(
        if (fa) "بدون کلید هم می‌شود: پرسی روی صفحه بازی می‌کند و حالت آفلاین دارد؛ بعداً از تنظیمات اضافه‌اش کن."
        else "You can skip this: Purrsi still plays on screen and has an offline mode; add the key later in Settings.",
        color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)
    )
}

@Composable
private fun PermissionsPage(fa: Boolean) {
    val context = LocalContext.current
    // re-read the states whenever we come back from a system screen (onResume bumps resumeTick)
    var tick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    @Suppress("UNUSED_VARIABLE") val t = tick + resumeTick.intValue

    CatPicture(R.drawable.atlas_clipboard, 0, 110)
    Title(if (fa) "اجازه‌ها" else "Permissions")
    Body(if (fa) "همه اختیاری‌اند؛ هر کدام را بخواهی روشن کن. بعداً هم از تنظیمات گوشی عوض می‌شوند." else "All optional — turn on what you like. You can change them later in the phone's settings.")
    Spacer(Modifier.height(14.dp))
    PermRow(
        fa, if (fa) "نمایش روی برنامه‌های دیگر" else "Display over other apps",
        if (fa) "تا پرسی بیرون از برنامه روی صفحه کنارت باشد" else "So Purrsi can stay on your screen outside the app",
        Settings.canDrawOverlays(context)
    ) { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) } }
    PermRow(
        fa, if (fa) "میکروفون" else "Microphone",
        if (fa) "برای حرف زدن با پرسی" else "To talk with Purrsi",
        granted(Manifest.permission.RECORD_AUDIO)
    ) { launcher.launch(Manifest.permission.RECORD_AUDIO) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        PermRow(
            fa, if (fa) "اعلان‌ها" else "Notifications",
            if (fa) "یادآورها، اذان و خبر نسخهٔ تازه" else "Reminders, prayer times and new-version news",
            granted(Manifest.permission.POST_NOTIFICATIONS)
        ) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
}

@Composable
private fun PermRow(fa: Boolean, title: String, sub: String, ok: Boolean, onGrant: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(14.dp)).background(Card)
            .border(1.dp, if (ok) Teal.copy(alpha = 0.6f) else Line, RoundedCornerShape(14.dp)).padding(14.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        if (ok) Text("✓", color = Teal, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        else Text(
            if (fa) "اجازه" else "Allow", color = Color.White, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Violet).clickable(role = Role.Button, onClick = onGrant).sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun DonePage(fa: Boolean) {
    CatPicture(R.drawable.atlas_siu, 0)
    Title(if (fa) "آماده‌ایم!" else "All set!")
    Body(
        if (fa) "چند نکته:\n• روی پرسی بزن تا نازش کنی\n• «پرسی» بگو یا دکمهٔ میکروفون را بزن تا گوش بدهد\n• از تنظیمات صدا، پوسته و لباسش را عوض کن\n• ویجت «پرسیِ زنده» را به صفحهٔ اصلی اضافه کن"
        else "A few tips:\n• Tap Purrsi to pet him\n• Say «Purrsi» or tap the mic and he listens\n• Change his voice, theme and outfit in Settings\n• Add the «Purrsi (live cat)» widget to your home screen"
    )
}

@Composable
private fun Chip(text: String, sel: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (sel) Color.White else Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) Violet else Card)
            .border(1.dp, if (sel) VioletBright else Line, RoundedCornerShape(12.dp))
            .selectable(selected = sel, role = Role.RadioButton, onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 22.dp, vertical = 10.dp)
    )
}

@Composable
private fun Button(text: String, bg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clip(RoundedCornerShape(14.dp)).background(bg).clickable(role = Role.Button, onClick = onClick).sizeIn(minHeight = 48.dp).padding(vertical = 14.dp)
    ) { Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}
