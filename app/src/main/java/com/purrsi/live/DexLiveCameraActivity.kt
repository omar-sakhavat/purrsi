package com.purrsi.live

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.purrsi.NotchOverlayService
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * v14.3.5 (Gemini Live camera mode) — a full-screen camera view during the voice chat. About once a second the
 * picture is turned into a small JPEG for [DexLiveVision]; the voice chat attaches it to each turn, so the user can
 * ask «این چیه؟», «این برچسب چی نوشته؟», "what am I holding?". Plain Camera2 + TextureView (no extra library).
 * Nothing is recorded or saved; closing the screen turns the camera off at once.
 */
class DexLiveCameraActivity : Activity() {

    private lateinit var tv: TextureView
    private lateinit var status: TextView
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var bgThread: HandlerThread? = null
    private var bg: Handler? = null
    private val ui = Handler(Looper.getMainLooper())
    private val encoder = Executors.newSingleThreadExecutor()
    private var back = true
    private var previewSize = Size(1280, 720)
    private var voiceSeen = false
    /** v14.3.6: one open at a time, and a busy camera (another app just let go of it) is retried automatically. */
    private var opening = false
    private var retries = 0
    @Volatile private var resumed = false
    private var idleTicks = 0
    private val fa get() = PurrsiPreferences.getUiLanguage(this) == UiLanguage.FA

    private val grab = object : Runnable {
        override fun run() {
            grabFrame()
            watchVoice()
            ui.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        DexDiagLog.record("LIVECAM", "open")
        tv = TextureView(this)
        status = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
            text = if (fa) "📷 دوربین زنده — دارم آماده می‌شوم…" else "📷 Live camera — getting ready…"
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(20))
            background = GradientDrawable().apply { setColor(0xCC12121A.toInt()); cornerRadius = dp(22).toFloat() }
        }
        bar.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(pill(if (fa) "🔄 چرخش دوربین" else "🔄 Flip", 0xFF2A2A3A.toInt()) { back = !back; reopen() })
        row.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        row.addView(pill(if (fa) "بستن دوربین" else "Close camera", 0xFF7C3AED.toInt()) { finish() })
        bar.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        root.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(14), 0, dp(14), dp(18))
        })
        setContentView(root)
        ensureVoice()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun pill(label: String, color: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 14f
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(14).toFloat() }
        setOnClickListener { onClick() }
    }

    /** The camera is for the voice chat: start one if none is running (same path as the assistant key). */
    private fun ensureVoice() {
        if (GeminiLiveClient.anyVoiceSessionActive() || !Settings.canDrawOverlays(this)) return
        runCatching {
            val i = Intent(this, NotchOverlayService::class.java).setAction(NotchOverlayService.ACTION_LIVE_VOICE)
            if (NotchOverlayService.isRunning) startService(i)
            else {
                PurrsiPreferences.setServiceEnabled(this, true)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            }
        }.onFailure { DexDiagLog.record("LIVECAM", "voice start failed: ${it.javaClass.simpleName}") }
    }

    /** The voice chat ended (or never started within ~20 s) → close the camera too. */
    private fun watchVoice() {
        if (GeminiLiveClient.anyVoiceSessionActive()) { voiceSeen = true; idleTicks = 0; return }
        idleTicks++
        if ((voiceSeen && idleTicks >= 4) || (!voiceSeen && idleTicks >= 20)) {
            DexDiagLog.record("LIVECAM", "voice ended → close")
            finish()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAMERA) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startWhenReady()
        else {
            status.text = if (fa) "اجازهٔ دوربین داده نشد." else "Camera permission was not granted."
            ui.postDelayed({ finish() }, 1_800L)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        bgThread = HandlerThread("purr-livecam").also { it.start(); bg = Handler(it.looper) }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startWhenReady()
        ui.postDelayed(grab, 900L)
    }

    override fun onPause() {
        resumed = false
        opening = false
        ui.removeCallbacks(grab)
        closeCamera()
        DexLiveVision.setActive(false)
        bgThread?.quitSafely(); bgThread = null; bg = null
        super.onPause()
    }

    override fun onDestroy() {
        DexLiveVision.setActive(false)
        encoder.shutdown()
        DexDiagLog.record("LIVECAM", "closed")
        super.onDestroy()
    }

    private fun startWhenReady() {
        if (tv.isAvailable) openCamera()
        else tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = openCamera()
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    private fun reopen() {
        retries = 0
        opening = false
        closeCamera()
        DexLiveVision.setActive(false)
        startWhenReady()
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        if (device != null || opening || isFinishing) return
        val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return fail("no camera service")
        val want = if (back) CameraCharacteristics.LENS_FACING_BACK else CameraCharacteristics.LENS_FACING_FRONT
        val id = runCatching {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want }
                ?: cm.cameraIdList.firstOrNull()
        }.getOrNull() ?: return fail("no camera")
        val sizes = runCatching {
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(SurfaceTexture::class.java)?.toList()
        }.getOrNull().orEmpty()
        previewSize = pickSize(sizes.map { it.width to it.height })?.let { Size(it.first, it.second) } ?: Size(1280, 720)
        fitTexture()
        opening = true
        try {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(cd: CameraDevice) {
                    ui.post { opening = false; retries = 0 }
                    if (isFinishing || !resumed) { cd.close(); return }
                    device = cd; startPreview(cd)
                }
                override fun onDisconnected(cd: CameraDevice) {
                    cd.close(); if (device === cd) device = null
                    ui.post { opening = false; retryOrFail("disconnected") }
                }
                override fun onError(cd: CameraDevice, error: Int) {
                    cd.close(); if (device === cd) device = null
                    ui.post { opening = false; retryOrFail("error $error") }
                }
            }, bg)
        } catch (e: Exception) {
            opening = false
            retryOrFail(e.javaClass.simpleName)
        }
    }

    /** Seen on the phone: «CameraAccessException», then «error 2» — the camera app opened a moment ago still held it. */
    private fun retryOrFail(why: String) {
        if (isFinishing) return
        if (retries < MAX_RETRIES) {
            retries++
            DexDiagLog.record("LIVECAM", "busy ($why) → retry $retries")
            status.text = if (fa) "📷 دوربین مشغول است؛ دوباره امتحان می‌کنم…" else "📷 The camera is busy — trying again…"
            closeCamera()
            ui.postDelayed({ if (!isFinishing && resumed && device == null) startWhenReady() }, retryDelayMs(retries))
        } else fail(why)
    }

    /** Fill the width, keep the camera's aspect (portrait: the long side is the height). */
    private fun fitTexture() {
        ui.post {
            val w = tv.rootView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val h = (w.toLong() * maxOf(previewSize.width, previewSize.height) / minOf(previewSize.width, previewSize.height)).toInt()
            tv.layoutParams = (tv.layoutParams as FrameLayout.LayoutParams).apply { width = w; height = h; gravity = Gravity.CENTER }
        }
    }

    @Suppress("DEPRECATION")
    private fun startPreview(cd: CameraDevice) {
        try {
            val st = tv.surfaceTexture ?: return
            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            val surface = Surface(st)
            val req = cd.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
            cd.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (device !== cd) return
                    session = s
                    runCatching { s.setRepeatingRequest(req.build(), null, bg) }.onFailure { ui.post { retryOrFail("repeat") }; return }
                    ui.post {
                        status.setOnClickListener(null)
                        DexLiveVision.setActive(true)
                        DexDiagLog.record("LIVECAM", "preview ${previewSize.width}x${previewSize.height} back=$back")
                        status.text = if (fa) "📷 پرسی می‌بیند — بپرس: «این چیه؟»، «چی نوشته؟»"
                        else "📷 Purrsi can see — ask \"what is this?\", \"what does it say?\""
                    }
                }
                // v1.0.1: a session that can't be configured is usually the same "camera still held" moment → retry
                override fun onConfigureFailed(s: CameraCaptureSession) { ui.post { retryOrFail("configure") } }
            }, bg)
        } catch (e: Exception) {
            ui.post { retryOrFail(e.javaClass.simpleName) }
        }
    }

    private fun closeCamera() {
        runCatching { session?.close() }; session = null
        runCatching { device?.close() }; device = null
    }

    private fun fail(why: String) {
        opening = false
        DexDiagLog.record("LIVECAM", "fail $why")
        // v1.0.1: the message said "try again" but nothing could be tapped — the status line itself is the retry button
        status.text = if (fa) "دوربین باز نشد — برای تلاش دوباره اینجا بزنید." else "Couldn't open the camera — tap here to try again."
        status.setOnClickListener {
            status.setOnClickListener(null)
            status.text = if (fa) "📷 دوباره دارم امتحان می‌کنم…" else "📷 Trying again…"
            DexDiagLog.record("LIVECAM", "manual retry")
            reopen()
        }
    }

    /** ~1 fps: what the screen shows → a ≤640 px JPEG for the next voice turn (off the main thread). */
    private fun grabFrame() {
        if (!DexLiveVision.active.value || !tv.isAvailable) return
        val vw = tv.width; val vh = tv.height
        if (vw <= 0 || vh <= 0) return
        val (w, h) = scaled(vw, vh, 640)
        val bmp: Bitmap = runCatching { tv.getBitmap(w, h) }.getOrNull() ?: return
        encoder.execute {
            runCatching {
                val bos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 62, bos)
                bmp.recycle()
                DexLiveVision.offer(Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))
            }
        }
    }

    companion object {
        private const val REQ_CAMERA = 4711

        fun open(c: Context) {
            c.startActivity(Intent(c, DexLiveCameraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }

        /** The largest 16:9 / 4:3 preview size up to 1280 px on the long side (pure, unit-tested). */
        const val MAX_RETRIES = 4

        /** 0.6 s, 1.2 s, 1.8 s, 2.4 s — enough for a camera app that is still closing. Pure. */
        fun retryDelayMs(attempt: Int): Long = 600L * attempt.coerceIn(1, MAX_RETRIES)

        fun pickSize(sizes: List<Pair<Int, Int>>): Pair<Int, Int>? {
            val ok = sizes.filter { (w, h) -> maxOf(w, h) <= 1280 && minOf(w, h) >= 240 }
            return ok.filter { (w, h) -> val r = maxOf(w, h).toFloat() / minOf(w, h); r in 1.7f..1.8f }.maxByOrNull { it.first * it.second }
                ?: ok.maxByOrNull { it.first * it.second }
        }

        /** Keeps the aspect, long side ≤ [maxSide] (pure). */
        fun scaled(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
            val long = maxOf(w, h)
            if (long <= maxSide) return w to h
            val f = maxSide.toFloat() / long
            return (w * f).toInt().coerceAtLeast(1) to (h * f).toInt().coerceAtLeast(1)
        }
    }
}
