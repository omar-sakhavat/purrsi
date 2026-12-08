package com.purrsi.ui

/**
 * Clean, understated, human-crafted localization strings (Persian & English) for Purrsi v10.0.
 * Written like a native flagship Android product — concise, natural, zero robotic buzzwords.
 */
object DexStrings {

    fun t(isFa: Boolean, fa: String, en: String): String = if (isFa) fa else en

    fun landingGreeting(isFa: Boolean): String = t(
        isFa,
        "حاضرم. هر کاری داری بگو.",
        "Ready whenever you are."
    )

    fun welcomeBackShort(isFa: Boolean): String = t(
        isFa,
        "خوش برگشتی.",
        "Welcome back."
    )

    fun welcomeBackLong(isFa: Boolean, isMorning: Boolean): String = when {
        isMorning && isFa -> "صبح بخیر. قهوه خوردی یا اول کارها رو جمع کنیم؟"
        isMorning -> "Morning. Coffee first or straight to work?"
        isFa -> "مدتی نبودی؛ هر کاری مونده بگو انجام بدم."
        else -> "Been a while. Let me know what you need."
    }

    fun lateNightHint(isFa: Boolean): String = t(
        isFa,
        "ساعت از نیمه‌شب گذشته؛ استراحت یادت نره.",
        "Past midnight — don't forget to get some rest."
    )

    fun headPatReaction(isFa: Boolean, variant: Int = 0): String = when (variant % 3) {
        0 -> t(isFa, "دمت گرم، خستگیم در رفت.", "Nice, needed that.")
        1 -> t(isFa, "حس خوبی داشت.", "That's the spot.")
        else -> t(isFa, "همین‌جا کنارتم.", "Right here with you.")
    }

    fun shadesTapReaction(isFa: Boolean): String = t(
        isFa,
        "حواست به شیشه عینک باشه، تازه تمیزش کردم.",
        "Easy on the lenses, just cleaned them."
    )

    fun footTickleReaction(isFa: Boolean): String = t(
        isFa,
        "قلقلکم میاد.",
        "Hey, that tickles."
    )

    fun shakeDizzy(isFa: Boolean): String = t(
        isFa,
        "آروم‌تر تکون بده، سرم گیج رفت.",
        "Easy with the shaking, getting dizzy."
    )

    fun tiltSlideReaction(isFa: Boolean): String = t(
        isFa,
        "گوشی کج شد، داشتم سر می‌خوردم.",
        "Phone's tilted — almost slid off."
    )

    fun pokeAnnoyed(isFa: Boolean): String = t(
        isFa,
        "آروم‌تر بزن.",
        "Easy there."
    )

    fun pokeAngry(isFa: Boolean): String = t(
        isFa,
        "بس کن دیگه، کبود شدم.",
        "Alright, stop poking."
    )

    fun pokeKoStars(isFa: Boolean): String = t(
        isFa,
        "ناک‌اوت شدم... یه لحظه صبر کن.",
        "Knocked out... give me a second."
    )

    fun dropFromIsland(isFa: Boolean): String = t(
        isFa,
        "اومدم روی صفحه.",
        "Dropped onto screen."
    )

    fun dockIntoIsland(isFa: Boolean): String = t(
        isFa,
        "رفتم بالای صفحه.",
        "Moved to top bar."
    )

    fun edgePeekBack(isFa: Boolean): String = t(
        isFa,
        "بله؟ اینجام.",
        "Right here."
    )

    fun portalExit(isFa: Boolean): String = t(
        isFa,
        "فعلاً میرم، هر وقت خواستی صدام کن.",
        "Heading out for now."
    )

    fun chargerConnected(isFa: Boolean): String = t(
        isFa,
        "شارژر وصل شد.",
        "Charging started."
    )

    fun chargerDisconnected(isFa: Boolean): String = t(
        isFa,
        "شارژر جدا شد.",
        "Unplugged."
    )

    fun batteryFull(isFa: Boolean): String = t(
        isFa,
        "شارژ گوشی کامل شد، می‌تونی از برق بکشی.",
        "Battery is full — safe to unplug."
    )

    fun lowBatteryWarn(isFa: Boolean, pct: Int): String = if (isFa) {
        "شارژ باتری به ${DexBidi.num(pct, true)}٪ رسیده."
    } else {
        "Battery is down to $pct%."
    }

    fun headsetConnected(isFa: Boolean): String = t(
        isFa,
        "هدفون وصل شد.",
        "Headphones connected."
    )

    fun headsetDisconnected(isFa: Boolean): String = t(
        isFa,
        "هدفون جدا شد.",
        "Headphones unplugged."
    )

    fun ringerSilent(isFa: Boolean): String = t(
        isFa,
        "گوشی بی‌صدا شد؛ حواسم به اعلان‌ها هست.",
        "Phone muted — I'll watch notifications."
    )

    fun ringerNormal(isFa: Boolean): String = t(
        isFa,
        "صدای زنگ وصل شد.",
        "Ringer unmuted."
    )

    fun airplaneChanged(isFa: Boolean, isOn: Boolean): String = if (isOn) {
        t(isFa, "حالت پرواز فعال شد.", "Airplane mode on.")
    } else {
        t(isFa, "ارتباط شبکه وصل شد.", "Network restored.")
    }

    fun focusStarted(isFa: Boolean, mins: Int): String = if (isFa) {
        "تایمر تمرکز ${DexBidi.num(mins, true)} دقیقه‌ای فعال شد."
    } else {
        "$mins-minute focus timer started."
    }

    fun focusFinished(isFa: Boolean): String = t(
        isFa,
        "زمان تمرکز تمام شد، خسته نباشی.",
        "Focus timer finished — nice work."
    )

    fun cookingReply(isFa: Boolean): String = t(
        isFa,
        "در حال بررسی...",
        "Thinking..."
    )

    fun landGreeting(isFa: Boolean): String = landingGreeting(isFa)
    fun shakeEarthquake(isFa: Boolean): String = shakeDizzy(isFa)
    fun pokeDizzyKo(isFa: Boolean): String = pokeKoStars(isFa)
    fun notchDroppedOut(isFa: Boolean): String = dropFromIsland(isFa)
    fun portalExitLine(isFa: Boolean): String = portalExit(isFa)
    fun lowBatteryAlert(isFa: Boolean): String = lowBatteryWarn(isFa, 15)
    fun focusDone(isFa: Boolean): String = focusFinished(isFa)
    fun cookingLine(isFa: Boolean): String = cookingReply(isFa)
    fun strollLine(isFa: Boolean): String = poseReaction("WALK", isFa)
    fun climbLine(isFa: Boolean): String = poseReaction("CLIMB", isFa)
    fun laserChaseLine(isFa: Boolean): String = poseReaction("LASER", isFa)
    fun laserGotIt(isFa: Boolean): String = t(isFa, "گرفتمش.", "Got it.")
    fun voicePaused(isFa: Boolean): String = t(isFa, "میکروفون بسته شد.", "Voice stopped.")
    fun pokePlayful(isFa: Boolean): String = t(isFa, "نزن به شکمم، قلقلکم میاد.", "Easy on the belly.")

    fun micPermissionNeeded(isFa: Boolean): String = t(
        isFa,
        "مجوز میکروفون فعال نیست؛ از تنظیمات برنامه فعال کنید.",
        "Microphone permission is required."
    )

    fun apiKeyNeeded(isFa: Boolean): String = t(
        isFa,
        "ابتدا کلید API را در تنظیمات وارد کنید.",
        "Add your API key in Settings first."
    )

    fun poseSpeech(isFa: Boolean, poseId: String): String = poseReaction(poseId, isFa)

    fun poseReaction(poseId: String, isFa: Boolean): String = when (poseId.uppercase()) {
        "WALK" -> t(isFa, "یه قدمی بزنم.", "Stretching my legs.")
        "CLIMB" -> t(isFa, "برم بالاتر ببینم چه خبره.", "Climbing up.")
        "LASER" -> t(isFa, "بذار این نقطه قرمز رو بگیرم.", "Chasing the laser.")
        "BACKFLIP" -> t(isFa, "یه پشتک تمیز.", "Clean backflip.")
        "DANCE" -> t(isFa, "رو فرم رقص.", "In the groove.")
        "SIT" -> t(isFa, "همین‌جا می‌شینم.", "Sitting right here.")
        "SLEEP" -> t(isFa, "چند دقیقه چرت بزنم.", "Taking a quick nap.")
        "TALK" -> t(isFa, "می‌شنوم، بگو.", "Listening.")
        "WAVE" -> t(isFa, "حتماً، انجام میشه.", "On it.")
        "GLASSES" -> t(isFa, "شیشه‌ها تمیز شد.", "Shades clean.")
        "PHONE" -> t(isFa, "اعلان‌ها رو چک کنم.", "Checking messages.")
        "CLIPBOARD" -> t(isFa, "یادداشت شد.", "Noted.")
        "READING" -> t(isFa, "مشغول مطالعه.", "Reading up.")
        "IDEA" -> t(isFa, "یه فکری به ذهنم رسید.", "Got an idea.")
        "CONFUSED" -> t(isFa, "عجیب بود...", "Wait, what?")
        "SAD" -> t(isFa, "ضدحال شد.", "Well, that's rough.")
        "ANGRY" -> t(isFa, "کلافه‌ام کردی.", "Not cool.")
        "POINTER" -> t(isFa, "این قسمت رو ببین.", "Right here.")
        "SIUUU", "SIU" -> t(isFa, "ایول، گل کاشتی.", "Nailed it.")
        "JUTSU" -> t(isFa, "آماده اجرای فرمان.", "Ready for action.")
        "LAPTOP" -> t(isFa, "مشغول بررسی...", "Working on it...")
        "COFFEE", "SIP" -> t(isFa, "وقت یه قهوه داغه.", "Coffee break.")
        "LANDING", "PORTAL_IN" -> t(isFa, "حاضرم.", "I'm here.")
        "DROP" -> t(isFa, "آخ...", "Oof...")
        else -> t(isFa, "اینجام.", "Right here.")
    }
}
