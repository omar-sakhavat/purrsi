package com.purrsi.feature.control

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.feature.today.DexVoiceClips
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** v14.2 — answers that arrive later (photo description, clipboard, agent): Purrsi's bubble + an expandable notification. */
object DexPhoneOut {
    private const val CHANNEL = "purr_phone_answers"
    const val NOTIF_ID = 47130

    fun isFa(c: Context) = PurrsiPreferences.getUiLanguage(c) == UiLanguage.FA

    fun show(c0: Context, title: String, text: String, id: Int = NOTIF_ID) {
        val c = c0.applicationContext
        runCatching { PurrsiPreferences.pushReminderOverlayAlert(c, text.replace('\n', ' ').take(158)) }
        runCatching {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, if (isFa(c)) "جواب‌های پرسی" else "Purrsi answers", NotificationManager.IMPORTANCE_DEFAULT)
                        .apply { setSound(null, null) }
                )
            }
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(c)
            nm.notify(
                id,
                b.setSmallIcon(R.drawable.ic_qs_purrsi)
                    .setContentTitle(title)
                    .setContentText(text.substringBefore('\n').take(120))
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setAutoCancel(true)
                    .build()
            )
        }
    }

    fun toast(c: Context, msg: String) {
        Handler(Looper.getMainLooper()).post { runCatching { Toast.makeText(c.applicationContext, msg.take(160), Toast.LENGTH_LONG).show() } }
    }
}

/**
 * v14.2 — «همیشه اول تأیید بگیرد»: one confirm notification («✅ …» / «لغو») for anything sent or written in another
 * app (messenger replies, calendar events, sensitive agent steps). The action lives in memory for 5 minutes only.
 */
object DexConfirm {
    private const val CHANNEL = "purr_confirm"
    const val ACTION = "app.purrsi.CONFIRM"
    const val EXTRA_TOKEN = "tok"
    const val EXTRA_OK = "ok"
    private const val TTL_MS = 5 * 60_000L

    private class Pending(val notifId: Int, val onOk: (Context) -> Unit, val onCancel: ((Context) -> Unit)?, val at: Long)
    private val pending = ConcurrentHashMap<String, Pending>()

    fun ask(
        c0: Context, notifId: Int, title: String, body: String, okLabel: String,
        onCancel: ((Context) -> Unit)? = null, onOk: (Context) -> Unit
    ): String {
        val c = c0.applicationContext
        val fa = DexPhoneOut.isFa(c)
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at > TTL_MS }
        val token = "${notifId}_$now"
        pending[token] = Pending(notifId, onOk, onCancel, now)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, if (fa) "تأیید کارهای پرسی" else "Confirm Purrsi's actions", NotificationManager.IMPORTANCE_HIGH))
        }
        fun pi(ok: Boolean) = PendingIntent.getBroadcast(
            c, (token.hashCode() and 0xFFFF) * 2 + if (ok) 1 else 0,
            Intent(c, DexConfirmReceiver::class.java).setAction(ACTION).putExtra(EXTRA_TOKEN, token).putExtra(EXTRA_OK, ok),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(c)
        runCatching {
            nm.notify(
                notifId,
                b.setSmallIcon(R.drawable.ic_qs_purrsi)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(Notification.BigTextStyle().bigText(body))
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setAutoCancel(true)
                    .setDeleteIntent(pi(false))
                    .apply { if (Build.VERSION.SDK_INT >= 26) setTimeoutAfter(TTL_MS) }
                    .addAction(Notification.Action.Builder(null, okLabel, pi(true)).build())
                    .addAction(Notification.Action.Builder(null, if (fa) "لغو" else "Cancel", pi(false)).build())
                    .build()
            )
        }
        return token
    }

    /** Called by the receiver (and tests). Returns false when the request expired. */
    fun resolve(c: Context, token: String, ok: Boolean): Boolean {
        val p = pending.remove(token) ?: return false
        runCatching { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(p.notifId) }
        if (System.currentTimeMillis() - p.at > TTL_MS) return false
        runCatching { if (ok) p.onOk(c.applicationContext) else p.onCancel?.invoke(c.applicationContext) }
            .onFailure { DexDiagLog.record("CONFIRM", "action failed: ${it.javaClass.simpleName}") }
        return true
    }

    fun pendingCount() = pending.size

    /** Cancels (as «لغو») every pending request shown with [notifId]. Returns how many. */
    fun cancelId(c: Context, notifId: Int): Int =
        pending.filterValues { it.notifId == notifId }.keys.count { resolve(c, it, false) }
}

class DexConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val tok = intent?.getStringExtra(DexConfirm.EXTRA_TOKEN) ?: return
        val ok = intent.getBooleanExtra(DexConfirm.EXTRA_OK, false)
        val alive = DexConfirm.resolve(context, tok, ok)
        DexDiagLog.record("CONFIRM", "ok=$ok alive=$alive")
        if (!alive && ok) DexPhoneOut.toast(context, if (DexPhoneOut.isFa(context)) "این درخواست منقضی شده؛ دوباره بگویید." else "That request expired — please ask again.")
    }
}

/**
 * v14.2 — Purrsi speaks a short sentence (driving mode, who is calling). Order: Purrsi's saved clip → (online) a fresh
 * Gemini TTS clip in Purrsi's voice → the phone's TTS (if it has the language) → a soft chime. Sentences play one by one
 * and duck the music.
 */
object DexSpeak {
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "purr-speak").apply { isDaemon = true } }

    /** [keep] = save the clip for next time (names of callers); otherwise it is deleted after playing (messages). */
    fun say(c0: Context, text: String, keep: Boolean = false) {
        val c = c0.applicationContext
        val clean = text.replace(Regex("\\s+"), " ").trim().take(260)
        if (clean.isBlank()) return
        pool.execute { runCatching { sayBlocking(c, clean, keep) }.onFailure { DexDiagLog.record("SPEAK", "failed ${it.javaClass.simpleName}") } }
    }

    private fun attrs() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun sayBlocking(c: Context, text: String, keep: Boolean) {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val focus = if (Build.VERSION.SDK_INT >= 26) AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs()).build() else null
        if (focus != null) runCatching { am.requestAudioFocus(focus) }
        try {
            val saved = runCatching { DexVoiceClips.fileFor(c, text) }.getOrNull()
            if (saved != null && saved.exists() && saved.length() > 1000 && play(saved)) return
            val online = runCatching { com.purrsi.net.DexConnectivity.isOnline(c) }.getOrDefault(false)
            if (online && DexVoiceClips.hasKey(c)) {
                val out = if (keep) saved ?: File(c.cacheDir, "speak_keep.wav") else File(c.cacheDir, "speak_${System.nanoTime()}.wav")
                val f = runCatching { DexVoiceClips.synthesizeTo(c, text, out) }.getOrNull()
                if (f != null) {
                    val ok = play(f)
                    if (!keep) f.delete()
                    if (ok) return
                }
            }
            if (phoneTts(c, text)) return
            runCatching { RingtoneManager.getRingtone(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
        } finally {
            if (focus != null && Build.VERSION.SDK_INT >= 26) runCatching { am.abandonAudioFocusRequest(focus) }
        }
    }

    private fun play(f: File): Boolean {
        val done = CountDownLatch(1)
        val mp = MediaPlayer()
        return runCatching {
            mp.setAudioAttributes(attrs())
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { done.countDown() }
            mp.setOnErrorListener { _, _, _ -> done.countDown(); true }
            mp.prepare()
            mp.start()
            done.await(40, TimeUnit.SECONDS)
            true
        }.getOrDefault(false).also { runCatching { mp.release() } }
    }

    private fun phoneTts(c: Context, text: String): Boolean {
        val fa = text.any { it in '\u0600'..'\u06FF' }
        val ready = CountDownLatch(1)
        var ok = false
        var tts: TextToSpeech? = null
        Handler(Looper.getMainLooper()).post { tts = TextToSpeech(c) { s -> ok = s == TextToSpeech.SUCCESS; ready.countDown() } }
        if (!ready.await(5, TimeUnit.SECONDS) || !ok) { runCatching { tts?.shutdown() }; return false }
        val t = tts ?: return false
        val res = t.setLanguage(if (fa) Locale.forLanguageTag("fa-IR") else Locale.US)
        if (res < TextToSpeech.LANG_AVAILABLE) { runCatching { t.shutdown() }; return false }
        val done = CountDownLatch(1)
        t.setAudioAttributes(attrs())
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { done.countDown() }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { done.countDown() }
        })
        val spoke = t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "purr_speak") == TextToSpeech.SUCCESS
        if (spoke) done.await(30, TimeUnit.SECONDS)
        runCatching { t.shutdown() }
        return spoke
    }
}
