package com.purrsi.tester

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings of the Tester. The GitHub token and the Cloudflare device key are sealed with an AndroidKeyStore AES-GCM key (never stored in plain text). */
object TesterStore {
    private const val PREF = "tester"
    private const val ALIAS = "purrsi_tester_token_key"
    const val SESSION_MS = 3L * 60 * 60 * 1000

    private fun p(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun repo(c: Context): String = p(c).getString("repo", "").orEmpty()
    fun setRepo(c: Context, v: String) = p(c).edit().putString("repo", v.trim().trim('/')).apply()

    fun hasToken(c: Context) = p(c).getString("token", "").orEmpty().isNotBlank()
    fun token(c: Context): String = runCatching { open(p(c).getString("token", "").orEmpty()) }.getOrDefault("")
    fun setToken(c: Context, v: String) = p(c).edit().putString("token", if (v.isBlank()) "" else seal(v.trim())).apply()

    // Cloudflare channel (preferred): Worker base URL + device key (sealed like the token) + last command id
    fun cfBase(c: Context): String = p(c).getString("cf_base", "").orEmpty()
    fun hasCf(c: Context) = cfBase(c).isNotBlank() && p(c).getString("cf_key", "").orEmpty().isNotBlank()
    fun cfKey(c: Context): String = runCatching { open(p(c).getString("cf_key", "").orEmpty()) }.getOrDefault("")
    fun setCf(c: Context, base: String, key: String) =
        p(c).edit().putString("cf_base", base).putString("cf_key", if (key.isBlank()) "" else seal(key)).putLong("cf_last", 0L).apply()
    fun clearCf(c: Context) = p(c).edit().remove("cf_base").remove("cf_key").remove("cf_last").apply()
    fun cfLast(c: Context) = p(c).getLong("cf_last", 0L)
    fun setCfLast(c: Context, id: Long) = p(c).edit().putLong("cf_last", id).commit()

    fun lastHandled(c: Context) = p(c).getLong("last_id", 0L)
    fun setLastHandled(c: Context, id: Long) = p(c).edit().putLong("last_id", id).commit()
    fun issue(c: Context) = p(c).getInt("issue", 0)
    fun setIssue(c: Context, n: Int) = p(c).edit().putInt("issue", n).apply()

    fun runningUntil(c: Context) = p(c).getLong("until", 0L)
    fun setRunningUntil(c: Context, v: Long) = p(c).edit().putLong("until", v).apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return g.generateKey()
    }

    private fun seal(plain: String): String {
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.ENCRYPT_MODE, key())
        val iv = ci.iv
        val ct = ci.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun open(sealed: String): String {
        if (sealed.isBlank()) return ""
        val (ivB, ctB) = sealed.split(':', limit = 2)
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivB, Base64.NO_WRAP)))
        return String(ci.doFinal(Base64.decode(ctB, Base64.NO_WRAP)), Charsets.UTF_8)
    }
}
