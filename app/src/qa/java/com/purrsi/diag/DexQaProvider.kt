package com.purrsi.diag

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import com.purrsi.BuildConfig
import com.purrsi.feature.control.DexAccessibilityService
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
            METHOD_SCREENSHOT -> captureScreen(out)
            else -> out.apply { putString(KEY_OUT, "unknown method") }
        }
    }

    /** Returns a small JPEG only to the same-signature Tester while the timed QA switch is on. */
    private fun captureScreen(out: Bundle): Bundle {
        val c = context ?: return out.apply { putString(KEY_OUT, "Purrsi unavailable") }
        if (Build.VERSION.SDK_INT < 30) return out.apply { putString(KEY_OUT, "screen capture requires Android 11 or newer") }
        if (!DexQaAgent.isEnabled(c)) return out.apply { putString(KEY_OUT, "turn on QA agent in Purrsi settings first") }
        val service = DexAccessibilityService.get()
            ?: return out.apply { putString(KEY_OUT, "enable Purrsi accessibility service, then retry") }
        val latch = CountDownLatch(1)
        val shotLock = Any()
        var shot: Bitmap? = null
        var expired = false
        service.screenshot { bitmap ->
            synchronized(shotLock) {
                if (expired) bitmap?.recycle() else shot = bitmap
                latch.countDown()
            }
        }
        if (!latch.await(8, TimeUnit.SECONDS)) {
            synchronized(shotLock) { expired = true; shot?.recycle(); shot = null }
            return out.apply { putString(KEY_OUT, "screenshot timed out") }
        }
        val source = synchronized(shotLock) { shot }
            ?: return out.apply { putString(KEY_OUT, "screenshot failed; check accessibility permission") }
        try {
            // Bound both memory and Binder transaction size; the Tester renders this preview locally.
            val scale = minOf(1f, 720f / source.width, 1600f / source.height)
            var current = if (scale < 1f) Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1), (source.height * scale).toInt().coerceAtLeast(1), true) else source
            var bytes: ByteArray
            var quality = 72
            do {
                val stream = ByteArrayOutputStream()
                current.compress(Bitmap.CompressFormat.JPEG, quality, stream)
                bytes = stream.toByteArray()
                if (bytes.size <= MAX_SCREENSHOT_BYTES) break
                val smaller = Bitmap.createScaledBitmap(current, (current.width * 3 / 4).coerceAtLeast(1), (current.height * 3 / 4).coerceAtLeast(1), true)
                if (current !== source) current.recycle()
                current = smaller
                quality = (quality - 8).coerceAtLeast(40)
            } while (current.width > 200)
            if (current !== source) current.recycle()
            if (bytes.size > MAX_SCREENSHOT_BYTES) return out.apply { putString(KEY_OUT, "screenshot too large to transfer safely") }
            return out.apply { putByteArray(KEY_SCREENSHOT_JPEG, bytes); putString(KEY_OUT, "screenshot captured (${source.width}×${source.height})") }
        } finally { source.recycle() }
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
        const val METHOD_SCREENSHOT = "screenshot"
        const val KEY_SCREENSHOT_JPEG = "screenshot_jpeg"
        const val KEY_OUT = "out"
        private const val MAX_SCREENSHOT_BYTES = 700 * 1024
        const val KEY_VERSION = "version"
    }
}
