package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexSecretBox
import com.purrsi.data.QuickNoteItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/**
 * [testing-setup] skill: unit tests for business logic (vault portability), not Activities.
 *
 * Guards the .purrvault (old: .dexvault) secret-free export contract and import validation:
 *  - API keys / GitHub tokens must NEVER leak into an exported vault.
 *  - Memories and Quick Notes must survive an export -> wipe -> import round trip.
 *  - Malformed or foreign JSON must be rejected without mutating stored state.
 *  - companionEnergy must be clamped into [15, 100] on import.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35], application = DexApplication::class)
class PurrsiVaultPortabilityTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun installDeterministicSecretKey() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
    }

    @After
    fun clearSecretKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    private fun wipeVaultState() {
        PurrsiPreferences.clearMemories(context)
        PurrsiPreferences.getQuickNotes(context).forEach {
            PurrsiPreferences.removeQuickNote(context, it.id)
        }
    }

    @Test
    fun exportVault_neverContainsSecrets() {
        wipeVaultState()
        PurrsiPreferences.setApiKey(context, "sk-SECRET-DO-NOT-EXPORT")

        val exported = PurrsiPreferences.exportVaultJson(context)

        assertFalse(
            "API key must never appear in an exported vault",
            exported.contains("SECRET-DO-NOT-EXPORT")
        )
        assertFalse("Exported vault must not carry the api key field", exported.contains("apiKey"))
        assertFalse(
            "Exported vault must not carry the github token field",
            exported.contains("githubToken")
        )

        // Secrets must still be readable in-app after export.
        assertEquals("sk-SECRET-DO-NOT-EXPORT", PurrsiPreferences.getApiKey(context))
    }

    @Test
    fun importVault_roundTrip_preservesMemoriesAndQuickNotes() {
        wipeVaultState()
        PurrsiPreferences.addMemory(context, "User lives in Herat")
        PurrsiPreferences.addMemory(context, "Prefers Dari replies")
        PurrsiPreferences.addQuickNote(context, "Buy saffron")

        val exported = PurrsiPreferences.exportVaultJson(context)

        // Wipe local state, then restore from the portable vault.
        PurrsiPreferences.clearMemories(context)
        assertTrue(PurrsiPreferences.getMemories(context).isEmpty())

        assertTrue("Valid vault JSON must import", PurrsiPreferences.importVaultJson(context, exported))

        val memories = PurrsiPreferences.getMemories(context)
        assertEquals(listOf("User lives in Herat", "Prefers Dari replies"), memories)

        val notes: List<QuickNoteItem> = PurrsiPreferences.getQuickNotes(context)
        assertEquals(1, notes.size)
        assertEquals("Buy saffron", notes.first().text)
        assertFalse(notes.first().done)
    }

    @Test
    fun importVault_rejectsInvalidJsonWithoutMutatingState() {
        wipeVaultState()
        PurrsiPreferences.addMemory(context, "Keep me")

        assertFalse(
            "Truncated JSON must be rejected",
            PurrsiPreferences.importVaultJson(context, "{\"vaultFormat\":\"purrsi-mob")
        )
        assertFalse(
            "Foreign JSON must be rejected",
            PurrsiPreferences.importVaultJson(context, "{\"hello\":\"world\"}")
        )
        assertFalse(
            "Empty payload must be rejected",
            PurrsiPreferences.importVaultJson(context, "")
        )

        // Rejected imports must leave the vault untouched.
        assertEquals(listOf("Keep me"), PurrsiPreferences.getMemories(context))
    }

    @Test
    fun importVault_clampsCompanionEnergyIntoValidRange() {
        val root = JSONObject().apply {
            put("vaultFormat", "purrsi-vault")
            put("schemaVersion", 12)
            put("companionEnergy", 9999)
        }
        assertTrue(PurrsiPreferences.importVaultJson(context, root.toString()))
        assertEquals(
            "Energy above 100 must clamp to 100",
            100,
            PurrsiPreferences.getCompanionEnergy(context)
        )

        val low = JSONObject().apply {
            put("vaultFormat", "purrsi-vault")
            put("schemaVersion", 12)
            put("companionEnergy", -50)
        }
        assertTrue(PurrsiPreferences.importVaultJson(context, low.toString()))
        assertEquals(
            "Energy below 15 must clamp to 15",
            15,
            PurrsiPreferences.getCompanionEnergy(context)
        )
    }
}
