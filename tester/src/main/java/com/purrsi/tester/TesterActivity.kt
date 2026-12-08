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

/** One plain screen: token (sealed), private repo, Ping Purrsi, Start / Stop, status. */
class TesterActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 14f }.also { col.addView(it) }

        label("Purrsi Tester — runs /dex test commands from YOUR private GitHub issue on the Purrsi test build.\n" +
            "Only comments by the repo owner are run. Works only with a Purrsi test build signed with the same key.")
        label("\nGitHub token (Issues read/write):")
        val token = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = if (TesterStore.hasToken(this@TesterActivity)) "saved ✓ (type to replace)" else "github_pat_…"
        }.also { col.addView(it) }
        label("Private repo (owner/name):")
        val repo = EditText(this).apply { setText(TesterStore.repo(this@TesterActivity)); hint = "owner/repo" }.also { col.addView(it) }

        fun button(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }.also { col.addView(it) }
        button("Save") {
            if (token.text.isNotBlank()) TesterStore.setToken(this, token.text.toString())
            token.setText(""); token.hint = "saved ✓ (type to replace)"
            TesterStore.setRepo(this, repo.text.toString())
            show("saved")
        }
        button("Ping Purrsi") { Thread { val r = PurrsiLink.ping(this); TesterService.status(this, "Purrsi: $r"); ui.post { show("Purrsi: $r") } }.start() }
        button("Start (3 h)") {
            if (!GitHubChannel.validRepo(TesterStore.repo(this)) || !TesterStore.hasToken(this)) { show("save the token and repo first"); return@button }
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
