package com.purrsi.feature.vision

import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * v14.0 — invisible trampoline for «صفحه‌ام را ببین»: Android's "start recording / casting?" consent →
 * starts [DexScreenSeeService] (one frame only) while this activity is still visible → finishes.
 */
class DexScreenSeeActivity : ComponentActivity() {

    companion object {
        const val EXTRA_QUESTION = "question"
    }

    private var question = ""

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == RESULT_OK && data != null) {
            val i = Intent(this, DexScreenSeeService::class.java)
                .putExtra(DexScreenSeeService.EXTRA_CODE, res.resultCode)
                .putExtra(DexScreenSeeService.EXTRA_DATA, data)
                .putExtra(EXTRA_QUESTION, question)
            runCatching { ContextCompat.startForegroundService(this, i) }.onFailure { DexScreenSee.fail(this, "START") }
        } else {
            DexScreenSee.fail(this, "DENIED")
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        question = intent?.getStringExtra(EXTRA_QUESTION).orEmpty()
        if (savedInstanceState != null) return
        val mpm = getSystemService(MediaProjectionManager::class.java)
        if (mpm == null) {
            DexScreenSee.fail(this, "UNSUPPORTED")
            finish()
            return
        }
        val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        runCatching { consent.launch(req) }.onFailure {
            DexScreenSee.fail(this, "UNSUPPORTED")
            finish()
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
