package com.purrsi.feature.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.purrsi.diag.DexDiagLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Which alphabet the user expects in the picture. */
enum class OcrScript { AUTO, FA, LATIN }

/** [lang] = "fa" / "ar" / "en"; [engine] = "mlkit" / "tesseract". */
data class OcrResult(val text: String, val lang: String, val engine: String, val confidence: Int = -1)

data class OcrPackState(
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null
)

/**
 * v14.0 (wave 6) — reading text from pictures, 100% on the phone and free:
 *  • English / Latin letters → Google ML Kit (on-device, via Play services),
 *  • Persian / Dari / Arabic → Tesseract 5 with the small Persian model shipped inside the APK (≈0.4 MB),
 *  • optional "precise pack" (≈8.9 MB, once): Tesseract's best Persian model + Arabic + English
 *    (English also works on phones without Google Play services).
 */
object DexOcr {

    const val ASSET_FAS = "tessdata/fas.traineddata"
    private const val ROOT = "ocr"

    data class PackFile(val name: String, val repo: String, val bytes: Long, val sha256: String)

    /** The precise pack (downloaded from GitHub / jsDelivr, verified with SHA-256). */
    val PRECISE = listOf(
        PackFile("fas.traineddata", "tessdata_best", 3_325_955L, "99e420969b5ddd2cb135b416316a7ed417c59c4faf9e0d28941348f6448114df"),
        PackFile("ara.traineddata", "tessdata_fast", 1_432_056L, "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729"),
        PackFile("eng.traineddata", "tessdata_fast", 4_113_088L, "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2")
    )
    val PRECISE_BYTES: Long get() = PRECISE.sumOf { it.bytes }

    fun sources(f: PackFile): List<String> = listOf(
        "https://raw.githubusercontent.com/tesseract-ocr/${f.repo}/main/${f.name}",
        "https://cdn.jsdelivr.net/gh/tesseract-ocr/${f.repo}@main/${f.name}"
    )

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    fun arabicScriptCount(s: String): Int = s.count { it.code in 0x0600..0x06FF || it.code in 0xFB50..0xFEFF }
    fun latinCount(s: String): Int = s.count { it.isLetter() && it.code < 0x250 }

    /** Share of letters that are Latin (0..1); 0 when there are no letters. */
    fun latinRatio(s: String): Float {
        val l = latinCount(s)
        val a = arabicScriptCount(s)
        return if (l + a == 0) 0f else l.toFloat() / (l + a)
    }

    /** Tidies OCR output: unifies Arabic/Persian letters, trims, drops junk lines (no letters/digits). */
    fun cleanup(raw: String): String = raw
        .replace('ي', 'ی').replace('ك', 'ک').replace('\u0000', ' ')
        .lines()
        .map { it.replace(Regex("[ \\t]+"), " ").trim() }
        .filter { line -> line.count { it.isLetterOrDigit() } >= 2 || (line.length == 1 && line[0].isLetterOrDigit()) }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    /** Persian vs Arabic for Tesseract output (Persian has پ چ ژ گ ک ی, Arabic has ة ى ي ك أ إ). */
    fun persianOrArabic(s: String): String {
        val fa = s.count { it in "پچژگکی" }
        val ar = s.count { it in "ةىيكأإؤ" }
        return if (ar > fa) "ar" else "fa"
    }

    /**
     * AUTO mode: [latin] = ML Kit text (or null), [fa] = Tesseract-Persian text + mean confidence (or null).
     * Returns which one to show.
     */
    fun chooseAuto(latin: String?, fa: Pair<String, Int>?): String {
        val l = latin?.trim().orEmpty()
        val f = fa?.first?.trim().orEmpty()
        val conf = fa?.second ?: 0
        if (l.isBlank() && f.isBlank()) return "none"
        if (f.isBlank()) return "latin"
        if (l.isBlank()) return "fa"
        val lLetters = latinCount(l)
        val fLetters = arabicScriptCount(f)
        // ML Kit (Latin) turns Persian into junk Latin; Tesseract-Persian turns English into junk Persian.
        if (latinRatio(l) > 0.85f && lLetters >= 6 && (conf < 55 || lLetters >= fLetters)) return "latin"
        if (fLetters >= 4 && conf >= 45) return "fa"
        return if (lLetters >= fLetters) "latin" else "fa"
    }

    /** Longest side ≤ [maxSide]; never upscales. */
    fun scaledSize(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
        val m = maxOf(w, h)
        if (m <= maxSide || m <= 0) return w to h
        val f = maxSide.toFloat() / m
        return (w * f).toInt().coerceAtLeast(1) to (h * f).toInt().coerceAtLeast(1)
    }

    // ------------------------------------------------------------------ data files

    fun root(c: Context) = File(c.filesDir, ROOT)
    private fun fastDir(c: Context) = File(root(c), "fast")
    private fun preciseDir(c: Context) = File(root(c), "best")

    /** Copies the bundled Persian model out of the APK once (Tesseract needs a real file). */
    @Synchronized
    fun ensureBundled(c: Context): Boolean = runCatching {
        val out = File(fastDir(c), "tessdata/fas.traineddata")
        if (out.exists() && out.length() > 100_000L) return@runCatching true
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, "fas.part")
        c.assets.open(ASSET_FAS).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(out)
    }.onFailure { DexDiagLog.record("OCR", "bundled model copy failed: ${it.javaClass.simpleName}") }.getOrDefault(false)

    fun isPreciseInstalled(c: Context): Boolean =
        PRECISE.all { File(preciseDir(c), "tessdata/${it.name}").length() == it.bytes }

    private val _pack = MutableStateFlow(OcrPackState())
    val pack: StateFlow<OcrPackState> = _pack

    fun refresh(c: Context) {
        if (_pack.value.downloading) return
        _pack.value = OcrPackState(installed = isPreciseInstalled(c), error = _pack.value.error)
    }

    fun deletePrecise(c: Context) {
        if (_pack.value.downloading) return
        preciseDir(c).deleteRecursively()
        refresh(c)
    }

    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    fun downloadPrecise(c: Context, isFa: Boolean) {
        val app = c.applicationContext
        if (_pack.value.downloading || isPreciseInstalled(app)) return
        _pack.value = OcrPackState(downloading = true)
        Thread({
            val err = runCatching { downloadBlocking(app) }.getOrElse { "ERR" }
            _pack.value = if (err == null) OcrPackState(installed = true) else OcrPackState(
                error = when (err) {
                    "SPACE" -> if (isFa) "فضای خالی گوشی کافی نیست." else "Not enough free storage."
                    "VERIFY" -> if (isFa) "فایل دانلودشده سالم نبود؛ دوباره بزنید." else "The download was corrupted — try again."
                    else -> if (isFa) "دانلود نشد؛ اینترنت را بررسی کنید و دوباره بزنید." else "Download failed — check the connection and retry."
                }
            )
            DexDiagLog.record("OCR", "precise pack → ${err ?: "installed"}")
        }, "purr-ocr-pack").apply { isDaemon = true }.start()
    }

    private fun downloadBlocking(c: Context): String? {
        val dir = File(preciseDir(c), "tessdata").apply { mkdirs() }
        if (dir.usableSpace < PRECISE_BYTES * 2) return "SPACE"
        var done = 0L
        for (f in PRECISE) {
            val out = File(dir, f.name)
            if (out.length() == f.bytes) { done += f.bytes; continue }
            val part = File(dir, f.name + ".part")
            var ok = false
            for (url in sources(f)) {
                part.delete()
                ok = runCatching {
                    client.newCall(Request.Builder().url(url).header("User-Agent", "okhttp/4.12.0 Purrsi").build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body ?: return@use false
                        part.outputStream().use { os ->
                            val buf = ByteArray(64 * 1024)
                            var got = 0L
                            var last = 0L
                            body.byteStream().use { input ->
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    os.write(buf, 0, n)
                                    got += n
                                    val now = System.currentTimeMillis()
                                    if (now - last > 250) {
                                        last = now
                                        _pack.value = OcrPackState(downloading = true, progress = ((done + got).toFloat() / PRECISE_BYTES).coerceIn(0f, 0.99f))
                                    }
                                }
                            }
                        }
                        part.length() == f.bytes
                    }
                }.getOrDefault(false)
                if (ok) break
            }
            if (!ok) { part.delete(); return "NET" }
            if (sha256(part) != f.sha256) { part.delete(); return "VERIFY" }
            if (!part.renameTo(out)) return "ERR"
            done += f.bytes
        }
        return null
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------ engines

    /** Gray + a bit more contrast — helps Tesseract on photos. */
    private fun prepForTesseract(src: Bitmap): Bitmap {
        val (w, h) = scaledSize(src.width, src.height, 2200)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.35f
        val t = (-0.5f * contrast + 0.5f) * 255f
        cm.postConcat(ColorMatrix(floatArrayOf(contrast, 0f, 0f, 0f, t, 0f, contrast, 0f, 0f, t, 0f, 0f, contrast, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(src, null, android.graphics.Rect(0, 0, w, h), p)
        return out
    }

    /**
     * v14.0.2 — local (Bradley) threshold for camera photos: each pixel is compared with the mean of its
     * [window]×[window] neighbourhood, so shadows and uneven light don't swallow the letters the way a global
     * threshold does. [gray] = 0..255 per pixel; returns 0 (ink) / 255 (paper).
     */
    fun adaptiveThreshold(gray: IntArray, w: Int, h: Int, window: Int = maxOf(15, maxOf(w, h) / 24), t: Int = 12): IntArray {
        val iw = w + 1
        val integral = IntArray(iw * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                row += gray[y * w + x]
                integral[(y + 1) * iw + x + 1] = integral[y * iw + x + 1] + row
            }
        }
        val half = window / 2
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = maxOf(0, y - half); val y1 = minOf(h - 1, y + half)
            for (x in 0 until w) {
                val x0 = maxOf(0, x - half); val x1 = minOf(w - 1, x + half)
                val count = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sum = integral[(y1 + 1) * iw + x1 + 1] - integral[y0 * iw + x1 + 1] - integral[(y1 + 1) * iw + x0] + integral[y0 * iw + x0]
                out[y * w + x] = if (gray[y * w + x].toLong() * count * 100 <= sum.toLong() * (100 - t)) 0 else 255
            }
        }
        return out
    }

    /** v14.0.2 — of two Tesseract readings keep the more confident one (close call → the one with more letters). */
    fun pickBetter(a: Pair<String, Int>?, b: Pair<String, Int>?): Pair<String, Int>? {
        if (a == null || a.first.isBlank()) return b?.takeIf { it.first.isNotBlank() } ?: a
        if (b == null || b.first.isBlank()) return a
        if (kotlin.math.abs(a.second - b.second) <= 4) return if (b.first.count { it.isLetter() } > a.first.count { it.isLetter() }) b else a
        return if (b.second > a.second) b else a
    }

    private fun binarized(src: Bitmap): Bitmap {
        val (w, h) = scaledSize(src.width, src.height, 2000)
        val scaled = if (w != src.width || h != src.height) Bitmap.createScaledBitmap(src, w, h, true) else src
        val px = IntArray(w * h)
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== src) scaled.recycle()
        for (i in px.indices) {
            val c = px[i]
            px[i] = (((c shr 16) and 0xff) * 77 + ((c shr 8) and 0xff) * 150 + (c and 0xff) * 29) shr 8
        }
        val bw = adaptiveThreshold(px, w, h)
        for (i in bw.indices) { val v = bw[i]; px[i] = (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Camera photos: the plain reading, and when it's unsure (confidence < 75) a second pass on the thresholded picture. */
    fun tesseractPhoto(c: Context, bmp: Bitmap, lang: String): Pair<String, Int>? {
        val plain = tesseract(c, bmp, lang)
        if (plain != null && plain.first.isNotBlank() && plain.second >= 75) return plain
        val bw = runCatching { binarized(bmp) }.getOrNull() ?: return plain
        val second = try { tesseract(c, bw, lang, prepared = true) } finally { bw.recycle() }
        val best = pickBetter(plain, second)
        DexDiagLog.record("OCR", "photo plain conf=${plain?.second ?: -1} threshold conf=${second?.second ?: -1} → ${if (best === second) "threshold" else "plain"}")
        return best
    }

    private val tessLock = Any()

    /** Tesseract with [lang] ("fas", "ara", "eng", "fas+eng"…). Returns text + mean confidence, or null. */
    fun tesseract(c: Context, bmp: Bitmap, lang: String, prepared: Boolean = false): Pair<String, Int>? = synchronized(tessLock) {
        val langs = lang.split('+')
        val precise = isPreciseInstalled(c)
        val dir = when {
            precise -> preciseDir(c)
            langs.all { it == "fas" } && ensureBundled(c) -> fastDir(c)
            else -> return null
        }
        val api = runCatching { com.googlecode.tesseract.android.TessBaseAPI() }.getOrElse {
            DexDiagLog.record("OCR", "tesseract load failed: ${it.javaClass.simpleName}")
            return null
        }
        try {
            if (!api.init(dir.absolutePath, lang, com.googlecode.tesseract.android.TessBaseAPI.OEM_LSTM_ONLY)) return null
            api.setPageSegMode(com.googlecode.tesseract.android.TessBaseAPI.PageSegMode.PSM_AUTO)
            // phone pictures carry no DPI — without this Tesseract guesses and mis-scales small text
            runCatching { api.setVariable("user_defined_dpi", "300") }
            val img = if (prepared) bmp else prepForTesseract(bmp)
            api.setImage(img)
            val text = api.getUTF8Text().orEmpty()
            val conf = runCatching { api.meanConfidence() }.getOrDefault(-1)
            if (img !== bmp) img.recycle()
            cleanup(text) to conf
        } catch (t: Throwable) {
            DexDiagLog.record("OCR", "tesseract failed: ${t.javaClass.simpleName}")
            null
        } finally {
            runCatching { api.recycle() }
        }
    }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    /** ML Kit Latin text recognizer (on-device). Null when unavailable (no Play services / model not ready). */
    suspend fun mlKitLatin(bmp: Bitmap): String? = runCatching {
        val (w, h) = scaledSize(bmp.width, bmp.height, 2400)
        val img = if (w != bmp.width) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
        val rec = com.google.mlkit.vision.text.TextRecognition.getClient(
            com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
        )
        try {
            withTimeout(20_000L) {
                rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(img, 0)).await().text
            }
        } finally {
            runCatching { rec.close() }
        }
    }.onFailure { DexDiagLog.record("OCR", "ML Kit failed: ${it.javaClass.simpleName}") }.getOrNull()?.let { cleanup(it) }

    /**
     * Reads text from [bmp] on the phone. Failure codes: "NO_TEXT", "NO_LATIN" (English needs Play services or
     * the precise pack), "ENGINE".
     */
    suspend fun recognize(c: Context, bmp: Bitmap, script: OcrScript = OcrScript.AUTO, photo: Boolean = false): Result<OcrResult> = withContext(Dispatchers.Default) {
        val precise = isPreciseInstalled(c)
        fun tess(lang: String) = if (photo) tesseractPhoto(c, bmp, lang) else tesseract(c, bmp, lang)
        when (script) {
            OcrScript.FA -> {
                val lang = if (precise) "fas+ara" else "fas"
                val r = tess(lang) ?: return@withContext Result.failure(IllegalStateException("ENGINE"))
                if (r.first.isBlank()) Result.failure(IllegalStateException("NO_TEXT"))
                else Result.success(OcrResult(r.first, persianOrArabic(r.first), "tesseract", r.second))
            }
            OcrScript.LATIN -> {
                val ml = mlKitLatin(bmp)
                if (!ml.isNullOrBlank()) return@withContext Result.success(OcrResult(ml, "en", "mlkit"))
                if (ml != null) return@withContext Result.failure(IllegalStateException("NO_TEXT"))
                val t = if (precise) tesseract(c, bmp, "eng") else null
                when {
                    t == null -> Result.failure(IllegalStateException("NO_LATIN"))
                    t.first.isBlank() -> Result.failure(IllegalStateException("NO_TEXT"))
                    else -> Result.success(OcrResult(t.first, "en", "tesseract", t.second))
                }
            }
            OcrScript.AUTO -> {
                val ml = mlKitLatin(bmp) ?: if (precise) tesseract(c, bmp, "eng")?.first else null
                val fa = tess(if (precise) "fas+ara" else "fas")
                when (chooseAuto(ml, fa)) {
                    "latin" -> Result.success(OcrResult(ml.orEmpty(), "en", "mlkit"))
                    "fa" -> Result.success(OcrResult(fa!!.first, persianOrArabic(fa.first), "tesseract", fa.second))
                    else -> Result.failure(IllegalStateException(if (ml == null && fa == null) "ENGINE" else "NO_TEXT"))
                }
            }
        }
    }

    fun friendlyError(code: String?, isFa: Boolean): String = when (code) {
        "NO_TEXT" -> if (isFa) "متنی در تصویر پیدا نشد؛ نزدیک‌تر و با نور بهتر عکس بگیرید." else "No text found — get closer and use better light."
        "NO_LATIN" -> if (isFa) "خواندن انگلیسی به خدمات گوگل نیاز دارد؛ یا «بستهٔ دقیق» را دانلود کنید." else "English needs Google Play services — or download the precise pack."
        else -> if (isFa) "خواندن متن انجام نشد؛ دوباره امتحان کنید." else "Couldn't read the text — please try again."
    }
}
