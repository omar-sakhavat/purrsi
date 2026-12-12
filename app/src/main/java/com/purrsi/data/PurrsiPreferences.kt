package com.purrsi.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class PurrsiPose(
    val id: String,
    val labelEn: String,
    val labelFa: String
) {
    IDLE("IDLE", "Idle", "ایستاده"),
    WALK("WALK", "Walk", "قدم‌زدن"),
    SIT("SIT", "Sit", "نشستن"),
    TALK("TALK", "Speaking", "صحبت"),
    SLEEP("SLEEP", "Sleep", "استراحت"),
    CLIMB("CLIMB", "Climb", "بالارفتن"),
    DANCE("DANCE", "Dance", "رقص"),
    BACKFLIP("BACKFLIP", "Backflip", "پشتک"),
    LASER("LASER", "Laser", "لیزر"),
    WAVE("WAVE", "Thumbs Up", "تأیید"),
    LAPTOP("LAPTOP", "Laptop", "لپ‌تاپ"),
    COFFEE("COFFEE", "Coffee", "قهوه"),
    SIP("SIP", "Sipping", "نوشیدن قهوه"),
    PHONE("PHONE", "Phone", "بررسی گوشی"),
    GLASSES("GLASSES", "Shades", "تمیزکردن عینک"),
    CLIPBOARD("CLIPBOARD", "Notes", "یادداشت"),
    READING("READING", "Reading", "مطالعه"),
    IDEA("IDEA", "Idea", "ایده"),
    CONFUSED("CONFUSED", "Confused", "متعجب"),
    SAD("SAD", "Upset", "ناراحت"),
    ANGRY("ANGRY", "Angry", "عصبانی"),
    POINTER("POINTER", "Pointer", "اشاره‌گر"),
    DRAG_LEFT("DRAG_LEFT", "Drag Left", "کشیدن به چپ"),
    DRAG_RIGHT("DRAG_RIGHT", "Drag Right", "کشیدن به راست"),
    DROP("DROP", "Fall", "سقوط"),
    PORTAL_IN("PORTAL_IN", "Enter", "ورود"),
    SIU("SIU", "Celebrate", "شادی"),
    JUTSU("JUTSU", "Action", "آماده‌باش"),
    LANDING("LANDING", "Landing", "فرود"),
    PORTAL_OUT("PORTAL_OUT", "Exit", "خروج");

    val title: String get() = labelEn

    fun localized(isFa: Boolean): String = if (isFa) labelFa else labelEn

    companion object {
        fun fromId(id: String?): PurrsiPose {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: IDLE
        }
    }
}

enum class PurrsiAccessory(
    val id: String,
    val labelEn: String,
    val labelFa: String
) {
    NONE("NONE", "Default", "پیش‌فرض"),
    CYBER_VISOR("CYBER_VISOR", "Cyber Visor", "ویزور نئونی"),
    ROYAL_CROWN("ROYAL_CROWN", "Crown", "تاج طلایی"),
    SUPER_AURA("SUPER_AURA", "Energy Aura", "هاله نور"),
    SPACE_HELMET("SPACE_HELMET", "Space Helmet", "کلاه فضایی"),
    DEV_HEADSET("DEV_HEADSET", "Headset", "هدفون"),
    // v1.8.0 shop items — earned with coins from focus sessions, never sold for money
    STAR_SCARF("STAR_SCARF", "Star Scarf", "شال ستاره‌ای"),
    MINT_BOW("MINT_BOW", "Mint Bow", "پاپیون نعنایی"),
    MOON_COLLAR("MOON_COLLAR", "Moon Collar", "قلادهٔ ماه");

    fun localized(isFa: Boolean): String = if (isFa) labelFa else labelEn

    companion object {
        fun fromId(id: String?): PurrsiAccessory {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NONE
        }
    }
}

enum class UiLanguage(val code: String) {
    FA("FA"),
    EN("EN");

    companion object {
        fun fromCode(code: String?): UiLanguage {
            return when {
                code.equals("EN", ignoreCase = true) -> EN
                code.equals("FA", ignoreCase = true) -> FA
                else -> FA
            }
        }
    }
}

enum class AiProviderType(val titleEn: String, val badgeEn: String) {
    GEMINI_CLOAKED("Gemini Direct", "GEMINI"),
    GEMINI_DIRECT("Gemini Direct", "GEMINI"),
    GEMINI_RELAY("Cloudflare Relay", "RELAY"),
    GROQ_NOVPN("Groq", "GROQ"),
    OPENROUTER_NOVPN("OpenRouter", "OPENROUTER"),
    HYBRID_AUTO("Gemini Auto", "AUTO")
}

enum class GeminiVoiceOption(
    val voiceName: String,
    val titleEn: String,
    val subtitleEn: String,
    val titleFa: String
) {
    PUCK("Puck", "Puck", "Energetic (Default)", "پاک (پیش‌فرض)"),
    FENRIR("Fenrir", "Fenrir", "Deep & steady", "فنریر (صدای بم)"),
    CHARON("Charon", "Charon", "Calm & smooth", "شارون (آرام)"),
    AOEDE("Aoede", "Aoede", "Warm & natural", "آئوده (صمیمی)"),
    KORE("Kore", "Kore", "Clear & crisp", "کوره (شفاف)"),
    // v13.8: more official Gemini prebuilt voices (all free-tier, work on Live + TTS models)
    ZEPHYR("Zephyr", "Zephyr", "Bright", "زفیر (روشن)"),
    LEDA("Leda", "Leda", "Youthful", "لدا (جوان)"),
    ORUS("Orus", "Orus", "Firm", "اوروس (محکم)"),
    ENCELADUS("Enceladus", "Enceladus", "Breathy", "انسلادوس (نرم)"),
    IAPETUS("Iapetus", "Iapetus", "Clear male", "یاپتوس (واضح)"),
    DESPINA("Despina", "Despina", "Smooth", "دسپینا (روان)"),
    ACHERNAR("Achernar", "Achernar", "Soft", "آخرالنهر (لطیف)"),
    ALNILAM("Alnilam", "Alnilam", "Firm & low", "النظام (مقتدر)"),
    GACRUX("Gacrux", "Gacrux", "Mature", "گاکروکس (پخته)"),
    SULAFAT("Sulafat", "Sulafat", "Warm", "سلفات (گرم)"),
    SADACHBIA("Sadachbia", "Sadachbia", "Lively", "سعدالاخبیه (سرزنده)"),
    VINDEMIATRIX("Vindemiatrix", "Vindemiatrix", "Gentle", "ویندمیاتریکس (ملایم)");

    companion object {
        fun fromName(name: String?): GeminiVoiceOption {
            return entries.firstOrNull { it.voiceName.equals(name, ignoreCase = true) } ?: PUCK
        }
    }
}

enum class GeminiChatModel(
    val modelId: String,
    val titleEn: String,
    val titleFa: String,
    val badgeEn: String
) {
    FLASH_3_5_LITE(
        "gemini-3.5-flash-lite",
        "Gemini 3.5 Lite (Fastest)",
        "Gemini 3.5 Lite (سریع‌ترین)",
        "Fast"
    ),
    FLASH_3_6(
        "gemini-3.6-flash",
        "Gemini 3.6 Flash",
        "Gemini 3.6 Flash",
        "3.6"
    ),
    HYDROGEN_4(
        "gemini-4-hydrogen",
        "Gemini 4 Hydrogen",
        "Gemini 4 Hydrogen",
        "Gen-4"
    ),
    FLASH_3_8(
        "gemini-3.8-flash",
        "Gemini 3.8 Flash",
        "Gemini 3.8 Flash",
        "3.8"
    );

    companion object {
        fun fromId(id: String?): GeminiChatModel {
            if (id.isNullOrBlank()) return FLASH_3_5_LITE
            // v13.8: gemini-3.5-flash was retired (Google routes it to 3.6) — migrate saved choice.
            if (id.equals("gemini-3.5-flash", ignoreCase = true)) return FLASH_3_6
            return entries.firstOrNull { it.modelId.equals(id, ignoreCase = true) } ?: FLASH_3_5_LITE
        }
    }
}

data class CompanionNotifItem(
    val appName: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
    val notifKey: String = ""
)

enum class AmbientSoundscape(
    val id: String,
    val labelFa: String,
    val labelEn: String
) {
    OFF("OFF", "خاموش", "Off"),
    SOFT_RAIN("RAIN", "باران ملایم", "Soft Rain"),
    BROWN_NOISE("BROWN", "نویز عمیق", "Brown Noise"),
    NIGHT_ZEN("ZEN", "موج آرام", "Night Zen");

    fun localized(isFa: Boolean): String = if (isFa) labelFa else labelEn

    companion object {
        fun fromId(raw: String?): AmbientSoundscape {
            if (raw.isNullOrBlank()) return OFF
            val u = raw.trim().uppercase(Locale.US)
            return when {
                u.contains("RAIN") || raw.contains("باران") -> SOFT_RAIN
                u.contains("BROWN") || u.contains("NOISE") || raw.contains("نویز") -> BROWN_NOISE
                u.contains("ZEN") || u.contains("NIGHT") || raw.contains("موج") -> NIGHT_ZEN
                else -> entries.firstOrNull { it.id.equals(u, ignoreCase = true) } ?: OFF
            }
        }
    }
}

enum class SmartModePreset(
    val id: String,
    val titleFa: String,
    val titleEn: String,
    val subtitleFa: String,
    val subtitleEn: String
) {
    DEEP_WORK(
        "DEEP_WORK",
        "کار عمیق",
        "Deep Work",
        "تمرکز ۴۵د · نویز عمیق · هدفون",
        "45m Focus · Brown Noise · Headset"
    ),
    MORNING_BRIEF(
        "MORNING_BRIEF",
        "شروع روز",
        "Morning Brief",
        "خلاصه وضعیت · قهوه · انرژی کامل",
        "Daily status · Coffee · Energy boost"
    ),
    STUDY_FLOW(
        "STUDY_FLOW",
        "مطالعه متمرکز",
        "Study Flow",
        "تمرکز ۲۵د · باران ملایم · مطالعه",
        "25m Focus · Soft Rain · Reading"
    ),
    NIGHT_SHIELD(
        "NIGHT_SHIELD",
        "سپر شب",
        "Night Shield",
        "کاهش صدا · موج آرام · حالت استراحت",
        "Low volume · Night Zen · Calm mode"
    );

    fun title(isFa: Boolean): String = if (isFa) titleFa else titleEn
    fun subtitle(isFa: Boolean): String = if (isFa) subtitleFa else subtitleEn

    companion object {
        fun fromId(raw: String?): SmartModePreset? {
            if (raw.isNullOrBlank()) return null
            val u = raw.trim().uppercase(Locale.US)
            return entries.firstOrNull { it.id == u || u.contains(it.id) }
        }
    }
}

data class SmartReminderItem(
    val id: Long,
    val title: String,
    val triggerAtMs: Long,
    val fired: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class CustomRoutineItem(
    val id: Long,
    val triggerPhrase: String,
    val title: String,
    val focusMins: Int = 0,
    val soundscapeId: String = "OFF",
    val accessoryId: String = "NONE",
    val poseId: String = "IDEA",
    val actionCommand: String = ""
)

data class NowPlayingInfo(
    val isPlaying: Boolean,
    val title: String,
    val artist: String,
    val appName: String,
    val updatedAtMs: Long
)

data class QuickNoteItem(
    val id: Long,
    val text: String,
    val done: Boolean,
    val createdAtMs: Long
)

data class CompanionVitality(
    val energy: Int,
    val bondPoints: Int,
    val level: Int,
    val moodFa: String,
    val moodEn: String
) {
    fun localizedMood(isFa: Boolean): String = if (isFa) moodFa else moodEn
}

object PurrsiPreferences {
    const val PREFS_NAME = "purrsi_companion_prefs"

    private const val KEY_GEMINI_API_KEY = "gemini_api_key"
    private const val KEY_NOVPN_ALT_KEY = "purr_novpn_alt_api_key"
    private const val KEY_RELAY_BASE_URL = "purr_gemini_relay_url"
    private const val KEY_NOVPN_AUTO_MODE = "purr_novpn_auto_mode"
    const val KEY_CHAT_HISTORY_JSON = "purr_chat_history_v4"

    const val KEY_SERVICE_ENABLED = "service_enabled"
    private const val KEY_SYSTEM_PROMPT = "purrsi_v3_system_prompt"
    const val KEY_UI_LANGUAGE = "purr_ui_language_v8"
    const val KEY_AUTONOMOUS_LIFE = "purr_autonomous_life"
    const val KEY_PHONE_CONTROL = "purr_phone_control"
    const val KEY_VOICE_NAME = "gemini_voice_name"
    const val KEY_CHAT_MODEL = "gemini_chat_model_v93"
    const val KEY_PET_SIZE_DP = "purr_pet_size_dp"
    const val KEY_PET_POS_X_PX = "purr_pet_pos_x_px"
    const val KEY_PET_POS_Y_PX = "purr_pet_pos_y_px"
    const val KEY_REQUESTED_POSE = "purr_requested_pose"
    const val KEY_REQUESTED_POSE_NONCE = "purr_requested_pose_nonce"

    const val KEY_DYNAMIC_NOTCH = "purr_v7_dynamic_notch"
    const val KEY_CAT_INSIDE_NOTCH = "purr_v7_cat_inside_notch"
    const val KEY_GYRO_PHYSICS = "purr_v7_gyro_physics"
    const val KEY_SFX_ENABLED = "purr_v7_sfx_enabled"
    const val KEY_POINTER_TARGET = "purr_v7_pointer_target"
    const val KEY_POINTER_NONCE = "purr_v7_pointer_nonce"
    /** v14.2.6 — the agent is about to tap at a point: Purrsi runs over and points at it. */
    const val KEY_AGENT_TAP = "purr_v1426_agent_tap"
    const val KEY_AGENT_TAP_NONCE = "purr_v1426_agent_tap_nonce"

    const val KEY_REGION_CLOAK = "purr_v8_region_cloak_enabled"
    const val KEY_PREFERRED_CLOAK_NODE = "purr_v8_preferred_cloak_node"
    const val KEY_CUSTOM_PROXY_HOST_PORT = "purr_v8_custom_proxy"
    const val KEY_MEMORIES_JSON = "purr_v8_memories_json"
    const val KEY_FOCUS_END_MS = "purr_v8_focus_end_ms"
    const val KEY_FOCUS_LABEL = "purr_v8_focus_label"
    const val KEY_FOCUS_DURATION_MINS = "purr_v11_focus_duration_mins"
    const val KEY_FOCUS_SESSIONS_COUNT = "purr_v11_focus_sessions_count"
    const val KEY_FOCUS_TOTAL_MINUTES = "purr_v11_focus_total_minutes"
    const val KEY_COMPANION_ENERGY = "purr_v11_companion_energy"
    const val KEY_COMPANION_BOND_XP = "purr_v11_companion_bond_xp"
    const val KEY_QUICK_NOTES_JSON = "purr_v11_quick_notes_json"

    // v12.0 Bixby/Siri Routines, Smart Reminders, Search Grounding, Live Media & Soundscape
    const val KEY_WEB_GROUNDING_ENABLED = "purr_v12_web_grounding_enabled"
    const val KEY_SMART_REMINDERS_JSON = "purr_v12_smart_reminders_json"
    const val KEY_REMINDER_ALERT_TEXT = "purr_v12_reminder_alert_text"
    const val KEY_REMINDER_ALERT_NONCE = "purr_v12_reminder_alert_nonce"
    const val KEY_CUSTOM_ROUTINES_JSON = "purr_v12_custom_routines_json"
    const val KEY_NOW_PLAYING_JSON = "purr_v12_now_playing_json"
    const val KEY_ACTIVE_SOUNDSCAPE = "purr_v12_active_soundscape"

    // v9.3 Verified Fast Model Discovery + Skins + Notification Reader + Beat-Sync Keys
    const val KEY_VERIFIED_WORKING_MODEL = "purr_v93_verified_model"
    const val KEY_VERIFIED_KEY_FP = "purr_v9_verified_key_fp"
    const val KEY_ACCESSORY = "purr_v9_accessory_id"
    const val KEY_BEAT_SYNC_ENABLED = "purr_v9_beat_sync_enabled"
    const val KEY_APP_SKIN = "purr_v137_app_skin"
    const val KEY_ISLAND_SKIN = "purr_v137_island_skin"
    const val KEY_SKIN_EFFECTS = "purr_v137_skin_effects"
    const val KEY_NOTIF_READER_ENABLED = "purr_v9_notif_reader_enabled"
    const val KEY_RECENT_NOTIFS_JSON = "purr_v9_recent_notifs_json"
    const val KEY_LATEST_NOTIF_ALERT = "purr_v9_latest_notif_alert"
    const val KEY_LATEST_NOTIF_NONCE = "purr_v9_latest_notif_nonce"

    const val DEFAULT_PET_SIZE_DP = 116

    const val OFFICIAL_GEMINI_HTTPS = "https://generativelanguage.googleapis.com"
    const val OFFICIAL_LIVE_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    const val CLOUDFLARE_WORKER_SCRIPT = """export default {
  async fetch(request, env) {
    const u = new URL(request.url);
    // v13.2: optional shared secret. In Cloudflare -> Worker -> Settings -> Variables, add RELAY_SECRET.
    // Then set the app's relay URL to https://YOUR-WORKER.workers.dev/YOUR_SECRET
    // Without it this Worker is an open relay that anyone who finds the URL can use.
    const secret = (env && env.RELAY_SECRET) ? String(env.RELAY_SECRET) : "";
    let path = u.pathname;
    if (secret) {
      const prefix = "/" + secret;
      if (path !== prefix && !path.startsWith(prefix + "/")) {
        return new Response("Not found", { status: 404 });
      }
      path = path.slice(prefix.length) || "/";
    }
    if (path === "/" || path === "/health") {
      return new Response(JSON.stringify({ ok: true, relay: "Purrsi-Relay-v13.2", ws: true, locked: !!secret }), {
        headers: { "Content-Type": "application/json" }
      });
    }
    const target = new URL(path + u.search, "https://generativelanguage.googleapis.com");
    if ((request.headers.get("Upgrade") || "").toLowerCase() === "websocket") {
      return fetch(target.toString(), request);
    }
    const h = new Headers(request.headers);
    h.set("Host", "generativelanguage.googleapis.com");
    h.set("Accept-Language", "en-US,en;q=0.9");
    h.delete("cf-connecting-ip");
    h.delete("cf-ipcountry");
    h.delete("x-forwarded-for");
    h.delete("x-real-ip");
    return fetch(new Request(target.toString(), {
      method: request.method,
      headers: h,
      body: request.method !== "GET" && request.method !== "HEAD" ? request.body : null,
      redirect: "follow"
    }));
  }
};"""

    const val DEFAULT_PURRSI_PROMPT =
        "You are Purrsi, a sharp, calm, genuinely helpful companion cat with round black sunglasses living on the user's Android screen. " +
        "Speak like a smart, grounded human developer friend — concise, direct, and warm (1 to 3 short sentences unless asked for detail). " +
        "Never use emojis, promotional filler, or repetitive catchphrases. " +
        "Match the user's language naturally: when the user speaks or writes in Persian, reply in clean, natural, idiomatic everyday Persian without stiff literal translation or repeating slang on every message."

    // v1.8.0 — feedback preferences. Both default to ON (research on multi-channel feedback: visual,
    // haptic and sound firing in the same frame is what makes an app feel physical), and both have a
    // switch, because "make haptics optional" is a documented accessibility requirement.
    fun isHapticsEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean("haptics_enabled", true)

    fun setHapticsEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean("haptics_enabled", enabled).apply()
    }

    /** True when the system "remove animations" developer/accessibility flag is on. */
    fun isReducedMotion(context: Context): Boolean = runCatching {
        android.provider.Settings.Global.getFloat(
            context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)

    fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * v13.2 (audit M6): secrets are stored sealed with an Android-Keystore AES-GCM key (see [DexSecretBox]).
     * Legacy plaintext values are read transparently and re-sealed in place on first access.
     */
    private fun readSecret(context: Context, prefKey: String): String {
        val prefs = getPrefs(context)
        val stored = prefs.getString(prefKey, "") ?: ""
        if (stored.isEmpty()) return ""
        if (DexSecretBox.isSealed(stored)) return DexSecretBox.open(stored).trim()
        val plain = stored.trim()
        val sealed = DexSecretBox.seal(plain)
        if (DexSecretBox.isSealed(sealed)) {
            prefs.edit().putString(prefKey, sealed).apply()
            return plain
        }
        // Keystore failure must not leave a legacy plaintext secret available to callers.
        prefs.edit().remove(prefKey).apply()
        return ""
    }

    private fun sealForStorage(plain: String): String = DexSecretBox.seal(plain.trim())

    fun getApiKey(context: Context): String {
        // v13.3: never hand a non-ASCII value to an HTTP header (crash: "Unexpected char 0x634 in x-goog-api-key")
        return DexKeyGuard.cleanStored(readSecret(context, KEY_GEMINI_API_KEY))
    }

    fun setApiKey(context: Context, key: String) {
        val clean = DexKeyGuard.cleanStored(key)
        val old = getApiKey(context)
        val ed = getPrefs(context).edit().putString(KEY_GEMINI_API_KEY, sealForStorage(clean))
        if (clean != old) {
            ed.remove(KEY_VERIFIED_WORKING_MODEL)
            ed.remove(KEY_VERIFIED_KEY_FP)
        }
        ed.apply()
    }

    fun getVerifiedWorkingModel(context: Context, apiKey: String): String? {
        val fp = apiKey.trim().takeLast(10)
        if (fp.isBlank()) return null
        val prefs = getPrefs(context)
        val savedFp = prefs.getString(KEY_VERIFIED_KEY_FP, "") ?: ""
        if (savedFp != fp) return null
        return prefs.getString(KEY_VERIFIED_WORKING_MODEL, null)?.takeIf { it.isNotBlank() }
    }

    fun setVerifiedWorkingModel(context: Context, apiKey: String, modelId: String) {
        val fp = apiKey.trim().takeLast(10)
        val cleanModel = modelId.removePrefix("models/").trim()
        if (fp.isBlank() || cleanModel.isBlank()) return
        getPrefs(context).edit()
            .putString(KEY_VERIFIED_KEY_FP, fp)
            .putString(KEY_VERIFIED_WORKING_MODEL, cleanModel)
            .apply()
    }

    fun getNoVpnAltKey(context: Context): String {
        return DexKeyGuard.cleanStored(readSecret(context, KEY_NOVPN_ALT_KEY))
    }

    fun setNoVpnAltKey(context: Context, key: String) {
        val clean = DexKeyGuard.cleanStored(key)
        getPrefs(context).edit().putString(KEY_NOVPN_ALT_KEY, sealForStorage(clean)).apply()
    }

    fun getRelayBaseUrl(context: Context): String {
        // v13.13: never set by the user → the built-in personal relay (if this build has one); "" = explicitly off
        val stored = getPrefs(context).getString(KEY_RELAY_BASE_URL, null)
        // v14.3.6 security: the relay URL contains its secret → kept sealed (Android Keystore) like the API keys
        val raw = (stored?.let { if (DexSecretBox.isSealed(it)) DexSecretBox.open(it) else it } ?: com.purrsi.BuildConfig.DEX_RELAY_URL).trim()
        if (raw.isBlank()) return ""
        if (stored != null && stored.isNotBlank() && !DexSecretBox.isSealed(stored)) {
            val sealed = DexSecretBox.seal(stored.trim())
            if (DexSecretBox.isSealed(sealed)) {
                getPrefs(context).edit().putString(KEY_RELAY_BASE_URL, sealed).apply()
            } else {
                // Do not keep using or retaining a legacy plaintext relay URL when sealing fails.
                getPrefs(context).edit().remove(KEY_RELAY_BASE_URL).apply()
                return ""
            }
        }
        val withScheme = when {
            raw.startsWith("https://") -> raw
            raw.startsWith("http://127.0.0.1") || raw.startsWith("http://localhost") -> raw // local test server only
            raw.startsWith("http://") -> "https://" + raw.removePrefix("http://") // never plain-text HTTP
            else -> "https://$raw"
        }
        return withScheme.trimEnd('/').removeSuffix("/v1beta").trimEnd('/')
    }

    fun setRelayBaseUrl(context: Context, url: String) {
        val cleaned = url.trim().trimEnd('/').removeSuffix("/v1beta").trimEnd('/')
        val value = if (cleaned.isBlank()) "" else DexSecretBox.seal(cleaned).takeIf { DexSecretBox.isSealed(it) } ?: ""
        getPrefs(context).edit().putString(KEY_RELAY_BASE_URL, value).apply()
    }

    fun isRegionCloakEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_REGION_CLOAK, true)
    }

    fun setRegionCloakEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_REGION_CLOAK, enabled).apply()
    }

    // v13.14: free / offline options
    /** Simple commands (timer, time, prayer times, torch…) are answered on the phone: instant and no Gemini quota. */
    fun isLocalFirstEnabled(context: Context): Boolean = getPrefs(context).getBoolean("purr_local_first", true)
    fun setLocalFirstEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean("purr_local_first", enabled).apply()
    }

    /** When the Gemini free quota is used up, use the free Workers AI on the owner's Cloudflare relay. */
    fun isCloudBackupEnabled(context: Context): Boolean = getPrefs(context).getBoolean("purr_cf_backup", true)
    fun setCloudBackupEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean("purr_cf_backup", enabled).apply()
    }

    fun getPreferredCloakNodeId(context: Context): String {
        return getPrefs(context).getString(KEY_PREFERRED_CLOAK_NODE, "") ?: ""
    }

    fun setPreferredCloakNodeId(context: Context, nodeId: String) {
        getPrefs(context).edit().putString(KEY_PREFERRED_CLOAK_NODE, nodeId).apply()
    }

    fun getCustomProxyHostPort(context: Context): String {
        return getPrefs(context).getString(KEY_CUSTOM_PROXY_HOST_PORT, "")?.trim() ?: ""
    }

    fun setCustomProxyHostPort(context: Context, hostPort: String) {
        getPrefs(context).edit().putString(KEY_CUSTOM_PROXY_HOST_PORT, hostPort.trim()).apply()
    }

    fun getEffectiveGeminiHttpsBase(context: Context): String {
        val relay = getRelayBaseUrl(context)
        return if (relay.isNotBlank()) relay else OFFICIAL_GEMINI_HTTPS
    }

    fun getEffectiveGeminiLiveWsUrl(context: Context): String {
        val relay = getRelayBaseUrl(context)
        if (relay.isBlank()) return OFFICIAL_LIVE_ENDPOINT
        val wsBase = when {
            relay.startsWith("https://") -> "wss://" + relay.removePrefix("https://")
            relay.startsWith("http://") -> "ws://" + relay.removePrefix("http://")
            else -> "wss://$relay"
        }
        return "$wsBase/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    }

    fun isNoVpnAutoMode(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOVPN_AUTO_MODE, true)
    }

    fun setNoVpnAutoMode(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOVPN_AUTO_MODE, enabled).apply()
    }

    fun isGoogleGeminiKey(rawKey: String): Boolean {
        val k = rawKey.trim()
        if (k.length < 16) return false
        if (k.startsWith("gsk_") || k.startsWith("sk-or-") || k.startsWith("github_pat_") || k.startsWith("ghp_")) {
            return false
        }
        return k.startsWith("AIza") || k.startsWith("AQ.") || k.length >= 28
    }

    fun detectActiveProvider(context: Context): AiProviderType {
        val primary = getApiKey(context)
        val alt = getNoVpnAltKey(context)
        val relay = getRelayBaseUrl(context)
        return when {
            relay.isNotBlank() && isGoogleGeminiKey(primary) -> AiProviderType.GEMINI_RELAY
            isGoogleGeminiKey(primary) && isRegionCloakEnabled(context) -> AiProviderType.GEMINI_CLOAKED
            primary.startsWith("gsk_") || alt.startsWith("gsk_") -> AiProviderType.GROQ_NOVPN
            primary.startsWith("sk-or-") || alt.startsWith("sk-or-") -> AiProviderType.OPENROUTER_NOVPN
            primary.isNotBlank() -> AiProviderType.GEMINI_DIRECT
            else -> AiProviderType.HYBRID_AUTO
        }
    }

    fun hasAnyKeyOrNoVpn(context: Context): Boolean {
        return getApiKey(context).isNotBlank() ||
                getNoVpnAltKey(context).isNotBlank()
    }

    /**
     * Chat history can contain personal conversations. Keep it encrypted with the Android Keystore key.
     * Older plaintext history is migrated on read; if sealing fails, remove the plaintext copy rather than
     * silently continuing to persist conversation content in clear text.
     */
    fun getSavedChatHistoryJson(context: Context): String {
        val prefs = getPrefs(context)
        val stored = prefs.getString(KEY_CHAT_HISTORY_JSON, "") ?: ""
        if (stored.isBlank()) return ""
        if (DexSecretBox.isSealed(stored)) return DexSecretBox.open(stored)
        val sealed = DexSecretBox.seal(stored)
        if (DexSecretBox.isSealed(sealed)) {
            prefs.edit().putString(KEY_CHAT_HISTORY_JSON, sealed).apply()
            return stored
        }
        prefs.edit().remove(KEY_CHAT_HISTORY_JSON).apply()
        return ""
    }

    fun setSavedChatHistoryJson(context: Context, json: String) {
        // Keep the preference bounded without slicing through the middle of a JSON document.
        val prefs = getPrefs(context)
        val capped = capChatHistoryJson(json)
        if (capped.isBlank()) {
            prefs.edit().remove(KEY_CHAT_HISTORY_JSON).apply()
            return
        }
        val sealed = DexSecretBox.seal(capped)
        if (DexSecretBox.isSealed(sealed)) {
            prefs.edit().putString(KEY_CHAT_HISTORY_JSON, sealed).apply()
        } else {
            // Never downgrade an encrypted history store to plaintext on Keystore failure.
            val existing = prefs.getString(KEY_CHAT_HISTORY_JSON, "") ?: ""
            if (existing.isNotBlank() && !DexSecretBox.isSealed(existing)) {
                prefs.edit().remove(KEY_CHAT_HISTORY_JSON).apply()
            }
        }
    }

    internal fun capChatHistoryJson(json: String, maxLength: Int = 2_000_000): String {
        if (json.length <= maxLength) return json
        val source = runCatching { JSONArray(json) }.getOrNull() ?: return "[]"
        var kept = JSONArray()
        for (i in source.length() - 1 downTo 0) {
            val item = source.optJSONObject(i) ?: continue
            val candidate = JSONArray().apply {
                put(item)
                for (j in 0 until kept.length()) put(kept.get(j))
            }
            if (candidate.toString().length <= maxLength) {
                // Prepending older messages after the newest preserves chronological ordering.
                kept = candidate
            } else if (kept.length() == 0) {
                // A single unusually large latest message should not make the whole history unreadable.
                val compact = org.json.JSONObject(item.toString()).apply {
                    remove("sources")
                    val text = optString("text", "")
                    put("text", text.take((maxLength - 512).coerceAtLeast(0)))
                }
                if (compact.toString().length <= maxLength) kept.put(compact)
                break
            } else {
                break
            }
        }
        return kept.toString()
    }

    // ================= LONG-TERM MEMORY VAULT =================
    // v13.15: categorized memory (up to 200 facts) lives in feature/memory/DexMemory — these keep the old API.
    fun getMemories(context: Context): List<String> =
        com.purrsi.feature.memory.DexMemory.all(context).map { it.text }

    fun addMemory(context: Context, fact: String) {
        com.purrsi.feature.memory.DexMemory.add(context, fact, notify = false)
    }

    fun removeMemory(context: Context, fact: String) {
        com.purrsi.feature.memory.DexMemory.removeText(context, fact)
    }

    fun clearMemories(context: Context) {
        com.purrsi.feature.memory.DexMemory.clear(context)
    }

    // ================= POMODORO / FOCUS CO-PILOT TIMER =================
    fun startFocusTimer(context: Context, minutes: Int, label: String = "Focus") {
        val safeMins = minutes.coerceIn(1, 180)
        val endMs = System.currentTimeMillis() + (safeMins * 60_000L)
        getPrefs(context).edit()
            .putLong(KEY_FOCUS_END_MS, endMs)
            .putInt(KEY_FOCUS_DURATION_MINS, safeMins)
            .putString(KEY_FOCUS_LABEL, label.trim().ifBlank { "Focus" })
            .apply()
        addCompanionBond(context, 4)
    }

    fun stopFocusTimer(context: Context) {
        getPrefs(context).edit()
            .putLong(KEY_FOCUS_END_MS, 0L)
            .remove(KEY_FOCUS_LABEL)
            .apply()
    }

    fun getFocusDurationMinutes(context: Context): Int {
        return getPrefs(context).getInt(KEY_FOCUS_DURATION_MINS, 25).coerceIn(1, 180)
    }

    fun recordCompletedFocusSession(context: Context, minutes: Int = getFocusDurationMinutes(context)) {
        val prefs = getPrefs(context)
        val sessions = prefs.getInt(KEY_FOCUS_SESSIONS_COUNT, 0) + 1
        val totalMins = prefs.getInt(KEY_FOCUS_TOTAL_MINUTES, 0) + minutes.coerceAtLeast(1)
        prefs.edit()
            .putInt(KEY_FOCUS_SESSIONS_COUNT, sessions)
            .putInt(KEY_FOCUS_TOTAL_MINUTES, totalMins)
            .apply()
        boostCompanionEnergy(context, 10)
        addCompanionBond(context, 12)
    }

    fun getFocusSessionsCount(context: Context): Int {
        return getPrefs(context).getInt(KEY_FOCUS_SESSIONS_COUNT, 0)
    }

    fun getFocusTotalMinutes(context: Context): Int {
        return getPrefs(context).getInt(KEY_FOCUS_TOTAL_MINUTES, 0)
    }

    fun getRemainingFocusSeconds(context: Context): Int {
        val endMs = getPrefs(context).getLong(KEY_FOCUS_END_MS, 0L)
        if (endMs <= 0L) return 0
        val rem = ((endMs - System.currentTimeMillis()) / 1000L).toInt()
        if (rem <= 0) {
            stopFocusTimer(context)
            return 0
        }
        return rem
    }

    fun getFocusLabel(context: Context): String {
        return getPrefs(context).getString(KEY_FOCUS_LABEL, "Focus") ?: "Focus"
    }

    // ================= v11.0 COMPANION VITALITY & QUICK NOTES VAULT =================
    fun getCompanionEnergy(context: Context): Int {
        return getPrefs(context).getInt(KEY_COMPANION_ENERGY, 88).coerceIn(15, 100)
    }

    fun boostCompanionEnergy(context: Context, delta: Int): Int {
        val next = (getCompanionEnergy(context) + delta).coerceIn(15, 100)
        getPrefs(context).edit().putInt(KEY_COMPANION_ENERGY, next).apply()
        return next
    }

    fun getCompanionBondPoints(context: Context): Int {
        return getPrefs(context).getInt(KEY_COMPANION_BOND_XP, 24).coerceAtLeast(0)
    }

    fun addCompanionBond(context: Context, delta: Int): Int {
        val next = (getCompanionBondPoints(context) + delta).coerceAtLeast(0)
        getPrefs(context).edit().putInt(KEY_COMPANION_BOND_XP, next).apply()
        return next
    }

    fun getCompanionVitality(context: Context, focusActive: Boolean = getRemainingFocusSeconds(context) > 0): CompanionVitality {
        val energy = getCompanionEnergy(context)
        val xp = getCompanionBondPoints(context)
        val level = (1 + xp / 40).coerceAtMost(99)
        val (moodFa, moodEn) = when {
            focusActive -> "متمرکز" to "Focused"
            energy >= 85 -> "سرحال" to "Sharp"
            energy >= 55 -> "آرام" to "Calm"
            else -> "خسته" to "Low Energy"
        }
        return CompanionVitality(
            energy = energy,
            bondPoints = xp,
            level = level,
            moodFa = moodFa,
            moodEn = moodEn
        )
    }

    fun getQuickNotes(context: Context): List<QuickNoteItem> {
        val raw = getPrefs(context).getString(KEY_QUICK_NOTES_JSON, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<QuickNoteItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val txt = obj.optString("text", "").trim()
                if (txt.isBlank()) continue
                list.add(
                    QuickNoteItem(
                        id = obj.optLong("id", i.toLong() + 1L),
                        text = txt,
                        done = obj.optBoolean("done", false),
                        createdAtMs = obj.optLong("ts", 0L)
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun saveQuickNotes(context: Context, items: List<QuickNoteItem>) {
        val arr = JSONArray()
        items.takeLast(40).forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("text", item.text)
                    .put("done", item.done)
                    .put("ts", item.createdAtMs)
            )
        }
        getPrefs(context).edit().putString(KEY_QUICK_NOTES_JSON, arr.toString()).apply()
    }

    fun addQuickNote(context: Context, text: String): QuickNoteItem? {
        val clean = text.trim().take(280)
        if (clean.isBlank()) return null
        val current = getQuickNotes(context).toMutableList()
        val now = System.currentTimeMillis()
        val newId = (current.maxOfOrNull { it.id } ?: now) + 1L
        val item = QuickNoteItem(id = newId, text = clean, done = false, createdAtMs = now)
        current.add(0, item)
        saveQuickNotes(context, current)
        return item
    }

    fun toggleQuickNoteDone(context: Context, id: Long) {
        val updated = getQuickNotes(context).map {
            if (it.id == id) it.copy(done = !it.done) else it
        }
        saveQuickNotes(context, updated)
    }

    fun removeQuickNote(context: Context, id: Long) {
        val updated = getQuickNotes(context).filterNot { it.id == id }
        saveQuickNotes(context, updated)
    }

    fun clearCompletedQuickNotes(context: Context) {
        val updated = getQuickNotes(context).filterNot { it.done }
        saveQuickNotes(context, updated)
    }

    // ================= v9.0 3D ACCESSORIES, BEAT-SYNC & NOTIFICATION COMPANION =================
    fun getAccessory(context: Context): PurrsiAccessory {
        return PurrsiAccessory.fromId(getPrefs(context).getString(KEY_ACCESSORY, PurrsiAccessory.NONE.id))
    }

    fun setAccessory(context: Context, accessory: PurrsiAccessory) {
        getPrefs(context).edit().putString(KEY_ACCESSORY, accessory.id).apply()
    }

    fun cycleAccessory(context: Context): PurrsiAccessory {
        val all = PurrsiAccessory.entries
        val cur = getAccessory(context)
        val next = all[(all.indexOf(cur) + 1) % all.size]
        setAccessory(context, next)
        return next
    }

    // ── v13.7 skins ────────────────────────────────────────────────────────
    fun getAppSkinId(context: Context): String = getPrefs(context).getString(KEY_APP_SKIN, "classic") ?: "classic"
    fun setAppSkinId(context: Context, id: String) { getPrefs(context).edit().putString(KEY_APP_SKIN, id).apply() }
    fun getIslandSkinId(context: Context): String = getPrefs(context).getString(KEY_ISLAND_SKIN, "match") ?: "match"
    fun setIslandSkinId(context: Context, id: String) { getPrefs(context).edit().putString(KEY_ISLAND_SKIN, id).apply() }
    fun isSkinEffectsEnabled(context: Context): Boolean = getPrefs(context).getBoolean(KEY_SKIN_EFFECTS, true)
    fun setSkinEffectsEnabled(context: Context, enabled: Boolean) { getPrefs(context).edit().putBoolean(KEY_SKIN_EFFECTS, enabled).apply() }

    fun isBeatSyncEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BEAT_SYNC_ENABLED, false)
    }

    fun setBeatSyncEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BEAT_SYNC_ENABLED, enabled).apply()
    }

    fun isNotifReaderEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOTIF_READER_ENABLED, true)
    }

    fun setNotifReaderEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOTIF_READER_ENABLED, enabled).apply()
    }

    fun pushIncomingNotification(
        context: Context,
        appName: String,
        title: String,
        text: String,
        notifKey: String = ""
    ) {
        val cleanTitle = title.trim().take(80)
        val cleanText = text.trim().take(160)
        if (cleanTitle.isBlank() && cleanText.isBlank()) return

        val existing = getRecentNotifications(context).toMutableList()
        val now = System.currentTimeMillis()
        // Deduplicate identical burst within 4 seconds
        val last = existing.lastOrNull()
        if (last != null && last.title == cleanTitle && last.text == cleanText && (now - last.timestampMs) < 4000L) {
            return
        }
        existing.add(CompanionNotifItem(appName.take(40), cleanTitle, cleanText, now, notifKey.take(180)))
        val trimmed = existing.takeLast(12)
        val arr = JSONArray()
        trimmed.forEach { item ->
            arr.put(
                JSONObject()
                    .put("app", item.appName)
                    .put("title", item.title)
                    .put("text", item.text)
                    .put("ts", item.timestampMs)
                    .put("key", item.notifKey)
            )
        }
        val summaryAlert = buildString {
            if (appName.isNotBlank()) append("[$appName] ")
            if (cleanTitle.isNotBlank()) append(cleanTitle)
            if (cleanText.isNotBlank()) {
                if (cleanTitle.isNotBlank()) append(": ")
                append(cleanText.take(90))
            }
        }
        val sealedItems = DexSecretBox.seal(arr.toString())
        val sealedAlert = DexSecretBox.seal(summaryAlert)
        if (!DexSecretBox.isSealed(sealedItems) || !DexSecretBox.isSealed(sealedAlert)) {
            // Never persist notification previews or their summary in plaintext on Keystore failure.
            getPrefs(context).edit().remove(KEY_RECENT_NOTIFS_JSON).remove(KEY_LATEST_NOTIF_ALERT).apply()
            return
        }
        getPrefs(context).edit()
            .putString(KEY_RECENT_NOTIFS_JSON, sealedItems)
            .putString(KEY_LATEST_NOTIF_ALERT, sealedAlert)
            .putLong(KEY_LATEST_NOTIF_NONCE, now)
            .apply()
    }

    /**
     * The last notification summary, decrypted, for the island and the pet's spoken line.
     *
     * 1.8.1: the service read [KEY_LATEST_NOTIF_ALERT] raw and handed it to the island, so a sealed value
     * (AES-GCM, written by [pushIncomingNotification]) was rendered and spoken verbatim as
     * "V/J+e+tJj2E6r0qMf+GYjK+2JNV90nWkNCTCM…". Every reader must go through here; a value that cannot be
     * opened is treated as absent rather than shown as ciphertext.
     */
    fun getLatestNotificationAlert(context: Context): String {
        val stored = getPrefs(context).getString(KEY_LATEST_NOTIF_ALERT, null) ?: return ""
        if (stored.isBlank()) return ""
        if (!DexSecretBox.isSealed(stored)) return stored.take(160)
        return DexSecretBox.open(stored).take(160)
    }

    fun getRecentNotifications(context: Context): List<CompanionNotifItem> {
        val prefs = getPrefs(context)
        val stored = prefs.getString(KEY_RECENT_NOTIFS_JSON, "") ?: ""
        val storedAlert = prefs.getString(KEY_LATEST_NOTIF_ALERT, "") ?: ""
        if (storedAlert.isNotBlank() && !DexSecretBox.isSealed(storedAlert)) {
            val sealedAlert = DexSecretBox.seal(storedAlert)
            if (DexSecretBox.isSealed(sealedAlert)) {
                prefs.edit().putString(KEY_LATEST_NOTIF_ALERT, sealedAlert).apply()
            } else {
                prefs.edit().remove(KEY_LATEST_NOTIF_ALERT).apply()
            }
        }
        if (stored.isBlank()) return emptyList()
        val raw = if (DexSecretBox.isSealed(stored)) {
            DexSecretBox.open(stored)
        } else {
            val sealed = DexSecretBox.seal(stored)
            if (!DexSecretBox.isSealed(sealed)) {
                prefs.edit().remove(KEY_RECENT_NOTIFS_JSON).apply()
                return emptyList()
            }
            prefs.edit().putString(KEY_RECENT_NOTIFS_JSON, sealed).apply()
            stored
        }
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<CompanionNotifItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(
                    CompanionNotifItem(
                        appName = obj.optString("app", ""),
                        title = obj.optString("title", ""),
                        text = obj.optString("text", ""),
                        timestampMs = obj.optLong("ts", 0L),
                        notifKey = obj.optString("key", "")
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun isServiceEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_SERVICE_ENABLED, false)
    }

    fun setServiceEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply()
    }

    fun getUiLanguage(context: Context): UiLanguage {
        val saved = getPrefs(context).getString(KEY_UI_LANGUAGE, null)
        if (saved != null) return UiLanguage.fromCode(saved)
        return UiLanguage.FA
    }

    fun setUiLanguage(context: Context, lang: UiLanguage) {
        getPrefs(context).edit().putString(KEY_UI_LANGUAGE, lang.code).apply()
    }

    fun isPersian(context: Context): Boolean = getUiLanguage(context) == UiLanguage.FA

    fun toggleUiLanguage(context: Context): UiLanguage {
        val next = if (isPersian(context)) UiLanguage.EN else UiLanguage.FA
        setUiLanguage(context, next)
        return next
    }

    fun getCustomProxy(context: Context): String = getCustomProxyHostPort(context)

    fun setCustomProxy(context: Context, hostPort: String) = setCustomProxyHostPort(context, hostPort)

    fun isAutonomousLifeEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_AUTONOMOUS_LIFE, true)
    }

    fun setAutonomousLifeEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_AUTONOMOUS_LIFE, enabled).apply()
    }

    fun isPhoneControlEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_PHONE_CONTROL, true)
    }

    fun setPhoneControlEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_PHONE_CONTROL, enabled).apply()
    }

    fun isDynamicNotchEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_DYNAMIC_NOTCH, true)
    }

    fun setDynamicNotchEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_DYNAMIC_NOTCH, enabled).apply()
    }

    fun isCatInsideNotch(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_CAT_INSIDE_NOTCH, false)
    }

    fun setCatInsideNotch(context: Context, inside: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_CAT_INSIDE_NOTCH, inside).apply()
    }

    fun isGyroPhysicsEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_GYRO_PHYSICS, true)
    }

    fun setGyroPhysicsEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_GYRO_PHYSICS, enabled).apply()
    }

    fun isSfxEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_SFX_ENABLED, true)
    }

    fun setSfxEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SFX_ENABLED, enabled).apply()
    }

    fun getSystemPrompt(context: Context): String {
        val saved = getPrefs(context).getString(KEY_SYSTEM_PROMPT, null)?.trim()
        return if (!saved.isNullOrBlank()) saved else DEFAULT_PURRSI_PROMPT
    }

    fun getVoiceOption(context: Context): GeminiVoiceOption {
        return GeminiVoiceOption.fromName(getPrefs(context).getString(KEY_VOICE_NAME, GeminiVoiceOption.PUCK.voiceName))
    }

    fun setVoiceOption(context: Context, option: GeminiVoiceOption) {
        getPrefs(context).edit().putString(KEY_VOICE_NAME, option.voiceName).apply()
    }

    fun getChatModel(context: Context): GeminiChatModel {
        return GeminiChatModel.fromId(getPrefs(context).getString(KEY_CHAT_MODEL, GeminiChatModel.FLASH_3_5_LITE.modelId))
    }

    fun setChatModel(context: Context, model: GeminiChatModel) {
        getPrefs(context).edit().putString(KEY_CHAT_MODEL, model.modelId).apply()
    }

    fun getPetSizeDp(context: Context): Int {
        return getPrefs(context).getInt(KEY_PET_SIZE_DP, DEFAULT_PET_SIZE_DP).coerceIn(76, 168)
    }

    fun setPetSizeDp(context: Context, sizeDp: Int) {
        getPrefs(context).edit().putInt(KEY_PET_SIZE_DP, sizeDp.coerceIn(76, 168)).apply()
    }

    fun getPetPosXPx(context: Context, defaultPx: Int): Int {
        return getPrefs(context).getInt(KEY_PET_POS_X_PX, defaultPx)
    }

    fun getPetPosYPx(context: Context, defaultPx: Int): Int {
        return getPrefs(context).getInt(KEY_PET_POS_Y_PX, defaultPx)
    }

    fun setPetPosPx(context: Context, xPx: Int, yPx: Int) {
        getPrefs(context).edit()
            .putInt(KEY_PET_POS_X_PX, xPx)
            .putInt(KEY_PET_POS_Y_PX, yPx)
            .apply()
    }

    fun triggerPoseFromApp(context: Context, pose: PurrsiPose) {
        val nextNonce = System.currentTimeMillis()
        getPrefs(context).edit()
            .putString(KEY_REQUESTED_POSE, pose.id)
            .putLong(KEY_REQUESTED_POSE_NONCE, nextNonce)
            .apply()
    }

    fun triggerAgentTapFromApp(context: Context, xPx: Int, yPx: Int) {
        getPrefs(context).edit()
            .putString(KEY_AGENT_TAP, "$xPx|$yPx")
            .putLong(KEY_AGENT_TAP_NONCE, System.currentTimeMillis())
            .apply()
    }

    fun triggerPointerFromApp(context: Context, normX: Float, normY: Float, label: String) {
        val nextNonce = System.currentTimeMillis()
        val encoded = "${normX.coerceIn(0.08f, 0.92f)}|${normY.coerceIn(0.08f, 0.90f)}|${label.replace("|", " ")}"
        getPrefs(context).edit()
            .putString(KEY_POINTER_TARGET, encoded)
            .putLong(KEY_POINTER_NONCE, nextNonce)
            .apply()
    }

    // ================= device / quiet-mode state (the old GitHub OTA/token settings were removed in Purrsi 1.1) =================
    private const val LEGACY_KEY_GITHUB_REPO = "github_repo_slug"
    private const val LEGACY_KEY_GITHUB_TOKEN = "github_pat_token"
    const val KEY_LAST_CUTOUT_INFO = "last_display_cutout_info"
    const val KEY_LAST_SCREEN_OFF_MS = "purr_v10_last_screen_off_ms"
    const val KEY_QUIET_MODE_SMART = "purr_v10_quiet_mode_smart"

    /** Purrsi 1.1: the app no longer talks to GitHub — wipe any token/repo a previous version stored. */
    fun clearLegacyGitHub(context: Context) {
        val prefs = getPrefs(context)
        if (prefs.contains(LEGACY_KEY_GITHUB_TOKEN) || prefs.contains(LEGACY_KEY_GITHUB_REPO)) {
            prefs.edit().remove(LEGACY_KEY_GITHUB_TOKEN).remove(LEGACY_KEY_GITHUB_REPO).apply()
        }
    }

    fun getLastScreenOffMs(context: Context): Long {
        return getPrefs(context).getLong(KEY_LAST_SCREEN_OFF_MS, 0L)
    }

    fun setLastScreenOffMs(context: Context, tsMs: Long) {
        getPrefs(context).edit().putLong(KEY_LAST_SCREEN_OFF_MS, tsMs).apply()
    }

    fun isSmartQuietModeEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_QUIET_MODE_SMART, true)
    }

    fun setSmartQuietModeEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_QUIET_MODE_SMART, enabled).apply()
    }

    fun getLastCutoutInfo(context: Context): String {
        return getPrefs(context).getString(KEY_LAST_CUTOUT_INFO, "pending_window_attach") ?: "pending_window_attach"
    }

    fun setLastCutoutInfo(context: Context, info: String) {
        getPrefs(context).edit().putString(KEY_LAST_CUTOUT_INFO, info.take(400)).apply()
    }

    // ================= v12.0 SEARCH GROUNDING, REMINDERS, ROUTINES, MEDIA & VAULT BACKUP =================
    fun isWebSearchGroundingEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_WEB_GROUNDING_ENABLED, true)
    }

    /**
     * v13.3: Google Search grounding is NOT part of the Gemini free tier on Gemini 3+ models — asking for it
     * returns 429/400 on every message (the "chat always says HTTP 429" bug). Once detected for a key we
     * stop sending the tool for 24 h, so the free text quota is not wasted.
     */
    fun isGroundingBlockedForKey(context: Context, apiKey: String): Boolean {
        val fp = DexKeyGuard.sanitize(apiKey).takeLast(10)
        if (fp.isBlank()) return false
        val prefs = getPrefs(context)
        if (prefs.getString("purr_grounding_block_fp", "") != fp) return false
        return System.currentTimeMillis() < prefs.getLong("purr_grounding_block_until", 0L)
    }

    fun setGroundingBlockedForKey(context: Context, apiKey: String, durationMs: Long = 24 * 3_600_000L) {
        val fp = DexKeyGuard.sanitize(apiKey).takeLast(10)
        if (fp.isBlank()) return
        getPrefs(context).edit()
            .putString("purr_grounding_block_fp", fp)
            .putLong("purr_grounding_block_until", System.currentTimeMillis() + durationMs)
            .apply()
    }

    fun setWebSearchGroundingEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_WEB_GROUNDING_ENABLED, enabled).apply()
    }

    fun getPreferredSoundscape(context: Context): AmbientSoundscape {
        return AmbientSoundscape.fromId(getPrefs(context).getString(KEY_ACTIVE_SOUNDSCAPE, AmbientSoundscape.OFF.id))
    }

    fun setPreferredSoundscape(context: Context, mode: AmbientSoundscape) {
        getPrefs(context).edit().putString(KEY_ACTIVE_SOUNDSCAPE, mode.id).apply()
    }

    fun getSmartReminders(context: Context): List<SmartReminderItem> =
        readSmartReminders(context, treatPastAsFired = true)

    /**
     * v13.2 (H1): reminders whose *stored* fired flag is still false. Unlike [getSmartReminders] (which, for
     * display, treats any past trigger as fired), this keeps reminders that were MISSED because the phone was
     * off / the app was force-stopped at trigger time, so they can still be delivered after boot.
     */
    fun getStoredUnfiredSmartReminders(context: Context): List<SmartReminderItem> =
        readSmartReminders(context, treatPastAsFired = false).filterNot { it.fired }

    private fun readSmartReminders(context: Context, treatPastAsFired: Boolean): List<SmartReminderItem> {
        val raw = getPrefs(context).getString(KEY_SMART_REMINDERS_JSON, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<SmartReminderItem>(arr.length())
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = o.optString("title", "").trim()
                if (t.isBlank()) continue
                val trig = o.optLong("triggerAtMs", 0L)
                val fired = o.optBoolean("fired", false) || (treatPastAsFired && trig in 1..now)
                list.add(
                    SmartReminderItem(
                        id = o.optLong("id", i.toLong() + 1L),
                        title = t,
                        triggerAtMs = trig,
                        fired = fired,
                        createdAtMs = o.optLong("createdAtMs", now)
                    )
                )
            }
            list.sortedBy { it.triggerAtMs }
        }.getOrDefault(emptyList())
    }

    private fun saveSmartReminders(context: Context, items: List<SmartReminderItem>) {
        val arr = JSONArray()
        items.takeLast(35).forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("title", r.title)
                    .put("triggerAtMs", r.triggerAtMs)
                    .put("fired", r.fired)
                    .put("createdAtMs", r.createdAtMs)
            )
        }
        getPrefs(context).edit().putString(KEY_SMART_REMINDERS_JSON, arr.toString()).apply()
    }

    fun addSmartReminder(context: Context, title: String, triggerAtMs: Long): SmartReminderItem? {
        val clean = title.trim().take(200)
        if (clean.isBlank() || triggerAtMs <= 0L) return null
        val current = getSmartReminders(context).toMutableList()
        val now = System.currentTimeMillis()
        val newId = (current.maxOfOrNull { it.id } ?: now) + 1L
        val item = SmartReminderItem(
            id = newId,
            title = clean,
            triggerAtMs = triggerAtMs,
            fired = false,
            createdAtMs = now
        )
        current.add(item)
        saveSmartReminders(context, current)
        return item
    }

    fun markSmartReminderFired(context: Context, id: Long) {
        val updated = getSmartReminders(context).map {
            if (it.id == id) it.copy(fired = true) else it
        }
        saveSmartReminders(context, updated)
    }

    fun removeSmartReminder(context: Context, id: Long) {
        val updated = getSmartReminders(context).filterNot { it.id == id }
        saveSmartReminders(context, updated)
    }

    fun clearFiredReminders(context: Context) {
        val updated = getSmartReminders(context).filterNot { it.fired }
        saveSmartReminders(context, updated)
    }

    fun pushReminderOverlayAlert(context: Context, text: String) {
        val now = System.currentTimeMillis()
        getPrefs(context).edit()
            .putString(KEY_REMINDER_ALERT_TEXT, text.take(160))
            .putLong(KEY_REMINDER_ALERT_NONCE, now)
            .apply()
    }

    fun getCustomRoutines(context: Context): List<CustomRoutineItem> {
        val raw = getPrefs(context).getString(KEY_CUSTOM_ROUTINES_JSON, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<CustomRoutineItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val phrase = o.optString("trigger", "").trim()
                val title = o.optString("title", "").trim()
                if (phrase.isBlank() || title.isBlank()) continue
                list.add(
                    CustomRoutineItem(
                        id = o.optLong("id", i.toLong() + 1L),
                        triggerPhrase = phrase,
                        title = title,
                        focusMins = o.optInt("focusMins", 0),
                        soundscapeId = o.optString("soundscape", "OFF"),
                        accessoryId = o.optString("accessory", "NONE"),
                        poseId = o.optString("pose", "IDEA"),
                        actionCommand = o.optString("action", "")
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun saveCustomRoutines(context: Context, items: List<CustomRoutineItem>) {
        val arr = JSONArray()
        items.takeLast(25).forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("trigger", r.triggerPhrase)
                    .put("title", r.title)
                    .put("focusMins", r.focusMins)
                    .put("soundscape", r.soundscapeId)
                    .put("accessory", r.accessoryId)
                    .put("pose", r.poseId)
                    .put("action", r.actionCommand)
            )
        }
        getPrefs(context).edit().putString(KEY_CUSTOM_ROUTINES_JSON, arr.toString()).apply()
    }

    fun addCustomRoutine(
        context: Context,
        triggerPhrase: String,
        title: String,
        focusMins: Int = 25,
        soundscape: AmbientSoundscape = AmbientSoundscape.OFF,
        accessory: PurrsiAccessory = PurrsiAccessory.DEV_HEADSET,
        pose: PurrsiPose = PurrsiPose.LAPTOP,
        actionCommand: String = ""
    ): CustomRoutineItem? {
        val cleanTrigger = triggerPhrase.trim().take(60)
        val cleanTitle = title.trim().ifBlank { cleanTrigger }.take(60)
        if (cleanTrigger.isBlank()) return null
        val current = getCustomRoutines(context).filterNot {
            it.triggerPhrase.equals(cleanTrigger, ignoreCase = true)
        }.toMutableList()
        val newId = (current.maxOfOrNull { it.id } ?: System.currentTimeMillis()) + 1L
        val item = CustomRoutineItem(
            id = newId,
            triggerPhrase = cleanTrigger,
            title = cleanTitle,
            focusMins = focusMins.coerceIn(0, 180),
            soundscapeId = soundscape.id,
            accessoryId = accessory.id,
            poseId = pose.id,
            actionCommand = actionCommand.trim().take(120)
        )
        current.add(0, item)
        saveCustomRoutines(context, current)
        return item
    }

    fun removeCustomRoutine(context: Context, id: Long) {
        saveCustomRoutines(context, getCustomRoutines(context).filterNot { it.id == id })
    }

    fun findMatchingCustomRoutine(context: Context, rawInput: String): CustomRoutineItem? {
        val norm = rawInput.trim().lowercase(Locale.ROOT)
            .replace('\u200c', ' ')
            .replace(Regex("\\s+"), " ")
        if (norm.isBlank()) return null
        val stripped = norm
            .removePrefix("پرسی ")
            .removePrefix("purrsi ")
            .removePrefix("hey purrsi ")
            .removeSuffix(" لطفا")
            .removeSuffix(" لطفاً")
            .removeSuffix(" please")
            .trim()
        return getCustomRoutines(context).firstOrNull { r ->
            val trig = r.triggerPhrase.trim().lowercase(Locale.ROOT)
                .replace('\u200c', ' ')
                .replace(Regex("\\s+"), " ")
            val titleNorm = r.title.trim().lowercase(Locale.ROOT)
                .replace('\u200c', ' ')
                .replace(Regex("\\s+"), " ")
            trig.isNotBlank() && (
                norm == trig ||
                    norm == "/$trig" ||
                    stripped == trig ||
                    (trig.length >= 4 && norm.length <= trig.length + 28 && norm.contains(trig)) ||
                    (titleNorm.length >= 4 && stripped == titleNorm)
                )
        }
    }

    fun setNowPlaying(
        context: Context,
        isPlaying: Boolean,
        title: String,
        artist: String,
        appName: String
    ) {
        val cleanTitle = title.trim().take(90)
        val cleanArtist = artist.trim().take(70)
        val obj = JSONObject()
            .put("playing", isPlaying && cleanTitle.isNotBlank())
            .put("title", cleanTitle)
            .put("artist", cleanArtist)
            .put("app", appName.trim().take(40))
            .put("ts", System.currentTimeMillis())
        getPrefs(context).edit().putString(KEY_NOW_PLAYING_JSON, obj.toString()).apply()
    }

    fun clearNowPlaying(context: Context) {
        getPrefs(context).edit().remove(KEY_NOW_PLAYING_JSON).apply()
    }

    fun getNowPlaying(context: Context): NowPlayingInfo? {
        val raw = getPrefs(context).getString(KEY_NOW_PLAYING_JSON, "") ?: ""
        if (raw.isBlank()) return null
        return runCatching {
            val o = JSONObject(raw)
            val title = o.optString("title", "").trim()
            if (title.isBlank()) return null
            val ts = o.optLong("ts", 0L)
            // Expire stale media sessions older than 4 hours
            if (ts > 0L && (System.currentTimeMillis() - ts) > 4 * 3600_000L) return null
            NowPlayingInfo(
                isPlaying = o.optBoolean("playing", false),
                title = title,
                artist = o.optString("artist", ""),
                appName = o.optString("app", ""),
                updatedAtMs = ts
            )
        }.getOrNull()
    }

    /**
     * Exports a portable, secret-free JSON vault containing Memories, Quick Notes,
     * Smart Reminders, Custom Routines, Focus telemetry, Companion Vitality, and UI preferences.
     * API keys and GitHub tokens are intentionally NEVER exported.
     */
    fun exportVaultJson(context: Context): String {
        val prefs = getPrefs(context)
        // Preflight memory decryption/migration so a temporary Keystore failure cannot silently export an empty vault.
        val storedMemories = prefs.getString(KEY_MEMORIES_JSON, "") ?: ""
        val readableMemories = if (storedMemories.isBlank()) "" else if (DexSecretBox.isSealed(storedMemories)) {
            DexSecretBox.open(storedMemories).also {
                check(it.isNotBlank()) { "Saved memory cannot be decrypted on this device." }
            }
        } else {
            val sealed = DexSecretBox.seal(storedMemories)
            check(DexSecretBox.isSealed(sealed)) { "Saved memory cannot be encrypted for backup." }
            check(prefs.edit().putString(KEY_MEMORIES_JSON, sealed).commit()) { "Saved memory migration could not be committed." }
            storedMemories
        }
        val expectedMemoryCount = if (readableMemories.isBlank()) 0 else runCatching { JSONArray(readableMemories).length() }
            .getOrElse { error("Saved memory data is invalid; refusing to create an incomplete backup.") }
        val memoryItems = com.purrsi.feature.memory.DexMemory.all(context)
        check(expectedMemoryCount == 0 || memoryItems.isNotEmpty()) {
            "Saved memory could not be read; refusing to create an incomplete backup."
        }
        val root = JSONObject().apply {
            put("vaultFormat", "purrsi-vault")
            put("schemaVersion", 12)
            put("exportedAtMs", System.currentTimeMillis())
            put("uiLanguage", getUiLanguage(context).code)
            put("accessory", getAccessory(context).id)
            put("voiceOption", getVoiceOption(context).voiceName)
            put("chatModel", getChatModel(context).modelId)
            put("webGrounding", isWebSearchGroundingEnabled(context))
            put("focusSessions", getFocusSessionsCount(context))
            put("focusTotalMinutes", getFocusTotalMinutes(context))
            put("companionEnergy", getCompanionEnergy(context))
            put("companionBondXp", getCompanionBondPoints(context))
            // Memory is encrypted at rest; the portable vault exports only its decoded facts.
            put("memories", JSONArray(com.purrsi.feature.memory.DexMemory.encode(memoryItems)))
            put("quickNotes", JSONArray(prefs.getString(KEY_QUICK_NOTES_JSON, "[]") ?: "[]"))
            put("smartReminders", JSONArray(prefs.getString(KEY_SMART_REMINDERS_JSON, "[]") ?: "[]"))
            put("customRoutines", JSONArray(prefs.getString(KEY_CUSTOM_ROUTINES_JSON, "[]") ?: "[]"))
        }
        return root.toString(2)
    }

    /** Current + pre-rename vault format names that [importVaultJson] accepts. */
    val VAULT_FORMATS = setOf("purrsi-vault", "dexter-mobile-vault")

    /** An array field, also when an older/hand-edited backup stored it as a JSON string. */
    private fun vaultArray(root: JSONObject, key: String): JSONArray? =
        root.optJSONArray(key) ?: root.optString(key, "").trim().takeIf { it.startsWith("[") }
            ?.let { runCatching { JSONArray(it) }.getOrNull() }

    fun importVaultJson(context: Context, rawJson: String): Boolean {
        return runCatching {
            val root = JSONObject(rawJson.trim())
            // Backups made before the rename say "dexter-mobile-vault" (.dexvault files); same field names.
            if (root.optString("vaultFormat") !in VAULT_FORMATS && !root.has("memories") && !root.has("quickNotes")) {
                return false
            }
            val ed = getPrefs(context).edit()
            if (root.has("uiLanguage")) ed.putString(KEY_UI_LANGUAGE, UiLanguage.fromCode(root.optString("uiLanguage")).code)
            if (root.has("accessory")) ed.putString(KEY_ACCESSORY, PurrsiAccessory.fromId(root.optString("accessory")).id)
            if (root.has("voiceOption")) ed.putString(KEY_VOICE_NAME, GeminiVoiceOption.fromName(root.optString("voiceOption")).voiceName)
            if (root.has("chatModel")) ed.putString(KEY_CHAT_MODEL, GeminiChatModel.fromId(root.optString("chatModel")).modelId)
            if (root.has("webGrounding")) ed.putBoolean(KEY_WEB_GROUNDING_ENABLED, root.optBoolean("webGrounding", true))
            if (root.has("focusSessions")) ed.putInt(KEY_FOCUS_SESSIONS_COUNT, root.optInt("focusSessions", 0).coerceAtLeast(0))
            if (root.has("focusTotalMinutes")) ed.putInt(KEY_FOCUS_TOTAL_MINUTES, root.optInt("focusTotalMinutes", 0).coerceAtLeast(0))
            if (root.has("companionEnergy")) ed.putInt(KEY_COMPANION_ENERGY, root.optInt("companionEnergy", 88).coerceIn(15, 100))
            if (root.has("companionBondXp")) ed.putInt(KEY_COMPANION_BOND_XP, root.optInt("companionBondXp", 24).coerceAtLeast(0))
            vaultArray(root, "memories")?.let {
                val sealed = DexSecretBox.seal(it.toString())
                if (!DexSecretBox.isSealed(sealed)) return false
                ed.putString(KEY_MEMORIES_JSON, sealed)
            }
            vaultArray(root, "quickNotes")?.let { ed.putString(KEY_QUICK_NOTES_JSON, it.toString()) }
            vaultArray(root, "smartReminders")?.let { ed.putString(KEY_SMART_REMINDERS_JSON, it.toString()) }
            vaultArray(root, "customRoutines")?.let { ed.putString(KEY_CUSTOM_ROUTINES_JSON, it.toString()) }
            ed.commit()
            // v13.2: imported reminders were stored but never armed — schedule their alarms now.
            runCatching { com.purrsi.DexReminderReceiver.rescheduleAllPending(context) }
            true
        }.getOrDefault(false)
    }
}
