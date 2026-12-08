package com.purrsi.feature.translate

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.purrsi.MainActivity
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.GeminiLiveClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * v13.13 — live captions capture. Records 16 kHz mono from the microphone (people talking nearby) or from the
 * phone's own playback (videos — needs Android 10+ and the one-time "start recording?" consent), cuts it into
 * 3.5–7 s chunks at pauses, skips silent chunks and sends each one to Gemini (free tier) for transcript +
 * translation. At most 2 chunks wait; older ones are dropped so the captions never fall behind.
 */
class DexCaptionService : Service() {

    companion object {
        const val EXTRA_SOURCE = "source"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.purrsi.captions.STOP"
        private const val CHANNEL_ID = "purr_live_captions"
        private const val NOTIF_ID = 4713

        @Volatile
        var instance: DexCaptionService? = null
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private var loopJob: Job? = null
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    @Volatile private var stopping = false
    private val fa get() = DexTranslate.isFa(this)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        val source = runCatching { CaptionSource.valueOf(intent?.getStringExtra(EXTRA_SOURCE) ?: "MIC") }
            .getOrDefault(CaptionSource.MIC)

        // restart cleanly (e.g. mic → phone audio)
        loopJob?.cancel()
        releaseAudio()
        stopping = false
        instance = this

        createChannel()
        val type = when {
            source == CaptionSource.MEDIA && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            source == CaptionSource.MIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            else -> 0
        }
        val fgOk = runCatching { ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(source), type) }
            .onFailure { DexDiagLog.record("CAPTIONS", "startForeground failed: ${it.message?.take(120)}") }
            .isSuccess
        if (!fgOk) {
            DexCaptions.fail(if (fa) "اندروید اجازهٔ شروع زیرنویس را نداد؛ برنامه را باز کنید و دوباره امتحان کنید." else "Android blocked captions — open the app and retry.")
            shutdown(keepError = true)
            return START_NOT_STICKY
        }

        val rec = runCatching {
            if (source == CaptionSource.MEDIA) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) openPlaybackCapture(intent) else null
            } else openMic()
        }.onFailure { DexDiagLog.record("CAPTIONS", "audio open failed: ${it.message?.take(120)}") }.getOrNull()

        if (rec == null) {
            DexCaptions.fail(
                if (source == CaptionSource.MEDIA) {
                    if (fa) "صدای گوشی در دسترس نیست." else "Phone audio is not available."
                } else {
                    if (fa) "میکروفون در دسترس نیست (شاید برنامهٔ دیگری از آن استفاده می‌کند)." else "Microphone unavailable (another app may be using it)."
                }
            )
            shutdown(keepError = true)
            return START_NOT_STICKY
        }
        record = rec
        com.purrsi.live.GeminiRegionCloakEngine.prewarm(this)
        DexCaptions.markStarted(source)
        DexDiagLog.record("CAPTIONS", "started source=$source")
        loopJob = scope.launch { runLoop(rec) }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun openMic(): AudioRecord? {
        // the voice assistant and captions cannot share the microphone
        main.post { GeminiLiveClient.pauseAnyActiveVoiceSession(reason = "live captions (mic)") }
        val minBuf = AudioRecord.getMinBufferSize(DexTranslate.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(DexTranslate.FRAME_BYTES)
        val r = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            DexTranslate.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4
        )
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return null
        }
        return r
    }

    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun openPlaybackCapture(intent: Intent?): AudioRecord? {
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) } ?: return null
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        val mpm = getSystemService(MediaProjectionManager::class.java) ?: return null
        val mp = mpm.getMediaProjection(code, data) ?: return null
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (!stopping) main.post { shutdown() }
            }
        }, main)
        projection = mp
        val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid()) // never caption Purrsi's own voice
            .build()
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(DexTranslate.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(DexTranslate.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(DexTranslate.FRAME_BYTES)
        val r = AudioRecord.Builder()
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(minBuf * 4)
            .setAudioPlaybackCaptureConfig(cfg)
            .build()
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return null
        }
        return r
    }

    private suspend fun runLoop(rec: AudioRecord) = coroutineScope {
        val chunks = Channel<ByteArray>(capacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val ctx = this@DexCaptionService
        val uploader = launch {
            var failures = 0
            for (pcm in chunks) {
                DexCaptions.setBusy(true)
                // v13.13: AAC upload (~8x smaller) — captions keep up on slow mobile data
                val up = com.purrsi.live.DexAudioCodec.forUpload(pcm) { DexTranslate.buildWav(pcm) }
                val target = DexCaptions.target(ctx)
                val online = com.purrsi.net.DexConnectivity.isOnline(ctx)
                val first = if (online) DexTranslate.transcribeChunk(ctx, up.bytes, target, DexCaptions.contextLine(), up.mimeType)
                else Result.failure(IllegalStateException("OFFLINE"))
                // v13.14: Gemini can't (offline / quota / region) → free Cloudflare Whisper or the offline Vosk pack
                val res = if (first.isFailure && first.exceptionOrNull()?.message != "INVALID_KEY") {
                    DexTranslate.backupCaption(ctx, pcm, up.bytes, target, DexCaptions.contextLine())
                        .let { b -> if (b.isSuccess) b else first }
                } else first
                DexCaptions.setBusy(false)
                res.onSuccess { line ->
                    failures = 0
                    if (line != null) DexCaptions.add(line)
                }
                res.onFailure { e ->
                    failures++
                    val reason = e.message.orEmpty()
                    DexDiagLog.record("CAPTIONS", "chunk failed ($failures): $reason")
                    val fatal = reason == "NO_KEY" || reason == "INVALID_KEY" || reason == "QUOTA_DAY"
                    if (fatal || failures >= 4) {
                        DexCaptions.fail(DexTranslate.friendlyError(ctx, reason))
                        main.post { shutdown(keepError = true) }
                        return@launch
                    }
                    if (reason.startsWith("QUOTA_MIN")) delay(4_000L)
                }
            }
        }

        if (runCatching { rec.startRecording() }.isFailure || rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            DexCaptions.fail(if (fa) "ضبط صدا شروع نشد." else "Recording did not start.")
            main.post { shutdown(keepError = true) }
            chunks.close()
            return@coroutineScope
        }

        val frame = ByteArray(DexTranslate.FRAME_BYTES)
        val buf = ByteArrayOutputStream()
        val levels = ArrayList<Float>(DexTranslate.MAX_CHUNK_FRAMES + 2)
        var floor = 0f
        while (isActive && !stopping) {
            var got = 0
            while (got < frame.size && !stopping) {
                val n = rec.read(frame, got, frame.size - got)
                if (n <= 0) break
                got += n
            }
            if (got <= 0) {
                delay(30)
                continue
            }
            val level = DexTranslate.rms(frame, got)
            floor = DexTranslate.updateNoiseFloor(floor, level)
            buf.write(frame, 0, got)
            levels.add(level)
            DexCaptions.setHearing(level > DexTranslate.speechThreshold(floor))
            if (DexTranslate.shouldCut(levels.size, level, floor)) {
                if (DexTranslate.hasSpeech(levels, floor)) chunks.trySend(buf.toByteArray())
                buf.reset()
                levels.clear()
            }
        }
        chunks.close()
        uploader.cancel()
    }

    /** Stops capture, the notification and the service. Safe to call more than once; must run on the main thread. */
    fun shutdown(keepError: Boolean = false) {
        if (stopping && instance == null) return
        stopping = true
        loopJob?.cancel()
        releaseAudio()
        DexCaptions.markStopped(keepError)
        instance = null
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
        DexDiagLog.record("CAPTIONS", "stopped")
    }

    private fun releaseAudio() {
        record?.let { r ->
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        record = null
        val mp = projection
        projection = null
        runCatching { mp?.stop() }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, if (fa) "زیرنویس زنده" else "Live captions", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    private fun buildNotification(source: CaptionSource): Notification {
        val open = PendingIntent.getActivity(
            this, 40, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 41, Intent(this, DexCaptionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val what = when (source) {
            CaptionSource.MIC -> if (fa) "از میکروفون" else "from the microphone"
            CaptionSource.MEDIA -> if (fa) "از صدای گوشی" else "from phone audio"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(if (fa) "زیرنویس زندهٔ پرسی" else "Purrsi live captions")
            .setContentText(if (fa) "در حال شنیدن $what" else "Listening $what")
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, if (fa) "توقف" else "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        if (!stopping || instance != null) {
            stopping = true
            loopJob?.cancel()
            releaseAudio()
            DexCaptions.markStopped(keepError = true)
            instance = null
        }
        scope.cancel()
        super.onDestroy()
    }
}
