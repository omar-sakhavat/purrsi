package com.purrsi.tester

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** One plain screen: Cloudflare pairing (or GitHub token + private repo), Ping Purrsi, Start / Stop, status. */
class TesterActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 14f }.also { col.addView(it) }

        label("Purrsi Tester — runs the owner's test commands on the Purrsi test build.\n" +
            "Works only with a Purrsi test build signed with the same key.")
        fun button(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }.also { col.addView(it) }

        label("\n① Cloudflare channel (fast) — paste the pairing line (host#CODE):")
        val pairing = EditText(this).apply {
            hint = if (TesterStore.hasCf(this@TesterActivity)) "paired ✓ (paste a new line to re-pair)" else "xxxx.workers.dev#ABCDE12345"
        }.also { col.addView(it) }
        button("Pair") {
            val parsed = CloudflareChannel.parsePairing(pairing.text.toString())
            if (parsed == null) { show("pairing line looks wrong — expected host#CODE (10 letters)"); return@button }
            show("pairing…")
            Thread {
                val r = runCatching { CloudflareChannel.pair(parsed.first, parsed.second) }
                ui.post {
                    r.onSuccess { k ->
                        TesterStore.setCf(this, parsed.first, k)
                        pairing.setText(""); pairing.hint = "paired ✓ (paste a new line to re-pair)"
                        show("paired ✓ — now tap Start")
                    }.onFailure { show("pairing failed: ${it.message?.take(80)}") }
                }
            }.start()
        }

        label("\n② or GitHub (slower) — token (Issues read/write):")
        val token = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = if (TesterStore.hasToken(this@TesterActivity)) "saved ✓ (type to replace)" else "github_pat_…"
        }.also { col.addView(it) }
        label("Private repo (owner/name):")
        val repo = EditText(this).apply { setText(TesterStore.repo(this@TesterActivity)); hint = "owner/repo" }.also { col.addView(it) }

        button("Save GitHub") {
            if (token.text.isNotBlank()) TesterStore.setToken(this, token.text.toString())
            token.setText(""); token.hint = "saved ✓ (type to replace)"
            TesterStore.setRepo(this, repo.text.toString())
            show("saved")
        }
        button("Ping Purrsi") { Thread { val r = PurrsiLink.ping(this); TesterService.status(this, "Purrsi: $r"); ui.post { show("Purrsi: $r") } }.start() }
        button("Start (3 h)") {
            if (!TesterStore.hasCf(this) && (!GitHubChannel.validRepo(TesterStore.repo(this)) || !TesterStore.hasToken(this))) {
                show("pair the Cloudflare channel (or save a GitHub token + repo) first"); return@button
            }
            TesterService.status(this, "starting…"); TesterService.start(this); show("starting…")
        }
        button("Stop") { TesterService.stopSession(this); stopService(Intent(this, TesterService::class.java)); show("off") }
        status = label("\nstatus: " + getSharedPreferences("tester", MODE_PRIVATE).getString("status", "off"))

        setContentView(ScrollView(this).apply { addView(col, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        tick()
    }

    private fun show(s: String) { status.text = "\nstatus: $s" }

    private fun tick() {
        ui.postDelayed({
            if (!isFinishing) { show(getSharedPreferences("tester", MODE_PRIVATE).getString("status", "off").orEmpty()); tick() }
        }, 2_000)
    }
}
