package com.purrsi.feature.control

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import com.purrsi.diag.DexDiagLog

/**
 * v14.1 — invisible trampoline: asks Android for runtime permissions once (calls, contacts, SMS, calendar,
 * location) and, when granted, runs the voice command that needed them.
 */
class DexPermissionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // the result comes back to the same instance
        val perms = intent.getStringArrayExtra(EXTRA_PERMS)?.filter { it.isNotBlank() }.orEmpty()
        if (perms.isEmpty()) { finish(); return }
        DexPhoneControl.markAsked(this, perms)
        requestPermissions(perms.toTypedArray(), REQ)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        DexDiagLog.record("PHONE", "perms ${permissions.size} granted=$granted")
        val cmd = intent.getStringExtra(EXTRA_CMD).orEmpty()
        if (granted && cmd.isNotBlank()) {
            val msg = DexPhoneControl.execute(applicationContext, cmd, intent.getStringExtra(EXTRA_PAYLOAD).orEmpty())
            runCatching { Toast.makeText(applicationContext, msg.take(160), Toast.LENGTH_LONG).show() }
        }
        finish()
    }

    companion object {
        private const val REQ = 4711
        private const val EXTRA_PERMS = "perms"
        private const val EXTRA_CMD = "cmd"
        private const val EXTRA_PAYLOAD = "payload"

        fun launch(c: Context, perms: List<String>, cmd: String = "", payload: String = "") {
            runCatching {
                c.startActivity(
                    Intent(c, DexPermissionActivity::class.java)
                        .putExtra(EXTRA_PERMS, perms.toTypedArray())
                        .putExtra(EXTRA_CMD, cmd)
                        .putExtra(EXTRA_PAYLOAD, payload)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            }
        }
    }
}
