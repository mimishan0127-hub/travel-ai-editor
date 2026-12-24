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
    private val highPassWindFilter: Boolean = false // 120Hz High-Pass DSP filter to cut outdoor wind roar!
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
        val effFadeIn = min(fadeInSec, safeTotal * 0.45f)
        val effFadeOut = min(fadeOutSec, safeTotal * 0.45f)
        // 120Hz RC High-Pass coefficient: alpha = RC / (RC + dt)
        val rc = 1f / (2f * Math.PI.toFloat() * 120f)
        val dt = 1f / sampleRate
        val hpAlpha = rc / (rc + dt)
        val out = replaceOutputBuffer(size)

        var i = pos
        while (i + 1 < limit) {
            val frameIdx = processedFrames
            val tSec = frameIdx / sampleRate

            var env = gain
            if (effFadeIn > 0.04f && tSec < effFadeIn) {
                env *= (tSec / effFadeIn).coerceIn(0f, 1f)
            }
            if (effFadeOut > 0.04f) {
                val remain = (safeTotal - tSec).coerceAtLeast(0f)
                if (remain < effFadeOut) {
                    env *= (remain / effFadeOut).coerceIn(0f, 1f)
                }
            }

            // Apply optional 120Hz Wind High-Pass DSP + smooth envelope to all channels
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
                val scaled = (filtered * env).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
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
