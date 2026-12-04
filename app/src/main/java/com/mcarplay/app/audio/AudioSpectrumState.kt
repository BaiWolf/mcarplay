package com.mcarplay.app.audio

import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

internal fun computeSpectrumBands(
    pcm: ByteArray,
    length: Int,
    sampleRate: Int,
    out: FloatArray,
    monoScratch: FloatArray = FloatArray(ANALYSIS_SAMPLES),
) {
    if (out.isEmpty()) return
    val totalFrames = (length.coerceAtMost(pcm.size)) / 4
    if (totalFrames <= 0 || sampleRate <= 0) {
        out.fill(0f)
        return
    }
    // Sample contiguous frames from the tail of the PCM slice (step=1 avoids high-frequency aliasing).
    val sampleCount = totalFrames.coerceAtMost(monoScratch.size)
    val startFrame = totalFrames - sampleCount
    for (i in 0 until sampleCount) {
        val base = (startFrame + i) * 4
        val left = ((pcm[base + 1].toInt() shl 8) or (pcm[base].toInt() and 0xff)).toShort().toInt()
        val right = ((pcm[base + 3].toInt() shl 8) or (pcm[base + 2].toInt() and 0xff)).toShort().toInt()
        monoScratch[i] = (left + right) * (0.5f / 32768f)
    }

    val nyquist = sampleRate * 0.48f
    val invN = 1f / sampleCount
    val useCachedHann = sampleCount == ANALYSIS_SAMPLES
    val hannDenom = (sampleCount - 1).coerceAtLeast(1)
    val count = minOf(out.size, BAND_FREQS_HZ.size)
    val maxBandDenom = (count - 1).coerceAtLeast(1)

    for (band in 0 until count) {
        val freq = BAND_FREQS_HZ[band]
        if (freq >= nyquist) {
            out[band] = 0f
            continue
        }
        val omega = (2.0 * PI * freq / sampleRate).toFloat()
        val coeff = 2f * cos(omega)
        var sPrev = 0f
        var sPrev2 = 0f
        for (n in 0 until sampleCount) {
            val hann =
                if (useCachedHann) {
                    HANN_SCALE[n]
                } else {
                    0.5f * (1f - cos((2.0 * PI * n / hannDenom).toFloat()))
                }
            val windowed = monoScratch[n] * hann
            val s = windowed + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        val power = (sPrev * sPrev + sPrev2 * sPrev2 - coeff * sPrev * sPrev2).coerceAtLeast(0f)
        val rms = sqrt(power) * invN * 2.4f
        if (rms < SILENCE_RMS_FLOOR) {
            out[band] = 0f
            continue
        }
        val tilt = 1f + (band.toFloat() / maxBandDenom) * 2.4f
        val compressed = (ln(1f + rms * tilt * 32f) / ln(33f)).coerceIn(0f, 1f)
        out[band] = compressed
    }
    for (band in count until out.size) {
        out[band] = 0f
    }
}

private const val ANALYSIS_SAMPLES = 256
private const val SILENCE_RMS_FLOOR = 0.0012f
private val BAND_FREQS_HZ =
    floatArrayOf(
        55f,
        80f,
        115f,
        165f,
        230f,
        320f,
        450f,
        630f,
        880f,
        1220f,
        1680f,
        2300f,
        3150f,
        4300f,
        5800f,
        7600f,
        9500f,
        11500f,
    )
private val HANN_SCALE =
    FloatArray(ANALYSIS_SAMPLES) { index ->
        0.5f * (1f - cos((2.0 * PI * index / (ANALYSIS_SAMPLES - 1)).toFloat()))
    }

/** Lock-free ping-pong buffer holding the latest 18-band audio spectrum snapshot from AudioSender. */
internal object AudioSpectrumState {
    const val BAND_COUNT = 18
    private const val MIN_PUBLISH_INTERVAL_MS = 33L
    private const val STALE_AFTER_MS = 350L
    private const val AGC_MIN_PEAK = 0.22f
    private const val AGC_DECAY = 0.985f

    private class Snapshot(
        val bands: FloatArray = FloatArray(BAND_COUNT),
        var updatedAtMs: Long = 0L,
    )

    private val lock = Any()
    private val monoScratch = FloatArray(ANALYSIS_SAMPLES)
    private val rawBands = FloatArray(BAND_COUNT)
    private val smoothed = FloatArray(BAND_COUNT)
    private val slotA = Snapshot()
    private val slotB = Snapshot()
    private var agcPeak = AGC_MIN_PEAK

    @Volatile
    private var activeSnapshot = slotA

    @Volatile
    private var lastPublishAtMs = 0L

    fun publishPcm(
        pcm: ByteArray,
        length: Int,
        sampleRate: Int,
        nowMs: Long = SystemClock.elapsedRealtime(),
    ) {
        if (nowMs - lastPublishAtMs < MIN_PUBLISH_INTERVAL_MS && lastPublishAtMs > 0L) return
        synchronized(lock) {
            if (nowMs - lastPublishAtMs < MIN_PUBLISH_INTERVAL_MS && lastPublishAtMs > 0L) return
            lastPublishAtMs = nowMs
            computeSpectrumBands(pcm, length, sampleRate, rawBands, monoScratch)
            val framePeak = rawBands.maxOrNull() ?: 0f
            agcPeak = maxOf(framePeak, agcPeak * AGC_DECAY).coerceAtLeast(AGC_MIN_PEAK)
            for (i in 0 until BAND_COUNT) {
                val raw = rawBands[i]
                val target =
                    if (raw <= 0f) {
                        0f
                    } else {
                        val norm = (raw / agcPeak).coerceIn(0f, 1f)
                        (sqrt(norm) * 0.85f + norm * 0.15f).coerceIn(0f, 1f)
                    }
                val prev = smoothed[i]
                smoothed[i] =
                    if (target >= prev) {
                        prev + (target - prev) * 0.72f
                    } else {
                        prev * 0.62f + target * 0.38f
                    }
            }
            val next = if (activeSnapshot === slotA) slotB else slotA
            smoothed.copyInto(next.bands)
            next.updatedAtMs = nowMs
            activeSnapshot = next
        }
    }

    fun readBands(
        nowMs: Long,
        out: FloatArray,
    ): Boolean {
        val snap = activeSnapshot
        if (snap.updatedAtMs <= 0L || nowMs - snap.updatedAtMs > STALE_AFTER_MS) {
            return false
        }
        val copyCount = minOf(out.size, snap.bands.size)
        for (i in 0 until copyCount) {
            out[i] = snap.bands[i]
        }
        return true
    }

    fun reset() {
        synchronized(lock) {
            lastPublishAtMs = 0L
            agcPeak = AGC_MIN_PEAK
            smoothed.fill(0f)
            slotA.bands.fill(0f)
            slotA.updatedAtMs = 0L
            slotB.bands.fill(0f)
            slotB.updatedAtMs = 0L
            activeSnapshot = slotA
        }
    }
}
