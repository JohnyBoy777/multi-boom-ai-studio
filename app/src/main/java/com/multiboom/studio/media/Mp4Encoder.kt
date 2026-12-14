package com.multiboom.studio.media

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Кодирование MP4 (H.264 + AAC) системными аппаратными кодеками Android (MediaCodec + MediaMuxer).
 * Не требует FFmpeg и сторонних библиотек.
 */
class Mp4Encoder(private val out: File, private val width: Int, private val height: Int, private val fps: Int, private val bitrate: Int) {

    private class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)

    fun encode(
        totalFrames: Int,
        pcm: ShortArray,
        renderFrame: (Int) -> Bitmap,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val (audioFormat, audioSamples) = encodeAudio(pcm)
        out.parentFile?.mkdirs()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: Exception) {
            codec.release(); muxer.release()
            throw IllegalStateException("Видеокодек телефона не поддерживает ${width}×${height}. Выберите 720p в настройках качества.", e)
        }
        codec.start()
        val info = MediaCodec.BufferInfo()
        var videoTrack = -1
        var muxerStarted = false
        val argb = IntArray(width * height)
        var frame = 0
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        if (frame >= totalFrames || isCancelled()) {
                            codec.queueInputBuffer(idx, 0, 0, frame * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val bmp = renderFrame(frame)
                            bmp.getPixels(argb, 0, width, 0, 0, width, height)
                            val size = fillYuv(codec, idx, argb)
                            codec.queueInputBuffer(idx, 0, size, frame * 1_000_000L / fps, 0)
                            frame++
                            if (frame % fps == 0) onProgress(frame.toFloat() / totalFrames)
                        }
                    }
                }
                var draining = true
                while (draining) {
                    val o = codec.dequeueOutputBuffer(info, if (inputDone) 10_000 else 0)
                    when {
                        o == MediaCodec.INFO_TRY_AGAIN_LATER -> draining = false
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = muxer.addTrack(codec.outputFormat)
                            val audioTrack = muxer.addTrack(audioFormat)
                            muxer.start(); muxerStarted = true
                            val ab = MediaCodec.BufferInfo()
                            audioSamples.forEach { s ->
                                ab.set(0, s.data.size, s.ptsUs, s.flags)
                                muxer.writeSampleData(audioTrack, ByteBuffer.wrap(s.data), ab)
                            }
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && muxerStarted) {
                                buf.position(info.offset); buf.limit(info.offset + info.size)
                                muxer.writeSampleData(videoTrack, buf, info)
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outputDone = true; draining = false }
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }; codec.release()
            if (muxerStarted) runCatching { muxer.stop() }
            muxer.release()
        }
        if (isCancelled()) { out.delete(); throw InterruptedException("Сборка отменена") }
        onProgress(1f)
    }

    /** RGB → YUV420 (BT.601) с учётом раскладки плоскостей конкретного кодека. */
    private fun fillYuv(codec: MediaCodec, idx: Int, argb: IntArray): Int {
        val image = codec.getInputImage(idx) ?: throw IllegalStateException("Кодек не дал буфер изображения")
        val planes = image.planes
        val yP = planes[0]; val uP = planes[1]; val vP = planes[2]
        val yBuf = yP.buffer; val yRow = ByteArray(width)
        for (y in 0 until height) {
            val off = y * width
            for (x in 0 until width) {
                val c = argb[off + x]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                yRow[x] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
            }
            yBuf.position(y * yP.rowStride)
            yBuf.put(yRow, 0, width)
        }
        val uBuf = uP.buffer; val vBuf = vP.buffer
        val ups = uP.pixelStride; val vps = vP.pixelStride
        for (y in 0 until height / 2) {
            for (x in 0 until width / 2) {
                val c = argb[(y * 2) * width + x * 2]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte()
                val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte()
                uBuf.put(y * uP.rowStride + x * ups, u)
                vBuf.put(y * vP.rowStride + x * vps, v)
            }
        }
        return width * height * 3 / 2
    }

    private fun encodeAudio(pcm: ShortArray): Pair<MediaFormat, List<Sample>> {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val samples = ArrayList<Sample>()
        var outFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        var pos = 0
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        buf.clear()
                        val maxSamples = minOf(buf.capacity() / 2, 4096)
                        val n = minOf(maxSamples, pcm.size - pos)
                        val pts = pos * 1_000_000L / SAMPLE_RATE
                        if (n <= 0) {
                            codec.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm, pos, n)
                            codec.queueInputBuffer(idx, 0, n * 2, pts, 0)
                            pos += n
                        }
                    }
                }
                var draining = true
                while (draining) {
                    val o = codec.dequeueOutputBuffer(info, 5_000)
                    when {
                        o == MediaCodec.INFO_TRY_AGAIN_LATER -> draining = false
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = codec.outputFormat
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                val arr = ByteArray(info.size)
                                buf.position(info.offset); buf.get(arr)
                                samples += Sample(arr, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outputDone = true; draining = false }
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }; codec.release()
        }
        return (outFormat ?: throw IllegalStateException("Аудиокодек не вернул формат")) to samples
    }
}
