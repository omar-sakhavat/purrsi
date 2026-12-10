package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.DexSecretBox
import com.purrsi.data.PurrsiPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/** Backups and sealed secrets from before the Dexter → Purrsi rename. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class PurrsiLegacyBackupTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun installDeterministicSecretKey() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
    }

    @After
    fun clearSecretKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    @Test
    fun oldDexterVaultFormatStillImports() {
        val old = JSONObject().apply {
            put("vaultFormat", "dexter-mobile-vault")
            put("schemaVersion", 12)
            put("focusSessions", 7)
        }
        assertTrue(PurrsiPreferences.importVaultJson(context, old.toString()))
        val back = JSONObject(PurrsiPreferences.exportVaultJson(context))
        assertEquals("purrsi-vault", back.getString("vaultFormat"))
        assertEquals(7, back.getInt("focusSessions"))
    }

    @Test
    fun arraysStoredAsStringsAreAccepted() {
        val notes = JSONArray().put(JSONObject().put("text", "legacy-note-1"))
        val old = JSONObject().apply {
            put("vaultFormat", "dexter-mobile-vault")
            put("quickNotes", notes.toString())
        }
        assertTrue(PurrsiPreferences.importVaultJson(context, old.toString()))
        val back = JSONObject(PurrsiPreferences.exportVaultJson(context))
        assertTrue(back.getJSONArray("quickNotes").toString().contains("legacy-note-1"))
    }

    @Test
    fun unknownFormatWithoutDataIsRejected() {
        val junk = JSONObject().put("vaultFormat", "something-else").put("focusSessions", 3)
        assertEquals(false, PurrsiPreferences.importVaultJson(context, junk.toString()))
    }

    @Test
    fun legacySealedSecretIsNeverUsedAsPlaintext() {
        val legacy = "dexenc1:QUJDREVGR0hJSktMTU5PUFFSU1RVVldY"
        assertTrue(DexSecretBox.isSealed(legacy))
        assertEquals("", DexSecretBox.open(legacy))
    }
}
