package com.purrsi.diag

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.purrsi.data.PurrsiPreferences
import com.purrsi.feature.offline.DexFeatureIntents
import com.purrsi.feature.offline.DexLocalBrain
import com.purrsi.feature.pet.DexPetLife
import com.purrsi.feature.pet.DexStarGame
import com.purrsi.feature.vision.DexOcr
import com.purrsi.feature.vision.DexScreenSee
import com.purrsi.feature.vision.OcrScript
import com.purrsi.feature.vision.SeePhase
import com.purrsi.feature.voicenotes.DexVoiceNotes
import com.purrsi.feature.voicenotes.NoteStatus
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * v14.0.1 — remote QA commands for waves 6 + 7 (OCR, phrases, voice notes, «صفحه‌ام را ببین», star game, pet).
 * Same rules as the rest of the QA agent: whitelisted actions only, no user data leaves except the test's own output.
 */
object DexQaWave67 {

    val HELP = """
        |/dex ocr                   OCR on built-in Persian + English sample images (engine, text, accuracy, ms)
        |/dex intents [text]        how Purrsi understands wave 6/7 phrases (or your own text)
        |/dex vnote [seconds]       records a real voice note (default 6 s), waits for its text + summary, then deletes it
        |/dex see [question]        «look at my screen» — someone must tap "Start now" on the phone; reports phases + answer
        |/dex game                  plays a star-game round automatically (best score is restored afterwards)
        |/dex pet                   mood, switches, petting, Purrsi inside/outside the island
        |/dex walk                  asks floating Purrsi to do the edge walk now
        |/dex wave67                ocr + intents + pet + game in one report
    """.trimMargin()

    // ------------------------------------------------------------------ OCR

    private fun sample(c: Context, lines: List<String>, persian: Boolean): Bitmap {
        val w = 1000
        val h = 120 + lines.size * 110
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 64f
            typeface = if (persian) {
                runCatching { androidx.core.content.res.ResourcesCompat.getFont(c, com.purrsi.R.font.vazirmatn_regular) }.getOrNull() ?: Typeface.DEFAULT
            } else Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = if (persian) Paint.Align.RIGHT else Paint.Align.LEFT
        }
        lines.forEachIndexed { i, s ->
            cv.drawText(s, if (persian) w - 60f else 60f, 120f + i * 110f, p)
        }
        return bmp
    }

    /** 0–100: how close [got] is to [want] (letters/digits only, case-insensitive). */
    fun similarity(want: String, got: String): Int {
        fun norm(s: String) = s.lowercase(Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک').filter { it.isLetterOrDigit() }
        val a = norm(want); val b = norm(got)
        if (a.isEmpty()) return if (b.isEmpty()) 100 else 0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return (100 * (1.0 - dp[b.length].toDouble() / maxOf(a.length, b.length))).toInt().coerceIn(0, 100)
    }

    suspend fun cmdOcr(c: Context): String {
        val sb = StringBuilder()
        sb.appendLine("bundled fas ready : ${DexOcr.ensureBundled(c)}")
        sb.appendLine("precise pack      : ${DexOcr.isPreciseInstalled(c)}")
        val faLines = listOf("داروخانه شبانه روزی", "لطفا زنگ را بزنید")
        val enLines = listOf("PHARMACY OPEN 24 HOURS", "Please ring the bell")
        val cases = listOf(
            Triple("FA sign / AUTO", faLines to true, OcrScript.AUTO),
            Triple("FA sign / FA", faLines to true, OcrScript.FA),
            Triple("EN sign / AUTO", enLines to false, OcrScript.AUTO),
            Triple("EN sign / LATIN", enLines to false, OcrScript.LATIN)
        )
        for ((label, data, script) in cases) {
            val (lines, fa) = data
            val bmp = sample(c, lines, fa)
            val t0 = System.currentTimeMillis()
            val r = runCatching { DexOcr.recognize(c, bmp, script) }.getOrElse { Result.failure(it) }
            val ms = System.currentTimeMillis() - t0
            bmp.recycle()
            sb.appendLine()
            sb.appendLine("== $label (${ms} ms)")
            r.onSuccess { o ->
                val acc = similarity(lines.joinToString(" "), o.text)
                sb.appendLine("${if (acc >= 80) "PASS" else "WEAK"} accuracy=$acc% engine=${o.engine} lang=${o.lang} conf=${o.confidence}")
                sb.appendLine("text: ${o.text.replace("\n", " / ").take(200)}")
            }.onFailure { e ->
                sb.appendLine("FAIL ${e.message ?: e.javaClass.simpleName} → ${DexOcr.friendlyError(e.message, false)}")
            }
        }
        return sb.toString().trimEnd()
    }

    // ------------------------------------------------------------------ phrases

    private val PHRASES = listOf(
        "یادداشت صوتی بگیر", "یادداشت صوتی رو تموم کن", "یادداشت صوتی رو لغو کن", "take a voice note",
        "صفحه‌ام رو ببین", "پرسی صفحمو ببین و بگو این ارور یعنی چی", "look at my screen and tell me what this is",
        "متن رو اسکن کن", "با دوربین ترجمه کن", "بیا بازی کنیم", "ستاره بگیر",
        "یادداشت کن فردا نان بخرم", "تایمر ۱۰ دقیقه", "صفحه رو روشن نگه دار"
    )

    fun cmdIntents(text: String?): String {
        val list = if (text.isNullOrBlank()) PHRASES else listOf(text)
        return list.joinToString("\n") { p ->
            val f = DexFeatureIntents.parse(DexLocalBrain.normalize(p))
            val k = runCatching { DexLocalBrain.classify(p) }.getOrNull()
            "${p.padEnd(44)} → ${f?.let { "${it.cmd}:${it.payload}" } ?: "-"}   (local=$k)"
        }
    }

    // ------------------------------------------------------------------ voice note

    suspend fun cmdVoiceNote(c: Context, seconds: Int): String {
        val sb = StringBuilder()
        val fg = com.purrsi.core.DexAppVisibility.isAppInForeground
        sb.appendLine("mic permission : ${DexVoiceNotes.hasMicPermission(c)}")
        sb.appendLine("app foreground : $fg${if (!fg) "  (Android may give silence to a background recorder — compare the level below)" else ""}")
        DexVoiceNotes.ensureLoaded(c)
        val before = DexVoiceNotes.notes.value.map { it.id }.toSet()
        if (!DexVoiceNotes.start(c)) return sb.append("FAIL start: ${DexVoiceNotes.error.value}").toString()
        var peak = 0f
        val end = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < end) {
            peak = maxOf(peak, DexVoiceNotes.rec.value.level)
            delay(100)
        }
        DexVoiceNotes.stop()
        sb.appendLine("recorded       : ${seconds}s, peak level ${(peak * 100).toInt()}%${if (peak < 0.02f) "  ⚠ near silence" else ""}")
        // wait for the note to be saved and transcribed
        val deadline = System.currentTimeMillis() + 90_000L
        var note = DexVoiceNotes.notes.value.firstOrNull { it.id !in before }
        while (System.currentTimeMillis() < deadline && (note == null || note.status == NoteStatus.TRANSCRIBING)) {
            delay(500)
            note = DexVoiceNotes.notes.value.firstOrNull { it.id !in before }
            if (note == null && !DexVoiceNotes.isRecording() && System.currentTimeMillis() > end + 4_000L && DexVoiceNotes.error.value != null) break
        }
        if (note == null) return sb.append("FAIL no note saved. error=${DexVoiceNotes.error.value}").toString()
        sb.appendLine("status         : ${note.status} engine=${note.engine} lang=${note.lang} duration=${note.durationMs}ms")
        sb.appendLine("text           : ${note.text.take(300)}")
        sb.appendLine("summary        : ${note.summary}")
        sb.appendLine(if (note.status == NoteStatus.READY) "PASS" else "CHECK — status ${note.status}")
        DexVoiceNotes.delete(c, note.id)
        sb.append("(test note deleted)")
        return sb.toString()
    }

    // ------------------------------------------------------------------ look at my screen

    suspend fun cmdSee(c: Context, question: String?): String {
        val sb = StringBuilder()
        if (DexScreenSee.busy()) return "busy: ${DexScreenSee.state.value.phase}"
        DexScreenSee.start(c, question)
        val t0 = System.currentTimeMillis()
        var last: SeePhase? = null
        while (System.currentTimeMillis() - t0 < 120_000L) {
            val s = DexScreenSee.state.value
            if (s.phase != last) {
                sb.appendLine("+${System.currentTimeMillis() - t0}ms ${s.phase}")
                last = s.phase
            }
            if (s.phase == SeePhase.DONE || s.phase == SeePhase.ERROR || (s.phase == SeePhase.IDLE && System.currentTimeMillis() - t0 > 3_000L)) break
            delay(250)
        }
        val s = DexScreenSee.state.value
        sb.appendLine("route : ${s.route}")
        sb.appendLine("error : ${s.error}")
        sb.appendLine("answer: ${s.answer.take(1200)}")
        sb.append(
            when (s.phase) {
                SeePhase.DONE -> "PASS"
                SeePhase.ASKING -> "TIMEOUT — nobody tapped \"Start now\" on the phone"
                else -> "CHECK — ended in ${s.phase}"
            }
        )
        return sb.toString()
    }

    // ------------------------------------------------------------------ star game

    suspend fun cmdGame(c: Context): String {
        val sb = StringBuilder()
        if (!DexPetLife.settings(c).game) return "star game is switched OFF in Purrsi's settings"
        if (DexStarGame.isPlaying()) return "a round is already running"
        val prefs = c.getSharedPreferences("purr_pet", Context.MODE_PRIVATE)
        val bestBefore = prefs.getInt("star_best", 0)
        DexStarGame.start(c)
        if (!DexStarGame.isPlaying()) return "FAIL game did not start"
        delay(1_200)
        val seen = HashSet<Long>()
        val end = System.currentTimeMillis() + 8_000L
        var taps = 0
        while (System.currentTimeMillis() < end && DexStarGame.isPlaying()) {
            val st = DexStarGame.state.value
            st.stars.forEach { seen.add(it.id.toLong()) }
            st.stars.firstOrNull()?.let { DexStarGame.tap(it.x, it.y); taps++ }
            delay(220)
        }
        val st = DexStarGame.state.value
        sb.appendLine("stars seen : ${seen.size}, taps: $taps, score: ${st.score}, combo: ${st.combo}, seconds left: ${st.secondsLeft}")
        DexStarGame.stop(c)
        delay(200)
        val over = DexStarGame.over.value
        sb.appendLine("game over  : score=${over?.score} newBest=${over?.newBest}")
        prefs.edit().putInt("star_best", bestBefore).apply()
        sb.appendLine("best score restored to $bestBefore")
        sb.append(if (seen.isNotEmpty() && st.score > 0) "PASS" else "FAIL — no stars or no points")
        return sb.toString()
    }

    // ------------------------------------------------------------------ pet

    fun cmdPet(c: Context): String {
        val s = DexPetLife.settings(c)
        val m = DexPetLife.refreshFromDevice(c)
        val inside = PurrsiPreferences.isCatInsideNotch(c)
        return buildString {
            appendLine("service on    : ${PurrsiPreferences.isServiceEnabled(c)}  island on: ${PurrsiPreferences.isDynamicNotchEnabled(c)}")
            appendLine("inside island : $inside${if (inside) "  ⚠ moods / reactions / edge walk only show when Purrsi is OUT of the island" else ""}")
            appendLine("mood          : $m (${m.label(true)})")
            appendLine("pets (10 min) : ${DexPetLife.petsRecent()}")
            appendLine("idle for      : ${(System.currentTimeMillis() - DexPetLife.lastInteractionAt) / 60_000L} min")
            appendLine("switches      : moods=${s.moods} notif=${s.reactNotifs} charger=${s.reactCharging} shake=${s.reactShake} edgeWalk=${s.edgeWalk} game=${s.game}")
            append("last walk     : ${DexPetLife.lastWalkResult}")
        }
    }

    suspend fun cmdWalk(c: Context): String {
        DexPetLife.requestWalk()
        delay(2_500)
        return "requested — result: ${DexPetLife.lastWalkResult}\n" +
            "(the walk itself takes ~15 s; if the service is off nothing happens)"
    }

    suspend fun cmdAll(c: Context): String = buildString {
        appendLine("===== OCR ====="); appendLine(cmdOcr(c)); appendLine()
        appendLine("===== INTENTS ====="); appendLine(cmdIntents(null)); appendLine()
        appendLine("===== PET ====="); appendLine(cmdPet(c)); appendLine()
        appendLine("===== GAME ====="); append(cmdGame(c))
    }
}
