package com.purrsi.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.security.SecureRandom

/**
 * v14.3.6 security: other apps can start Purrsi's exported screens with any extras.
 *  - «prefill_prompt» used to be SENT straight to the chat (and could trigger tools). Now it is only auto-sent when the
 *    intent carries this install's secret token (our own widget / share sheet put it in); anything else just lands
 *    in the text box and the user decides.
 *  - A shared image must not point at Purrsi's own private files (confused-deputy) or a raw file:// path.
 */
object DexLaunchGuard {
    const val EXTRA_TOKEN = "purr_launch_token"
    private const val PREFS = "purr_launch_guard"
    private const val KEY = "token"

    @Synchronized
    fun token(c: Context): String {
        val p = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString(KEY, null)?.takeIf { it.length >= 32 }?.let { return it }
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val t = bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString(KEY, t).apply()
        return t
    }

    /** Marks an intent we build ourselves as trusted. */
    fun sign(c: Context, i: Intent): Intent = i.putExtra(EXTRA_TOKEN, token(c))

    fun isTrusted(c: Context, i: Intent?, qaBuild: Boolean = com.purrsi.BuildConfig.DEX_QA_TRUST_EXTERNAL): Boolean {
        if (i == null) return false
        if (qaBuild) return true // emulator QA builds only (never the shipped APK)
        val got = runCatching { i.getStringExtra(EXTRA_TOKEN) }.getOrNull() ?: return false
        return constantTimeEquals(got, token(c))
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var r = 0
        for (k in a.indices) r = r or (a[k].code xor b[k].code)
        return r == 0
    }

    /** A shared image URI we may read: content:// from another app only. */
    fun isSafeSharedUri(uri: Uri?, ownPackage: String): Boolean {
        if (uri == null) return false
        if (!uri.scheme.equals("content", ignoreCase = true)) return false
        val auth = uri.authority.orEmpty()
        if (auth.isBlank()) return false
        if (auth.startsWith(ownPackage) || auth.startsWith("app.purrsi") || auth.startsWith("com.purrsi")) return false
        return true
    }
}
