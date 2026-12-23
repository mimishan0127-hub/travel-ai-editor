package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.math.abs
import kotlin.math.sqrt

data class AudioSceneResult(
    val hasSpeech: Boolean = false,
    val audioSceneTag: String = "clean", // clean | wind_noise | laughter | nature | speech
    val displayLabel: String = ""
)

/**
 * 100% On-Device Environmental Audio Classifier (Real PCM Spectral & Envelope DSP):
 * Classifies real video audio tracks into:
 * - wind_noise (風切雜音 -> auto-mutes ONLY that windy clip!)
 * - laughter   (笑聲／歡呼 -> boosts highlight score & original audio!)
 * - nature     (海浪／自然環境音 -> preserves warm ambient sound!)
 * - speech     (清晰人聲 -> prioritizes dialogue volume!)
 * - clean      (一般乾淨音軌)
 */
object OnDeviceAudioAI {

    fun classifyVideoAudio(context: Context, uri: Uri): AudioSceneResult {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return AudioSceneResult()
            extractor.selectTrack(audioTrack)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return AudioSceneResult()
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            // Sample ~3.5 seconds of PCM from the video's audio track
            val maxSamples = sampleRate * 3
            var totalSamples = 0
            var lowEnergySum = 0.0
            var midEnergySum = 0.0
            var highEnergySum = 0.0
            var zeroCrossings = 0
            var prevSample = 0f
            var lpState = 0f
            var lpMidState = 0f
            val alphaLow = 0.05f   // ~250 Hz low-pass (wind rumble band)
            val alphaMid = 0.28f   // ~2200 Hz mid-band (human voice/laughter band)

            val chunkEnergies = mutableListOf<Float>()
            var chunkSumSq = 0.0
            var chunkCnt = 0
            val chunkSize = (sampleRate / 20).coerceAtLeast(512) // 50ms windows

            val info = MediaCodec.BufferInfo()
            var sawInputEOS = false
            var loops = 0
            while (totalSamples < maxSamples && loops < 120) {
                loops++
                if (!sawInputEOS) {
                    val inIdx = codec.dequeueInputBuffer(4000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: break
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEOS = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 4000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val step = 2 * channels.coerceAtLeast(1)
                        var p = info.offset
                        while (p + 1 < info.offset + info.size && totalSamples < maxSamples) {
                            val lo = outBuf.get(p).toInt() and 0xFF
                            val hi = outBuf.get(p + 1).toInt()
                            val s = ((hi shl 8) or lo) / 32768f
                            if ((s >= 0f && prevSample < 0f) || (s < 0f && prevSample >= 0f)) zeroCrossings++
                            prevSample = s

                            lpState += alphaLow * (s - lpState)
                            lpMidState += alphaMid * (s - lpMidState)
                            val low = lpState
                            val mid = lpMidState - lpState
                            val high = s - lpMidState

                            lowEnergySum += low * low
                            midEnergySum += mid * mid
                            highEnergySum += high * high

                            chunkSumSq += s * s
                            chunkCnt++
                            if (chunkCnt >= chunkSize) {
                                chunkEnergies.add(sqrt((chunkSumSq / chunkCnt).toFloat()))
                                chunkSumSq = 0.0
                                chunkCnt = 0
                            }
                            totalSamples++
                            p += step
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }

            if (totalSamples < 4000 || chunkEnergies.size < 6) return AudioSceneResult()

            val totalE = (lowEnergySum + midEnergySum + highEnergySum).coerceAtLeast(1e-6)
            val rms = sqrt((totalE / totalSamples).toFloat())
            val lowRatio = (lowEnergySum / totalE).toFloat()
            val midRatio = (midEnergySum / totalE).toFloat()
            val highRatio = (highEnergySum / totalE).toFloat()
            val zcr = zeroCrossings.toFloat() / totalSamples

            val meanChunk = chunkEnergies.average().toFloat().coerceAtLeast(1e-4f)
            val stdChunk = sqrt(chunkEnergies.map { (it - meanChunk) * (it - meanChunk) }.average().toFloat())
            val modIndex = stdChunk / meanChunk // High for rhythmic laughter/speech, low for steady ocean/ambient

            // 1. Severe Wind Noise: loud low-frequency rumble (>72% low band) + high RMS + low ZCR
            if (rms >= 0.085f && lowRatio >= 0.72f && zcr < 0.06f) {
                return AudioSceneResult(hasSpeech = false, audioSceneTag = "wind_noise", displayLabel = "💨風切降噪")
            }
            // 2. Laughter / Cheering: lively mid+high bursts with strong amplitude modulation
            if (rms >= 0.055f && midRatio >= 0.34f && modIndex >= 0.68f && highRatio >= 0.14f) {
                return AudioSceneResult(hasSpeech = true, audioSceneTag = "laughter", displayLabel = "😄歡笑聲")
            }
            // 3. Clear Human Speech: strong mid voice band with natural syllable modulation
            if (rms >= 0.032f && midRatio >= 0.36f && modIndex in 0.38f..0.78f) {
                return AudioSceneResult(hasSpeech = true, audioSceneTag = "speech", displayLabel = "🗣️人聲")
            }
            // 4. Nature / Ocean / Waterfall Ambient: smooth steady broadband sound
            if (rms >= 0.025f && modIndex <= 0.34f && highRatio >= 0.16f) {
                return AudioSceneResult(hasSpeech = false, audioSceneTag = "nature", displayLabel = "🌊自然環境音")
            }
            AudioSceneResult(hasSpeech = false, audioSceneTag = "clean", displayLabel = "")
        } catch (_: Exception) {
            AudioSceneResult()
        } finally {
            try { codec?.stop(); codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }
}
