package com.purrsi.diag

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import com.purrsi.BuildConfig

/**
 * v14.3.6 security — the only way in for the «Purrsi Tester» app.
 *
 * Four locks, all must pass:
 *  1. compiled-in switch: the manifest entry is enabled only in test builds (-PdexQa=true / emulator QA);
 *  2. the manifest permission is protectionLevel="signature" → only an app signed with OUR key can bind;
 *  3. the caller's signature is checked again here (defence in depth);
 *  4. the user's 3-hour «test mode» switch in Settings must be on.
 * Only the whitelisted /dex commands of [DexQaAgent] run; secrets are masked; nothing is sent by Purrsi itself.
 */
class DexQaProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val c = context ?: return Bundle()
        val out = Bundle()
        if (!BuildConfig.DEX_QA_ENABLED) return out.apply { putString(KEY_OUT, "not a test build") }
        val caller = callingPackage
        if (!callerTrusted(c, Binder.getCallingUid(), caller)) {
            DexDiagLog.record("QA", "tester call refused (signature)")
            return out.apply { putString(KEY_OUT, "refused") }
        }
        return when (method) {
            METHOD_PING -> out.apply {
                putString(KEY_OUT, if (DexQaAgent.isEnabled(c)) "on" else "off")
                putString(KEY_VERSION, DexDiagLog.getAppVersionLabel(c))
            }
            METHOD_DEX -> out.apply { putString(KEY_OUT, DexQaAgent.runForTester(c, arg.orEmpty().take(2_000))) }
            else -> out.apply { putString(KEY_OUT, "unknown method") }
        }
    }

    private fun callerTrusted(c: android.content.Context, uid: Int, pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        val pm = c.packageManager
        val pkgs = pm.getPackagesForUid(uid)?.toList().orEmpty()
        if (pkg !in pkgs) return false
        return pm.checkSignatures(pkg, c.packageName) == PackageManager.SIGNATURE_MATCH
    }

    // no data table — call() only
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        const val METHOD_PING = "ping"
        const val METHOD_DEX = "dex"
        const val KEY_OUT = "out"
        const val KEY_VERSION = "version"
    }
}
