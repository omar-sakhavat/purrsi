package com.purrsi.ui.skin

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.purrsi.live.LiveState
import com.purrsi.ui.Purrsi3DAtlasEngine
import com.purrsi.data.PurrsiPose
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

enum class RetroStyle { DOTS, PIXELS }

private const val HI = 128

/**
 * v13.7.1: Purrsi rendered as a Nothing-style glyph (dot matrix) or as 8-bit pixel art, exactly like the
 * approved mockups. The real atlas frame is drawn into a tiny bitmap (≤48 px), then each sample becomes a
 * dot / square. Frames advance at ≤6 fps, so the cost is a few hundred circles per frame.
 */
@Composable
fun DexRetroSprite(
    style: RetroStyle,
    pose: PurrsiPose,
    liveState: LiveState,
    sizeDp: Dp,
    modifier: Modifier = Modifier,
    dotColor: Color = Color.White,
    offDotColor: Color = Color(0xFF161616),
    pixelShadow: Color = Color(0xFF0A0A20),
    /** v14.3.7: 0 keeps the default grid; the theme card asks for a coarser grid so the cat reads at 46dp. */
    gridOverride: Int = 0
) {
    val context = LocalContext.current
    val grid = when {
        gridOverride > 0 -> gridOverride
        style == RetroStyle.PIXELS -> 46
        // v14.3.7: on the big home stage 34 cells made every dot huge, so the cat looked like a grey smear.
        sizeDp >= 140.dp -> 52
        else -> 34
    }
    val spec = remember(pose, liveState) {
        runCatching { Purrsi3DAtlasEngine.specForPose(pose, liveState, isLoadingChat = false, facingLeft = false, sustainPhase = true) }.getOrNull()
    }
    var step by remember(spec) { mutableIntStateOf(0) }
    val animate = DexSkinState.animatedEffects
    LaunchedEffect(spec, animate) {
        if (spec == null || !animate) return@LaunchedEffect
        val span = (spec.toFrame - spec.fromFrame + 1)
        if (span <= 1) return@LaunchedEffect
        val ms = (1000L / spec.fps.coerceIn(2, 6)).coerceAtLeast(160L)
        while (isActive) {
            delay(ms)
            step = (step + 1) and 0x7FFF
        }
    }

    // One reusable sampling bitmap per composable.
    val sample = remember(grid) { Bitmap.createBitmap(grid, grid, Bitmap.Config.ARGB_8888) }
    val pixels = remember(grid) { IntArray(grid * grid) }
    val frame = spec?.frameAtStep(step) ?: 0
    // v13.7.1: render hi-res once, crop to the cat's bounding box (union of a few frames → no jitter),
    // then scale into the coarse grid so the glyph fills the canvas like the mockups.
    val hi = remember { Bitmap.createBitmap(HI, HI, Bitmap.Config.ARGB_8888) }
    val crop: android.graphics.Rect = remember(spec) {
        if (spec == null) android.graphics.Rect(0, 0, HI, HI) else runCatching {
            var l = HI; var t = HI; var r = 0; var b = 0
            val buf = IntArray(HI * HI)
            val span = spec.toFrame - spec.fromFrame
            listOf(spec.fromFrame, spec.fromFrame + span / 2, spec.toFrame).distinct().forEach { f ->
                hi.eraseColor(android.graphics.Color.TRANSPARENT)
                Purrsi3DAtlasEngine.drawAtlasFrame(context, android.graphics.Canvas(hi), spec, f, HI.toFloat(), HI.toFloat())
                hi.getPixels(buf, 0, HI, 0, 0, HI, HI)
                for (y in 0 until HI) for (x in 0 until HI) {
                    if (((buf[y * HI + x] ushr 24) and 0xFF) > 40) {
                        if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
                    }
                }
            }
            if (r <= l || b <= t) android.graphics.Rect(0, 0, HI, HI) else {
                val side = (maxOf(r - l, b - t) * 1.08f).toInt().coerceIn(8, HI)
                val cx = (l + r) / 2; val cy = (t + b) / 2
                val left = (cx - side / 2).coerceIn(0, HI - side)
                val top = (cy - side / 2).coerceIn(0, HI - side)
                android.graphics.Rect(left, top, left + side, top + side)
            }
        }.getOrDefault(android.graphics.Rect(0, 0, HI, HI))
    }
    val snapshot: IntArray? = remember(spec, frame, crop) {
        if (spec == null) null else runCatching {
            hi.eraseColor(android.graphics.Color.TRANSPARENT)
            Purrsi3DAtlasEngine.drawAtlasFrame(context, android.graphics.Canvas(hi), spec, frame, HI.toFloat(), HI.toFloat())
            sample.eraseColor(android.graphics.Color.TRANSPARENT)
            val c = android.graphics.Canvas(sample)
            c.drawBitmap(hi, crop, android.graphics.Rect(0, 0, grid, grid), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            sample.getPixels(pixels, 0, grid, 0, 0, grid, grid)
            val out = pixels.copyOf()
            if (style == RetroStyle.PIXELS) {
                // hard alpha + 3-bit-ish posterise → crisp 8-bit look
                for (i in out.indices) {
                    val px = out[i]
                    val a = (px ushr 24) and 0xFF
                    if (a < 110) { out[i] = 0; continue }
                    // getPixels() is already un-premultiplied → just quantise each channel to 6 levels
                    fun q(v: Int): Int = ((v.coerceIn(0, 255) + 25) / 51) * 51
                    out[i] = (0xFF shl 24) or (q((px shr 16) and 0xFF) shl 16) or (q((px shr 8) and 0xFF) shl 8) or q(px and 0xFF)
                }
            }
            out
        }.getOrNull()
    }
    val image: ImageBitmap? = remember(snapshot) {
        if (style != RetroStyle.PIXELS || snapshot == null) null
        else Bitmap.createBitmap(snapshot, grid, grid, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    Canvas(modifier.size(sizeDp)) {
        val data = snapshot ?: return@Canvas
        val cell = size.minDimension / grid
        when (style) {
            RetroStyle.DOTS -> {
                val r = cell * 0.40f
                for (y in 0 until grid) for (x in 0 until grid) {
                    val px = data[y * grid + x]
                    val a = (px ushr 24) and 0xFF
                    val center = Offset(x * cell + cell / 2, y * cell + cell / 2)
                    if (a < 90) {
                        continue
                    }
                    val rr = (px shr 16) and 0xFF
                    val gg = (px shr 8) and 0xFF
                    val bb = px and 0xFF
                    val lum = (0.299f * rr + 0.587f * gg + 0.114f * bb) / 255f
                    // dark fur/shirt still shows as dim dots so the silhouette reads, bright parts glow
                    // v14.3.7: on a black background the old 0.26 level read as a grey smear, so the
                    // dark fur and the shirt now keep a clear, readable contrast.
                    val level = when {
                        lum > 0.60f -> 1f
                        lum > 0.30f -> 0.72f
                        else -> 0.46f
                    }
                    drawCircle(dotColor.copy(alpha = level), radius = r, center = center)
                }
                // faint "unlit LEDs" grid around the glyph
                if (offDotColor.alpha > 0f) {
                    for (y in 0 until grid step 2) for (x in 0 until grid step 2) {
                        val a = (data[y * grid + x] ushr 24) and 0xFF
                        if (a < 90) drawCircle(offDotColor, radius = r * 0.55f, center = Offset(x * cell + cell / 2, y * cell + cell / 2))
                    }
                }
            }
            RetroStyle.PIXELS -> {
                val img = image ?: return@Canvas
                val s = (cell * grid).toInt()
                val sh = (cell * 1.5f).toInt().coerceAtLeast(2)
                // stepped drop shadow
                drawImage(
                    img, srcOffset = IntOffset.Zero, srcSize = IntSize(grid, grid),
                    dstOffset = IntOffset(sh, sh), dstSize = IntSize(s, s),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(pixelShadow),
                    filterQuality = FilterQuality.None
                )
                drawImage(
                    img, srcOffset = IntOffset.Zero, srcSize = IntSize(grid, grid),
                    dstOffset = IntOffset.Zero, dstSize = IntSize(s, s),
                    filterQuality = FilterQuality.None
                )
            }
        }
    }
}

