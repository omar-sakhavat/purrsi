package com.purrsi.feature.pet

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.purrsi.data.PurrsiPose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar
import kotlin.random.Random

/**
 * v14.0 (wave 7) — Purrsi's "inner life": moods (time of day, battery, charging, petting),
 * reactions, the edge walk, and one on/off switch per feature. Everything here is local and free.
 */
enum class PetMood(val emoji: String, val fa: String, val en: String) {
    LOVED("🥰", "خوشحال از نوازش", "Loved"),
    ENERGETIC("⚡", "پرانرژی", "Energetic"),
    TIRED("🪫", "کم‌جان", "Low on energy"),
    SLEEPY("😴", "خواب‌آلود", "Sleepy"),
    BORED("🥱", "حوصله‌اش سر رفته", "Bored"),
    HAPPY("😊", "سرحال", "Cheerful"),
    CALM("🙂", "آرام", "Calm");

    fun label(isFa: Boolean) = if (isFa) fa else en
}

data class PetSettings(
    val moods: Boolean = true,
    val reactNotifs: Boolean = true,
    val reactCharging: Boolean = true,
    val reactShake: Boolean = true,
    /** Off by default — the user turns it on from the «حال و بازیِ پرسی» card. */
    val edgeWalk: Boolean = false,
    val game: Boolean = true
)

data class EdgeWaypoint(val x: Int, val y: Int, val pose: PurrsiPose, val speedDp: Float)

/** Pure rules (unit-tested). */
object PetMoodRules {
    const val PET_WINDOW_MS = 10 * 60_000L
    const val PETS_FOR_LOVED = 3
    const val LOW_BATTERY = 15
    const val BORED_AFTER_MIN = 90L
    const val EDGE_MIN_MS = 20 * 60_000L
    const val EDGE_MAX_MS = 40 * 60_000L
    /** A mood beat (pose + one line) at most this often, so Purrsi never nags. */
    const val MOOD_BEAT_GAP_MS = 25 * 60_000L

    /** Priority: petting > charging > low battery > night > long idle > morning > calm. */
    fun moodFor(hour: Int, batteryPct: Int, charging: Boolean, petsRecent: Int, idleMinutes: Long): PetMood = when {
        petsRecent >= PETS_FOR_LOVED -> PetMood.LOVED
        charging -> PetMood.ENERGETIC
        batteryPct in 0..LOW_BATTERY -> PetMood.TIRED
        hour == 23 || hour in 0..5 -> PetMood.SLEEPY
        idleMinutes >= BORED_AFTER_MIN -> PetMood.BORED
        hour in 6..11 -> PetMood.HAPPY
        else -> PetMood.CALM
    }

    fun poseFor(mood: PetMood): PurrsiPose = when (mood) {
        PetMood.LOVED -> PurrsiPose.SIU
        PetMood.ENERGETIC -> PurrsiPose.DANCE
        PetMood.TIRED -> PurrsiPose.SAD
        PetMood.SLEEPY -> PurrsiPose.SLEEP
        PetMood.BORED -> PurrsiPose.READING
        PetMood.HAPPY -> PurrsiPose.WAVE
        PetMood.CALM -> PurrsiPose.COFFEE
    }

    fun lineFor(mood: PetMood, isFa: Boolean, variant: Int): String {
        val (fa, en) = when (mood) {
            PetMood.LOVED -> listOf("وای، چقدر نازم می‌کنی! 🥰", "امروز بهترین روزمه!") to listOf("Aww, keep the pets coming! 🥰", "Best day ever!")
            PetMood.ENERGETIC -> listOf("شارژ شدم، پر از انرژی‌ام! ⚡", "برقِ تازه، حالِ تازه!") to listOf("Charging up — full of energy! ⚡", "Fresh power, fresh mood!")
            PetMood.TIRED -> listOf("باتری کمه… من هم کم‌جان شدم 🪫", "یه شارژر پیدا می‌کنی؟") to listOf("Battery's low… so am I 🪫", "Could you find a charger?")
            PetMood.SLEEPY -> listOf("دیروقته… چشمام سنگین شده 😴", "تو هم کم‌کم بخواب، باشه؟") to listOf("It's late… my eyes are heavy 😴", "Maybe get some sleep too?")
            PetMood.BORED -> listOf("حوصله‌ام سر رفت! یه بازی کنیم؟ ⭐", "بگو «ستاره بگیر» تا بازی کنیم!") to listOf("I'm bored! Play a game? ⭐", "Say \"catch the stars\" to play!")
            PetMood.HAPPY -> listOf("صبح بخیر! امروز روز خوبیه 😊", "سرحالم، تو چطوری؟") to listOf("Good morning! It's a good day 😊", "Feeling great — how about you?")
            PetMood.CALM -> listOf("یه چای می‌چسبه ☕", "همه‌چیز آرومه") to listOf("A cup of tea would be nice ☕", "All calm here")
        }
        val list = if (isFa) fa else en
        return list[Math.floorMod(variant, list.size)]
    }

    /** What Purrsi does when a notification arrives (a sleepy Purrsi is startled). */
    fun notificationPose(mood: PetMood?): PurrsiPose = when (mood) {
        PetMood.SLEEPY -> PurrsiPose.CONFUSED
        PetMood.LOVED, PetMood.ENERGETIC -> PurrsiPose.IDEA
        else -> PurrsiPose.PHONE
    }

    fun nextEdgeWalkDelayMs(rng: Random): Long = rng.nextLong(EDGE_MIN_MS, EDGE_MAX_MS + 1)

    /**
     * A walk along the screen edges: to the nearest side, along that side to the far end (climbing),
     * then across the top/bottom edge to the other side. All coordinates are clamped to the screen.
     */
    fun edgeWalkPath(screenW: Int, screenH: Int, petPx: Int, startX: Int, startY: Int, margin: Int, topY: Int, bottomPad: Int): List<EdgeWaypoint> {
        val leftX = margin.coerceAtLeast(0)
        val rightX = (screenW - petPx - margin).coerceAtLeast(leftX + 1)
        val top = topY.coerceAtLeast(0)
        val bottom = (screenH - petPx - bottomPad).coerceAtLeast(top + 1)
        val y0 = startY.coerceIn(top, bottom)
        val goLeft = startX + petPx / 2 < screenW / 2
        val sideX = if (goLeft) leftX else rightX
        val otherX = if (goLeft) rightX else leftX
        val goDown = y0 < (top + bottom) / 2
        val endY = if (goDown) bottom else top
        return listOf(
            EdgeWaypoint(sideX, y0, PurrsiPose.WALK, 110f),
            EdgeWaypoint(sideX, endY, PurrsiPose.CLIMB, 80f),
            EdgeWaypoint(otherX, endY, PurrsiPose.WALK, 96f)
        )
    }

    fun mayEdgeWalk(
        enabled: Boolean, screenOn: Boolean, fullscreen: Boolean, appForeground: Boolean,
        idle: Boolean, insideNotch: Boolean, gameActive: Boolean, recording: Boolean
    ): Boolean = enabled && screenOn && !fullscreen && !appForeground && idle && !insideNotch && !gameActive && !recording
}

object DexPetLife {
    private const val PREFS = "purr_pet"
    private const val K_MOODS = "pet_moods"
    private const val K_NOTIF = "pet_react_notif"
    private const val K_CHARGE = "pet_react_charge"
    private const val K_SHAKE = "pet_react_shake"
    private const val K_EDGE = "pet_edge_walk"
    private const val K_GAME = "pet_game"

    private val _settings = MutableStateFlow(PetSettings())
    val settingsFlow: StateFlow<PetSettings> = _settings.asStateFlow()
    @Volatile private var loaded = false

    private val _mood = MutableStateFlow(PetMood.CALM)
    val mood: StateFlow<PetMood> = _mood.asStateFlow()

    private val pets = ArrayDeque<Long>()

    /** Remote QA / future buttons: "walk the edges now". The floating service collects it. */
    private val _walkRequests = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val walkRequests: SharedFlow<Long> = _walkRequests
    @Volatile var lastWalkResult: String = "none yet"

    fun requestWalk() {
        lastWalkResult = "requested (service not listening?)"
        _walkRequests.tryEmit(System.currentTimeMillis())
    }
    @Volatile var lastInteractionAt: Long = System.currentTimeMillis()
        private set

    fun settings(c: Context): PetSettings {
        if (!loaded) {
            val p = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _settings.value = PetSettings(
                moods = p.getBoolean(K_MOODS, true),
                reactNotifs = p.getBoolean(K_NOTIF, true),
                reactCharging = p.getBoolean(K_CHARGE, true),
                reactShake = p.getBoolean(K_SHAKE, true),
                edgeWalk = p.getBoolean(K_EDGE, false),
                game = p.getBoolean(K_GAME, true)
            )
            loaded = true
        }
        return _settings.value
    }

    fun update(c: Context, transform: (PetSettings) -> PetSettings) {
        val next = transform(settings(c))
        _settings.value = next
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(K_MOODS, next.moods)
            .putBoolean(K_NOTIF, next.reactNotifs)
            .putBoolean(K_CHARGE, next.reactCharging)
            .putBoolean(K_SHAKE, next.reactShake)
            .putBoolean(K_EDGE, next.edgeWalk)
            .putBoolean(K_GAME, next.game)
            .apply()
    }

    /** A tap / rub on Purrsi. Returns how many pets in the last 10 minutes. */
    fun onPetted(now: Long = System.currentTimeMillis()): Int = synchronized(pets) {
        lastInteractionAt = now
        pets.addLast(now)
        while (pets.isNotEmpty() && now - pets.first() > PetMoodRules.PET_WINDOW_MS) pets.removeFirst()
        while (pets.size > 20) pets.removeFirst()
        pets.size
    }

    fun petsRecent(now: Long = System.currentTimeMillis()): Int = synchronized(pets) {
        pets.count { now - it <= PetMoodRules.PET_WINDOW_MS }
    }

    fun onInteraction(now: Long = System.currentTimeMillis()) {
        lastInteractionAt = now
    }

    /** Recomputes the mood; returns it (also published on [mood]). */
    fun refresh(hour: Int, batteryPct: Int, charging: Boolean, now: Long = System.currentTimeMillis()): PetMood {
        val idleMin = ((now - lastInteractionAt).coerceAtLeast(0L)) / 60_000L
        val m = PetMoodRules.moodFor(hour, batteryPct, charging, petsRecent(now), idleMin)
        _mood.value = m
        return m
    }

    /** For the settings card when the floating service is off: battery + clock only. */
    fun refreshFromDevice(c: Context): PetMood {
        val bat = runCatching {
            c.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = (bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val plugged = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val pct = if (level >= 0) level * 100 / scale else -1
        return refresh(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), pct, plugged)
    }

    /** Tests only. */
    fun resetForTest() {
        synchronized(pets) { pets.clear() }
        lastInteractionAt = System.currentTimeMillis()
        loaded = false
        _settings.value = PetSettings()
        _mood.value = PetMood.CALM
    }
}
