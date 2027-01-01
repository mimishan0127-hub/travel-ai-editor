package com.travelaieditor.nativeapp.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.min

/**
 * Real-time PCM Audio Envelope Processor for Media3 Transformer:
 * Applies accurate volume gain, smooth fade-in ramp, and smooth fade-out ramp
 * to both background music and original video audio tracks!
 */
@UnstableApi
class EnvelopeAudioProcessor(
    private val gain: Float,
    private val fadeInSec: Float,
    private val fadeOutSec: Float,
    private val totalDurationSec: Float,
    private val highPassWindFilter: Boolean = false, // 120Hz High-Pass DSP filter to cut outdoor wind roar!
    private val duckWindows: List<Pair<Float, Float>> = emptyList(), // v7.0 Smooth sidechain ducking windows (startSec, endSec)
    private val duckAttenuation: Float = 0.56f       // Gentle -5dB music dip during speech/laughter/exclamations
) : BaseAudioProcessor() {

    private var processedFrames: Long = 0L
    private var prevIn = FloatArray(8)
    private var prevOut = FloatArray(8)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        processedFrames = 0L
        prevIn.fill(0f)
        prevOut.fill(0f)
    }

    override fun onReset() {
        processedFrames = 0L
        prevIn.fill(0f)
        prevOut.fill(0f)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - pos
        if (size <= 0) return

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(1).toFloat()
        val safeTotal = totalDurationSec.coerceAtLeast(0.2f)
        // v7.0 Anti-Pop Micro-Crossfade: enforce >= 35ms edge taper to eliminate cut clicks/pops!
        val effFadeIn = min(fadeInSec.coerceAtLeast(0.035f), safeTotal * 0.45f)
        val effFadeOut = min(fadeOutSec.coerceAtLeast(0.035f), safeTotal * 0.45f)
        // 120Hz RC High-Pass coefficient: alpha = RC / (RC + dt)
        val rc = 1f / (2f * Math.PI.toFloat() * 120f)
        val dt = 1f / sampleRate
        val hpAlpha = rc / (rc + dt)
        val out = replaceOutputBuffer(size)

        val safeGain = if (gain.isFinite()) gain.coerceIn(0f, 4f) else 1f
        val frameBytes = channels * 2
        var i = pos
        while (i + frameBytes <= limit) {
            val frameIdx = processedFrames
            val tSec = frameIdx / sampleRate

            var env = safeGain
            if (effFadeIn > 0.01f && tSec < effFadeIn) {
                val r = (tSec / effFadeIn).coerceIn(0f, 1f)
                env *= r * (2f - r) // Smooth ease-out fade-in
            }
            if (effFadeOut > 0.01f) {
                val remain = (safeTotal - tSec).coerceAtLeast(0f)
                if (remain < effFadeOut) {
                    val r = (remain / effFadeOut).coerceIn(0f, 1f)
                    // v7.0 Logarithmic-feel perceptual fade-out curve
                    env *= r * r
                }
            }
            // v7.0 Smooth Sidechain Ducking (0.30s gentle ramp-down, 0.50s gentle ramp-up)
            if (duckWindows.isNotEmpty()) {
                var duckMul = 1.0f
                for (w in duckWindows) {
                    val s = w.first
                    val e = w.second
                    if (!s.isFinite() || !e.isFinite() || e <= s) continue
                    when {
                        tSec in s..e -> duckMul = min(duckMul, duckAttenuation)
                        tSec in (s - 0.30f)..s -> {
                            val p = ((tSec - (s - 0.30f)) / 0.30f).coerceIn(0f, 1f)
                            duckMul = min(duckMul, 1f - (1f - duckAttenuation) * p)
                        }
                        tSec in e..(e + 0.50f) -> {
                            val p = ((tSec - e) / 0.50f).coerceIn(0f, 1f)
                            duckMul = min(duckMul, duckAttenuation + (1f - duckAttenuation) * p)
                        }
                    }
                }
                env *= duckMul
            }

            // Apply optional 120Hz Wind High-Pass DSP + smooth envelope + soft true-peak limiter (-1 dBTP)
            for (ch in 0 until channels) {
                if (i + 1 >= limit) break
                val lo = inputBuffer.get(i).toInt() and 0xFF
                val hi = inputBuffer.get(i + 1).toInt()
                val rawSample = ((hi shl 8) or lo).toFloat()
                val filtered = if (highPassWindFilter && ch < prevIn.size) {
                    val y = hpAlpha * (prevOut[ch] + rawSample - prevIn[ch])
                    prevIn[ch] = rawSample
                    prevOut[ch] = y
                    y
                } else rawSample
                var v = filtered * env
                if (!v.isFinite()) v = 0f
                // Soft-knee limiter above 29200 (~-1 dBTP) to prevent harsh digital clipping
                val knee = 29200f
                if (v > knee) v = knee + (v - knee) / (1f + (v - knee) / 3500f)
                else if (v < -knee) v = -knee + (v + knee) / (1f + (-v - knee) / 3500f)
                val scaled = v.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.put((scaled and 0xFF).toByte())
                out.put(((scaled shr 8) and 0xFF).toByte())
                i += 2
            }
            processedFrames++
        }

        inputBuffer.position(min(i, limit))
        out.flip()
    }
}
