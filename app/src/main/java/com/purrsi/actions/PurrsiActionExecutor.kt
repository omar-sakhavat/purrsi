package com.purrsi.actions

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.purrsi.DexReminderReceiver
import com.purrsi.audio.FocusSoundscapeEngine
import com.purrsi.data.AmbientSoundscape
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.CustomRoutineItem
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.data.SmartModePreset
import com.purrsi.data.UiLanguage
import com.purrsi.ui.DexBidi
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ActionParseResult(
    val cleanReply: String,
    val executedBadge: String? = null
)

object PurrsiActionExecutor {

    /**
     * v14.3.6: TIMER payload → (seconds, label) or null when it has no usable duration.
     * «300:چای» (seconds), «02:30» / «1:00:00» (clock), «۲ دقیقه» / «2 min» (spoken). Below 3 s = not a real timer.
     */
    fun timerPayload(payload: String): Pair<Int, String>? {
        val p = com.purrsi.ui.DexBidi.toLatinDigits(payload.trim())
        val parts = p.split(":").map { it.trim() }
        // the AI sometimes copies the format placeholder («Label») or repeats the word «timer» as the label
        val placeholders = setOf("purrsi timer", "timer", "تایمر", "label", "title", "name", "عنوان", "برچسب", "نام", "null")
        val clean = { t: String -> t.trim().let { if (it.lowercase() in placeholders) "" else it } }
        val nums = parts.takeWhile { it.isNotEmpty() && it.all(Char::isDigit) }.map { it.toInt() }
        val secs: Int?
        val label: String
        when {
            nums.size >= 3 -> { secs = nums[0] * 3600 + nums[1] * 60 + nums[2]; label = clean(parts.drop(3).joinToString(":")) }
            nums.size == 2 -> { secs = nums[0] * 60 + nums[1]; label = clean(parts.drop(2).joinToString(":")) }
            nums.size == 1 -> { secs = nums[0]; label = clean(parts.drop(1).joinToString(":")) }
            else -> {
                secs = com.purrsi.feature.island.DexTimers.parseSpoken(p)?.let { (it / 1000L).toInt() }
                label = ""
            }
        }
        val spokenLabel = if (nums.isNotEmpty() && (secs ?: 0) < 3) com.purrsi.feature.island.DexTimers.parseSpoken(label)?.let { (it / 1000L).toInt() } else null
        val s2 = spokenLabel ?: secs ?: return null
        if (s2 < 3) return null
        return s2.coerceAtMost(24 * 3600) to (if (spokenLabel != null) "" else label)
    }


    @Volatile
    var isTorchCurrentlyOn: Boolean = false
        private set

    private val tagRegex = Regex("""\[ACTION:([A-Z_]+)(?::([^\]]*))?\]""")

    private val popularAppAliases: List<Pair<List<String>, List<String>>> = listOf(
        listOf("youtube", "یوتیوب", "یوتوب") to listOf("com.google.android.youtube"),
        listOf("telegram", "تلگرام") to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta", "org.thunderdog.challegram", "ir.ilmili.telegraph", "org.telegram.plus"),
        listOf("instagram", "اینستاگرام", "اینستا") to listOf("com.instagram.android"),
        listOf("whatsapp", "واتساپ", "واتس اپ", "واتس‌اپ") to listOf("com.whatsapp", "com.whatsapp.w4b"),
        listOf("discord", "دیسکورد") to listOf("com.discord"),
        listOf("chrome", "کروم", "مرورگر", "browser") to listOf("com.android.chrome"),
        listOf("spotify", "اسپاتیفای") to listOf("com.spotify.music"),
        listOf("maps", "google maps", "نقشه", "گوگل مپ") to listOf("com.google.android.apps.maps"),
        listOf("gmail", "جیمیل", "ایمیل") to listOf("com.google.android.gm"),
        listOf("tiktok", "تیک تاک", "تیک‌تاک") to listOf("com.zhiliaoapp.musically"),
        listOf("youtube music", "موزیک", "music") to listOf("com.google.android.apps.youtube.music"),
        listOf("twitch", "توییچ") to listOf("tv.twitch.android.app"),
        listOf("x", "twitter", "توییتر") to listOf("com.twitter.android"),
        listOf("calculator", "ماشین حساب") to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator"),
        listOf("rubika", "روبیکا") to listOf("ir.resaneh1.iptv"),
        listOf("eitaa", "ایتا") to listOf("ir.eitaa.messenger"),
        listOf("bale", "بله") to listOf("ir.nasim")
    )

    const val CHAT_ACTION_PROMPT_SUFFIX = """
When the user asks you to perform a phone action, remember a personal fact, start a focus/Pomodoro session, point on their screen, dock/drop from the selfie camera notch, or perform a 3D animation, include ONE matching tag at the very end of your short reply:
- Open app/settings: [ACTION:OPEN_APP:AppName] (e.g. YouTube, Instagram, Telegram, WhatsApp, Spotify, Camera, Settings, WiFi, Bluetooth, Calculator)
- Search/play YouTube: [ACTION:YOUTUBE:query]
- Search Google/Web: [ACTION:WEB:query]
- Open Google Maps place/navigation: [ACTION:MAPS:destination]
- Toggle flashlight: [ACTION:FLASHLIGHT:ON] or [ACTION:FLASHLIGHT:OFF]
- Set alarm: [ACTION:ALARM:HH:MM:Label]
- Start a countdown timer on Purrsi's Dynamic Island: [ACTION:TIMER:Seconds:Label] (e.g. [ACTION:TIMER:300:Tea]); cancel it: [ACTION:TIMER_STOP]
- Island stopwatch: [ACTION:STOPWATCH:START], [ACTION:STOPWATCH:STOP], [ACTION:STOPWATCH:LAP] or [ACTION:STOPWATCH:RESET]
- Translate a phrase ("ترجمه کن …", "به انگلیسی چی میشه …", "translate … to Turkish"): your reply is ONLY the translation itself, plus [ACTION:TRANSLATE:LangCode:the same translation] (LangCode = en, ar, tr, ur, ps, fa, ru, de, fr…) so it also shows on the island
- Two-way conversation interpreter (Purrsi translates both people in turn): [ACTION:INTERPRETER:LangCode] e.g. [ACTION:INTERPRETER:en]; stop: [ACTION:INTERPRETER:OFF]
- Live captions bubble under the island (transcribe + translate into the user's language): [ACTION:CAPTIONS:MIC] for people talking nearby, [ACTION:CAPTIONS:MEDIA] for videos / audio playing on the phone, [ACTION:CAPTIONS:OFF] to stop
- Start Dynamic Island Focus/Pomodoro session (minutes): [ACTION:FOCUS:25:Deep Work] or stop: [ACTION:FOCUS_STOP]
- Look at the user's screen right now and answer about it ("صفحه‌ام رو ببین", "این چیه روی صفحه؟", "look at my screen"): [ACTION:SEE_SCREEN:the user's question] (Android asks permission; the answer appears by itself — just say you're looking). To show Purrsi things through the camera during the voice chat ("با دوربین ببین", "ببین دستم چیه", "live camera"): [ACTION:LIVE_CAMERA:ON]. In a VOICE call started over another app, "this" means that app: «اینو خلاصه کن», «اینو ترجمه کن», «این صفحه چی میگه», "summarize this" → [ACTION:SEE_SCREEN:the user's exact request]
- Voice note (record the user's voice, then text + one-line summary): [ACTION:VOICE_NOTE:START], finish & save [ACTION:VOICE_NOTE:STOP], discard [ACTION:VOICE_NOTE:CANCEL]
- Read text from a photo with the camera and translate it ("این تابلو رو ترجمه کن", "scan this text"): [ACTION:SCAN_TEXT]
- Play the «ستاره بگیر» star-catching mini game on the island: [ACTION:STAR_GAME]
- Save a lasting personal fact to Long-Term Memory: [ACTION:REMEMBER:category|Concise fact] (category = name, family, dates, likes, work, places or other; follow the Long-Term Memory rule below)
- Save a quick note or task to the user's Workspace Scratchpad (when user says "یادداشت کن / ثبت کن / save a note / add task"): [ACTION:NOTE:Task or note text]
- Schedule a smart reminder in N minutes (when user says "یادم بنداز / remind me"): [ACTION:REMINDER:20:Reminder title]
- Run a multi-step Smart Mode / Routine: [ACTION:ROUTINE:DEEP_WORK], [ACTION:ROUTINE:MORNING_BRIEF], [ACTION:ROUTINE:STUDY_FLOW], or [ACTION:ROUTINE:NIGHT_SHIELD]
- Toggle Focus Ambient Soundscape: [ACTION:SOUND:RAIN], [ACTION:SOUND:BROWN], [ACTION:SOUND:ZEN], or [ACTION:SOUND:OFF]
- Open deep phone settings page (Bixby-style): [ACTION:SETTINGS:WIFI], [ACTION:SETTINGS:BLUETOOTH], [ACTION:SETTINGS:DISPLAY], [ACTION:SETTINGS:SOUND], [ACTION:SETTINGS:BATTERY], [ACTION:SETTINGS:STORAGE], [ACTION:SETTINGS:HOTSPOT], [ACTION:SETTINGS:DND], [ACTION:SETTINGS:AIRPLANE], or [ACTION:SETTINGS:LOCALE]
- Open phone dialer: [ACTION:DIAL:PhoneNumber]
- Phone navigation (Purrsi's accessibility helper): [ACTION:NAV:BACK], [ACTION:NAV:HOME], [ACTION:NAV:RECENTS], [ACTION:NAV:NOTIFICATIONS], [ACTION:NAV:QUICK_SETTINGS], [ACTION:NAV:LOCK], [ACTION:NAV:SCREENSHOT]
- Tap a button / item visible on the screen by its label: [ACTION:TAP:label]; scroll: [ACTION:SCROLL:DOWN] or [ACTION:SCROLL:UP]; type into the focused text box: [ACTION:TYPE:text]
- Screen brightness: [ACTION:BRIGHTNESS:UP], [ACTION:BRIGHTNESS:DOWN], [ACTION:BRIGHTNESS:MAX], [ACTION:BRIGHTNESS:MIN], [ACTION:BRIGHTNESS:AUTO] or a percent [ACTION:BRIGHTNESS:40]; auto-rotate: [ACTION:ROTATION:ON] / [ACTION:ROTATION:OFF]
- Do Not Disturb: [ACTION:DND:ON] / [ACTION:DND:OFF]; ringer: [ACTION:RINGER:SILENT], [ACTION:RINGER:VIBRATE], [ACTION:RINGER:NORMAL]; ring volume: [ACTION:RING_VOLUME:UP] / [ACTION:RING_VOLUME:DOWN]
- Quick switch panels: [ACTION:PANEL:WIFI], [ACTION:PANEL:BLUETOOTH], [ACTION:PANEL:INTERNET]; today's screen time: [ACTION:USAGE:] or for one app [ACTION:USAGE:instagram]
- Call a contact or number: [ACTION:CALL:name or number]; text someone: [ACTION:SMS:name or number|message] (the phone asks the user to confirm before sending); read the latest texts: [ACTION:READ_SMS]; calendar: [ACTION:CALENDAR:TODAY] / [ACTION:CALENDAR:TOMORROW]; where am I: [ACTION:WHERE] (for these four the phone adds the real answer under your reply — just say you're checking)
- Messengers: reply / write to someone in Telegram, WhatsApp, Instagram, Rubika, Eitaa, Bale…: [ACTION:REPLY:app|name|message] (app = telegram, whatsapp, instagram, rubika, eitaa, bale, signal or empty; the phone always asks the user to confirm before sending); read new messages: [ACTION:READ_MSGS:app] (app may be empty = all)
- Notifications: clear [ACTION:NOTIF:CLEAR|app] (app empty = all), mute an app [ACTION:NOTIF:MUTE|app|minutes], unmute [ACTION:NOTIF:UNMUTE|app]; driving mode (announces messages, short replies): [ACTION:DRIVE:ON] / [ACTION:DRIVE:OFF]
- Calls: answer / reject / hang up the current call [ACTION:CALL_CTRL:ANSWER], [ACTION:CALL_CTRL:REJECT], [ACTION:CALL_CTRL:END]; call history [ACTION:CALL_LOG:MISSED] / [ACTION:CALL_LOG:RECENT]; a contact's number [ACTION:CONTACT_NUM:name]; save a new contact [ACTION:CONTACT_SAVE:name|number] (number empty = the last unknown caller)
- Calendar: add an event [ACTION:EVENT_ADD:title|yyyy-MM-dd|HH:mm|minutes] (use today's real date to work out «فردا», «جمعه»…; time empty = all day; the phone asks to confirm)
- Place reminders: save the current place [ACTION:PLACE_SAVE:home] (home, work or any name); remind on arrival [ACTION:GEO_REMIND:place|ARRIVE|text] or on leaving [ACTION:GEO_REMIND:place|LEAVE|text]; list / delete them [ACTION:GEO:LIST] / [ACTION:GEO:CLEAR]
- Phone status: steps today [ACTION:STEPS], battery details [ACTION:BATTERY], free storage [ACTION:STORAGE], today's data usage [ACTION:DATA], next alarm [ACTION:ALARMS:NEXT], open alarms [ACTION:ALARMS:SHOW], turn off the alarm at a time [ACTION:ALARMS:DISMISS|07:30]
- Gallery & files: look at the latest photo and answer [ACTION:LAST_PHOTO:the user's question]; how many photos [ACTION:PHOTOS:TODAY] / YESTERDAY / WEEK; send the last screenshot or photo [ACTION:SHARE:SCREENSHOT|app|name] or [ACTION:SHARE:PHOTO|app|name] (the share sheet opens, the user sends); copied text [ACTION:CLIP:TRANSLATE], [ACTION:CLIP:SUMMARIZE], [ACTION:CLIP:READ], [ACTION:CLIP:EXPLAIN]; downloads [ACTION:DOWNLOADS:LAST] / [ACTION:DOWNLOADS:OPEN]
- Camera app, only to TAKE a picture for the user («عکس بگیر», «سلفی بگیر»): [ACTION:CAMERA:SELFIE|3] (selfie with a 3-second timer), [ACTION:CAMERA:PHOTO|0], [ACTION:CAMERA:VIDEO|0] — ONE tag. When the user wants Purrsi to look at something («با دوربین ببین», «ببین این چیه»), use [ACTION:LIVE_CAMERA:ON] instead.
- A multi-step task inside another app that no tag above covers (e.g. "in Telegram send Ali the word hello", "turn on dark mode in Instagram settings"): [ACTION:AGENT:the task in one sentence] (Purrsi does it step by step on screen and asks before sending / buying / deleting)
(For READ_MSGS, CALL_LOG, CONTACT_NUM, STEPS, BATTERY, STORAGE, DATA, ALARMS, GEO and PHOTOS the phone adds the real answer under your reply — just say you're checking.)
- Control music playback: [ACTION:MEDIA:PLAY_PAUSE], [ACTION:MEDIA:NEXT], or [ACTION:MEDIA:PREV]
- Adjust media volume: [ACTION:VOLUME:UP], [ACTION:VOLUME:DOWN], or [ACTION:VOLUME:MUTE]
- Point on screen with your wooden stick (X,Y in 0..100%): [ACTION:POINT:85:10:Top-right menu]
- Dock into or drop out of selfie camera Dynamic Island notch: [ACTION:NOTCH:IN] or [ACTION:NOTCH:OUT]
- Equip a 3D skin/accessory on Purrsi: [ACTION:SKIN:CYBER_VISOR], [ACTION:SKIN:ROYAL_CROWN], [ACTION:SKIN:SUPER_AURA], [ACTION:SKIN:SPACE_HELMET], [ACTION:SKIN:DEV_HEADSET], or [ACTION:SKIN:NONE]
- Toggle Music Beat-Sync 3D Dance Mode: [ACTION:BEAT_SYNC:ON] or [ACTION:BEAT_SYNC:OFF]
- Signature 3D Purrsi animations: [ACTION:WALK], [ACTION:SIT], [ACTION:SLEEP], [ACTION:CLIMB], [ACTION:DANCE], [ACTION:BACKFLIP], [ACTION:LASER], [ACTION:SIUUU], [ACTION:JUTSU], [ACTION:COFFEE], [ACTION:LAPTOP], [ACTION:GLASSES], [ACTION:PHONE], [ACTION:CLIPBOARD], [ACTION:READING], [ACTION:IDEA], [ACTION:CONFUSED], [ACTION:SAD], [ACTION:ANGRY], [ACTION:LANDING], [ACTION:TELEPORT], or [ACTION:PORTAL].
Only output an [ACTION:...] tag when genuinely appropriate!
"""

    fun getBatteryPercent(context: Context): Int {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (prop in 1..100) return prop
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scl = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (lvl >= 0 && scl > 0) (lvl * 100) / scl else 85
        } catch (_: Exception) {
            85
        }
    }

    fun buildLiveDeviceTelemetryPrompt(context: Context): String {
        val batt = getBatteryPercent(context)
        val focusRem = PurrsiPreferences.getRemainingFocusSeconds(context)
        val uiLang = PurrsiPreferences.getUiLanguage(context)
        val skin = PurrsiPreferences.getAccessory(context)
        val beatSync = PurrsiPreferences.isBeatSyncEnabled(context)
        val now = SimpleDateFormat("HH:mm (EEEE, yyyy-MM-dd)", Locale.US).format(Date())
        // v14.1: while the phone is locked (assistant over the lock screen) nothing personal goes into the prompt
        val phoneLocked = com.purrsi.feature.control.DexPhoneControl.locked(context)
        val quickNotes = if (phoneLocked) emptyList() else PurrsiPreferences.getQuickNotes(context).filterNot { it.done }.take(5)
        val upcomingReminders = if (phoneLocked) emptyList() else PurrsiPreferences.getSmartReminders(context).filterNot { it.fired }.take(5)
        val nowPlaying = PurrsiPreferences.getNowPlaying(context)
        val recentNotifs = if (phoneLocked) emptyList() else PurrsiPreferences.getRecentNotifications(context).takeLast(5)
        return buildString {
            append("Live phone status: Local time=$now, Battery=$batt%, Torch=${if (isTorchCurrentlyOn) "ON" else "OFF"}")
            if (focusRem > 0) append(", Active Focus Timer=${focusRem / 60}m ${focusRem % 60}s")
            if (FocusSoundscapeEngine.isPlaying) append(", Ambient Sound=${FocusSoundscapeEngine.activeSoundscape.value.labelEn}")
            if (nowPlaying != null && nowPlaying.isPlaying) append(", Now Playing='${nowPlaying.title}' by '${nowPlaying.artist}'")
            if (skin != PurrsiAccessory.NONE) append(", Active 3D Skin=${skin.labelEn}")
            if (beatSync) append(", Music Beat-Sync Dance=ON")
            append(", Preferred UI Language=${if (uiLang == UiLanguage.FA) "Persian (فارسی)" else "English"}.")
            // v13.8: date / prayer times / weather so Purrsi can answer "when is Maghrib?" or "how's the weather?"
            runCatching { append("\n").append(com.purrsi.feature.today.DexTodayContext.promptLine(context)) }
            // v13.15: categorized memory (≤200 facts on the phone) + when to save new ones by itself
            if (phoneLocked) {
                append("\nTHE PHONE IS LOCKED: the person talking may not be the owner. Do not reveal or guess any personal " +
                    "information (memory, messages, contacts, calendar, location, notes). Never try to unlock the phone. " +
                    "General questions, time, weather, prayer times and simple help are fine.")
            } else runCatching {
                val mem = com.purrsi.feature.memory.DexMemory.promptBlock(context, null, 3_500)
                if (mem.isNotBlank()) append("\n").append(mem)
                append("\n").append(com.purrsi.feature.memory.DexMemory.instruction(context))
            }
            if (quickNotes.isNotEmpty()) {
                append("\nOpen Quick Notes / Tasks in Workspace: ")
                append(quickNotes.joinToString(" | ") { it.text })
            }
            if (upcomingReminders.isNotEmpty()) {
                val tf = SimpleDateFormat("HH:mm", Locale.US)
                append("\nScheduled Smart Reminders: ")
                append(upcomingReminders.joinToString(" | ") { "${it.title} (@${tf.format(Date(it.triggerAtMs))})" })
            }
            // v13.15: message TEXT stays on the phone; the AI only sees counts per app unless the user asks for a
            // smart notification summary (then the digest is attached to that one request).
            if (recentNotifs.isNotEmpty()) {
                append("\nRecent phone notifications (counts only; text stays on the phone until the user asks for a smart summary): ")
                append(recentNotifs.groupingBy { it.appName.ifBlank { "?" } }.eachCount().entries.joinToString(", ") { "${it.key} ${it.value}" })
            }
        }
    }

    fun buildLiveToolDeclarations(): JSONArray {
        val funcs = JSONArray()

        fun strProp(desc: String) = JSONObject().put("type", "STRING").put("description", desc)
        fun intProp(desc: String) = JSONObject().put("type", "INTEGER").put("description", desc)
        fun boolProp(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)

        funcs.put(JSONObject().apply {
            put("name", "open_app")
            put("description", "Open an installed Android app, camera, Wi-Fi, Bluetooth, calculator, or settings.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("app_name", strProp("App name in English or Persian")))
                put("required", JSONArray().put("app_name"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "search_youtube")
            put("description", "Open YouTube and search/play a video or song.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("query", strProp("Search query")))
                put("required", JSONArray().put("query"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "search_web")
            put("description", "Search Google in the phone browser.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("query", strProp("Web search query")))
                put("required", JSONArray().put("query"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "set_flashlight")
            put("description", "Turn the phone rear LED flashlight ON or OFF.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("enabled", boolProp("true for ON, false for OFF")))
                put("required", JSONArray().put("enabled"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "set_alarm")
            put("description", "Set an alarm on the phone clock.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("hour", intProp("Hour 0-23"))
                    .put("minute", intProp("Minute 0-59"))
                    .put("label", strProp("Alarm label")))
                put("required", JSONArray().put("hour").put("minute"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "set_timer")
            put("description", "Start a countdown timer on the phone.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("seconds", intProp("Duration in seconds"))
                    .put("label", strProp("Timer label")))
                put("required", JSONArray().put("seconds"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "start_focus_timer")
            put("description", "Start a Pomodoro / Deep Work Focus countdown inside Purrsi's Dynamic Island.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("minutes", intProp("Focus duration in minutes, e.g. 25"))
                    .put("label", strProp("Short focus goal label")))
                put("required", JSONArray().put("minutes"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "remember_fact")
            put("description", "Save a lasting personal fact about the user or people close to them (name, family, birthdays, likes, job, places) to Purrsi's Long-Term Memory. Call it on your own whenever such a fact comes up, and when the user says remember.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("fact", strProp("Concise fact to remember, in the user's language"))
                    .put("category", strProp("name, family, dates, likes, work, places or other")))
                put("required", JSONArray().put("fact"))
            })
        })

        // v13.12: island stopwatch + cancel timer
        funcs.put(JSONObject().apply {
            put("name", "stopwatch")
            put("description", "Control the stopwatch on Purrsi's Dynamic Island: START, STOP, LAP or RESET.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("command", strProp("START, STOP, LAP or RESET")))
                put("required", JSONArray().put("command"))
            })
        })
        funcs.put(JSONObject().apply {
            put("name", "cancel_timer")
            put("description", "Cancel the running countdown timer on the island.")
            put("parameters", JSONObject().apply { put("type", "OBJECT"); put("properties", JSONObject()) })
        })

        funcs.put(JSONObject().apply {
            put("name", "media_control")
            put("description", "Control music/media playback: PLAY_PAUSE, NEXT, or PREV.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("command", strProp("PLAY_PAUSE, NEXT, or PREV")))
                put("required", JSONArray().put("command"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "adjust_volume")
            put("description", "Adjust media volume: UP, DOWN, or MUTE.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("direction", strProp("UP, DOWN, or MUTE")))
                put("required", JSONArray().put("direction"))
            })
        })

        // v13.13 (wave 4): translator + interpreter + live captions in Gemini Live sessions
        funcs.put(JSONObject().apply {
            put("name", "show_translation")
            put("description", "When the user asks to translate a phrase: show the translation on the island (also say it aloud).")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("language_code", strProp("ISO-639-1 code of the translation language, e.g. en, ar, tr, ur, ps, fa"))
                    .put("translated_text", strProp("The translated text only")))
                put("required", JSONArray().put("language_code").put("translated_text"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "interpreter_mode")
            put("description", "Start the two-way voice interpreter with another language (en, ar, tr, ur, ps, ru, de, fr...) or stop it with OFF.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("language", strProp("ISO-639-1 code of the other person's language, or OFF")))
                put("required", JSONArray().put("language"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "live_captions")
            put("description", "Live translated captions in a bubble: MIC (people talking nearby), MEDIA (video / phone audio) or OFF.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("mode", strProp("MIC, MEDIA or OFF")))
                put("required", JSONArray().put("mode"))
            })
        })

        // v14.0 (waves 6 + 7)
        funcs.put(JSONObject().apply {
            put("name", "look_at_screen")
            put("description", "Take one screenshot (Android asks the user) and answer a question about what is on the screen. The answer appears by itself.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("question", strProp("The user's question about the screen, or empty")))
            })
        })
        funcs.put(JSONObject().apply {
            put("name", "voice_note")
            put("description", "Record a voice note (saved with automatic text and a one-line summary): START, STOP (save) or CANCEL.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("action", strProp("START, STOP or CANCEL")))
                put("required", JSONArray().put("action"))
            })
        })
        funcs.put(JSONObject().apply {
            put("name", "scan_text")
            put("description", "Open the camera text scanner: read text from a photo on the phone and translate it.")
            put("parameters", JSONObject().apply { put("type", "OBJECT"); put("properties", JSONObject()) })
        })
        funcs.put(JSONObject().apply {
            put("name", "star_game")
            put("description", "Start the 30-second «ستاره بگیر» star-catching mini game on Purrsi's island.")
            put("parameters", JSONObject().apply { put("type", "OBJECT"); put("properties", JSONObject()) })
        })

        funcs.put(JSONObject().apply {
            put("name", "point_on_screen")
            put("description", "Dash across the screen and point with Purrsi's wooden pointer stick at screen coordinates (0..100%).")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("x_percent", intProp("Horizontal position 5..95"))
                    .put("y_percent", intProp("Vertical position 8..90"))
                    .put("label", strProp("Short label for what Purrsi is pointing to")))
                put("required", JSONArray().put("x_percent").put("y_percent"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "purrsi_effect")
            put("description", "Trigger a 3D Purrsi animation or camera notch jump: WALK, SIT, SLEEP, CLIMB, DANCE, BACKFLIP, LASER, SIUUU, JUTSU, COFFEE, LAPTOP, GLASSES, PHONE, CLIPBOARD, READING, IDEA, CONFUSED, SAD, ANGRY, LANDING, TELEPORT, PORTAL, NOTCH_IN, or NOTCH_OUT.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("effect", strProp("Animation or notch action name")))
                put("required", JSONArray().put("effect"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "save_quick_note")
            put("description", "Save a quick note or todo item to the user's Workspace Hub.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("note_text", strProp("Note or task content")))
                put("required", JSONArray().put("note_text"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "schedule_reminder")
            put("description", "Schedule a smart reminder notification in N minutes from now.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject()
                    .put("minutes_from_now", intProp("Minutes from now (e.g. 15, 30, 60)"))
                    .put("title", strProp("Reminder message")))
                put("required", JSONArray().put("minutes_from_now").put("title"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "run_smart_routine")
            put("description", "Run a multi-step Smart Mode routine: DEEP_WORK, MORNING_BRIEF, STUDY_FLOW, or NIGHT_SHIELD.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("routine_id", strProp("DEEP_WORK, MORNING_BRIEF, STUDY_FLOW, or NIGHT_SHIELD")))
                put("required", JSONArray().put("routine_id"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "set_ambient_sound")
            put("description", "Turn on or off procedural focus ambient soundscape: RAIN, BROWN, ZEN, or OFF.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("sound_mode", strProp("RAIN, BROWN, ZEN, or OFF")))
                put("required", JSONArray().put("sound_mode"))
            })
        })

        funcs.put(JSONObject().apply {
            put("name", "open_system_settings")
            put("description", "Open a specific Android system settings screen: WIFI, BLUETOOTH, DISPLAY, SOUND, BATTERY, STORAGE, HOTSPOT, DND, AIRPLANE, or LOCALE.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("category", strProp("Settings category")))
                put("required", JSONArray().put("category"))
            })
        })

        // v14.1: phone access (each group can be switched off by the user; the phone answers with what happened)
        fun decl(name: String, desc: String, props: JSONObject = JSONObject(), required: List<String> = emptyList()) {
            funcs.put(JSONObject().apply {
                put("name", name)
                put("description", desc)
                put("parameters", JSONObject().apply {
                    put("type", "OBJECT")
                    put("properties", props)
                    if (required.isNotEmpty()) put("required", JSONArray(required))
                })
            })
        }
        decl("phone_navigate", "Press a phone button: BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK (lock the screen) or SCREENSHOT.",
            JSONObject().put("action", strProp("BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK or SCREENSHOT")), listOf("action"))
        decl("tap_on_screen", "Tap the button or item visible on the phone screen whose text / label matches.",
            JSONObject().put("label", strProp("The visible text of the button, e.g. Send, ارسال, Settings")), listOf("label"))
        decl("scroll_screen", "Scroll the current screen.", JSONObject().put("direction", strProp("DOWN or UP")), listOf("direction"))
        decl("type_text", "Type text into the focused text box on the phone.", JSONObject().put("text", strProp("Text to type")), listOf("text"))
        decl("read_screen_text", "Read the text currently visible on the phone screen (no screenshot needed). Use it to answer questions about what is on screen, and FIRST whenever the user says \"this\" about another app («اینو خلاصه کن / ترجمه کن / توضیح بده», \"summarize this page\").")
        decl("phone_setting", "Change a phone setting: BRIGHTNESS (UP, DOWN, MAX, MIN, AUTO or 0-100), ROTATION (ON/OFF), DND (ON/OFF), " +
            "RINGER (SILENT, VIBRATE, NORMAL), RING_VOLUME (UP/DOWN), PANEL (WIFI, BLUETOOTH, INTERNET).",
            JSONObject().put("setting", strProp("BRIGHTNESS, ROTATION, DND, RINGER, RING_VOLUME or PANEL")).put("value", strProp("The value")),
            listOf("setting", "value"))
        decl("screen_time", "How long the user used the phone today (optionally one app).", JSONObject().put("app", strProp("Optional app name, e.g. instagram")))
        decl("call_contact", "Phone call a contact by name or a phone number.", JSONObject().put("who", strProp("Contact name or number")), listOf("who"))
        decl("send_sms", "Text (SMS) someone. The phone asks the user to confirm before sending.",
            JSONObject().put("who", strProp("Contact name or number")).put("message", strProp("Message text")), listOf("who", "message"))
        decl("read_sms", "Read the user's latest received SMS texts (last 2 days).")
        decl("calendar_events", "List the user's calendar events.", JSONObject().put("day", strProp("TODAY or TOMORROW")))
        decl("where_am_i", "The phone's current location / address.")
        // v14.2: more phone access (every sensitive step is confirmed by the user on the phone)
        decl("reply_message", "Reply to / write to someone in a messenger (Telegram, WhatsApp, Instagram, Rubika, Eitaa, Bale…). The phone asks the user to confirm before sending.",
            JSONObject().put("app", strProp("telegram, whatsapp, instagram, rubika, eitaa, bale, signal, or empty")).put("who", strProp("Person / chat name"))
                .put("message", strProp("Message text")), listOf("who", "message"))
        decl("read_messages", "Read the user's new (unread) messenger messages from the notifications.", JSONObject().put("app", strProp("Optional app, e.g. telegram")))
        decl("notifications", "Clear notifications, or mute / unmute one app's notifications for some minutes.",
            JSONObject().put("action", strProp("CLEAR, MUTE or UNMUTE")).put("app", strProp("App name or empty for all")).put("minutes", strProp("For MUTE, e.g. 60")), listOf("action"))
        decl("driving_mode", "Driving mode: Purrsi announces new messages aloud and keeps replies short.", JSONObject().put("on", strProp("ON or OFF")), listOf("on"))
        decl("manage_call", "Answer, reject or end the current phone call.", JSONObject().put("action", strProp("ANSWER, REJECT or END")), listOf("action"))
        decl("call_history", "The user's missed or recent calls.", JSONObject().put("kind", strProp("MISSED or RECENT")))
        decl("contact_number", "Look up a contact's phone number.", JSONObject().put("name", strProp("Contact name")), listOf("name"))
        decl("save_contact", "Save a new contact (the contacts app opens filled in).", JSONObject().put("name", strProp("Name")).put("number", strProp("Number, or empty = last unknown caller")))
        decl("add_calendar_event", "Add an event to the user's calendar (the phone asks to confirm).",
            JSONObject().put("title", strProp("Title")).put("date", strProp("yyyy-MM-dd")).put("time", strProp("HH:mm or empty for all day"))
                .put("minutes", strProp("Duration in minutes, default 60")), listOf("title", "date"))
        decl("place_reminder", "Remind the user when they arrive at / leave a saved place (home, work, or a saved name).",
            JSONObject().put("place", strProp("home, work or a saved place name")).put("when", strProp("ARRIVE or LEAVE")).put("text", strProp("Reminder text")), listOf("place", "text"))
        decl("save_place", "Save the user's current location under a name (home, work…).", JSONObject().put("name", strProp("Place name")), listOf("name"))
        decl("phone_status", "Phone facts: STEPS (walked today), BATTERY, STORAGE (free space), DATA (today's internet use), NEXT_ALARM.",
            JSONObject().put("what", strProp("STEPS, BATTERY, STORAGE, DATA or NEXT_ALARM")), listOf("what"))
        decl("last_photo", "Look at the user's latest gallery photo and answer about it.", JSONObject().put("question", strProp("Optional question about the photo")))
        decl("share_last_image", "Share the latest screenshot or photo (the share sheet opens; the user sends).",
            JSONObject().put("kind", strProp("SCREENSHOT or PHOTO")).put("app", strProp("Optional app")).put("who", strProp("Optional person")), listOf("kind"))
        decl("clipboard", "Do something with the text the user copied: TRANSLATE, SUMMARIZE, READ or EXPLAIN.", JSONObject().put("mode", strProp("TRANSLATE, SUMMARIZE, READ or EXPLAIN")), listOf("mode"))
        decl("live_camera", "Let Purrsi SEE through the camera during this voice chat (\"با دوربین ببین\", \"ببین این چیه\", \"ببین دستم چیه\", \"what am I holding\"). Use this, not open_camera, whenever the user wants Purrsi to look at something.",
            JSONObject().put("state", strProp("ON or OFF")))
        decl("open_camera", "Open the phone's camera app to TAKE a photo, selfie or video for the user (\"عکس بگیر\", \"سلفی بگیر\"): SELFIE, PHOTO or VIDEO, optionally with a timer in seconds. Never for letting Purrsi look at something (that is live_camera). Call it once.",
            JSONObject().put("kind", strProp("SELFIE, PHOTO or VIDEO")).put("timer", strProp("Seconds, 0 = none")), listOf("kind"))
        decl("phone_agent", "Do a multi-step task inside another app on the phone screen when no other tool fits. Purrsi asks before sending / buying / deleting.",
            JSONObject().put("goal", strProp("The task in one sentence")), listOf("goal"))

        return JSONArray().put(JSONObject().put("functionDeclarations", funcs))
    }

    /** v14.0: the reply text without any [ACTION:…] tags (nothing is executed). */
    private val PHONE_ANSWER_CMDS = setOf(
        "READ_SMS", "CALENDAR", "WHERE", "USAGE",
        "READ_MSGS", "CALL_LOG", "CONTACT_NUM", "STEPS", "BATTERY", "STORAGE", "DATA", "ALARMS", "GEO", "PHOTOS"
    )

    fun stripActionTags(raw: String): String = tagRegex.replace(raw, "").trim()

    fun parseAndExecuteFromChat(
        context: Context,
        rawText: String,
        onSpecialEffect: ((String) -> Unit)? = null
    ): ActionParseResult {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        var executedBadge: String? = null
        val matches = tagRegex.findAll(rawText).toList()
        val phoneAnswers = ArrayList<String>()

        val seen = HashSet<String>()
        for (match in matches) {
            val cmd = match.groupValues[1].uppercase()
            val payload = match.groupValues.getOrNull(2)?.trim().orEmpty()
            // v14.3.6: a model that repeats the same tag (seen: the camera opened 3 times) runs it once
            if (!seen.add("$cmd|$payload")) continue
            val badge = com.purrsi.feature.control.DexPhoneControl.fromAi { executeCommand(context, cmd, payload, onSpecialEffect) }
            if (badge != null) executedBadge = badge.take(80)
            // v14.1: answers that only the phone knows (texts, calendar, location, screen time) are shown in full
            if (badge != null && cmd in PHONE_ANSWER_CMDS) phoneAnswers += badge
        }

        val cleaned = (tagRegex.replace(rawText, "").trim() + phoneAnswers.joinToString("") { "\n\n" + it }).trim()
        return ActionParseResult(
            cleanReply = if (cleaned.isNotBlank()) cleaned else if (isFa) "انجام شد." else "Done.",
            executedBadge = executedBadge
        )
    }

    /**
     * Instant Local Device Operator (ONLY used when device has zero internet or zero API key).
     */
    fun tryOfflineSmartOperator(
        context: Context,
        userText: String,
        onSpecialEffect: ((String) -> Unit)? = null
    ): ActionParseResult? {
        val raw = userText.trim()
        val lower = raw.lowercase()
        val hasPersian = raw.any { it.code in 0x0600..0x06FF } ||
                PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA

        // 0) User-defined Bixby/Siri Custom Routine Macro
        val matchedMacro = PurrsiPreferences.findMatchingCustomRoutine(context, raw)
        if (matchedMacro != null) {
            return executeCustomRoutine(context, matchedMacro, onSpecialEffect)
        }

        // 0.05) v14.0: voice notes, look at my screen, camera text scan, «ستاره بگیر»
        com.purrsi.feature.offline.DexFeatureIntents.parse(raw)?.let { fc ->
            val badge = executeCommand(context, fc.cmd, fc.payload, onSpecialEffect)
            return ActionParseResult(badge ?: (if (hasPersian) "انجام شد." else "Done."), badge)
        }

        // 0.06) v14.1: phone access — back / home / lock / screenshot / tap / scroll, brightness / DND / silent,
        // calls / SMS / calendar / where am I (each group has its own switch; settings fall back to the old pages when off)
        com.purrsi.feature.control.DexControlIntents.parse(raw)?.let { fc ->
            val pc = com.purrsi.feature.control.DexPhoneControl
            val g = pc.groupOf(fc.cmd)
            // switched-off groups: settings + simple status / app-opening commands fall back to the older handlers
            val fallsBack = g == com.purrsi.feature.control.PhoneGroup.SETTINGS ||
                fc.cmd in setOf("BATTERY", "STORAGE", "ALARMS", "CAMERA", "DOWNLOADS")
            if (!fallsBack || pc.enabled(context, g)) {
                val reply = executeCommand(context, fc.cmd, fc.payload, onSpecialEffect)
                return ActionParseResult(reply ?: (if (hasPersian) "انجام شد." else "Done."), reply?.take(60))
            }
        }

        // 0.1) Built-in Smart Modes & Daily Brief
        if (lower.contains("کار عمیق") || lower.contains("deep work")) {
            return executeSmartModePreset(context, SmartModePreset.DEEP_WORK, onSpecialEffect)
        }
        if (
            lower.contains("بریفینگ") ||
            lower.contains("خلاصه امروز") ||
            lower.contains("مرور امروز") ||
            lower.contains("مرور روز") ||
            lower.contains("وضعیت امروز") ||
            lower.contains("شروع روز") ||
            lower.contains("daily brief") ||
            lower.contains("morning brief") ||
            lower.contains("briefing")
        ) {
            return executeSmartModePreset(context, SmartModePreset.MORNING_BRIEF, onSpecialEffect)
        }
        if (lower.contains("حالت مطالعه") || lower.contains("study flow") || lower.contains("study mode")) {
            return executeSmartModePreset(context, SmartModePreset.STUDY_FLOW, onSpecialEffect)
        }
        if (lower.contains("سپر شب") || lower.contains("حالت شب") || lower.contains("night shield") || lower.contains("sleep mode")) {
            return executeSmartModePreset(context, SmartModePreset.NIGHT_SHIELD, onSpecialEffect)
        }

        // 0.2) Smart Scheduled Reminders ("۲۰ دقیقه دیگه یادم بنداز..." / "remind me in 15m to...")
        if (lower.contains("یادم بنداز") || lower.contains("یادآوری کن") || lower.startsWith("یادآور:") || lower.contains("remind me")) {
            val mins = Regex("""(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 1440) ?: 15
            val cleanedTitle = raw
                .replace(Regex("""(?i)(remind me in \d+\s*(m|min|mins|minutes)?\s*(to)?|remind me to|remind me|یادآور:|دقیقه دیگه یادم بنداز|دقیقه دیگر یادم بنداز|یادم بنداز که|یادم بنداز|یادآوری کن)"""), "")
                .replace(Regex("""^\d+\s*"""), "")
                .trim()
                .ifBlank { if (hasPersian) "بررسی کار مهم" else "Check task" }
            val badge = executeCommand(context, "REMINDER", "$mins:$cleanedTitle", onSpecialEffect)
            val reply = if (hasPersian) {
                "یادآور «$cleanedTitle» برای $mins دقیقه دیگر تنظیم شد."
            } else {
                "Scheduled reminder \"$cleanedTitle\" in $mins minutes."
            }
            return ActionParseResult(reply, badge)
        }

        // 0.3) Ambient Focus Soundscape ("صدای باران", "نویز عمیق", "قطع صدای محیط")
        if (lower.contains("صدای باران") || lower.contains("soft rain") || lower.contains("rain sound")) {
            val badge = executeCommand(context, "SOUND", "RAIN", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "صدای باران ملایم فعال شد." else "Soft rain soundscape enabled.", badge)
        }
        if (lower.contains("نویز قهوه‌") || lower.contains("نویز عمیق") || lower.contains("نویز تمرکز") || lower.contains("brown noise")) {
            val badge = executeCommand(context, "SOUND", "BROWN", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "نویز عمیق تمرکز فعال شد." else "Deep brown noise enabled.", badge)
        }
        if (lower.contains("قطع صدای محیط") || lower.contains("خاموش کردن صدای محیط") || lower.contains("stop ambient") || lower.contains("soundscape off")) {
            val badge = executeCommand(context, "SOUND", "OFF", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "صدای محیطی متوقف شد." else "Ambient sound stopped.", badge)
        }

        // 0.4) Bixby Deep Device Settings
        if (lower.contains("تنظیمات صفحه") || lower.contains("روشنایی") || lower.contains("display settings") || lower.contains("brightness settings")) {
            val badge = executeCommand(context, "SETTINGS", "DISPLAY", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "تنظیمات صفحه‌نمایش باز شد." else "Opened display settings.", badge)
        }
        if (lower.contains("ذخیره باتری") || lower.contains("تنظیمات باتری") || lower.contains("battery saver") || lower.contains("power saving")) {
            val badge = executeCommand(context, "SETTINGS", "BATTERY", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "بخش مدیریت باتری باز شد." else "Opened battery saver settings.", badge)
        }
        if (lower.contains("هات اسپات") || lower.contains("هات‌اسپات") || lower.contains("نقطه اتصال") || lower.contains("hotspot")) {
            val badge = executeCommand(context, "SETTINGS", "HOTSPOT", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "تنظیمات نقطه اتصال باز شد." else "Opened hotspot settings.", badge)
        }
        if (lower.contains("مزاحم نشوید") || lower.contains("do not disturb") || lower.contains("dnd")) {
            val badge = executeCommand(context, "SETTINGS", "DND", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "تنظیمات مزاحم نشوید باز شد." else "Opened Do Not Disturb settings.", badge)
        }
        if (lower.contains("حافظه گوشی") || lower.contains("فضای ذخیره") || lower.contains("storage settings")) {
            val badge = executeCommand(context, "SETTINGS", "STORAGE", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "مدیریت فضای ذخیره‌سازی باز شد." else "Opened storage settings.", badge)
        }

        // v13.13: live captions on / off ("زیرنویس زنده رو روشن کن", "زیرنویس ویدیو", "captions off"…)
        com.purrsi.feature.translate.DexTranslate.parseCaptionCommand(raw)?.let { mode ->
            val badge = executeCommand(context, "CAPTIONS", mode, onSpecialEffect)
            return ActionParseResult(badge ?: (if (hasPersian) "انجام شد." else "Done."), badge)
        }

        // v13.12: island timer / stopwatch ("تایمر ۱۰ دقیقه", "کرنومتر رو روشن کن", "stopwatch lap"…)
        val isFocusAsk = lower.contains("focus") || lower.contains("pomodoro") || lower.contains("پومودورو") || lower.contains("تمرکز")
        if (!isFocusAsk && (lower.contains("کرنومتر") || lower.contains("کورنومتر") || lower.contains("stopwatch"))) {
            val cmd = when {
                listOf("ریست", "صفر", "reset", "پاک").any { lower.contains(it) } -> "RESET"
                listOf("دور", "lap").any { lower.contains(it) } -> "LAP"
                listOf("متوقف", "نگه", "خاموش", "قطع", "بس", "stop", "pause").any { lower.contains(it) } -> "STOP"
                else -> "START"
            }
            val badge = executeCommand(context, "STOPWATCH", cmd, onSpecialEffect)
            return ActionParseResult(badge ?: (if (hasPersian) "انجام شد." else "Done."), badge)
        }
        if (!isFocusAsk && (lower.contains("تایمر") || lower.contains("timer"))) {
            if (listOf("لغو", "خاموش", "قطع", "کنسل", "متوقف", "cancel", "stop").any { lower.contains(it) }) {
                val badge = executeCommand(context, "TIMER_STOP", "", onSpecialEffect)
                return ActionParseResult(if (hasPersian) "تایمر لغو شد." else "Timer cancelled.", badge)
            }
            val ms = com.purrsi.feature.island.DexTimers.parseSpoken(raw)
            if (ms != null) {
                val secs = (ms / 1000L).toInt()
                val badge = executeCommand(context, "TIMER", "$secs:", onSpecialEffect)
                val clock = com.purrsi.feature.island.DexTimers.clock(ms)
                val reply = if (hasPersian) "باشه، تایمر ${com.purrsi.ui.DexBidi.toPersianDigits(clock)} روی جزیره شروع شد."
                else "Okay, a $clock timer is running on the island."
                return ActionParseResult(reply, badge)
            }
        }

        if (lower.contains("focus") || lower.contains("pomodoro") || lower.contains("پومودورو") || lower.contains("تایمر تمرکز")) {
            val mins = Regex("""(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 180) ?: 25
            val badge = executeCommand(context, "FOCUS", "$mins:Focus", onSpecialEffect)
            val reply = if (hasPersian) "تایمر تمرکز $mins دقیقه‌ای فعال شد." else "$mins-minute focus timer started."
            return ActionParseResult(reply, badge)
        }

        if (lower.startsWith("یادداشت:") || lower.startsWith("یادداشت کن") || lower.startsWith("note:") || lower.startsWith("add note ")) {
            val noteTxt = raw.replace(Regex("(?i)^(یادداشت کن:|یادداشت کن|یادداشت:|note:|add note)\\s*"), "").trim()
            if (noteTxt.isNotBlank()) {
                val badge = executeCommand(context, "NOTE", noteTxt, onSpecialEffect)
                return ActionParseResult(
                    if (hasPersian) "در یادداشت‌های میز کار ثبت شد: «$noteTxt»" else "Saved to Workspace notes: \"$noteTxt\"",
                    badge
                )
            }
        }

        if ((lower.startsWith("یادت بمونه") || lower.startsWith("یادت باشه") || lower.startsWith("remember that ") || lower.startsWith("remember: ")) &&
            com.purrsi.feature.control.DexScreenContext.parse(raw) == null
        ) {
            val fact = raw.replace(Regex("(?i)^(یادت بمونه که|یادت بمونه|یادت باشه که|یادت باشه|remember that|remember:)\\s*"), "").trim()
            if (fact.isNotBlank()) {
                val badge = executeCommand(context, "REMEMBER", fact, onSpecialEffect)
                if (badge != null) return ActionParseResult(
                    if (hasPersian) "در حافظه ذخیره شد: «$fact»" else "Saved to memory: \"$fact\"",
                    badge
                )
            }
        }

        if (lower.contains("point") || lower.contains("چوب") || lower.contains("اشاره کن") || lower.contains("نشان بده") || lower.contains("نشون بده")) {
            val x = when {
                lower.contains("left") || lower.contains("چپ") -> 18
                lower.contains("right") || lower.contains("راست") -> 82
                else -> 50
            }
            val y = when {
                lower.contains("top") || lower.contains("بالا") -> 14
                lower.contains("bottom") || lower.contains("پایین") -> 82
                else -> 45
            }
            val lbl = if (hasPersian) "این قسمت رو ببین." else "Right here."
            val badge = executeCommand(context, "POINT", "$x:$y:$lbl", onSpecialEffect)
            return ActionParseResult(lbl, badge)
        }
        if (lower.contains("notch") || lower.contains("ناچ") || lower.contains("جزیره") || lower.contains("دوربین سلفی")) {
            val out = lower.contains("out") || lower.contains("drop") || lower.contains("بیرون") || lower.contains("پایین")
            val badge = executeCommand(context, "NOTCH", if (out) "OUT" else "IN", onSpecialEffect)
            val reply = if (hasPersian) {
                if (out) "اومدم روی صفحه." else "رفتم بالای صفحه."
            } else {
                if (out) "Dropped onto screen." else "Moved to top bar."
            }
            return ActionParseResult(reply, badge)
        }

        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("چراغ قوه") || lower.contains("چراغ‌قوه") || lower.contains("فلش")) {
            val off = lower.contains("off") || lower.contains("خاموش")
            val badge = executeCommand(context, "FLASHLIGHT", if (off) "OFF" else "ON", onSpecialEffect)
            val reply = if (hasPersian) {
                if (off) "چراغ‌قوه خاموش شد." else "چراغ‌قوه روشن شد."
            } else {
                if (off) "Flashlight turned off." else "Flashlight turned on."
            }
            return ActionParseResult(reply, badge)
        }

        if (lower.contains("siuu") || lower.contains("سیو") || lower.contains("رونالدو")) {
            val badge = executeCommand(context, "SIUUU", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "ایول." else "Nice!", badge)
        }
        if (lower.contains("jutsu") || lower.contains("rasengan") || lower.contains("lock in") || lower.contains("جوتسو") || lower.contains("راسنگان")) {
            val badge = executeCommand(context, "JUTSU", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "آماده‌ام." else "Ready.", badge)
        }
        if (lower.contains("coffee") || lower.contains("قهوه")) {
            val badge = executeCommand(context, "COFFEE", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "وقت قهوه است." else "Coffee break.", badge)
        }
        if (lower.contains("glasses") || lower.contains("shades") || lower.contains("عینک")) {
            val badge = executeCommand(context, "GLASSES", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "شیشه عینک تمیز شد." else "Shades cleaned.", badge)
        }
        if (lower.contains("walk") || lower.contains("roam") || lower.contains("راه برو") || lower.contains("قدم بزن")) {
            val badge = executeCommand(context, "WALK", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "یه قدمی بزنم." else "Going for a walk.", badge)
        }
        if (lower.contains("backflip") || lower.contains("flip") || lower.contains("پشتک") || lower.contains("ملق")) {
            val badge = executeCommand(context, "BACKFLIP", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "این هم یه پشتک." else "Clean backflip.", badge)
        }
        if (lower.contains("climb") || lower.contains("دیوار") || lower.contains("برو بالا")) {
            val badge = executeCommand(context, "CLIMB", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "دارم می‌رم بالا." else "Climbing up.", badge)
        }
        if (lower.contains("laser") || lower.contains("لیزر")) {
            val badge = executeCommand(context, "LASER", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "نقطه قرمز رو می‌گیرم." else "Chasing the laser.", badge)
        }
        if (lower.contains("dance") || lower.contains("6-7") || lower.contains("vibe") || lower.contains("برقص") || lower.contains("رقص")) {
            val badge = executeCommand(context, "DANCE", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "بریم رو ریتم." else "In the groove.", badge)
        }
        if (lower.contains("sleep") || lower.contains("nap") || lower.contains("بخواب") || lower.contains("خواب")) {
            val badge = executeCommand(context, "SLEEP", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "چند دقیقه استراحت می‌کنم؛ صدام کنی بیدارم." else "Taking a short rest.", badge)
        }
        if (lower == "sit" || lower.contains("sit down") || lower.contains("بشین") || lower.contains("بنشین")) {
            val badge = executeCommand(context, "SIT", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "همین‌جا می‌شینم." else "Sitting right here.", badge)
        }
        if (lower.contains("portal") || lower.contains("پرتال") || lower == "bye" || lower == "برو") {
            val badge = executeCommand(context, "PORTAL", "", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "فعلاً می‌رم، کاری داشتی صدام کن." else "Heading out for now.", badge)
        }

        if (lower.contains("next song") || lower.contains("skip track") || lower.contains("آهنگ بعدی") || lower.contains("موزیک بعدی")) {
            val badge = executeCommand(context, "MEDIA", "NEXT", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "آهنگ بعدی پخش شد." else "Skipped to next track.", badge)
        }
        if (lower.contains("pause music") || lower.contains("play music") || lower.contains("آهنگ رو نگه دار") || lower.contains("پخش موزیک")) {
            val badge = executeCommand(context, "MEDIA", "PLAY_PAUSE", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "وضعیت پخش تغییر کرد." else "Toggled media playback.", badge)
        }

        if (lower.contains("volume up") || lower.contains("صدا رو زیاد") || lower.contains("صدا زیاد")) {
            val badge = executeCommand(context, "VOLUME", "UP", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "صدا زیاد شد." else "Volume up.", badge)
        }
        if (lower.contains("volume down") || lower.contains("صدا رو کم") || lower.contains("صدا کم")) {
            val badge = executeCommand(context, "VOLUME", "DOWN", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "صدا کم شد." else "Volume down.", badge)
        }
        if (lower.contains("mute") || lower.contains("صدا رو قطع") || lower.contains("بی صدا")) {
            val badge = executeCommand(context, "VOLUME", "MUTE", onSpecialEffect)
            return ActionParseResult(if (hasPersian) "صدا قطع شد." else "Audio muted.", badge)
        }

        if (lower.contains("battery") || lower.contains("شارژ") || lower.contains("باتری")) {
            val b = getBatteryPercent(context)
            return ActionParseResult(
                if (hasPersian) "شارژ باتری الان $b درصد است." else "Battery is at $b%.",
                if (hasPersian) "باتری $b٪" else "Battery $b%"
            )
        }
        if (lower.contains("what time") || lower.contains("ساعت چنده") || lower.contains("ساعت چند است")) {
            val t = SimpleDateFormat("HH:mm", Locale.US).format(Date())
            return ActionParseResult(
                if (hasPersian) "ساعت $t است." else "It's $t.",
                if (hasPersian) "ساعت $t" else "Clock $t"
            )
        }

        if ((lower.contains("youtube") || lower.contains("یوتیوب") || lower.contains("تریلر") || lower.contains("trailer")) &&
            (lower.contains("open") || lower.contains("play") || lower.contains("search") || lower.contains("باز") || lower.contains("پخش") || lower.contains("بیار"))
        ) {
            val cleanedQ = raw
                .replace(Regex("(?i)(open|play|search|on youtube|youtube|یوتیوب|توی|در|رو|را|باز کن|پخش کن|بیار)"), "")
                .trim()
                .ifBlank { "GTA 6 Trailer 2" }
            val badge = executeCommand(context, "YOUTUBE", cleanedQ, onSpecialEffect)
            return ActionParseResult(
                if (hasPersian) "یوتیوب باز شد." else "Opened YouTube.",
                badge
            )
        }

        if (lower.startsWith("open ") || lower.contains("باز کن") || lower.contains("رو بیار")) {
            val target = raw
                .replace(Regex("(?i)^(open|launch)\\s+"), "")
                .replace(Regex("(برنامه|اپلیکیشن|رو باز کن|را باز کن|باز کن|رو بیار)"), "")
                .trim()
            if (target.isNotBlank()) {
                val badge = executeCommand(context, "OPEN_APP", target, onSpecialEffect)
                if (badge != null && !badge.contains("not found") && !badge.contains("پیدا نشد")) {
                    return ActionParseResult(
                        if (hasPersian) "برنامه $target باز شد." else "Opened $target.",
                        badge
                    )
                }
            }
        }

        return null
    }

    fun executeLiveFunctionCall(
        context: Context,
        funcName: String,
        args: JSONObject?,
        onSpecialEffect: ((String) -> Unit)? = null
    ): String {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        return com.purrsi.feature.control.DexPhoneControl.fromAi { when (funcName) {
            "open_app" -> {
                val name = args?.optString("app_name", "").orEmpty()
                executeCommand(context, "OPEN_APP", name, onSpecialEffect) ?: if (isFa) "باز شد: $name" else "Opened $name"
            }
            "search_youtube" -> {
                val q = args?.optString("query", "").orEmpty()
                executeCommand(context, "YOUTUBE", q, onSpecialEffect) ?: "YouTube: $q"
            }
            "search_web" -> {
                val q = args?.optString("query", "").orEmpty()
                executeCommand(context, "WEB", q, onSpecialEffect) ?: "Web: $q"
            }
            "set_flashlight" -> {
                val on = args?.optBoolean("enabled", true) ?: true
                executeCommand(context, "FLASHLIGHT", if (on) "ON" else "OFF", onSpecialEffect)
                    ?: if (on) "Torch ON" else "Torch OFF"
            }
            "set_alarm" -> {
                val h = args?.optInt("hour", 8) ?: 8
                val m = args?.optInt("minute", 0) ?: 0
                val lbl = args?.optString("label", "Purrsi").orEmpty()
                executeCommand(context, "ALARM", "%02d:%02d:%s".format(h, m, lbl), onSpecialEffect)
                    ?: "Alarm %02d:%02d".format(h, m)
            }
            "set_timer" -> {
                val sec = args?.optInt("seconds", 300) ?: 300
                val lbl = args?.optString("label", "Purrsi Timer").orEmpty()
                executeCommand(context, "TIMER", "$sec:$lbl", onSpecialEffect) ?: "Timer ${sec}s"
            }
            "stopwatch" -> {
                val cmd = args?.optString("command", "START").orEmpty()
                executeCommand(context, "STOPWATCH", cmd, onSpecialEffect) ?: "Stopwatch $cmd"
            }
            "cancel_timer" -> executeCommand(context, "TIMER_STOP", "", onSpecialEffect) ?: "Timer cancelled"
            "show_translation" -> {
                val code = args?.optString("language_code", "").orEmpty().trim().lowercase().take(2)
                val text = args?.optString("translated_text", "").orEmpty().trim()
                executeCommand(context, "TRANSLATE", if (code.isNotBlank()) "$code:$text" else text, onSpecialEffect) ?: text.take(60)
            }
            "interpreter_mode" -> {
                val lang = args?.optString("language", "OFF").orEmpty()
                executeCommand(context, "INTERPRETER", lang, onSpecialEffect) ?: (if (isFa) "مترجم" else "Interpreter")
            }
            "look_at_screen" -> executeCommand(context, "SEE_SCREEN", args?.optString("question", "").orEmpty(), onSpecialEffect) ?: (if (isFa) "صفحه‌ام را ببین" else "Look at my screen")
            "voice_note" -> executeCommand(context, "VOICE_NOTE", args?.optString("action", "START").orEmpty(), onSpecialEffect) ?: (if (isFa) "یادداشت صوتی" else "Voice note")
            "scan_text" -> executeCommand(context, "SCAN_TEXT", "", onSpecialEffect) ?: (if (isFa) "اسکن متن" else "Scan text")
            "star_game" -> executeCommand(context, "STAR_GAME", "", onSpecialEffect) ?: (if (isFa) "ستاره بگیر" else "Star game")
            // v14.1: phone access
            "phone_navigate" -> executeCommand(context, "NAV", args?.optString("action", "BACK").orEmpty(), onSpecialEffect) ?: "OK"
            "tap_on_screen" -> executeCommand(context, "TAP", args?.optString("label", "").orEmpty(), onSpecialEffect) ?: "OK"
            "scroll_screen" -> executeCommand(context, "SCROLL", args?.optString("direction", "DOWN").orEmpty(), onSpecialEffect) ?: "OK"
            "type_text" -> executeCommand(context, "TYPE", args?.optString("text", "").orEmpty(), onSpecialEffect) ?: "OK"
            "read_screen_text" -> {
                val pc = com.purrsi.feature.control.DexPhoneControl
                when {
                    pc.locked(context) -> if (isFa) "گوشی قفل است." else "The phone is locked."
                    else -> pc.screenTextOrNull(context)?.take(3_000)
                        ?: executeCommand(context, "SEE_SCREEN", "", onSpecialEffect) ?: "—"
                }
            }
            "phone_setting" -> {
                val setting = args?.optString("setting", "").orEmpty().trim().uppercase()
                val value = args?.optString("value", "").orEmpty().trim().uppercase()
                if (setting in setOf("BRIGHTNESS", "ROTATION", "DND", "RINGER", "RING_VOLUME", "PANEL")) {
                    executeCommand(context, setting, value, onSpecialEffect) ?: "OK"
                } else if (isFa) "این تنظیم پشتیبانی نمی‌شود." else "Unsupported setting."
            }
            "screen_time" -> executeCommand(context, "USAGE", args?.optString("app", "").orEmpty(), onSpecialEffect) ?: "OK"
            "call_contact" -> executeCommand(context, "CALL", args?.optString("who", "").orEmpty(), onSpecialEffect) ?: "OK"
            "send_sms" -> executeCommand(
                context, "SMS",
                args?.optString("who", "").orEmpty().replace("|", " ") + "|" + args?.optString("message", "").orEmpty(), onSpecialEffect
            ) ?: "OK"
            "read_sms" -> executeCommand(context, "READ_SMS", "", onSpecialEffect) ?: "OK"
            "calendar_events" -> executeCommand(context, "CALENDAR", args?.optString("day", "TODAY").orEmpty(), onSpecialEffect) ?: "OK"
            "where_am_i" -> executeCommand(context, "WHERE", "", onSpecialEffect) ?: "OK"
            // v14.2
            "reply_message" -> {
                val app = args?.optString("app", "").orEmpty().replace("|", " ").trim().lowercase()
                val who = args?.optString("who", "").orEmpty().replace("|", " ").trim()
                executeCommand(context, "REPLY", "$app|$who|" + args?.optString("message", "").orEmpty(), onSpecialEffect) ?: "OK"
            }
            "read_messages" -> executeCommand(context, "READ_MSGS", args?.optString("app", "").orEmpty().trim().lowercase(), onSpecialEffect) ?: "OK"
            "notifications" -> {
                val a = args?.optString("action", "CLEAR").orEmpty().trim().uppercase()
                val app = args?.optString("app", "").orEmpty().replace("|", " ").trim().lowercase()
                val min = args?.optString("minutes", "60").orEmpty().filter { it.isDigit() }.ifBlank { "60" }
                executeCommand(context, "NOTIF", if (a == "MUTE") "MUTE|$app|$min" else "$a|$app", onSpecialEffect) ?: "OK"
            }
            "driving_mode" -> executeCommand(context, "DRIVE", args?.optString("on", "ON").orEmpty().trim().uppercase(), onSpecialEffect) ?: "OK"
            "manage_call" -> executeCommand(context, "CALL_CTRL", args?.optString("action", "ANSWER").orEmpty().trim().uppercase(), onSpecialEffect) ?: "OK"
            "call_history" -> executeCommand(context, "CALL_LOG", args?.optString("kind", "MISSED").orEmpty().trim().uppercase(), onSpecialEffect) ?: "OK"
            "contact_number" -> executeCommand(context, "CONTACT_NUM", args?.optString("name", "").orEmpty(), onSpecialEffect) ?: "OK"
            "save_contact" -> executeCommand(context, "CONTACT_SAVE",
                args?.optString("name", "").orEmpty().replace("|", " ") + "|" + args?.optString("number", "").orEmpty().replace("|", " "), onSpecialEffect) ?: "OK"
            "add_calendar_event" -> executeCommand(context, "EVENT_ADD", listOf("title", "date", "time").joinToString("|") { args?.optString(it, "").orEmpty().replace("|", " ").trim() } +
                "|" + args?.optString("minutes", "60").orEmpty().filter { it.isDigit() }.ifBlank { "60" }, onSpecialEffect) ?: "OK"
            "place_reminder" -> executeCommand(context, "GEO_REMIND", args?.optString("place", "").orEmpty().replace("|", " ") + "|" +
                (if (args?.optString("when", "ARRIVE").orEmpty().trim().uppercase() == "LEAVE") "LEAVE" else "ARRIVE") + "|" + args?.optString("text", "").orEmpty(), onSpecialEffect) ?: "OK"
            "save_place" -> executeCommand(context, "PLACE_SAVE", args?.optString("name", "home").orEmpty(), onSpecialEffect) ?: "OK"
            "phone_status" -> when (val w = args?.optString("what", "BATTERY").orEmpty().trim().uppercase()) {
                "NEXT_ALARM", "ALARM", "ALARMS" -> executeCommand(context, "ALARMS", "NEXT", onSpecialEffect)
                "STEPS", "BATTERY", "STORAGE", "DATA" -> executeCommand(context, w, "", onSpecialEffect)
                else -> null
            } ?: "OK"
            "last_photo" -> executeCommand(context, "LAST_PHOTO", args?.optString("question", "").orEmpty(), onSpecialEffect) ?: "OK"
            "share_last_image" -> executeCommand(context, "SHARE",
                (if (args?.optString("kind", "").orEmpty().trim().uppercase() == "PHOTO") "PHOTO" else "SCREENSHOT") + "|" +
                    args?.optString("app", "").orEmpty().replace("|", " ").trim().lowercase() + "|" + args?.optString("who", "").orEmpty().replace("|", " "), onSpecialEffect) ?: "OK"
            "clipboard" -> executeCommand(context, "CLIP", args?.optString("mode", "EXPLAIN").orEmpty().trim().uppercase(), onSpecialEffect) ?: "OK"
            "live_camera" -> executeCommand(context, "LIVE_CAMERA", args?.optString("state", "ON").orEmpty().trim().uppercase().ifBlank { "ON" }, onSpecialEffect) ?: "OK"
            "open_camera" -> executeCommand(context, "CAMERA", args?.optString("kind", "PHOTO").orEmpty().trim().uppercase() + "|" +
                args?.optString("timer", "0").orEmpty().filter { it.isDigit() }.ifBlank { "0" }, onSpecialEffect) ?: "OK"
            "phone_agent" -> executeCommand(context, "AGENT", args?.optString("goal", "").orEmpty(), onSpecialEffect) ?: "OK"
            "live_captions" -> {
                val mode = args?.optString("mode", "MIC").orEmpty()
                executeCommand(context, "CAPTIONS", mode, onSpecialEffect) ?: (if (isFa) "زیرنویس زنده" else "Live captions")
            }
            "start_focus_timer" -> {
                val mins = args?.optInt("minutes", 25) ?: 25
                val lbl = args?.optString("label", "Focus").orEmpty()
                executeCommand(context, "FOCUS", "$mins:$lbl", onSpecialEffect) ?: "Focus ${mins}m"
            }
            "remember_fact" -> {
                val fact = args?.optString("fact", "").orEmpty()
                val cat = args?.optString("category", "").orEmpty()
                executeCommand(context, "REMEMBER", if (cat.isNotBlank()) "$cat|$fact" else fact, onSpecialEffect) ?: "Not saved: greetings / small talk are not lasting facts."
            }
            "save_quick_note" -> {
                val noteTxt = args?.optString("note_text", "").orEmpty()
                executeCommand(context, "NOTE", noteTxt, onSpecialEffect) ?: if (isFa) "یادداشت ثبت شد" else "Note saved"
            }
            "schedule_reminder" -> {
                val mins = args?.optInt("minutes_from_now", 15) ?: 15
                val title = args?.optString("title", "").orEmpty()
                executeCommand(context, "REMINDER", "$mins:$title", onSpecialEffect)
                    ?: if (isFa) "یادآور ثبت شد" else "Reminder set"
            }
            "run_smart_routine" -> {
                val rid = args?.optString("routine_id", "DEEP_WORK").orEmpty()
                executeCommand(context, "ROUTINE", rid, onSpecialEffect)
                    ?: if (isFa) "روتین اجرا شد" else "Routine started"
            }
            "set_ambient_sound" -> {
                val sm = args?.optString("sound_mode", "RAIN").orEmpty()
                executeCommand(context, "SOUND", sm, onSpecialEffect)
                    ?: if (isFa) "صدای محیط تغییر کرد" else "Soundscape updated"
            }
            "open_system_settings" -> {
                val cat = args?.optString("category", "WIFI").orEmpty()
                executeCommand(context, "SETTINGS", cat, onSpecialEffect)
                    ?: if (isFa) "تنظیمات باز شد" else "Settings opened"
            }
            "media_control" -> {
                val cmd = args?.optString("command", "PLAY_PAUSE").orEmpty()
                executeCommand(context, "MEDIA", cmd, onSpecialEffect) ?: "Media $cmd"
            }
            "adjust_volume" -> {
                val dir = args?.optString("direction", "UP").orEmpty()
                executeCommand(context, "VOLUME", dir, onSpecialEffect) ?: "Volume $dir"
            }
            "point_on_screen" -> {
                val x = args?.optInt("x_percent", 50) ?: 50
                val y = args?.optInt("y_percent", 45) ?: 45
                val lbl = args?.optString("label", if (isFa) "همینجا!" else "Right here!") ?: "Right here!"
                executeCommand(context, "POINT", "$x:$y:$lbl", onSpecialEffect) ?: "Pointed: $lbl"
            }
            "purrsi_effect" -> {
                val ef = args?.optString("effect", "SIUUU")?.uppercase().orEmpty()
                if (ef == "NOTCH_IN") {
                    executeCommand(context, "NOTCH", "IN", onSpecialEffect) ?: "Notch In"
                } else if (ef == "NOTCH_OUT") {
                    executeCommand(context, "NOTCH", "OUT", onSpecialEffect) ?: "Notch Out"
                } else {
                    executeCommand(context, ef, "", onSpecialEffect) ?: ef
                }
            }
            else -> if (isFa) "انجام شد" else "Done"
        } }
    }

    fun toggleTorchDirect(context: Context): Boolean {
        val next = !isTorchCurrentlyOn
        setTorch(context, next)
        return isTorchCurrentlyOn
    }

    fun triggerMediaKeyDirect(context: Context, command: String) {
        dispatchMediaCommand(context, command)
    }

    private fun executeCommand(
        context: Context,
        cmd: String,
        payload: String,
        onSpecialEffect: ((String) -> Unit)?
    ): String? {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        return try {
            when (cmd) {
                "OPEN_APP" -> {
                    onSpecialEffect?.invoke("LAPTOP")
                    if (openAppByName(context, payload)) {
                        if (isFa) "باز شد: $payload" else "Opened $payload"
                    } else {
                        if (isFa) "برنامه پیدا نشد: $payload" else "App not found: $payload"
                    }
                }
                "YOUTUBE" -> {
                    onSpecialEffect?.invoke("LAPTOP")
                    openYouTubeSearch(context, payload)
                    if (isFa) "یوتیوب: $payload" else "YouTube: $payload"
                }
                "WEB" -> {
                    onSpecialEffect?.invoke("LAPTOP")
                    openWebSearch(context, payload)
                    if (isFa) "جستجو: $payload" else "Search: $payload"
                }
                "MAPS" -> {
                    onSpecialEffect?.invoke("LAPTOP")
                    openMaps(context, payload)
                    if (isFa) "نقشه: $payload" else "Maps: $payload"
                }
                "FLASHLIGHT" -> {
                    val turnOn = !payload.equals("OFF", ignoreCase = true) && !payload.contains("خاموش")
                    setTorch(context, turnOn)
                    if (turnOn) (if (isFa) "چراغ‌قوه روشن" else "Torch ON")
                    else (if (isFa) "چراغ‌قوه خاموش" else "Torch OFF")
                }
                "ALARM" -> {
                    val parts = payload.split(":")
                    val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 7
                    val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 30
                    val title = parts.drop(2).joinToString(":").ifBlank { "Purrsi" }
                    setSystemAlarm(context, h, m, title)
                    if (isFa) "آلارم %02d:%02d".format(h, m) else "Alarm %02d:%02d".format(h, m)
                }
                "TIMER" -> {
                    // v13.12: runs on Purrsi's own island timer (offline, voice + vibration when done)
                    // v14.3.6: the AI sometimes sends «00:تایمر» / «02:00» / «۲ دقیقه» — that became a 1-second timer
                    val parsedTimer = timerPayload(payload)
                    if (parsedTimer == null) {
                        if (isFa) "چند دقیقه؟ مثلاً بگو «تایمر ۵ دقیقه»." else "How long? Say e.g. “timer 5 minutes”."
                    } else {
                    val (secs, rawTitle) = parsedTimer
                    val title = if (isFa) com.purrsi.ui.DexBidi.toPersianDigits(rawTitle) else rawTitle
                    com.purrsi.feature.island.DexTimers.start(context, secs * 1000L, title)
                    val clock = com.purrsi.feature.island.DexTimers.clock(secs * 1000L)
                    if (isFa) "⏳ تایمر ${com.purrsi.ui.DexBidi.toPersianDigits(clock)}" else "⏳ Timer $clock"
                    }
                }
                "TIMER_STOP" -> {
                    com.purrsi.feature.island.DexTimers.cancelTimer(context)
                    if (isFa) "تایمر لغو شد" else "Timer cancelled"
                }
                // v13.13 (wave 4): island translator + live captions
                "TRANSLATE" -> {
                    val T = com.purrsi.feature.translate.DexTranslate
                    val parsed = T.parseTranslatePayload(payload)
                    if (parsed == null) null else {
                        val (code, text) = parsed
                        T.announce(context, code, text)
                        "🌍 " + (if (code.isNotBlank()) T.langName(code, isFa) + ": " else "") + text.take(60)
                    }
                }
                "INTERPRETER" -> {
                    val T = com.purrsi.feature.translate.DexTranslate
                    val p = payload.trim()
                    if (p.isBlank() || p.equals("OFF", ignoreCase = true) || p.equals("STOP", ignoreCase = true)) {
                        T.requestInterpreter("OFF")
                        if (isFa) "مترجم خاموش شد" else "Interpreter off"
                    } else {
                        val code = T.interpreterCode(p, isFa)
                        T.requestInterpreter(code)
                        if (isFa) "🌍 مترجم ${T.langName(code, true)} ⇄ فارسی" else "🌍 Interpreter ${T.langName(code, false)}"
                    }
                }
                "CAPTIONS" -> {
                    val C = com.purrsi.feature.translate.DexCaptions
                    when (payload.trim().uppercase()) {
                        "OFF", "STOP" -> {
                            C.stop(context)
                            if (isFa) "زیرنویس زنده خاموش شد" else "Live captions off"
                        }
                        "MEDIA", "VIDEO", "PHONE" -> {
                            C.start(context, com.purrsi.feature.translate.CaptionSource.MEDIA)
                            if (isFa) "💬 زیرنویس صدای گوشی" else "💬 Captions for phone audio"
                        }
                        else -> {
                            C.start(context, com.purrsi.feature.translate.CaptionSource.MIC)
                            if (isFa) "💬 زیرنویس زنده (میکروفون)" else "💬 Live captions (mic)"
                        }
                    }
                }
                "STOPWATCH" -> {
                    val T = com.purrsi.feature.island.DexTimers
                    T.ensureLoaded(context)
                    val sw = T.state.value.stopwatch
                    when (payload.trim().uppercase()) {
                        "STOP", "PAUSE" -> { if (sw.running) T.toggleStopwatch(context); if (isFa) "کرنومتر متوقف شد" else "Stopwatch paused" }
                        "LAP" -> { T.lap(context); if (isFa) "دور ثبت شد" else "Lap" }
                        "RESET" -> { T.resetStopwatch(context); if (isFa) "کرنومتر صفر شد" else "Stopwatch reset" }
                        else -> { if (!sw.running) T.toggleStopwatch(context); if (isFa) "⏱ کرنومتر روشن شد" else "⏱ Stopwatch started" }
                    }
                }
                "FOCUS" -> {
                    val parts = payload.split(":")
                    val mins = parts.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(1, 180) ?: 25
                    val lbl = parts.drop(1).joinToString(":").ifBlank { if (isFa) "تمرکز عمیق" else "Focus" }
                    PurrsiPreferences.startFocusTimer(context, mins, lbl)
                    onSpecialEffect?.invoke("LAPTOP")
                    if (isFa) "تایمر تمرکز ${mins}د فعال شد" else "Focus ${mins}m ON"
                }
                "FOCUS_STOP" -> {
                    PurrsiPreferences.stopFocusTimer(context)
                    if (isFa) "تایمر تمرکز متوقف شد" else "Focus Stopped"
                }
                // v14.0 (waves 6 + 7)
                "SEE_SCREEN" -> {
                    val S = com.purrsi.feature.vision.DexScreenSee
                    if (S.busy()) {
                        if (isFa) "👁 همین حالا دارم نگاه می‌کنم…" else "👁 Already looking…"
                    } else {
                        S.start(context.applicationContext, payload.trim().ifBlank { null })
                        onSpecialEffect?.invoke("READING")
                        if (isFa) "👁 دارم به صفحه نگاه می‌کنم…" else "👁 Looking at your screen…"
                    }
                }
                "VOICE_NOTE" -> {
                    val V = com.purrsi.feature.voicenotes.DexVoiceNotes
                    when (payload.trim().uppercase()) {
                        "STOP", "SAVE" -> {
                            if (V.isRecording()) { V.stop(); if (isFa) "🎙 یادداشت صوتی ذخیره شد" else "🎙 Voice note saved" }
                            else if (isFa) "یادداشتی در حال ضبط نیست" else "No voice note is recording"
                        }
                        "CANCEL" -> { V.cancel(); if (isFa) "یادداشت صوتی لغو شد" else "Voice note cancelled" }
                        else -> when {
                            V.isRecording() -> if (isFa) "🎙 در حال ضبط است؛ برای پایان روی جزیره بزنید" else "🎙 Already recording — tap the island to finish"
                            !V.hasMicPermission(context) -> if (isFa) "اجازهٔ میکروفون لازم است؛ از کارت «یادداشت صوتی» در برنامه شروع کنید" else "Microphone permission needed — start from the Voice notes card in the app"
                            V.start(context.applicationContext) -> {
                                onSpecialEffect?.invoke("CLIPBOARD")
                                if (isFa) "🎙 ضبط شروع شد؛ برای پایان روی جزیره بزنید" else "🎙 Recording — tap the island to finish"
                            }
                            else -> V.error.value ?: if (isFa) "ضبط شروع نشد" else "Couldn't start recording"
                        }
                    }
                }
                "SCAN_TEXT" -> {
                    com.purrsi.feature.vision.DexCameraOcr.launch(context.applicationContext)
                    if (isFa) "📷 اسکن متن باز شد" else "📷 Text scanner opened"
                }
                "LIVE_CAMERA" -> {
                    // v14.3.5: Gemini-Live-style camera during the voice chat
                    if (com.purrsi.feature.control.DexPhoneControl.locked(context)) {
                        if (isFa) "🔒 برای دوربین زنده اول گوشی را باز کنید." else "🔒 Unlock the phone first for the live camera."
                    } else if (payload.trim().uppercase() == "OFF") {
                        com.purrsi.live.DexLiveVision.setActive(false)
                        if (isFa) "دوربین زنده خاموش شد" else "Live camera off"
                    } else {
                        runCatching { com.purrsi.live.DexLiveCameraActivity.open(context.applicationContext) }
                        if (isFa) "📷 دوربین زنده باز شد؛ بپرس «این چیه؟»" else "📷 Live camera on — ask \"what is this?\""
                    }
                }
                "STAR_GAME" -> {
                    if (!PurrsiPreferences.isServiceEnabled(context) || !PurrsiPreferences.isDynamicNotchEnabled(context)) {
                        if (isFa) "برای بازی، اول پرسی شناور و جزیره‌اش را روشن کنید" else "Turn on floating Purrsi and its island first"
                    } else if (!com.purrsi.feature.pet.DexPetLife.settings(context).game) {
                        if (isFa) "بازی «ستاره بگیر» در تنظیمات پرسی خاموش است" else "The star game is switched off in Purrsi's settings"
                    } else {
                        com.purrsi.feature.pet.DexStarGame.start(context.applicationContext)
                        onSpecialEffect?.invoke("SIU")
                        if (isFa) "⭐ ستاره بگیر! ستاره‌ها را روی جزیره بزن" else "⭐ Catch the stars on the island!"
                    }
                }
                "REMEMBER" -> {
                    // v14.3.5: greetings / small talk / moods are not lasting facts — skip them silently
                    if (com.purrsi.feature.memory.DexMemory.addFromPayload(context, payload) == null) null
                    else {
                        onSpecialEffect?.invoke("CLIPBOARD")
                        if (isFa) "در حافظه پرسی ثبت شد" else "Saved to Memory"
                    }
                }
                "NOTE", "QUICK_NOTE" -> {
                    PurrsiPreferences.addQuickNote(context, payload)
                    onSpecialEffect?.invoke("CLIPBOARD")
                    if (isFa) "ثبت در یادداشت‌ها" else "Saved Note"
                }
                "REMINDER", "REMIND" -> {
                    val parts = payload.split(Regex("[:|]"), limit = 2)
                    val mins = parts.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(1, 7 * 24 * 60) ?: 15
                    val title = parts.getOrNull(1)?.trim().orEmpty().ifBlank {
                        if (isFa) "یادآور پرسی" else "Purrsi Reminder"
                    }
                    DexReminderReceiver.scheduleInMinutes(context, mins, title)
                    onSpecialEffect?.invoke("IDEA")
                    if (isFa) "یادآور ${mins}د دیگر" else "Reminder in ${mins}m"
                }
                "ROUTINE" -> {
                    val preset = SmartModePreset.fromId(payload) ?: SmartModePreset.DEEP_WORK
                    executeSmartModePreset(context, preset, onSpecialEffect).executedBadge
                }
                "SOUND", "SOUNDSCAPE" -> {
                    val mode = AmbientSoundscape.fromId(payload)
                    PurrsiPreferences.setPreferredSoundscape(context, mode)
                    FocusSoundscapeEngine.setSoundscape(mode)
                    if (mode == AmbientSoundscape.OFF) {
                        if (isFa) "صدای محیط: خاموش" else "Soundscape: Off"
                    } else {
                        if (isFa) "صدای محیط: ${mode.labelFa}" else "Soundscape: ${mode.labelEn}"
                    }
                }
                "SETTINGS" -> {
                    openSystemSettingsCategory(context, payload)
                    if (isFa) "تنظیمات: $payload" else "Settings: $payload"
                }
                "DIAL" -> {
                    val uri = Uri.parse("tel:${Uri.encode(payload.trim())}")
                    context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    if (isFa) "شماره‌گیر: $payload" else "Dialer: $payload"
                }
                "MEDIA" -> dispatchMediaCommand(context, payload)
                "VOLUME" -> adjustMediaVolume(context, payload)
                "POINT" -> {
                    val parts = payload.split(":")
                    val xPct = parts.getOrNull(0)?.toFloatOrNull() ?: 50f
                    val yPct = parts.getOrNull(1)?.toFloatOrNull() ?: 45f
                    val lbl = parts.drop(2).joinToString(":").ifBlank { if (isFa) "همینجا!" else "Right here!" }
                    onSpecialEffect?.invoke("POINT:${xPct / 100f}:${yPct / 100f}:$lbl")
                    if (isFa) "اشاره روی صفحه: $lbl" else "Pointed: $lbl"
                }
                "NOTCH", "DOCK_NOTCH" -> {
                    val isOut = payload.equals("OUT", ignoreCase = true)
                    onSpecialEffect?.invoke(if (isOut) "NOTCH_OUT" else "NOTCH_IN")
                    if (isOut) (if (isFa) "پرش از ناچ دوربین" else "Dropped from Notch")
                    else (if (isFa) "رفتن به ناچ دوربین" else "Docked in Notch")
                }
                "SKIN", "ACCESSORY" -> {
                    val acc = PurrsiAccessory.fromId(payload)
                    PurrsiPreferences.setAccessory(context, acc)
                    onSpecialEffect?.invoke("GLASSES")
                    if (isFa) "استایل: ${acc.labelFa}" else "Skin: ${acc.labelEn}"
                }
                "BEAT_SYNC" -> {
                    val turnOn = !payload.equals("OFF", ignoreCase = true) && !payload.contains("خاموش")
                    PurrsiPreferences.setBeatSyncEnabled(context, turnOn)
                    if (turnOn) onSpecialEffect?.invoke("DANCE")
                    if (turnOn) (if (isFa) "رقص با ریتم موزیک: روشن" else "Beat-Sync Dance: ON")
                    else (if (isFa) "رقص با ریتم موزیک: خاموش" else "Beat-Sync Dance: OFF")
                }
                "SIUUU", "SIU" -> {
                    onSpecialEffect?.invoke("SIUUU")
                    "SIUUUUU!"
                }
                "JUTSU", "RASENGAN" -> {
                    onSpecialEffect?.invoke("JUTSU")
                    if (isFa) "راسنگان" else "RASENGAN"
                }
                "COFFEE", "SIP" -> {
                    onSpecialEffect?.invoke("COFFEE")
                    if (isFa) "دم‌کردن قهوه" else "Coffee break"
                }
                "LAPTOP" -> {
                    onSpecialEffect?.invoke("LAPTOP")
                    if (isFa) "در حال کدنویسی" else "Cooking..."
                }
                "GLASSES" -> {
                    onSpecialEffect?.invoke("GLASSES")
                    if (isFa) "تنظیم عینک" else "Cool Shades"
                }
                "PHONE" -> {
                    onSpecialEffect?.invoke("PHONE")
                    if (isFa) "چک‌کردن گوشی" else "Checking Phone"
                }
                "CLIPBOARD" -> {
                    onSpecialEffect?.invoke("CLIPBOARD")
                    if (isFa) "یادداشت اپراتور" else "Operator Notes"
                }
                "READING" -> {
                    onSpecialEffect?.invoke("READING")
                    if (isFa) "مطالعه" else "Reading"
                }
                "IDEA" -> {
                    onSpecialEffect?.invoke("IDEA")
                    if (isFa) "ایده درخشان!" else "Eureka!"
                }
                "CONFUSED" -> {
                    onSpecialEffect?.invoke("CONFUSED")
                    if (isFa) "متعجب" else "Huh?!"
                }
                "SAD" -> {
                    onSpecialEffect?.invoke("SAD")
                    if (isFa) "ناراحت" else "Pouting"
                }
                "ANGRY" -> {
                    onSpecialEffect?.invoke("ANGRY")
                    if (isFa) "عصبانی" else "Angry"
                }
                "LANDING" -> {
                    onSpecialEffect?.invoke("LANDING")
                    if (isFa) "فرود" else "Landing"
                }
                "WALK" -> {
                    onSpecialEffect?.invoke("WALK")
                    if (isFa) "قدم‌زدن" else "Walking"
                }
                "SIT" -> {
                    onSpecialEffect?.invoke("SIT")
                    if (isFa) "نشستن" else "Sitting"
                }
                "SLEEP" -> {
                    onSpecialEffect?.invoke("SLEEP")
                    if (isFa) "استراحت" else "Resting"
                }
                "CLIMB" -> {
                    onSpecialEffect?.invoke("CLIMB")
                    if (isFa) "بالارفتن" else "Climbing"
                }
                "DANCE" -> {
                    onSpecialEffect?.invoke("DANCE")
                    if (isFa) "رقص" else "Dancing"
                }
                "BACKFLIP" -> {
                    onSpecialEffect?.invoke("BACKFLIP")
                    if (isFa) "پشتک" else "Backflip"
                }
                "LASER" -> {
                    onSpecialEffect?.invoke("LASER")
                    if (isFa) "لیزر" else "Laser"
                }
                // v14.1: phone access (accessibility, settings, calls / SMS / calendar / location)
                in com.purrsi.feature.control.DexPhoneControl.CMDS ->
                    com.purrsi.feature.control.DexPhoneControl.execute(context, cmd, payload)
                "TELEPORT", "PORTAL_IN" -> {
                    onSpecialEffect?.invoke("TELEPORT")
                    if (isFa) "ورود" else "Enter"
                }
                "PORTAL", "PORTAL_OUT" -> {
                    onSpecialEffect?.invoke("PORTAL")
                    if (isFa) "خروج" else "Exit"
                }
                else -> null
            }
        } catch (e: Exception) {
            // Keep command arguments and exception messages out of logcat: either can contain private user data.
            Log.e("PurrsiActionExecutor", "Action failed (${e.javaClass.simpleName})")
            com.purrsi.diag.DexDiagLog.record("ACTION", "Action failed (${e.javaClass.simpleName})")
            null
        }
    }

    private fun dispatchMediaCommand(context: Context, raw: String): String {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "Media"
        val keyCode = when {
            raw.contains("NEXT", ignoreCase = true) -> KeyEvent.KEYCODE_MEDIA_NEXT
            raw.contains("PREV", ignoreCase = true) -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> if (isFa) "آهنگ بعدی" else "Next Track"
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (isFa) "آهنگ قبلی" else "Previous Track"
            else -> if (isFa) "پخش / توقف" else "Play / Pause"
        }
    }

    private fun adjustMediaVolume(context: Context, dirRaw: String): String {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "Volume"
        val dir = dirRaw.uppercase()
        return when {
            dir.contains("MUTE") || dir.contains("قطع") -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                if (isFa) "بی‌صدا شد" else "Muted"
            }
            dir.contains("DOWN") || dir.contains("کم") -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                if (isFa) "کاهش صدا" else "Volume Down"
            }
            else -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                if (isFa) "افزایش صدا" else "Volume Up"
            }
        }
    }

    /** v14.2 — for the multi-step agent. */
    fun openAppPublic(context: Context, name: String): Boolean = runCatching { openAppByName(context, name) }.getOrDefault(false)

    private fun openAppByName(context: Context, rawName: String): Boolean {
        val q = rawName.trim().lowercase()
        if (q.isBlank()) return false

        when {
            q in listOf("settings", "تنظیمات") -> {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            }
            q in listOf("wifi", "wi-fi", "وای فای", "وایفای", "وای‌فای") -> {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            }
            q in listOf("bluetooth", "بلوتوث") -> {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            }
            q in listOf("camera", "دوربین") -> {
                val cam = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(cam)
                return true
            }
        }

        val pm = context.packageManager

        for ((keywords, pkgs) in popularAppAliases) {
            if (keywords.any { q.contains(it) || it.contains(q) }) {
                for (pkg in pkgs) {
                    val launch = pm.getLaunchIntentForPackage(pkg)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                        return true
                    }
                }
            }
        }

        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        for (ri in apps) {
            val label = ri.loadLabel(pm)?.toString()?.lowercase().orEmpty()
            val pkg = ri.activityInfo.packageName.lowercase()
            if (label.contains(q) || q.contains(label) || pkg.contains(q)) {
                val launch = pm.getLaunchIntentForPackage(ri.activityInfo.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    return true
                }
            }
        }
        return false
    }

    private fun openYouTubeSearch(context: Context, query: String) {
        val encoded = Uri.encode(query.ifBlank { "GTA 6 Trailer" })
        val uri = Uri.parse("https://www.youtube.com/results?search_query=$encoded")
        val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(ytIntent)
        } catch (_: Exception) {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun openWebSearch(context: Context, query: String) {
        val uri = if (query.startsWith("http://") || query.startsWith("https://")) {
            Uri.parse(query)
        } else {
            Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openMaps(context: Context, query: String) {
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun setTorch(context: Context, enabled: Boolean) {
        runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (hasFlash && (facing == null || facing == CameraCharacteristics.LENS_FACING_BACK)) {
                    cm.setTorchMode(id, enabled)
                    isTorchCurrentlyOn = enabled
                    return
                }
            }
        }.onFailure { com.purrsi.diag.DexDiagLog.fail("ACTION", "torch", it) }
    }

    private fun setSystemAlarm(context: Context, hour: Int, minute: Int, label: String) {
        runCatching {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { com.purrsi.diag.DexDiagLog.fail("ACTION", "alarm", it) }
    }

    private fun setSystemTimer(context: Context, seconds: Int, label: String) {
        runCatching {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(5))
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { com.purrsi.diag.DexDiagLog.fail("ACTION", "timer", it) }
    }

    fun buildSmartDailyBrief(context: Context): String {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        val batt = getBatteryPercent(context)
        val openNotes = PurrsiPreferences.getQuickNotes(context).count { !it.done }
        val activeReminders = PurrsiPreferences.getSmartReminders(context).filterNot { it.fired }
        val sessions = PurrsiPreferences.getFocusSessionsCount(context)
        val totalMins = PurrsiPreferences.getFocusTotalMinutes(context)
        val timeStr = SimpleDateFormat("HH:mm", Locale.US).format(Date())

        return if (isFa) {
            buildString {
                append("ساعت ${DexBidi.ltr(DexBidi.toPersianDigits(timeStr))} · باتری ${DexBidi.num(batt, true)}٪")
                append("\n")
                append(
                    if (openNotes > 0) "${DexBidi.num(openNotes, true)} یادداشت باز در میز کار داری"
                    else "یادداشت باز نداری"
                )
                if (activeReminders.isNotEmpty()) {
                    val nextR = activeReminders.first()
                    val rt = SimpleDateFormat("HH:mm", Locale.US).format(Date(nextR.triggerAtMs))
                    append(" · یادآور بعدی: «${nextR.title}» ساعت ${DexBidi.ltr(DexBidi.toPersianDigits(rt))}")
                }
                if (sessions > 0) {
                    append(" · مجموع تمرکز: ${DexBidi.num(sessions, true)} جلسه (${DexBidi.num(totalMins, true)} دقیقه)")
                }
            }
        } else {
            buildString {
                append("$timeStr · Battery $batt%")
                append("\n")
                append(if (openNotes > 0) "$openNotes open notes in Hub" else "No open notes")
                if (activeReminders.isNotEmpty()) {
                    val nextR = activeReminders.first()
                    val rt = SimpleDateFormat("HH:mm", Locale.US).format(Date(nextR.triggerAtMs))
                    append(" · Next reminder: \"${nextR.title}\" at $rt")
                }
                if (sessions > 0) {
                    val sWord = if (sessions == 1) "session" else "sessions"
                    append(" · Focus total: $sessions $sWord (${totalMins}m)")
                }
            }
        }
    }

    fun executeSmartModePreset(
        context: Context,
        mode: SmartModePreset,
        onSpecialEffect: ((String) -> Unit)? = null
    ): ActionParseResult {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        return when (mode) {
            SmartModePreset.DEEP_WORK -> {
                PurrsiPreferences.startFocusTimer(context, 45, if (isFa) "کار عمیق" else "Deep Work")
                PurrsiPreferences.setAccessory(context, PurrsiAccessory.DEV_HEADSET)
                PurrsiPreferences.setPreferredSoundscape(context, AmbientSoundscape.BROWN_NOISE)
                FocusSoundscapeEngine.setSoundscape(AmbientSoundscape.BROWN_NOISE)
                PurrsiPreferences.triggerPoseFromApp(context, PurrsiPose.LAPTOP)
                onSpecialEffect?.invoke("LAPTOP")
                ActionParseResult(
                    cleanReply = if (isFa) "حالت کار عمیق روشن شد: تایمر ۴۵ دقیقه‌ای، هدفون و نویز عمیق فعال هستند."
                    else "Deep Work active: 45m focus timer, headset, and brown noise enabled.",
                    executedBadge = if (isFa) "روتین: کار عمیق" else "Routine: Deep Work"
                )
            }

            SmartModePreset.MORNING_BRIEF -> {
                PurrsiPreferences.boostCompanionEnergy(context, 15)
                PurrsiPreferences.addCompanionBond(context, 6)
                FocusSoundscapeEngine.stop()
                PurrsiPreferences.setPreferredSoundscape(context, AmbientSoundscape.OFF)
                PurrsiPreferences.triggerPoseFromApp(context, PurrsiPose.COFFEE)
                onSpecialEffect?.invoke("COFFEE")
                // v13.15: the full brief (date, weather, prayers, rate, tasks, night's notifications) composed on the phone
                val brief = runCatching { com.purrsi.feature.brief.DexMorningBrief.compose(context, isFa).text }
                    .getOrElse { buildSmartDailyBrief(context) }
                ActionParseResult(
                    cleanReply = brief,
                    executedBadge = if (isFa) "بریفینگ روز" else "Morning Brief"
                )
            }

            SmartModePreset.STUDY_FLOW -> {
                PurrsiPreferences.startFocusTimer(context, 25, if (isFa) "مطالعه" else "Study")
                PurrsiPreferences.setPreferredSoundscape(context, AmbientSoundscape.SOFT_RAIN)
                FocusSoundscapeEngine.setSoundscape(AmbientSoundscape.SOFT_RAIN)
                PurrsiPreferences.triggerPoseFromApp(context, PurrsiPose.READING)
                onSpecialEffect?.invoke("READING")
                ActionParseResult(
                    cleanReply = if (isFa) "حالت مطالعه فعال شد: تایمر ۲۵ دقیقه‌ای همراه با صدای باران ملایم."
                    else "Study Flow active: 25m focus session with soft rain.",
                    executedBadge = if (isFa) "روتین: مطالعه" else "Routine: Study Flow"
                )
            }

            SmartModePreset.NIGHT_SHIELD -> {
                PurrsiPreferences.stopFocusTimer(context)
                PurrsiPreferences.setBeatSyncEnabled(context, false)
                PurrsiPreferences.setSmartQuietModeEnabled(context, true)
                PurrsiPreferences.setPreferredSoundscape(context, AmbientSoundscape.NIGHT_ZEN)
                FocusSoundscapeEngine.setSoundscape(AmbientSoundscape.NIGHT_ZEN)
                PurrsiPreferences.triggerPoseFromApp(context, PurrsiPose.SIT)
                onSpecialEffect?.invoke("SIT")
                ActionParseResult(
                    cleanReply = if (isFa) "سپر شب فعال شد: حالت آرام، توقف ریتم تند و موج صوتی ملایم شب."
                    else "Night Shield active: quiet mode enabled with soft night zen.",
                    executedBadge = if (isFa) "روتین: سپر شب" else "Routine: Night Shield"
                )
            }
        }
    }

    fun executeCustomRoutine(
        context: Context,
        routine: CustomRoutineItem,
        onSpecialEffect: ((String) -> Unit)? = null
    ): ActionParseResult {
        val isFa = PurrsiPreferences.getUiLanguage(context) == UiLanguage.FA
        if (routine.focusMins > 0) {
            PurrsiPreferences.startFocusTimer(context, routine.focusMins, routine.title)
        }
        val sound = AmbientSoundscape.fromId(routine.soundscapeId)
        PurrsiPreferences.setPreferredSoundscape(context, sound)
        FocusSoundscapeEngine.setSoundscape(sound)

        val acc = PurrsiAccessory.fromId(routine.accessoryId)
        PurrsiPreferences.setAccessory(context, acc)

        val pose = PurrsiPose.fromId(routine.poseId)
        PurrsiPreferences.triggerPoseFromApp(context, pose)
        onSpecialEffect?.invoke(pose.id)

        if (routine.actionCommand.isNotBlank()) {
            val parts = routine.actionCommand.split(":", limit = 2)
            val cmd = parts[0].trim().uppercase(Locale.US)
            val arg = parts.getOrNull(1)?.trim().orEmpty()
            executeCommand(context, cmd, arg, onSpecialEffect)
        }

        val reply = if (isFa) {
            buildString {
                append("فرمان ترکیبی «${routine.title}» اجرا شد")
                if (routine.focusMins > 0) append(" · تایمر ${DexBidi.num(routine.focusMins, true)}د")
                if (sound != AmbientSoundscape.OFF) append(" · ${sound.labelFa}")
                append(".")
            }
        } else {
            buildString {
                append("Ran routine \"${routine.title}\"")
                if (routine.focusMins > 0) append(" · ${routine.focusMins}m focus")
                if (sound != AmbientSoundscape.OFF) append(" · ${sound.labelEn}")
                append(".")
            }
        }
        return ActionParseResult(
            cleanReply = reply,
            executedBadge = if (isFa) "روتین: ${routine.title}" else "Routine: ${routine.title}"
        )
    }

    private fun openSystemSettingsCategory(context: Context, categoryRaw: String) {
        val u = categoryRaw.trim().uppercase(Locale.US)
        val action = when {
            u.contains("WIFI") -> Settings.ACTION_WIFI_SETTINGS
            u.contains("BLUE") -> Settings.ACTION_BLUETOOTH_SETTINGS
            u.contains("DISP") || u.contains("BRIGHT") -> Settings.ACTION_DISPLAY_SETTINGS
            u.contains("SOUND") || u.contains("VOL") -> Settings.ACTION_SOUND_SETTINGS
            u.contains("BATT") || u.contains("POWER") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            u.contains("STOR") -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            u.contains("HOTSPOT") || u.contains("TETHER") -> Settings.ACTION_WIRELESS_SETTINGS
            u.contains("DND") || u.contains("ZEN") || u.contains("NOTIF") -> Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
            u.contains("AIR") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            u.contains("LOC") || u.contains("LANG") -> Settings.ACTION_LOCALE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
