package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.math.sqrt

data class AudioSceneResult(
    val hasSpeech: Boolean = false,
    val audioSceneTag: String = "clean", // clean | wind_noise | laughter | nature | speech
    val displayLabel: String = "",
    val lufsNormGain: Float = 1.0f,      // Auto -14 LUFS broadcast loudness normalization multiplier (0.40..1.40)
    val deadLeadingSec: Float = 0f,      // Leading dead-silence seconds before speech starts (for auto-trim!)
    val exclamationSec: Float = -1f      // v7.0 Full-duration peak vocal exclamation / laughter timestamp!
)

/**
 * 100% On-Device Cinema Audio Intelligence (Real PCM DSP):
 * 1. Environmental Audio Classifier (Wind Noise -> auto-mute, Laughter -> boost, Nature -> warm, Speech -> dialogue)
 * 2. -14 LUFS Broadcast Loudness Normalization (auto-balances quiet & loud clips to uniform cinema volume!)
 * 3. Dead-Silence Leading Trim Detector (detects silent lead-in before voice starts!)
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

            // v7.0 Full-Duration Audio Scan (up to 45s across the video instead of legacy 3s cap!)
            // Captures late laughter, excited exclamations ("哇超美的!"), and voice segments anywhere in clip.
            val maxSamples = sampleRate * 45
            var totalSamples = 0
            var lowEnergySum = 0.0
            var midEnergySum = 0.0
            var highEnergySum = 0.0
            var zeroCrossings = 0
            var prevSample = 0f
            var lpState = 0f
            var lpMidState = 0f
            val alphaLow = 0.05f   // ~250 Hz low-pass (wind rumble + 100Hz hum band)
            val alphaMid = 0.28f   // ~2200 Hz mid-band (human voice/laughter band)

            val chunkEnergies = mutableListOf<Float>()
            val chunkMidEnergies = mutableListOf<Float>()
            // v8.0 16kHz downsampled buffer for real YAMNet (521-class) & Silero VAD neural inference!
            val pcm16k = FloatArray(16000 * 4)
            var pcm16kIdx = 0
            val downsampleStep = (sampleRate / 16000).coerceAtLeast(1)
            var chunkSumSq = 0.0
            var chunkMidSq = 0.0
            var chunkCnt = 0
            val chunkSize = (sampleRate / 20).coerceAtLeast(512) // 50ms windows

            val info = MediaCodec.BufferInfo()
            var sawInputEOS = false
            var loops = 0
            while (totalSamples < maxSamples && loops < 1600) {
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
                            chunkMidSq += mid * mid
                            if (totalSamples % downsampleStep == 0 && pcm16kIdx < pcm16k.size) {
                                pcm16k[pcm16kIdx++] = s
                            }
                            chunkCnt++
                            if (chunkCnt >= chunkSize) {
                                chunkEnergies.add(sqrt((chunkSumSq / chunkCnt).toFloat()))
                                chunkMidEnergies.add(sqrt((chunkMidSq / chunkCnt).toFloat()))
                                chunkSumSq = 0.0
                                chunkMidSq = 0.0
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

            // Broadcast -14 LUFS Loudness Normalization (target RMS ~ 0.16f)
            val lufsGain = if (rms >= 0.015f) (0.16f / rms).coerceIn(0.45f, 1.38f) else 1.0f

            // Detect leading dead silence before voice/sound kicks in (for auto-trimming awkward silent starts!)
            val firstActiveIdx = chunkEnergies.indexOfFirst { it >= rms * 0.45f && it >= 0.02f }
            val deadLeading = if (firstActiveIdx in 6..30) firstActiveIdx * 0.05f else 0f

            // v7.0 Exclamation / Peak Vocal Emotion Detector (scans full clip for sudden voice/laughter burst!)
            val meanMid = chunkMidEnergies.average().toFloat().coerceAtLeast(1e-4f)
            val peakMidIdx = chunkMidEnergies.indices.maxByOrNull { chunkMidEnergies[it] } ?: -1
            val exclamationSec = if (peakMidIdx >= 0 && chunkMidEnergies[peakMidIdx] >= meanMid * 1.85f && chunkMidEnergies[peakMidIdx] >= 0.045f && midRatio >= 0.28f) {
                (peakMidIdx * 0.05f)
            } else -1f

            val meanChunk = chunkEnergies.average().toFloat().coerceAtLeast(1e-4f)
            val stdChunk = sqrt(chunkEnergies.map { (it - meanChunk) * (it - meanChunk) }.average().toFloat())
            val modIndex = stdChunk / meanChunk

            // v8.0 Fuse Real On-Device YAMNet (521 classes) + Silero VAD ONNX neural predictions!
            val pcmSlice = if (pcm16kIdx >= 3200) pcm16k.copyOf(pcm16kIdx) else FloatArray(0)
            val yamnet = if (pcmSlice.size >= 3200) OnDeviceNeuralSuite.classifyAudioYamnet(context, pcmSlice, 16000) else OnDeviceNeuralSuite.YamnetResult()
            val vadProb = if (pcmSlice.size >= 1024) OnDeviceNeuralSuite.estimateSpeechProbVad(context, pcmSlice.copyOfRange(pcmSlice.size / 3, pcmSlice.size / 3 + 512)) else null

            if (yamnet.hasWind || (rms >= 0.085f && lowRatio >= 0.72f && zcr < 0.06f)) {
                return AudioSceneResult(false, "wind_noise", "💨風切降噪", 0.08f, deadLeading, -1f)
            }
            if (yamnet.hasLaughter || (rms >= 0.055f && midRatio >= 0.34f && modIndex >= 0.68f && highRatio >= 0.14f)) {
                return AudioSceneResult(true, "laughter", "😄歡笑聲(YAMNet)", lufsGain, deadLeading, exclamationSec)
            }
            if (yamnet.hasSpeech || (vadProb != null && vadProb >= 0.55f) || (rms >= 0.032f && midRatio >= 0.36f && modIndex in 0.38f..0.78f)) {
                return AudioSceneResult(true, "speech", "🗣️人聲(VAD)", lufsGain, deadLeading, exclamationSec)
            }
            if (yamnet.hasNature || (rms >= 0.025f && modIndex <= 0.34f && highRatio >= 0.16f)) {
                return AudioSceneResult(false, "nature", "🌊自然環境音(YAMNet)", lufsGain, deadLeading, -1f)
            }
            AudioSceneResult(false, "clean", "", lufsGain, deadLeading, exclamationSec)
        } catch (_: Exception) {
            AudioSceneResult()
        } finally {
            try { codec?.stop(); codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }
}
