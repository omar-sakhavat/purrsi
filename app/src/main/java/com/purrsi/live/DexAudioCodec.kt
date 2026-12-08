package com.purrsi.live

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.purrsi.diag.DexDiagLog
import java.io.ByteArrayOutputStream

/**
 * v13.13 — speech upload compression. A 5 s utterance is 160 KB as WAV (213 KB once base64'd into JSON) but about
 * 20 KB as 32 kbps AAC-LC (ADTS, Gemini's `audio/aac`). On slow mobile uplinks that alone saves 1–2 s per turn.
 * Falls back to WAV whenever the device has no AAC encoder or encoding fails.
 */
object DexAudioCodec {

    data class Encoded(val bytes: ByteArray, val mimeType: String)

    /** PCM16 mono → (AAC ADTS, "audio/aac") or null. */
    fun encodeAac(pcm: ByteArray, sampleRate: Int = 16_000, bitRate: Int = 32_000): ByteArray? {
        if (pcm.size < 3_200) return null
        val freqIdx = adtsFrequencyIndex(sampleRate) ?: return null
        var codec: MediaCodec? = null
        return try {
            val t0 = System.currentTimeMillis()
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec = c
            c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            val out = ByteArrayOutputStream(pcm.size / 6)
            val info = MediaCodec.BufferInfo()
            var inPos = 0
            var inputDone = false
            var outputDone = false
            var ptsUs = 0L
            var guard = 0
            while (!outputDone && guard++ < 20_000) {
                if (!inputDone) {
                    val inIdx = c.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val buf = c.getInputBuffer(inIdx) ?: return null
                        buf.clear()
                        val n = minOf(buf.remaining() and 1.inv(), pcm.size - inPos, 4_096)
                        if (n <= 0) {
                            c.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(pcm, inPos, n)
                            c.queueInputBuffer(inIdx, 0, n, ptsUs, 0)
                            inPos += n
                            ptsUs += n / 2 * 1_000_000L / sampleRate
                        }
                    }
                }
                val outIdx = c.dequeueOutputBuffer(info, 5_000)
                if (outIdx >= 0) {
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!isConfig && info.size > 0) {
                        val ob = c.getOutputBuffer(outIdx)
                        if (ob != null) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            val frame = ByteArray(info.size)
                            ob.get(frame)
                            out.write(adtsHeader(frame.size, freqIdx))
                            out.write(frame)
                        }
                    }
                    c.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            val bytes = out.toByteArray()
            DexDiagLog.record("AUDIO", "aac ${pcm.size}B → ${bytes.size}B in ${System.currentTimeMillis() - t0}ms")
            bytes.takeIf { outputDone && it.size > 64 }
        } catch (t: Throwable) {
            DexDiagLog.record("AUDIO", "aac encode failed: ${t.javaClass.simpleName} ${t.message?.take(80)}")
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    /** Best upload form for Gemini: AAC when possible, otherwise the WAV built by [wavFallback]. */
    fun forUpload(pcm: ByteArray, sampleRate: Int = 16_000, wavFallback: () -> ByteArray): Encoded =
        encodeAac(pcm, sampleRate)?.let { Encoded(it, "audio/aac") } ?: Encoded(wavFallback(), "audio/wav")

    // ------------------------------------------------------------------ pure helpers (unit-tested)
    private val ADTS_RATES = intArrayOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)

    fun adtsFrequencyIndex(sampleRate: Int): Int? = ADTS_RATES.indexOf(sampleRate).takeIf { it >= 0 }

    /** 7-byte ADTS header (MPEG-4, AAC-LC, mono, no CRC) for one raw AAC frame of [frameLen] bytes. */
    fun adtsHeader(frameLen: Int, freqIdx: Int, channels: Int = 1): ByteArray {
        val profile = 2 // AAC LC
        val len = frameLen + 7
        return byteArrayOf(
            0xFF.toByte(),
            0xF1.toByte(),
            (((profile - 1) shl 6) or (freqIdx shl 2) or (channels shr 2)).toByte(),
            (((channels and 3) shl 6) or (len shr 11)).toByte(),
            ((len and 0x7FF) shr 3).toByte(),
            (((len and 7) shl 5) or 0x1F).toByte(),
            0xFC.toByte()
        )
    }
}
