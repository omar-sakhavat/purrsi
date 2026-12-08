package com.purrsi.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.feature.control.DexAccessibilityService
import com.purrsi.DexNotificationListenerService
import com.purrsi.feature.control.DexLockScreen
import com.purrsi.feature.control.DexMessaging
import com.purrsi.feature.control.DexPermissionActivity
import com.purrsi.feature.control.DexPhoneControl
import com.purrsi.feature.control.PhoneGroup
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleGlow
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary
import kotlinx.coroutines.delay

/**
 * v14.1 — «دسترسی به گوشی»: one switch per group + what Android still needs to allow.
 * Statuses refresh every 1.5 s while the card is visible (coming back from Android settings updates them).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DexPhoneAccessCard(isFa: Boolean) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1_500); tick++ } }
    fun t(fa: String, en: String) = if (isFa) fa else en

    var voice by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.VOICE)) }
    var lock by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.LOCK)) }
    var settings by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.SETTINGS)) }
    var comm by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.COMM)) }
    var msg by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.MESSAGING)) }
    var calls by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.CALLS)) }
    var media by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.MEDIA)) }
    var life by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.LIFE)) }
    var agent by remember { mutableStateOf(DexPhoneControl.enabled(context, PhoneGroup.AGENT)) }
    var announce by remember { mutableStateOf(DexMessaging.announceCalls(context)) }

    // re-read on every tick
    val a11yOn = remember(tick) { DexAccessibilityService.isEnabled(context) }
    val canWrite = remember(tick) { DexPhoneControl.canWriteSettings(context) }
    val dnd = remember(tick) { DexPhoneControl.hasDndAccess(context) }
    val usage = remember(tick) { DexPhoneControl.hasUsageAccess(context) }
    val commMissing = remember(tick) { DexPhoneControl.COMM_PERMS.filterNot { DexPhoneControl.has(context, it) } }
    val notifAccess = remember(tick) { DexNotificationListenerService.isNotificationAccessGranted(context) }
    val callsMissing = remember(tick) { DexPhoneControl.CALLS_PERMS.filterNot { DexPhoneControl.has(context, it) } }
    val mediaMissing = remember(tick) { DexPhoneControl.MEDIA_PERMS.filterNot { DexPhoneControl.has(context, it) } }
    val lifeMissing = remember(tick) { DexPhoneControl.LIFE_PERMS.filterNot { DexPhoneControl.has(context, it) } }

    val enabledCount = listOf(voice, lock, settings, comm, msg, calls, media, life, agent).count { it }

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(t("دسترسی به گوشی", "PHONE ACCESS"))
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = t(
                "همه رایگان و روی خود گوشی. هر بخش کلید جدا دارد؛ اجازه‌های اندروید فقط یک بار پرسیده می‌شوند.",
                "All free and on the phone. Each group has its own switch; Android permissions are asked once."
            ),
            color = DexTextMuted, fontSize = 13.sp, lineHeight = 20.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = t("${DexPhoneControl.faDigits(enabledCount.toString())} از ۹ بخش روشن", "$enabledCount of 9 groups enabled"),
            color = DexPurpleGlow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(vertical = 4.dp)
        )

        // ---- (a) voice control
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("🗣 کنترل گوشی با صدا", "🗣 Voice control"),
            subtitle = t(
                "«برگرد»، «برو صفحه اصلی»، «گوشی رو قفل کن»، «اسکرین‌شات بگیر»، «روی ارسال بزن»، «برو پایین» — بدون اینترنت هم کار می‌کند. «صفحه‌ام را ببین» هم دیگر اجازه نمی‌خواهد.",
                "\"Go back\", \"go home\", \"lock the phone\", \"take a screenshot\", \"tap Send\", \"scroll down\" — works offline too. \"Look at my screen\" stops asking for permission."
            ),
            checked = voice,
            onCheckedChange = { voice = it; DexPhoneControl.setEnabled(context, PhoneGroup.VOICE, it) }
        )
        if (voice) {
            Spacer(modifier = Modifier.height(6.dp))
            StatusLine(a11yOn, t("دسترسی‌پذیری روشن است", "Accessibility is on"), t("دسترسی‌پذیری خاموش است", "Accessibility is off"))
            if (!a11yOn) {
                Spacer(modifier = Modifier.height(4.dp))
                SmallActionPill(t("روشن کردن «Purrsi» در دسترسی‌پذیری", "Turn on \"Purrsi\" in Accessibility"), DexPurple, Color.White) {
                    DexPhoneControl.openAccessibilitySettings(context)
                }
            }
        }

        // ---- (b) lock screen
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("🔒 پرسی روی صفحهٔ قفل", "🔒 Purrsi on the lock screen"),
            subtitle = t(
                "کارت زنده: شمارش معکوس اذان بعدی، هوا، ساعت یادآور بعدی (بدون متنش) و دکمهٔ «🎙 با پرسی حرف بزن». هیچ اطلاعات شخصی نشان داده نمی‌شود و قفل باز نمی‌شود.",
                "Live card: next prayer countdown, weather, next reminder time (not its text) and a \"🎙 Talk to Purrsi\" button. No personal data; never unlocks."
            ),
            checked = lock,
            onCheckedChange = { lock = it; DexPhoneControl.setEnabled(context, PhoneGroup.LOCK, it) }
        )
        if (lock) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = t(
                    "برای صدا زدن با نگه‌داشتن دکمهٔ خانه / کناری: «Purrsi» را «برنامهٔ دستیار دیجیتال» کنید.",
                    "To call Purrsi by long-pressing home / the side key, set \"Purrsi\" as the digital assistant app."
                ),
                color = DexTextMuted, fontSize = 12.sp, lineHeight = 18.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallActionPill(t("دستیار گوشی = پرسی", "Make Purrsi the assistant"), DexPurple, Color.White) {
                    DexPhoneControl.openAssistantSettings(context)
                }
                SmallActionPill(t("به‌روزرسانی کارت", "Refresh card"), DexCard, DexTextPrimary) { DexLockScreen.sync(context) }
            }
        }

        // ---- (c) settings
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("⚙️ کنترل تنظیمات گوشی", "⚙️ Phone settings control"),
            subtitle = t(
                "«نور صفحه رو کم کن»، «چرخش خودکار خاموش»، «مزاحم نشوید رو روشن کن»، «گوشی رو سایلنت کن»، «وای‌فای»، «امروز چقدر با گوشی کار کردم؟»",
                "\"Lower the brightness\", \"auto-rotate off\", \"Do Not Disturb on\", \"silence the phone\", \"Wi-Fi\", \"how long did I use my phone today?\""
            ),
            checked = settings,
            onCheckedChange = { settings = it; DexPhoneControl.setEnabled(context, PhoneGroup.SETTINGS, it) }
        )
        if (settings) {
            Spacer(modifier = Modifier.height(6.dp))
            StatusLine(canWrite, t("تغییر تنظیمات سیستم: مجاز", "Modify system settings: allowed"), t("تغییر تنظیمات سیستم: نیاز به اجازه", "Modify system settings: needed"))
            StatusLine(dnd, t("مزاحم نشوید / بی‌صدا: مجاز", "Do Not Disturb / silent: allowed"), t("مزاحم نشوید / بی‌صدا: نیاز به اجازه", "Do Not Disturb / silent: needed"))
            StatusLine(usage, t("آمار استفاده: مجاز", "Usage access: allowed"), t("آمار استفاده: نیاز به اجازه", "Usage access: needed"))
            if (!canWrite || !dnd || !usage) {
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!canWrite) SmallActionPill(t("اجازهٔ تنظیمات سیستم", "System settings"), DexPurple, Color.White) { DexPhoneControl.openWriteSettings(context) }
                    if (!dnd) SmallActionPill(t("اجازهٔ مزاحم نشوید", "Do Not Disturb"), DexPurple, Color.White) { DexPhoneControl.openDndAccess(context) }
                    if (!usage) SmallActionPill(t("اجازهٔ آمار استفاده", "Usage access"), DexPurple, Color.White) { DexPhoneControl.openUsageAccess(context) }
                }
            }
        }

        // ---- (d) communication
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("📞 تماس، پیامک، تقویم و مکان", "📞 Calls, SMS, calendar & location"),
            subtitle = t(
                "«به علی زنگ بزن»، «به مادر پیامک بده که دیر میام» (قبل از ارسال می‌پرسد)، «پیامک‌های جدید رو بخون»، «برنامهٔ فردام چیه؟»، «من کجام؟»",
                "\"Call Ali\", \"text Mom that I'll be late\" (asks before sending), \"read my new texts\", \"what's on my calendar tomorrow?\", \"where am I?\""
            ),
            checked = comm,
            onCheckedChange = { comm = it; DexPhoneControl.setEnabled(context, PhoneGroup.COMM, it) }
        )
        if (comm) {
            Spacer(modifier = Modifier.height(6.dp))
            StatusLine(
                commMissing.isEmpty(),
                t("همهٔ اجازه‌ها داده شده", "All permissions granted"),
                t("${commMissing.size.toString().map { '۰' + (it - '0') }.joinToString("")} اجازه هنوز داده نشده (موقع اولین استفاده پرسیده می‌شود)", "${commMissing.size} permissions not granted yet (asked on first use)")
            )
            if (commMissing.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallActionPill(t("همین حالا اجازه بده", "Allow now"), DexPurple, Color.White) {
                        DexPermissionActivity.launch(context, commMissing)
                    }
                    if (commMissing.all { DexPhoneControl.askedBefore(context, it) }) {
                        SmallActionPill(t("تنظیمات برنامه", "App settings"), DexCard, DexTextPrimary) { DexPhoneControl.openAppDetails(context) }
                    }
                }
            }
        }

        // ---- v14.2 (e) messengers & notifications
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("💬 پیام‌رسان‌ها و اعلان‌ها", "💬 Messengers & notifications"),
            subtitle = t(
                "«به علی در تلگرام بگو دارم میام» (قبل از ارسال می‌پرسد)، «پیام‌های جدید واتساپ رو بخون»، «اعلان‌ها رو پاک کن»، «اینستاگرام رو یک ساعت بی‌صدا کن»، «حالت رانندگی رو روشن کن». پیام‌ها فقط در حافظهٔ گوشی می‌مانند.",
                "\"Tell Ali on Telegram I'm coming\" (asks before sending), \"read my new WhatsApp messages\", \"clear notifications\", \"mute Instagram for an hour\", \"driving mode on\". Messages stay in the phone's memory only."
            ),
            checked = msg,
            onCheckedChange = { msg = it; DexPhoneControl.setEnabled(context, PhoneGroup.MESSAGING, it) }
        )
        if (msg) {
            Spacer(modifier = Modifier.height(6.dp))
            StatusLine(notifAccess, t("دسترسی به اعلان‌ها: روشن", "Notification access: on"), t("دسترسی به اعلان‌ها: خاموش", "Notification access: off"))
            if (!notifAccess) {
                Spacer(modifier = Modifier.height(4.dp))
                SmallActionPill(t("روشن کردن دسترسی به اعلان‌ها", "Turn on notification access"), DexPurple, Color.White) {
                    DexNotificationListenerService.openNotificationAccessSettings(context)
                }
            }
        }

        // ---- v14.2 (f) calls & contacts
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("📲 مدیریت تماس و مخاطبین", "📲 Calls & contacts"),
            subtitle = t(
                "پرسی نام تماس‌گیرنده را می‌گوید؛ «جواب بده»، «رد کن»، «قطع کن»، «تماس‌های بی‌پاسخ»، «شمارهٔ علی چنده؟»، «این شماره رو به اسم رضا ذخیره کن».",
                "Purrsi says who is calling; \"answer\", \"decline\", \"hang up\", \"missed calls\", \"what's Ali's number?\", \"save this number as Reza\"."
            ),
            checked = calls,
            onCheckedChange = { calls = it; DexPhoneControl.setEnabled(context, PhoneGroup.CALLS, it) }
        )
        if (calls) {
            Spacer(modifier = Modifier.height(6.dp))
            PhoneAccessSwitchRow(
                title = t("🔊 اعلام نام تماس‌گیرنده", "🔊 Announce the caller"),
                subtitle = t("وقتی گوشی زنگ می‌خورد، پرسی می‌گوید چه کسی زنگ می‌زند (نیاز به دسترسی اعلان‌ها).", "When the phone rings, Purrsi says who's calling (needs notification access)."),
                checked = announce,
                onCheckedChange = { announce = it; DexMessaging.setAnnounceCalls(context, it) }
            )
            PermsBlock(isFa, callsMissing)
        }

        // ---- v14.2 (g) gallery, files, clipboard, camera
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("🖼 گالری، فایل‌ها، کلیپ‌بورد و دوربین", "🖼 Gallery, files, clipboard & camera"),
            subtitle = t(
                "«آخرین عکسم رو ببین»، «دیروز چند تا عکس گرفتم؟»، «اسکرین‌شات آخر رو برای مریم بفرست»، «متن کپی‌شده رو ترجمه کن»، «آخرین دانلود رو باز کن»، «سلفی بگیر با تایمر ۳ ثانیه».",
                "\"Look at my last photo\", \"how many photos yesterday?\", \"send my last screenshot to Maryam\", \"translate what I copied\", \"open my last download\", \"selfie with a 3-second timer\"."
            ),
            checked = media,
            onCheckedChange = { media = it; DexPhoneControl.setEnabled(context, PhoneGroup.MEDIA, it) }
        )
        if (media) PermsBlock(isFa, mediaMissing)

        // ---- v14.2 (h) calendar, steps, places, status
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("📅 تقویم، قدم‌ها، یادآور مکانی و وضعیت گوشی", "📅 Calendar, steps, place reminders & status"),
            subtitle = t(
                "«فردا ساعت ۵ جلسه با رضا بذار»، «امروز چند قدم راه رفتم؟»، «اینجا رو خونه ذخیره کن»، «وقتی رسیدم خونه یادم بنداز نون بخرم»، «باتری کی پر میشه؟»، «چقدر جا دارم؟»، «امروز چقدر اینترنت مصرف کردم؟»، «زنگ بعدی کیه؟»",
                "\"Meeting with Reza tomorrow at 5\", \"how many steps today?\", \"save this place as home\", \"when I get home remind me to buy bread\", \"when will the battery be full?\", \"how much space is left?\", \"data used today?\", \"next alarm?\""
            ),
            checked = life,
            onCheckedChange = { life = it; DexPhoneControl.setEnabled(context, PhoneGroup.LIFE, it) }
        )
        if (life) PermsBlock(isFa, lifeMissing)

        // ---- v14.2 (i) multi-step agent
        Spacer(modifier = Modifier.height(8.dp))
        PhoneAccessSwitchRow(
            title = t("🤖 دستیار چندمرحله‌ای", "🤖 Multi-step agent"),
            subtitle = t(
                "«توی تلگرام به علی بنویس سلام» — پرسی صفحه را می‌خواند و قدم‌به‌قدم انجام می‌دهد (اینترنت لازم است، رایگان). قبل از ارسال، خرید یا حذف همیشه می‌پرسد و دکمهٔ «توقف» دارد.",
                "\"In Telegram write hello to Ali\" — Purrsi reads the screen and does it step by step (needs internet, free). It always asks before sending, buying or deleting, and has a Stop button."
            ),
            checked = agent,
            onCheckedChange = { agent = it; DexPhoneControl.setEnabled(context, PhoneGroup.AGENT, it) }
        )
        if (agent) {
            Spacer(modifier = Modifier.height(6.dp))
            StatusLine(a11yOn, t("دسترسی‌پذیری روشن است", "Accessibility is on"), t("دسترسی‌پذیری لازم است", "Accessibility is needed"))
        }
    }
}


@Composable
private fun PhoneAccessSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SettingSwitchRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
        expandable = true
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermsBlock(isFa: Boolean, missing: List<String>) {
    val context = LocalContext.current
    fun t(fa: String, en: String) = if (isFa) fa else en
    Spacer(modifier = Modifier.height(6.dp))
    StatusLine(
        missing.isEmpty(),
        t("همهٔ اجازه‌ها داده شده", "All permissions granted"),
        t("${DexPhoneControl.faDigits(missing.size.toString())} اجازه هنوز داده نشده (موقع اولین استفاده پرسیده می‌شود)", "${missing.size} permissions not granted yet (asked on first use)")
    )
    if (missing.isNotEmpty()) {
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallActionPill(t("همین حالا اجازه بده", "Allow now"), DexPurple, Color.White) { DexPermissionActivity.launch(context, missing) }
            if (missing.all { DexPhoneControl.askedBefore(context, it) }) {
                SmallActionPill(t("تنظیمات برنامه", "App settings"), DexCard, DexTextPrimary) { DexPhoneControl.openAppDetails(context) }
            }
        }
    }
}

@Composable
private fun StatusLine(ok: Boolean, okText: String, badText: String) {
    Text(
        text = (if (ok) "✅ " else "⚠️ ") + (if (ok) okText else badText),
        color = if (ok) DexTealDot else Color(0xFFFBBF24),
        fontSize = 12.sp
    )
}
