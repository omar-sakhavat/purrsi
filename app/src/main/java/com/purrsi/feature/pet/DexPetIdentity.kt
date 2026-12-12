package com.purrsi.feature.pet

import android.content.Context
import java.util.Calendar
import java.util.Locale

/**
 * v1.8.0 — who Purrsi is, rather than what he is doing right now.
 *
 * Research note (CES 2026 Sweekar, Fuzozo, Finch): a virtual pet stops being a sprite the moment it
 * has (a) a stage of life that changes how needy it is, (b) a personality that came from how *you*
 * treated it, (c) a small economy that pays for both, and (d) no punishment for absence. Those four
 * are implemented here and nothing about them is cloud based: the whole model is a few numbers in a
 * SharedPreferences file, which means it also survives a reinstall of the network stack and works
 * offline forever.
 *
 * Everything is derived (stage from care points, traits from behaviour counters), so there is no
 * migration to write and no way to corrupt the save.
 */
enum class PetStage(val fa: String, val en: String, val minCare: Int) {
    KITTEN("بچه‌گربه", "Kitten", 0),
    TEEN("نوجوان", "Teen", 120),
    ADULT("بالغ", "Adult", 400);

    fun label(isFa: Boolean) = if (isFa) fa else en

    /** 1-based level, for a compact badge (LV.1 / LV.2 / LV.3). */
    val level: Int get() = ordinal + 1

    companion object {
        fun forCare(care: Int): PetStage =
            entries.lastOrNull { care >= it.minCare } ?: KITTEN
    }
}

/** The three traits. Each is scored -100..100 and the highest wins; ties fall back to CURIOUS. */
enum class PetTrait(val fa: String, val en: String) {
    PLAYFUL("بازیگوش", "Playful"),
    LAZY("تنبل", "Lazy"),
    GENTLE("مهربان", "Gentle"),
    CURIOUS("کنجکاو", "Curious");

    fun label(isFa: Boolean) = if (isFa) fa else en
}

/** What the user did. Counted, then folded into traits. */
enum class CareAct { PETTED, PLAYED, TALKED, FOCUSED, IGNORED_HIM, FED, WOKE_HIM }

data class PetIdentity(
    val stage: PetStage = PetStage.KITTEN,
    val trait: PetTrait = PetTrait.CURIOUS,
    val care: Int = 0,
    val coins: Int = 0,
    val playScore: Int = 0,
    val lazyScore: Int = 0,
    val gentleScore: Int = 0,
    val bond: Int = 0,
    val awayHours: Int = 0,
    val trips: Int = 0
) {
    val nextStage: PetStage? get() = PetStage.entries.firstOrNull { it.minCare > care }
    val progressToNext: Float
        get() {
            val n = nextStage ?: return 1f
            val base = stage.minCare
            return ((care - base).toFloat() / (n.minCare - base).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
    val isMissed: Boolean get() = awayHours >= 12
}

/**
 * One line the pet says about itself, in the voice of its stage + trait. Deliberately short: this is
 * shown on the home strip and inside the bubble, and Persian needs every character it can get.
 */
object PetIdentityVoice {
    fun selfLine(id: PetIdentity, isFa: Boolean, hour: Int): String {
        if (id.isMissed) return if (isFa) "دلم برات تنگ شده بود" else "I missed you"
        return when (id.stage) {
            PetStage.KITTEN -> when (id.trait) {
                PetTrait.PLAYFUL -> if (isFa) "بازی کنیم؟" else "Play with me?"
                PetTrait.LAZY -> if (isFa) "خوابم میاد…" else "Sleepy…"
                PetTrait.GENTLE -> if (isFa) "کنارتم" else "I'm here"
                PetTrait.CURIOUS -> if (isFa) "این چیه؟" else "What's that?"
            }
            PetStage.TEEN -> when (id.trait) {
                PetTrait.PLAYFUL -> if (isFa) "یه چیز جدید امتحان کنیم" else "Let's try something new"
                PetTrait.LAZY -> if (isFa) "ولم کن بخوابم" else "Let me nap"
                PetTrait.GENTLE -> if (isFa) "حواسم بهت هست" else "I've got you"
                PetTrait.CURIOUS -> if (isFa) "داشتم می‌گشتم" else "I was exploring"
            }
            PetStage.ADULT -> when (id.trait) {
                PetTrait.PLAYFUL -> if (isFa) "من و تو، همیشه" else "You and me, always"
                PetTrait.LAZY -> if (isFa) "استراحت هم لازمه" else "Rest matters too"
                PetTrait.GENTLE -> if (isFa) "به خودت هم برس" else "Take care of yourself"
                PetTrait.CURIOUS -> if (isFa) "چیزهایی یاد گرفتم" else "I learned things"
            }
        }.let { line ->
            if (hour in 0..5 && id.stage != PetStage.KITTEN) {
                if (isFa) "بیدار موندم تا برگردی" else "I stayed up for you"
            } else line
        }
    }

    /** A short trip story. No reward is ever lost by missing one. */
    fun tripStory(stage: PetStage, trait: PetTrait, isFa: Boolean, seed: Int): String {
        val kitten = listOf(
            "رفتم پشت مبل، یه گردی پیدا کردم" to "Went behind the sofa, found a dust bunny",
            "روی پنجره نشستم، دو تا گنجشک دیدم" to "Sat by the window, saw two sparrows",
            "توی جعبهٔ کفش خوابیدم" to "Slept in a shoebox"
        )
        val grown = listOf(
            "تا پشت‌بوم رفتم و برگشتم" to "Went up to the roof and back",
            "یه گلدون جدید کشف کردم" to "Discovered a new plant pot",
            "با یه گربهٔ همسایه آشنا شدم" to "Met the neighbour's cat",
            "زیر بارون پناه گرفتم" to "Sheltered from the rain"
        )
        val pool = if (stage == PetStage.KITTEN) kitten else grown
        val pick = pool[Math.floorMod(seed + trait.ordinal, pool.size)]
        return if (isFa) pick.first else pick.second
    }
}

/**
 * Storage + economy. All numbers are integers in one prefs file so this stays honest and cheap.
 */
object DexPetIdentity {
    private const val FILE = "purr_pet_identity"

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(c: Context, nowMs: Long = System.currentTimeMillis()): PetIdentity {
        val prefs = p(c)
        val care = prefs.getInt("care", 0)
        val play = prefs.getInt("play", 0)
        val lazy = prefs.getInt("lazy", 0)
        val gentle = prefs.getInt("gentle", 0)
        val lastSeen = prefs.getLong("lastSeen", nowMs)
        val awayHours = (((nowMs - lastSeen) / 3_600_000L).toInt()).coerceIn(0, 24 * 30)
        return PetIdentity(
            stage = PetStage.forCare(care),
            trait = traitOf(play, lazy, gentle),
            care = care,
            coins = prefs.getInt("coins", 0),
            playScore = play,
            lazyScore = lazy,
            gentleScore = gentle,
            bond = prefs.getInt("bond", 0),
            awayHours = awayHours,
            trips = prefs.getInt("trips", 0)
        )
    }

    /** Highest score wins; curiosity is the floor so a brand new pet is never already "lazy". */
    fun traitOf(play: Int, lazy: Int, gentle: Int): PetTrait = when {
        play >= 12 && play >= lazy && play >= gentle -> PetTrait.PLAYFUL
        gentle >= 12 && gentle >= lazy -> PetTrait.GENTLE
        lazy >= 20 && lazy > play -> PetTrait.LAZY
        else -> PetTrait.CURIOUS
    }

    /**
     * Record one act. Returns the new identity.
     *
     * Deliberately **no negative path**: [CareAct.IGNORED_HIM] only ever nudges the "lazy" counter,
     * it never removes care points or coins. Finch's lesson was that absence must cost nothing.
     */
    fun record(c: Context, act: CareAct, nowMs: Long = System.currentTimeMillis()): PetIdentity {
        runCatching {
            val prefs = p(c)
            var care = prefs.getInt("care", 0)
            var coins = prefs.getInt("coins", 0)
            var play = prefs.getInt("play", 0)
            var lazy = prefs.getInt("lazy", 0)
            var gentle = prefs.getInt("gentle", 0)
            var bond = prefs.getInt("bond", 0)
            when (act) {
                CareAct.PETTED -> { care += 2; coins += 1; gentle += 1; bond += 2 }
                CareAct.PLAYED -> { care += 4; coins += 2; play += 2; bond += 1 }
                CareAct.TALKED -> { care += 3; coins += 1; play += 1; gentle += 1; bond += 2 }
                CareAct.FOCUSED -> { care += 5; coins += 4; bond += 1 }
                CareAct.IGNORED_HIM -> { lazy += 1 }
                CareAct.FED -> { care += 6; gentle += 1 }
                CareAct.WOKE_HIM -> { care += 1; play += 1 }
            }
            prefs.edit()
                .putInt("care", care.coerceIn(0, 100_000))
                .putInt("coins", coins.coerceIn(0, 100_000))
                .putInt("play", play.coerceIn(0, 10_000))
                .putInt("lazy", lazy.coerceIn(0, 10_000))
                .putInt("gentle", gentle.coerceIn(0, 10_000))
                .putInt("bond", bond.coerceIn(0, 100_000))
                .putLong("lastSeen", nowMs)
                .apply()
        }
        return get(c, nowMs)
    }

    /** Called when the app comes to the foreground: remembers the absence, then resets the clock. */
    fun onOpen(c: Context, nowMs: Long = System.currentTimeMillis()): PetIdentity {
        val before = get(c, nowMs)
        runCatching {
            if (before.awayHours >= 3) {
                val prefs = p(c)
                prefs.edit()
                    .putInt("trips", prefs.getInt("trips", 0) + 1)
                    .putInt("coins", prefs.getInt("coins", 0) + minOf(before.awayHours, 12))
                    .apply()
            }
            p(c).edit().putLong("lastSeen", nowMs).apply()
        }
        return get(c, nowMs)
    }

    /** Spend coins on an accessory. Returns false when the price is not met — never a partial spend. */
    fun buy(c: Context, id: String, price: Int): Boolean {
        val prefs = p(c)
        if (prefs.getInt("coins", 0) < price) return false
        prefs.edit().putInt("coins", prefs.getInt("coins", 0) - price).apply()
        val owned = prefs.getStringSet("owned", emptySet())!!.toMutableSet()
        owned += id
        prefs.edit().putStringSet("owned", owned).apply()
        return true
    }

    fun owned(c: Context): Set<String> = p(c).getStringSet("owned", emptySet()) ?: emptySet()

    fun tripStory(c: Context, nowMs: Long = System.currentTimeMillis()): String {
        val id = get(c, nowMs)
        val hour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        return PetIdentityVoice.tripStory(id.stage, id.trait, Locale.getDefault().language == "fa", nowMs.toInt() + id.trips * 7)
            .also { if (hour < 0) Unit }
    }
}
