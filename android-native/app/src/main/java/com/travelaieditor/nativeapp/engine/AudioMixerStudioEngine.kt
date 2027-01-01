package com.travelaieditor.nativeapp.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.travelaieditor.nativeapp.model.MusicItem
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * v11.0 Standalone Audio Mixer & AI Medley Studio (100% Offline, Real LAME .mp3 Export):
 * 1. Batch-imports up to 10 audio tracks and runs MusicAnalyzerV7 (BPM, energy curve, drop/climax, vocal gaps).
 * 2. AI DJ Energy-Arc Ordering: Warm-Up (gentle) -> Rising Groove -> Peak Climax -> Smooth Outro!
 * 3. Smart Highlight Trimming: automatically picks each track's cleanest chorus/climax segment avoiding mid-vocal cuts.
 * 4. Studio Equal-Power Cosine Crossfade (1.5s) + Soft-Clip Limiter -> genuine standard 192kbps Stereo .mp3!
 */
object AudioMixerStudioEngine {

    data class MixTrackClip(
        val id: String,
        val musicItem: MusicItem,
        val startSec: Float,
        val endSec: Float,
        val gain: Float = 1.0f,
        val avgEnergy: Float = 0.5f,
        val roleTag: String = "主歌推進"
    ) {
        val durationSec: Float get() = (endSec - startSec).coerceAtLeast(3f)
    }

    data class ExportMp3Result(
        val success: Boolean,
        val outputUri: Uri? = null,
        val displayName: String = "",
        val totalDurationSec: Float = 0f,
        val sizeKb: Int = 0,
        val error: String = ""
    )

    /**
     * AI DJ Energy-Arc Sorter & Highlight Slicer for up to 10 tracks:
     * Orders tracks smoothly (Intro Calm -> Rising BPM/Energy -> Peak Climax -> Warm Outro)
     * and slices each track's golden chorus/highlight window snapped to nearest downbeat/vocal gap!
     */
    fun autoArrangeMedley(
        items: List<MusicItem>,
        perTrackTargetSec: Float = 22f
    ): List<MixTrackClip> {
        if (items.isEmpty()) return emptyList()
        val capped = items.take(10)

        val scored = capped.map { item ->
            val avgE = item.energyCurve.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.5f
            val peakE = item.energyCurve.maxOrNull() ?: 0.6f
            val energyRank = avgE * 0.6f + peakE * 0.4f + (item.bpm.coerceIn(70f, 170f) - 70f) / 400f
            item to energyRank
        }.sortedBy { it.second }

        // Build DJ Energy Arc: [Gentle Opener, Rising..., Peak Climax at ~70%, Calm Outro]
        val ordered = if (scored.size >= 4) {
            val opener = scored.first()
            val outro = scored[1]
            val peak = scored.last()
            val mid = scored.subList(2, scored.lastIndex)
            val arc = mutableListOf<Pair<MusicItem, Float>>()
            arc.add(opener)
            val splitIdx = (mid.size * 0.7f).toInt().coerceIn(0, mid.size)
            arc.addAll(mid.take(splitIdx))
            arc.add(peak)
            arc.addAll(mid.drop(splitIdx).reversed())
            arc.add(outro)
            arc
        } else {
            scored
        }

        return ordered.mapIndexed { idx, (item, eRank) ->
            val span = perTrackTargetSec.coerceIn(8f, item.durationSec.coerceAtLeast(8f))
            // Center around dropSec (chorus) for peak/mid tracks, or start cleanly near introEndSec for opener
            val rawStart = when {
                idx == 0 -> min(item.introEndSec.coerceAtLeast(0f), (item.durationSec - span).coerceAtLeast(0f))
                idx == ordered.lastIndex -> max(0f, item.outroStartSec - span * 0.65f).coerceAtMost((item.durationSec - span).coerceAtLeast(0f))
                else -> (item.dropSec - span * 0.35f).coerceIn(0f, (item.durationSec - span).coerceAtLeast(0f))
            }
            // Snap start to nearest strongDownbeat or vocal_gap for musical perfection!
            val snappedStart = (item.strongDownbeats + item.cutCues.filter { it.kind == "vocal_gap" }.map { it.timeSec })
                .minByOrNull { kotlin.math.abs(it - rawStart) }
                ?.takeIf { kotlin.math.abs(it - rawStart) <= 2.5f && it + 6f <= item.durationSec }
                ?: rawStart
            val endSec = (snappedStart + span).coerceAtMost(item.durationSec)
            val role = when {
                idx == 0 -> "🌅 暖場開場"
                idx == ordered.lastIndex -> "🌙 餘韻收尾"
                eRank == scored.last().second -> "🔥 全場最高潮"
                else -> "🎵 動感串接"
            }
            MixTrackClip(
                id = "${item.id}_$idx",
                musicItem = item,
                startSec = (snappedStart * 10f).toInt() / 10f,
                endSec = (endSec * 10f).toInt() / 10f,
                gain = 1.0f,
                avgEnergy = eRank.coerceIn(0f, 1f),
                roleTag = role
            )
        }
    }

    /**
     * Merges up to 10 MixTrackClips with Equal-Power Cosine Crossfade and encodes a genuine 192kbps Stereo .mp3!
     */
    suspend fun mergeAndExportMp3(
        context: Context,
        tracks: List<MixTrackClip>,
        crossfadeSec: Float = 1.5f,
        outputTitle: String = "TravelAI_Medley",
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ExportMp3Result = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext ExportMp3Result(false, error = "請先匯入至少 1 首音檔")
        try {
            val sampleRate = 44100
            val channels = 2
            val xfadeFrames = (crossfadeSec.coerceIn(0f, 4f) * sampleRate).toInt()

            // 1. Decode each track slice into normalized 44.1kHz Stereo FloatArray (interleaved L, R)
            val decodedTracks = mutableListOf<FloatArray>()
            tracks.forEachIndexed { idx, tr ->
                onProgress((idx.toFloat() / (tracks.size + 1)) * 0.55f, "正在解碼第 ${idx + 1}/${tracks.size} 首：${tr.musicItem.displayName}")
                val pcm = decodeAudioSliceToStereo441k(context, tr.musicItem.uri, tr.startSec, tr.endSec, tr.gain)
                if (pcm.isNotEmpty()) decodedTracks.add(pcm)
            }
            if (decodedTracks.isEmpty()) {
                return@withContext ExportMp3Result(false, error = "音檔解碼失敗，請確認檔案格式與權限")
            }

            // 2. Mix with Equal-Power Cosine Crossfade + Gentle Intro/Outro Fade + Soft-Clip Limiter
            onProgress(0.62f, "正在進行等功率交叉淡入淡出混音...")
            val mixed = mixTracksWithCrossfade(decodedTracks, xfadeFrames, sampleRate)
            val totalSec = mixed.size / (channels * sampleRate.toFloat())

            // 3. Encode 16-bit Stereo PCM -> Genuine Standard 192kbps .mp3 via Pure-Java LAME (jump3r)!
            onProgress(0.75f, "正在編碼標準 192kbps MP3 音檔...")
            val pcm16Bytes = floatStereoToPcm16Le(mixed)
            val mp3Bytes = encodePcm16ToMp3(pcm16Bytes, sampleRate, channels, bitRateKbps = 192)

            // 4. Save to Music/TravelAIStudio/<title>.mp3 via MediaStore (Android 10+) or Files
            onProgress(0.92f, "正在寫入手機音樂庫...")
            val safeName = outputTitle.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").ifBlank { "TravelAI_Medley" }
            val fileName = "${safeName}_${System.currentTimeMillis() % 10000}.mp3"
            val outUri = saveMp3ToMusicLibrary(context, fileName, mp3Bytes)
            onProgress(1f, "MP3 合併匯出完成！")
            ExportMp3Result(
                success = outUri != null,
                outputUri = outUri,
                displayName = fileName,
                totalDurationSec = totalSec,
                sizeKb = mp3Bytes.size / 1024,
                error = if (outUri == null) "寫入音樂庫失敗" else ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            ExportMp3Result(false, error = e.message ?: "MP3 匯出失敗")
        }
    }

    /** Pure-Kotlin Equal-Power Cosine Crossfade + Soft-Clip Limiter (also directly unit-testable on JVM!). */
    fun mixTracksWithCrossfade(tracks: List<FloatArray>, xfadeFrames: Int, sampleRate: Int = 44100): FloatArray {
        if (tracks.isEmpty()) return FloatArray(0)
        val ch = 2
        val effectiveXfade = xfadeFrames.coerceAtLeast(0)
        var totalFrames = tracks[0].size / ch
        for (i in 1 until tracks.size) {
            val f = tracks[i].size / ch
            val overlap = min(effectiveXfade, min(totalFrames / 2, f / 2))
            totalFrames += (f - overlap)
        }
        val out = FloatArray(totalFrames * ch)
        var cursorFrame = 0
        tracks.forEachIndexed { idx, buf ->
            val frames = buf.size / ch
            val overlap = if (idx == 0) 0 else min(effectiveXfade, min(cursorFrame / 2, frames / 2))
            val startFrame = (cursorFrame - overlap).coerceAtLeast(0)
            for (f in 0 until frames) {
                val dst = startFrame + f
                if (dst >= totalFrames) break
                val wIn = if (idx > 0 && f < overlap) sin((f.toFloat() / max(1, overlap)) * (PI * 0.5)).toFloat() else 1f
                val wPrev = if (idx > 0 && f < overlap) cos((f.toFloat() / max(1, overlap)) * (PI * 0.5)).toFloat() else 1f
                val lIdx = dst * ch
                val rIdx = lIdx + 1
                if (idx > 0 && f < overlap) {
                    out[lIdx] = out[lIdx] * wPrev + buf[f * ch] * wIn
                    out[rIdx] = out[rIdx] * wPrev + buf[f * ch + 1] * wIn
                } else {
                    out[lIdx] = buf[f * ch]
                    out[rIdx] = buf[f * ch + 1]
                }
            }
            cursorFrame = startFrame + frames
        }
        val validFrames = cursorFrame.coerceIn(0, totalFrames)
        // v16.7 Gentle 0.4s intro fade-in & 1.2s outro fade-out + continuous soft-knee limiter (zero 0.92 step click!)
        val fadeInF = min(validFrames / 4, (sampleRate * 0.4f).toInt())
        val fadeOutF = min(validFrames / 3, (sampleRate * 1.2f).toInt())
        fun softKneeLimit(x: Float): Float {
            val knee = 0.90f
            val a = kotlin.math.abs(x)
            if (a <= knee) return x
            val sign = if (x >= 0f) 1f else -1f
            return sign * (knee + (1f - knee) * tanh(((a - knee) / (1f - knee)).toDouble()).toFloat())
        }
        for (f in 0 until validFrames) {
            var env = 1f
            if (f < fadeInF) env *= (f.toFloat() / max(1, fadeInF))
            if (f >= validFrames - fadeOutF) env *= ((validFrames - 1 - f).toFloat() / max(1, fadeOutF)).coerceAtLeast(0f)
            val l = out[f * ch] * env
            val r = out[f * ch + 1] * env
            out[f * ch] = softKneeLimit(l)
            out[f * ch + 1] = softKneeLimit(r)
        }
        return if (validFrames == totalFrames) out else out.copyOf(validFrames * ch)
    }

    /**
     * Encodes raw 16-bit Little-Endian Stereo PCM into genuine standard MP3 bytes using
     * 100% pure-Java LAME (`de.sciss.jump3r.mp3.Lame`) with ZERO `javax.sound.sampled` dependency
     * so it runs natively on both Android ART and JVM unit tests!
     */
    fun encodePcm16ToMp3(pcm16Le: ByteArray, sampleRate: Int = 44100, channels: Int = 2, bitRateKbps: Int = 192): ByteArray {
        val lame = Lame()
        val ga = GainAnalysis()
        val bs = BitStream()
        val p = Presets()
        val qupvt = QuantizePVT()
        val qu = Quantize()
        val vbr = VBRTag()
        val ver = Version()
        val id3 = ID3Tag()
        val rv = Reservoir()
        val tak = Takehiro()
        val mpg = MPGLib()
        val intf = Interface()
        val common = Common()

        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        p.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)

        val gfp = lame.lame_init()
        gfp.num_channels = channels.coerceIn(1, 2)
        gfp.in_samplerate = sampleRate
        gfp.out_samplerate = sampleRate
        gfp.brate = bitRateKbps
        gfp.quality = 5
        gfp.mode = if (gfp.num_channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        gfp.bWriteVbrTag = false
        gfp.write_id3tag_automatic = false
        lame.lame_init_params(gfp)

        val out = ByteArrayOutputStream()
        val chunkFrames = 1152
        val leftBuf = IntArray(chunkFrames)
        val rightBuf = IntArray(chunkFrames)
        val mp3Buf = ByteArray(16384)
        val bytesPerFrame = gfp.num_channels * 2
        val totalFrames = pcm16Le.size / bytesPerFrame
        var frameIdx = 0

        while (frameIdx < totalFrames) {
            val n = min(chunkFrames, totalFrames - frameIdx)
            for (i in 0 until n) {
                val base = (frameIdx + i) * bytesPerFrame
                val loL = pcm16Le[base].toInt() and 0xFF
                val hiL = pcm16Le[base + 1].toInt()
                val sampleL = ((hiL shl 8) or loL).toShort().toInt()
                leftBuf[i] = sampleL shl 16
                if (gfp.num_channels == 2) {
                    val loR = pcm16Le[base + 2].toInt() and 0xFF
                    val hiR = pcm16Le[base + 3].toInt()
                    val sampleR = ((hiR shl 8) or loR).toShort().toInt()
                    rightBuf[i] = sampleR shl 16
                } else {
                    rightBuf[i] = leftBuf[i]
                }
            }
            val written = lame.lame_encode_buffer_int(gfp, leftBuf, rightBuf, n, mp3Buf, 0, mp3Buf.size)
            if (written > 0) out.write(mp3Buf, 0, written)
            frameIdx += n
        }
        val flushed = lame.lame_encode_flush(gfp, mp3Buf, 0, mp3Buf.size)
        if (flushed > 0) out.write(mp3Buf, 0, flushed)
        lame.lame_close(gfp)
        return out.toByteArray()
    }

    fun floatStereoToPcm16Le(samples: FloatArray): ByteArray {
        val bb = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val v = (s.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            bb.putShort(v)
        }
        return bb.array()
    }

    private fun decodeAudioSliceToStereo441k(
        context: Context,
        uri: Uri,
        startSec: Float,
        endSec: Float,
        gain: Float
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    trackIdx = i; format = f; break
                }
            }
            if (trackIdx < 0 || format == null) return FloatArray(0)
            extractor.selectTrack(trackIdx)
            var srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            var srcCh = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val startUs = (startSec * 1_000_000f).toLong().coerceAtLeast(0L)
            val endUs = (endSec * 1_000_000f).toLong().coerceAtLeast(startUs + 1_000_000L)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val targetRate = 44100
            val estFrames = (((endSec - startSec).coerceAtLeast(1f)) * targetRate).toInt() + 8192
            val outList = FloatArray(estFrames * 2)
            var outFrames = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var ratio = srcRate.toDouble() / targetRate.toDouble()
            var fracPos = 0.0

            while (!outputDone && outFrames < estFrames - 2048) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val sz = extractor.readSampleData(inBuf, 0)
                        val pts = extractor.sampleTime
                        if (sz < 0 || pts > endUs) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, pts, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        ratio = srcRate.toDouble() / targetRate.toDouble()
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcCh = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                } else if (outIdx >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    if (info.size > 0 && info.presentationTimeUs >= startUs - 50_000L) {
                        val ob = codec.getOutputBuffer(outIdx)
                        if (ob == null) {
                            codec.releaseOutputBuffer(outIdx, false)
                            continue
                        }
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val shorts = ShortArray(info.size / 2)
                        ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                        val srcFrames = shorts.size / srcCh
                        if (srcFrames > 0) {
                            // v16.7 Phase-continuous linear interpolation resampler (fixes 48kHz click & mono gain² bug!)
                            var pos = fracPos
                            while (pos < srcFrames && outFrames < estFrames) {
                                val sf0 = pos.toInt().coerceIn(0, srcFrames - 1)
                                val sf1 = min(sf0 + 1, srcFrames - 1)
                                val frac = (pos - sf0).toFloat()
                                val l0 = shorts[sf0 * srcCh] / 32768f
                                val l1 = shorts[sf1 * srcCh] / 32768f
                                val l = (l0 + (l1 - l0) * frac) * gain
                                val r = if (srcCh >= 2) {
                                    val r0 = shorts[sf0 * srcCh + 1] / 32768f
                                    val r1 = shorts[sf1 * srcCh + 1] / 32768f
                                    (r0 + (r1 - r0) * frac) * gain
                                } else l
                                outList[outFrames * 2] = l
                                outList[outFrames * 2 + 1] = r
                                outFrames++
                                pos += ratio
                            }
                            fracPos = (pos - srcFrames).coerceAtLeast(0.0)
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
            return outList.copyOf(outFrames * 2)
        } catch (_: Exception) {
            return FloatArray(0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun saveMp3ToMusicLibrary(context: Context, fileName: String, mp3Bytes: ByteArray): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/TravelAIStudio")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                context.contentResolver.openOutputStream(uri)?.use { it.write(mp3Bytes) }
                    ?: throw java.io.IOException("Failed to open audio output stream")
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                uri
            } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "TravelAIStudio").apply { mkdirs() }
            val file = File(dir, fileName)
            FileOutputStream(file).use { it.write(mp3Bytes) }
            Uri.fromFile(file)
        }
    }
}
