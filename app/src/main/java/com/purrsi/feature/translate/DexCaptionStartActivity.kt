package com.purrsi.feature.translate

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * v13.13 — invisible trampoline for live captions: mic permission → (phone audio: Android's "start recording?"
 * consent) → starts [DexCaptionService] while this activity is visible → finishes.
 */
class DexCaptionStartActivity : ComponentActivity() {

    private var source = CaptionSource.MIC
    private val fa get() = DexTranslate.isFa(this)

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) proceed() else {
            DexCaptions.fail(if (fa) "برای زیرنویس زنده اجازهٔ میکروفون لازم است." else "Live captions need the microphone permission.")
            finish()
        }
    }

    private val projectionConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == RESULT_OK && data != null) startService(res.resultCode, data)
        else DexCaptions.fail(if (fa) "اجازهٔ شنیدن صدای گوشی داده نشد." else "Phone-audio permission was not granted.")
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = runCatching { CaptionSource.valueOf(intent?.getStringExtra(DexCaptionService.EXTRA_SOURCE) ?: "MIC") }
            .getOrDefault(CaptionSource.MIC)
        if (savedInstanceState != null) return // results are re-delivered to the registered launchers
        if (DexTranslate.geminiKey(this).isBlank()) {
            DexCaptions.fail(DexTranslate.friendlyError(this, "NO_KEY"))
            finish()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            proceed()
        }
    }

    private fun proceed() {
        if (source == CaptionSource.MEDIA) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                DexCaptions.fail(if (fa) "زیرنویس صدای ویدیو به اندروید ۱۰ یا بالاتر نیاز دارد." else "Video captions need Android 10 or newer.")
                finish()
                return
            }
            val mpm = getSystemService(MediaProjectionManager::class.java)
            if (mpm == null) {
                finish()
                return
            }
            val consent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                mpm.createScreenCaptureIntent()
            }
            runCatching { projectionConsent.launch(consent) }.onFailure {
                DexCaptions.fail(if (fa) "این گوشی اجازهٔ شنیدن صدای ویدیو را نمی‌دهد." else "This phone does not allow capturing phone audio.")
                finish()
            }
        } else {
            startService(0, null)
            finish()
        }
    }

    private fun startService(code: Int, data: Intent?) {
        val i = Intent(this, DexCaptionService::class.java)
            .putExtra(DexCaptionService.EXTRA_SOURCE, source.name)
            .putExtra(DexCaptionService.EXTRA_CODE, code)
        if (data != null) i.putExtra(DexCaptionService.EXTRA_DATA, data)
        runCatching { ContextCompat.startForegroundService(this, i) }.onFailure {
            DexCaptions.fail(if (fa) "زیرنویس شروع نشد." else "Couldn't start captions.")
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
