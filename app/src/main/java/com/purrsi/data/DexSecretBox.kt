package com.purrsi.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * At-rest encryption for secrets (Gemini API key, alternate AI key, relay URL, GitHub token) using a
 * non-exportable AES-256-GCM key held in the Android Keystore (hardware-backed where available).
 *
 * Stored format: `purrenc1:` + Base64(IV[12] || ciphertext+tag) (`dexenc1:` before the rename).
 *
 * Design choices:
 * - No extra dependency (Tink / deprecated EncryptedSharedPreferences not needed for two strings).
 * - Fail closed: if the Keystore is unavailable, [seal] returns an empty value. Secrets are never
 *   silently persisted as plaintext.
 * - Legacy plaintext is accepted only by [open] so existing installs can migrate on first access.
 * - Decrypted values are memoised per ciphertext, because getApiKey() is called on hot paths.
 */
object DexSecretBox {

    private const val PREFIX = "purrenc1:"
    private const val LEGACY_PREFIX = "dexenc1:"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "purr_secret_box_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    private val lock = Any()

    /** Injectable only from same-module tests to exercise Keystore failures deterministically. */
    @Volatile
    internal var keyProviderForTests: (() -> SecretKey)? = null

    @Volatile
    private var memo: Pair<String, String>? = null

    @Volatile
    private var memo2: Pair<String, String>? = null

    fun isSealed(stored: String?): Boolean =
        stored != null && (stored.startsWith(PREFIX) || stored.startsWith(LEGACY_PREFIX))

    /**
     * Encrypts [plain]. Returns an empty string if encryption fails; callers must never fall back
     * to storing [plain] because that would silently downgrade secret-at-rest protection.
     */
    fun seal(plain: String): String {
        if (plain.isEmpty()) return plain
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            val sealed = PREFIX + Base64.encodeToString(out, Base64.NO_WRAP)
            remember(sealed, plain)
            sealed
        }.getOrDefault("")
    }

    /**
     * Decrypts a value produced by [seal]. Legacy plaintext (no prefix) is returned as-is.
     * Returns "" if a sealed value can no longer be decrypted (key lost) — the user re-enters it.
     */
    fun open(stored: String?): String {
        if (stored.isNullOrEmpty()) return ""
        // A pre-rename sealed value can't be decrypted (different Keystore alias) and must never be used as a key.
        if (stored.startsWith(LEGACY_PREFIX)) return ""
        if (!stored.startsWith(PREFIX)) return stored
        memo?.let { if (it.first == stored) return it.second }
        memo2?.let { if (it.first == stored) return it.second }
        return runCatching {
            val raw = Base64.decode(stored.substring(PREFIX.length), Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return ""
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(TAG_BITS, raw, 0, IV_LEN)
            )
            val plain = String(cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN), Charsets.UTF_8)
            remember(stored, plain)
            plain
        }.getOrDefault("")
    }

    /**
     * True when [text] must not be shown: it is a stored sealed value, or it looks like a bare
     * base64 ciphertext blob (long, single token, many `+`/`/`). Used by the island and the pet's
     * spoken line so a secret can never be rendered even if a caller forgets to decrypt.
     */
    fun looksLikeSecret(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        if (isSealed(text)) return true
        if (text.length < 24 || text.any { it == ' ' || it == '\n' }) return false
        val symbols = text.count { it == '/' || it == '+' || it == '=' }
        return symbols > 2 && text.none { it in 'ا'..'ی' }
    }

    private fun remember(sealed: String, plain: String) {
        // Keep a tiny cache for secrets repeatedly read on hot paths.
        memo2 = memo
        memo = sealed to plain
    }

    private fun getOrCreateKey(): SecretKey = synchronized(lock) {
        keyProviderForTests?.let { return it.invoke() }
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        gen.generateKey()
    }
}
