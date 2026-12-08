package com.purrsi.feature.offline

/** A spoken / typed command for a v14.0 feature: executor tag name + payload. */
data class FeatureCmd(val cmd: String, val payload: String = "")

/**
 * v14.0 (waves 6 + 7) — phrases the phone understands by itself (no AI, works offline):
 *  «یادداشت صوتی بگیر» / «تمومش کن» → VOICE_NOTE, «صفحه‌ام رو ببین (و بگو …)» → SEE_SCREEN,
 *  «متن رو اسکن کن» / «با دوربین ترجمه کن» → SCAN_TEXT, «ستاره بگیر» / «بیا بازی کنیم» → STAR_GAME.
 * Pure (unit-tested).
 */
object DexFeatureIntents {

    private val voiceNote = listOf(
        "یادداشت صوتی", "یادداشت صدا", "یاداشت صوتی", "ضبط صدا", "صدامو ضبط", "صدام رو ضبط", "صدایم را ضبط", "صدام را ضبط",
        "voice note", "voice memo", "record a note", "record my voice"
    )
    private val voiceShow = listOf("نشون", "نشان", "لیست", "کجاست", "کجان", "چند تا", "show", "list", "where")
    private val cancelWords = listOf("لغو", "کنسل", "پاکش", "cancel", "discard")
    private val stopWords = listOf("تمام", "تموم", "بسه", "ذخیره", "متوقف", "قطع", "stop", "save", "finish", "end")

    private val seeScreen = listOf(
        "صفحه ام را ببین", "صفحه ام رو ببین", "صفحمو ببین", "صفحه مو ببین", "صفحه رو ببین", "صفحه را ببین",
        "صفحه گوشیمو ببین", "صفحه گوشیم رو ببین", "صفحه گوشی رو ببین", "صفحه گوشی را ببین",
        "به صفحه نگاه کن", "به صفحه ام نگاه کن", "به صفحم نگاه کن", "به صفحه گوشی نگاه کن",
        "روی صفحه چیه", "رو صفحه چیه", "روی صفحه چی هست", "توی صفحه چیه", "روی صفحه چی نوشته",
        "look at my screen", "look at the screen", "see my screen", "what's on my screen", "what is on my screen",
        "check my screen", "read my screen"
    )
    private val scanText = listOf(
        "اسکن متن", "متن رو اسکن", "متن را اسکن", "متنو اسکن", "با دوربین ترجمه", "ترجمه با دوربین", "عکس بگیر ترجمه",
        "عکس بگیر و ترجمه", "متن عکس رو بخون", "متن عکس را بخوان", "از روی عکس بخون", "اسکنر متن",
        "scan text", "scan a text", "scan the text", "camera translate", "translate with camera", "translate with the camera"
    )
    private val starGame = listOf(
        "ستاره بگیر", "بازی ستاره", "بیا بازی کنیم", "بازی کنیم", "بریم بازی", "یه بازی کنیم", "یک بازی کنیم", "حوصلم سر رفته بازی",
        "play a game", "star game", "let's play", "lets play", "catch the stars", "catch stars"
    )

    // v14.3.5: the live camera in the voice chat (NOT «دوربین رو باز کن» = the camera app)
    private val liveCamera = listOf(
        "با دوربین ببین", "از دوربین ببین", "با دوربین نگاه کن", "از دوربین نگاه کن", "دوربین زنده", "تماس تصویری با پرسی", "تصویری حرف بزنیم",
        "ببین جلوم چیه", "ببین جلوی من چیه", "ببین دستم چیه", "ببین تو دستم چیه", "ببین این جلوم چیه",
        "live camera", "look through the camera", "look through my camera", "see through the camera", "see through my camera",
        "what am i holding", "what am i looking at", "video chat with purrsi", "video chat with purrsi"
    )

    private fun String.hasAny(w: List<String>) = w.any { contains(it) }

    fun parse(raw: String): FeatureCmd? {
        val t = DexLocalBrain.normalize(raw)
        if (t.isBlank()) return null
        if (t.hasAny(voiceNote)) {
            if (t.hasAny(voiceShow)) return null // «یادداشت‌های صوتیم رو نشون بده» → the AI / the hub
            return when {
                t.hasAny(cancelWords) -> FeatureCmd("VOICE_NOTE", "CANCEL")
                t.hasAny(stopWords) -> FeatureCmd("VOICE_NOTE", "STOP")
                else -> FeatureCmd("VOICE_NOTE", "START")
            }
        }
        seeScreen.firstOrNull { t.contains(it) }?.let { phrase ->
            return FeatureCmd("SEE_SCREEN", question(t, phrase))
        }
        if (t.hasAny(liveCamera)) return FeatureCmd("LIVE_CAMERA", "ON")
        if (t.hasAny(scanText)) return FeatureCmd("SCAN_TEXT")
        if (t.hasAny(starGame)) return FeatureCmd("STAR_GAME", "START")
        return null
    }

    private val lead = Regex("^(و بعد|و|and|then|بعد|لطفا|لطفاً|please|پرسی|purrsi)(\\s+|$)")

    /** What's left of the sentence after the trigger phrase («… و بگو این ارور چیه» → «بگو این ارور چیه»). */
    fun question(t: String, phrase: String): String {
        val i = t.indexOf(phrase)
        val before = t.substring(0, i).trim()
        val after = t.substring(i + phrase.length).trim()
        var rest = listOf(before, after).filter { it.isNotBlank() }.joinToString(" ")
        // «پرسی … و بگو …» → «بگو …»: strip names / politeness / connectors in any order
        repeat(3) {
            rest = rest.replace(lead, "").trim()
        }
        return if (rest.split(' ').count { it.isNotBlank() } < 2) "" else rest.take(300)
    }
}
