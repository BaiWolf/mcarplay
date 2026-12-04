package com.mcarplay.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AudioSpectrumStateTest {
    @Test
    fun computeSpectrumBandsReturnsZerosForSilenceAndSeparatesLowVsHighFrequencies() {
        val sampleRate = 48_000
        val frames = 256
        val silence = ByteArray(frames * 4)
        val silenceBands = FloatArray(AudioSpectrumState.BAND_COUNT)
        computeSpectrumBands(silence, silence.size, sampleRate, silenceBands)
        assertTrue(silenceBands.all { it == 0f })

        val lowSine = sineStereoPcm(freqHz = 250f, frames = frames, sampleRate = sampleRate)
        val lowBands = FloatArray(AudioSpectrumState.BAND_COUNT)
        computeSpectrumBands(lowSine, lowSine.size, sampleRate, lowBands)
        val lowPeakIndex = lowBands.indices.maxByOrNull { lowBands[it] } ?: -1
        assertTrue("Expected lowPeakIndex in 0..6, was $lowPeakIndex", lowPeakIndex in 0..6)
        assertTrue(lowBands[lowPeakIndex] > 0.25f)

        val highSine = sineStereoPcm(freqHz = 4000f, frames = frames, sampleRate = sampleRate)
        val highBands = FloatArray(AudioSpectrumState.BAND_COUNT)
        computeSpectrumBands(highSine, highSine.size, sampleRate, highBands)
        val highPeakIndex = highBands.indices.maxByOrNull { highBands[it] } ?: -1
        assertTrue("Expected highPeakIndex >= 11, was $highPeakIndex", highPeakIndex >= 11)
        assertTrue(highBands[highPeakIndex] > 0.25f)
    }

    @Test
    fun computeSpectrumBandsHandlesLargeAudioSenderBuffersWithoutHighFreqAliasing() {
        val sampleRate = 48_000
        val largeFrames = 1920
        val highSine = sineStereoPcm(freqHz = 6000f, frames = largeFrames, sampleRate = sampleRate)
        val bands = FloatArray(AudioSpectrumState.BAND_COUNT)
        computeSpectrumBands(highSine, highSine.size, sampleRate, bands)
        val peakIndex = bands.indices.maxByOrNull { bands[it] } ?: -1
        assertTrue("Expected peakIndex >= 13 for 6kHz in 1920-frame buffer, was $peakIndex", peakIndex >= 13)
        assertTrue("Expected strong high-band energy > 0.35f, was ${bands[peakIndex]}", bands[peakIndex] > 0.35f)
    }

    @Test
    fun publishPcmLiftsQuietMusicViaAgcAndHonorsFreshnessWindowAndReset() {
        AudioSpectrumState.reset()
        val quietPcm = sineStereoPcm(freqHz = 500f, frames = 512, sampleRate = 48_000, amplitude = 1800)
        val out = FloatArray(AudioSpectrumState.BAND_COUNT)

        assertFalse(AudioSpectrumState.readBands(nowMs = 1_000L, out = out))

        AudioSpectrumState.publishPcm(quietPcm, quietPcm.size, 48_000, nowMs = 1_000L)
        assertTrue(AudioSpectrumState.readBands(nowMs = 1_100L, out = out))
        val peak = out.maxOrNull() ?: 0f
        assertTrue("Expected AGC-lifted peak > 0.35f, was $peak", peak > 0.35f)

        // Beyond 350 ms freshness window -> stale
        assertFalse(AudioSpectrumState.readBands(nowMs = 1_400L, out = out))

        AudioSpectrumState.reset()
        assertFalse(AudioSpectrumState.readBands(nowMs = 1_100L, out = out))
        assertEquals(18, AudioSpectrumState.BAND_COUNT)
    }

    private fun sineStereoPcm(
        freqHz: Float,
        frames: Int,
        sampleRate: Int,
        amplitude: Int = 20_000,
    ): ByteArray {
        val pcm = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val sample = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude.toDouble()).toInt().toShort()
            val lo = (sample.toInt() and 0xff).toByte()
            val hi = ((sample.toInt() ushr 8) and 0xff).toByte()
            val base = i * 4
            pcm[base] = lo
            pcm[base + 1] = hi
            pcm[base + 2] = lo
            pcm[base + 3] = hi
        }
        return pcm
    }
}
