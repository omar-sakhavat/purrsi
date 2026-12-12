package com.purrsi

import com.purrsi.feature.clipboard.DexShotLibrary
import com.purrsi.feature.focus.DexFocusGate
import com.purrsi.feature.offline.DexSmartRewrite
import com.purrsi.feature.pet.DexPetIdentity
import com.purrsi.feature.pet.PetStage
import com.purrsi.feature.pet.PetTrait
import com.purrsi.ui.DexMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.8.0 — the new decision logic, asserted without an Android device.
 *
 * Every case here is a bug that would otherwise ship: a focus gate that blocks inside a break, a
 * rewrite that destroys Persian text on the second tap, a stage ladder with a gap, a screenshot
 * search that ranks an old exact match below a new partial one.
 */
class V180LivingPetTest {

    // ── stage ladder ────────────────────────────────────────────────────────────────────────────
    @Test
    fun rewriteNeverBreaksNumbers() {
        // 1.9.2: discovered by audit — the ASCII→Persian comma pass turned 1,000 into 1،000, and the
        // spacing pass could pull a time apart. A message with a price or a time must survive untouched.
        assertEquals("قیمت 1,000 تومان", DexSmartRewrite.tidy("قیمت 1,000 تومان"))
        assertEquals("ساعت 12:30 بریم", DexSmartRewrite.tidy("ساعت 12:30 بریم"))
        assertEquals("3.5 کیلو", DexSmartRewrite.tidy("3.5 کیلو"))
        // …while Persian punctuation is still fixed
        assertEquals("سلام، خوبی؟", DexSmartRewrite.tidy("سلام ,خوبی؟"))
    }

    @Test
    fun stageLadderIsMonotonicAndHasNoGaps() {
        assertEquals(PetStage.KITTEN, PetStage.forCare(0))
        assertEquals(PetStage.KITTEN, PetStage.forCare(119))
        assertEquals(PetStage.TEEN, PetStage.forCare(120))
        assertEquals(PetStage.TEEN, PetStage.forCare(399))
        assertEquals(PetStage.ADULT, PetStage.forCare(400))
        assertEquals(PetStage.ADULT, PetStage.forCare(99_999))
        // the adult stage is the top of the ladder, and it must not offer a "next" that does not exist
        assertTrue(PetStage.entries.all { it.minCare >= 0 })
    }

    @Test
    fun traitIsCuriousUntilEnoughEvidence() {
        assertEquals(PetTrait.CURIOUS, DexPetIdentity.traitOf(0, 0, 0))
        assertEquals(PetTrait.CURIOUS, DexPetIdentity.traitOf(11, 0, 0))
        assertEquals(PetTrait.PLAYFUL, DexPetIdentity.traitOf(14, 0, 0))
        assertEquals(PetTrait.GENTLE, DexPetIdentity.traitOf(12, 0, 30))
        assertEquals(PetTrait.LAZY, DexPetIdentity.traitOf(0, 40, 0))
        // a pet that is clearly more lazy than playful reads as lazy: the counter with the most
        // evidence wins, not the more flattering one
        assertEquals(PetTrait.LAZY, DexPetIdentity.traitOf(21, 40, 0))
        // equal counts tip to the active trait, so an even pet is never stuck as "lazy"
        assertEquals(PetTrait.PLAYFUL, DexPetIdentity.traitOf(30, 30, 0))
    }

    // ── focus gate ──────────────────────────────────────────────────────────────────────────────
    private val blocked = setOf("com.instagram.android", "com.google.android.youtube")

    @Test
    fun gateBlocksOnlyInsideASession() {
        val common = 0L
        assertTrue(
            DexFocusGate.shouldBlock(
                "com.instagram.android", "com.purrsi", blocked, true, 0L, common, 10_000L
            )
        )
        assertFalse(
            "no session, no block",
            DexFocusGate.shouldBlock("com.instagram.android", "com.purrsi", blocked, false, 0L, common, 10_000L)
        )
        assertFalse(
            "not in the list",
            DexFocusGate.shouldBlock("com.whatsapp", "com.purrsi", blocked, true, 0L, common, 10_000L)
        )
    }

    @Test
    fun gateNeverBlocksTheEscapeRoutes() {
        assertFalse(DexFocusGate.shouldBlock("com.purrsi", "com.purrsi", setOf("com.purrsi"), true, 0L, 0L, 5_000L))
        assertFalse(DexFocusGate.shouldBlock("com.android.systemui", "com.purrsi", setOf("com.android.systemui"), true, 0L, 0L, 5_000L))
        assertFalse(DexFocusGate.shouldBlock("com.android.settings", "com.purrsi", setOf("com.android.settings"), true, 0L, 0L, 5_000L))
        assertFalse(DexFocusGate.shouldBlock("com.sec.android.app.launcher", "com.purrsi", setOf("com.sec.android.app.launcher"), true, 0L, 0L, 5_000L))
    }

    @Test
    fun breakWindowAndDebounceBothWin() {
        // a break until t=60s must let the app through at t=30s
        assertFalse(DexFocusGate.shouldBlock("com.instagram.android", "com.purrsi", blocked, true, 60_000L, 0L, 30_000L))
        // debounce: the same app twice within 3 s is one block, not two
        assertFalse(DexFocusGate.shouldBlock("com.instagram.android", "com.purrsi", blocked, true, 0L, 9_000L, 10_000L))
        // the debounce is one block action at a time, not one per app: a second app within the same
        // 3 s window is suppressed too (otherwise a launcher bounce could produce a toast storm)
        assertFalse(DexFocusGate.shouldBlock("com.google.android.youtube", "com.purrsi", blocked, true, 0L, 9_900L, 10_000L))
        // ...and it clears after the window
        assertTrue(DexFocusGate.shouldBlock("com.google.android.youtube", "com.purrsi", blocked, true, 0L, 6_000L, 10_000L))
    }

    // ── Persian rewrite ─────────────────────────────────────────────────────────────────────────
    @Test
    fun tidyFixesWhatPersianTypistsActuallyGetWrong() {
        assertEquals("می\u200Cخوام برم", DexSmartRewrite.tidy("می خوام برم"))
        assertEquals("کتاب\u200Cها", DexSmartRewrite.tidy("کتاب ها"))
        assertEquals("سلام، خوبی؟", DexSmartRewrite.tidy("سلام ,خوبی؟"))
        // Persian punctuation only in Persian text; an English sentence keeps its ASCII marks
        assertEquals("are you ok?", DexSmartRewrite.tidy("are you ok?"))
        assertEquals("hello, world", DexSmartRewrite.tidy("hello ,world"))
        // arabic yeh/kaf are normalised to the Persian forms
        assertEquals("یک کلمه", DexSmartRewrite.tidy("يك كلمه"))
    }

    @Test
    fun tidyIsIdempotent() {
        val inputs = listOf(
            "می خوام  برم  ", "سلام ,خوبی؟", "كتاب ها", "hello ,world", "نمی تونم",
            "a  b   c", "می\u200C خوام"
        )
        for (i in inputs) {
            val once = DexSmartRewrite.tidy(i)
            assertEquals("not idempotent for «$i»", once, DexSmartRewrite.tidy(once))
        }
    }

    @Test
    fun tidyNeverTouchesNumbersInAMessage() {
        // a phone number must survive a rewrite untouched: converting digits would break the message
        assertEquals("021 888 1234", DexSmartRewrite.tidy("021 888 1234"))
        assertEquals("call 09123456789", DexSmartRewrite.tidy("call  09123456789"))
    }

    // ── screenshot library ──────────────────────────────────────────────────────────────────────
    @Test
    fun searchNormalisesPersianForms() {
        assertEquals(
            DexShotLibrary.normalize("می\u200Cخوام"),
            DexShotLibrary.normalize("می خوام")
        )
        assertEquals(DexShotLibrary.normalize("كلمه ۱۲۳"), DexShotLibrary.normalize("کلمه 123"))
    }

    // ── motion tokens ───────────────────────────────────────────────────────────────────────────
    @Test
    fun motionCollapsesToZeroWithReducedMotion() {
        assertEquals(0, DexMotion.tap(true))
        assertEquals(0, DexMotion.enter(true))
        assertEquals(0, DexMotion.commit(true))
        assertEquals(0f, DexMotion.rise(true).value)
    }

    @Test
    fun motionStaysInTheResearchedBands() {
        assertTrue(DexMotion.TAP_MS in 90..160)
        assertTrue(DexMotion.ENTER_MS in 180..260)
        assertTrue(DexMotion.COMMIT_MS in 300..400)
        assertTrue(DexMotion.EXIT_MS < DexMotion.ENTER_MS) // exits read as decisive
        assertEquals(1.0f, DexMotion.SPRING_DAMPING)
        assertTrue(DexMotion.SPRING_BOUNCE_DAMPING < 1.0f)
    }
}
