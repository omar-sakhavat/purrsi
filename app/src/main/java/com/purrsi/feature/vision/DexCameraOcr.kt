package com.purrsi.feature.vision

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.GeminiChatClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * v14.0 (wave 6) — camera / gallery picture → text (on the phone, [DexOcr]) → translation
 * ([com.purrsi.feature.translate.DexTranslate.translateText]: Gemini → ML Kit offline → Cloudflare).
 * Optional «✨ دقیق‌تر» sends the picture to Gemini (free key) to read + translate in one go.
 */
object DexCameraOcr {

    val TARGETS = listOf("fa", "en", "ar", "tr", "ur", "ru", "de", "fr")

    fun shotFile(c: Context): File = File(File(c.cacheDir, "ocr").apply { mkdirs() }, "shot.jpg")

    /** Opens the full-screen scanner (from the overlay, voice or the action tag). */
    fun launch(c: Context, autoCamera: Boolean = true) {
        val i = Intent(c, DexVisionActivity::class.java)
            .putExtra(DexVisionActivity.EXTRA_AUTO_CAMERA, autoCamera)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { c.startActivity(i) }
    }

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    /** Sample size so the decoded picture's longest side is ≈ [maxSide] (power of two, ≥ 1). */
    fun sampleSizeFor(w: Int, h: Int, maxSide: Int): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= maxSide) s *= 2
        return s
    }

    /**
     * v14.0.3 — does ML Kit's Latin reading look like real English/Latin text (→ keep it on the phone), or
     * like the junk it makes of Persian script (→ let the AI read the picture)? Needs ≥ 15 Latin letters,
     * almost no Arabic-script letters, and mostly word-like tokens (≥ 2 letters, with a vowel).
     */
    fun looksLikeLatinText(s: String?): Boolean {
        val t = s?.trim().orEmpty()
        if (t.isEmpty()) return false
        val latin = t.count { it in 'a'..'z' || it in 'A'..'Z' }
        val arabic = t.count { it in '\u0600'..'\u06FF' }
        if (latin < 15 || arabic > latin / 10) return false
        val tokens = t.split(Regex("[^A-Za-z]+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        val wordy = tokens.count { w -> w.length >= 2 && w.any { it.lowercaseChar() in "aeiouy" } }
        return wordy * 10 >= tokens.size * 6
    }

    /** EXIF orientation → clockwise degrees. */
    fun exifDegrees(orientation: Int): Int = when (orientation) {
        6 -> 90
        3 -> 180
        8 -> 270
        else -> 0
    }

    fun aiPrompt(targetName: String, isFa: Boolean): String =
        "Read ALL the text in this picture exactly as written (keep line breaks), then translate it into $targetName. " +
            "Reply in exactly this format and nothing else:\nTEXT:\n<the text>\nTRANSLATION:\n<the translation>" +
            if (isFa) " (the user speaks Persian)" else ""

    /** Parses the AI reply of [aiPrompt] → (text, translation). */
    fun parseAi(raw: String): Pair<String, String>? {
        val t = raw.replace("\r", "")
        val ti = t.indexOf("TEXT:")
        val tr = t.indexOf("TRANSLATION:")
        if (ti < 0 || tr < 0 || tr < ti) return null
        val text = t.substring(ti + 5, tr).trim().trim('`').trim()
        val translation = t.substring(tr + 12).trim().trim('`').trim()
        return if (text.isBlank() && translation.isBlank()) null else text to translation
    }

    // ------------------------------------------------------------------ android

    /** Decodes [uri] upright and ≤ [maxSide] px. */
    suspend fun decode(c: Context, uri: Uri, maxSide: Int = 2400): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = c.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide) }
            val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
            val deg = runCatching {
                cr.openInputStream(uri)?.use { exifDegrees(android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) } ?: 0
            }.getOrDefault(0)
            if (deg == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
                .also { if (it !== bmp) bmp.recycle() }
        }.onFailure { DexDiagLog.record("OCR", "decode failed: ${it.javaClass.simpleName}") }.getOrNull()
    }

    /** Gemini reads + translates the picture. */
    suspend fun aiReadAndTranslate(c: Context, bmp: Bitmap, target: String, isFa: Boolean): Result<Pair<String, String>> {
        val name = com.purrsi.feature.translate.DexTranslate.langName(target, false)
        val b64 = withContext(Dispatchers.Default) { DexScreenSee.toJpegBase64(bmp, maxSide = 1600, quality = 85) }
        return GeminiChatClient.runQuickPrompt(c, aiPrompt(name, isFa), b64).mapCatching { (raw, _) ->
            parseAi(raw) ?: throw IllegalStateException("AI_FORMAT")
        }
    }
}
