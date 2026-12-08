package com.purrsi.feature.vision

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.purrsi.R
import com.purrsi.diag.DexDiagLog

/**
 * v14.0 — takes exactly ONE frame of the screen and stops (the projection never keeps running).
 * The frame goes to [DexScreenSee.onCaptured]; nothing is written to storage.
 */
class DexScreenSeeService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "purr_screen_see"
        private const val NOTIF_ID = 47016
    }

    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var delivered = false
    private var pending: Bitmap? = null
    private var deliveryScheduled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val fa = DexScreenSee.isFa(this)
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_qs_purrsi)
            .setContentTitle(if (fa) "پرسی به صفحه نگاه می‌کند…" else "Purrsi is looking at your screen…")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        val ok = runCatching { ServiceCompat.startForeground(this, NOTIF_ID, notif, type) }
            .onFailure { DexDiagLog.record("SEE", "startForeground failed: ${it.message?.take(100)}") }.isSuccess
        if (!ok) return finishWith("START")

        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) } ?: return finishWith("CAPTURE")
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        val mpm = getSystemService(MediaProjectionManager::class.java) ?: return finishWith("UNSUPPORTED")
        val mp = runCatching { mpm.getMediaProjection(code, data) }.getOrNull() ?: return finishWith("CAPTURE")
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (!delivered) main.post { finishWith("CAPTURE") }
            }
        }, main)
        DexScreenSee.markCapturing()
        // let the consent dialog (and Purrsi, who hides while capturing) disappear first
        main.postDelayed({ startCapture(mp) }, 550L)
        main.postDelayed({ if (!delivered) finishWith("CAPTURE") }, 6_000L)
        return START_NOT_STICKY
    }

    private fun startCapture(mp: MediaProjection) {
        if (delivered) return
        runCatching {
            val dm = resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            reader = r
            // A mirrored display only produces frames when the screen changes, so a static screen may give just
            // ONE frame: keep the newest frame and deliver it 450 ms after the first (later frames replace it,
            // so a dialog still fading out in the 1st frame is superseded if the screen is still moving).
            r.setOnImageAvailableListener({ ir ->
                val img = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (delivered) return@setOnImageAvailableListener
                    val plane = img.planes[0]
                    val pixelStride = plane.pixelStride
                    val rowPadding = plane.rowStride - pixelStride * w
                    val padded = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
                    padded.copyPixelsFromBuffer(plane.buffer)
                    val bmp = if (padded.width != w) Bitmap.createBitmap(padded, 0, 0, w, h).also { padded.recycle() } else padded
                    pending?.recycle()
                    pending = bmp
                    if (!deliveryScheduled) {
                        deliveryScheduled = true
                        main.postDelayed({ deliverPending(w, h) }, 450L)
                    }
                } catch (t: Throwable) {
                    DexDiagLog.record("SEE", "frame failed: ${t.javaClass.simpleName}")
                } finally {
                    img.close()
                }
            }, main)
            display = mp.createVirtualDisplay(
                "purrsi-see", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, main
            )
        }.onFailure {
            DexDiagLog.record("SEE", "capture failed: ${it.javaClass.simpleName}")
            finishWith("CAPTURE")
        }
    }

    private fun deliverPending(w: Int, h: Int) {
        if (delivered) return
        val bmp = pending ?: run { finishWith("CAPTURE"); return }
        pending = null
        delivered = true
        DexDiagLog.record("SEE", "frame ${w}x$h")
        DexScreenSee.onCaptured(applicationContext, bmp)
        cleanupAndStop()
    }

    private fun finishWith(code: String): Int {
        if (!delivered) {
            delivered = true
            DexScreenSee.fail(applicationContext, code)
        }
        cleanupAndStop()
        return START_NOT_STICKY
    }

    private fun cleanupAndStop() {
        runCatching { pending?.recycle() }
        pending = null
        runCatching { display?.release() }
        display = null
        runCatching { reader?.close() }
        reader = null
        runCatching { projection?.stop() }
        projection = null
        main.removeCallbacksAndMessages(null)
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { display?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val fa = DexScreenSee.isFa(this)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, if (fa) "صفحه‌ام را ببین" else "Look at my screen", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
}
