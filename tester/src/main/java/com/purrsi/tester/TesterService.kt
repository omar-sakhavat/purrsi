package com.purrsi.tester

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Foreground loop: long-polls the owner's Cloudflare channel (or the private GitHub issue), forwards /dex commands to Purrsi, posts the results. */
class TesterService : Service() {

    @Volatile private var worker: Thread? = null
    @Volatile private var captureWorker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSession(this); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == ACTION_CAPTURE_DELAYED) {
            startFg("capturing target screen in 6 seconds — switch apps now")
            if (captureWorker?.isAlive != true) {
                captureWorker = Thread({ captureScreenAfterDelay() }, "purrsi-screen-capture").also { it.start() }
            }
            return START_NOT_STICKY
        }
        startFg("…")
        if (worker?.isAlive != true) worker = Thread({ loop() }, "purrsi-tester").also { it.start() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        worker?.interrupt()
        captureWorker?.interrupt()
        worker = null
        captureWorker = null
        super.onDestroy()
    }

    private fun captureScreenAfterDelay() {
        try {
            Thread.sleep(6_000L) // gives the owner time to switch away from Tester to the target screen
            val (message, bitmap) = PurrsiLink.screenshot(applicationContext)
            if (bitmap == null) {
                status(applicationContext, message)
                return
            }
            val file = java.io.File(filesDir, LAST_CAPTURE_FILE)
            val saved = runCatching { file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 84, it) } }
                .getOrDefault(false)
            bitmap.recycle()
            status(applicationContext, if (saved) "$message — saved in Tester; reopen to inspect" else "could not save screen capture")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            if (worker?.isAlive != true) stopSelf()
        }
    }

    private fun loop() {
        val c = applicationContext
        try {
            if (TesterStore.hasCf(c)) { cloudflareLoop(c); return }
            val token = TesterStore.token(c)
            if (token.isBlank()) { status(c, "save a GitHub token first"); return }
            val ch = GitHubChannel(token, TesterStore.repo(c))
            ch.checkRepo()?.let { status(c, it); return }
            val issue = ch.findOrCreateIssue(TesterStore.issue(c)).also { TesterStore.setIssue(c, it) }
            val since = System.currentTimeMillis() - 30 * 60_000L
            runCatching { ch.post(issue, "Tester online — Purrsi: " + PurrsiLink.ping(c)) }
            status(c, "on — issue #$issue (owner: ${ch.owner})")
            var idle = 0
            while (!Thread.currentThread().isInterrupted && System.currentTimeMillis() < TesterStore.runningUntil(c)) {
                var handled = false
                for (cm in ch.comments(issue, since)) {
                    if (cm.id <= TesterStore.lastHandled(c)) continue
                    TesterStore.setLastHandled(c, cm.id)
                    if (!GitHubChannel.isOwnerCommand(cm, ch.owner)) continue // strangers / bots / our own results
                    handled = true
                    val cmd = cm.body.trim().removePrefix("/dex").trim()
                    val head = "Result for `/dex ${cmd.take(80).replace("`", "'")}`\n\n"
                    if (GitHubChannel.isStaleActing(cmd, System.currentTimeMillis() - cm.createdAt)) {
                        runCatching { ch.post(issue, head + GitHubChannel.fence("skipped: waited too long — send it again")) }
                        continue
                    }
                    status(c, "running: ${cmd.take(40)}")
                    val out = PurrsiLink.run(c, cmd)
                    runCatching { ch.post(issue, head + GitHubChannel.fence(out)) }
                    if (cmd.lowercase().startsWith("stop")) { stopSession(c); return }
                    status(c, "on — issue #$issue")
                }
                idle = if (handled) 0 else idle + 1
                Thread.sleep(if (idle < 50) 6_000L else 15_000L)
            }
            status(c, "off (session ended)")
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            status(c, "error: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        } finally {
            TesterStore.setRunningUntil(c, 0L)
            stopSelf()
        }
    }

    /** Cloudflare channel: long-poll the owner's Worker, run each command on Purrsi, send the result back. */
    private fun cloudflareLoop(c: Context) {
        val ch = CloudflareChannel(TesterStore.cfBase(c), TesterStore.cfKey(c))
        runCatching { ch.reply(0, "Tester online — Purrsi: " + PurrsiLink.ping(c)) }
        status(c, "on — Cloudflare channel")
        var fails = 0
        while (!Thread.currentThread().isInterrupted && System.currentTimeMillis() < TesterStore.runningUntil(c)) {
            val poll = try {
                ch.poll(TesterStore.cfLast(c), 20).also { fails = 0 }
            } catch (e: SecurityException) {
                status(c, "refused by the channel — pair again"); return
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                fails++
                status(c, "network: ${e.javaClass.simpleName} — retrying")
                Thread.sleep(minOf(30_000L, 2_000L * fails))
                continue
            }
            for (cm in poll.cmds) {
                if (cm.id <= TesterStore.cfLast(c)) continue
                TesterStore.setCfLast(c, cm.id)
                val cmd = cm.cmd.trim().removePrefix("/dex").trim()
                if (cmd.isEmpty()) continue
                val age = poll.now - cm.ts // both clocks are the Worker's
                if (age > 30 * 60_000L || GitHubChannel.isStaleActing(cmd, age)) {
                    runCatching { ch.reply(cm.id, "skipped: waited too long — send it again") }
                    continue
                }
                status(c, "running: ${cmd.take(40)}")
                val out = PurrsiLink.run(c, cmd)
                runCatching { ch.reply(cm.id, out) }
                if (cmd.lowercase().startsWith("stop")) { stopSession(c); return }
                status(c, "on — Cloudflare channel")
            }
        }
        status(c, "off (session ended)")
    }

    private fun startFg(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Purrsi Tester", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, TesterService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Purrsi Tester is on")
            .setContentText(text)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTIF, n)
    }

    companion object {
        private const val CH = "tester"
        private const val NOTIF = 9101
        const val ACTION_STOP = "app.purrsi.tester.STOP"
        const val ACTION_CAPTURE_DELAYED = "app.purrsi.tester.CAPTURE_DELAYED"
        const val LAST_CAPTURE_FILE = "purrsi-screen-capture.jpg"
        @Volatile var lastStatus: String = "off"
            private set

        fun status(c: Context, s: String) {
            lastStatus = s
            c.getSharedPreferences("tester", Context.MODE_PRIVATE).edit().putString("status", s).apply()
        }

        fun start(c: Context) {
            TesterStore.setRunningUntil(c, System.currentTimeMillis() + TesterStore.SESSION_MS)
            c.startForegroundService(Intent(c, TesterService::class.java))
        }

        fun stopSession(c: Context) {
            TesterStore.setRunningUntil(c, 0L)
            status(c, "off")
        }
    }
}
