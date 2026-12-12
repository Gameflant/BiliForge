package com.feringsapp.biliforge.media.hw

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import com.feringsapp.biliforge.core.log.ForgeLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * 硬件零拷贝转码（B 方案）：
 *   MediaExtractor → MediaCodec 解码器（直接渲染到编码器 Surface）
 *   → MediaCodec 编码器 → MediaMuxer
 *  音频轨以 copy 方式写入。
 *
 * 限制：同分辨率、MP4 容器、视频编码 H.264/H.265、音频直通。
 */
object HardwareTranscoder {

    data class Result(val ok: Boolean, val message: String = "")

    suspend fun run(
        videoFd: ParcelFileDescriptor,
        audioFd: ParcelFileDescriptor?,
        outputFile: File,
        mime: String,
        bitrate: Int,
        onProgress: (Float) -> Unit = {},
    ): Result = withContext(Dispatchers.IO) {
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        try {
            // ---------- 视频轨 ----------
            videoExtractor = MediaExtractor().apply { setDataSource(videoFd.fileDescriptor) }
            val vTrack = (0 until videoExtractor.trackCount).firstOrNull {
                videoExtractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("video/") == true
            } ?: return@withContext Result(false, "无视频轨")
            videoExtractor.selectTrack(vTrack)
            val vFormat = videoExtractor.getTrackFormat(vTrack)
            val decMime = vFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext Result(false, "未知解码格式")
            val width = vFormat.intOr(MediaFormat.KEY_WIDTH, 0)
            val height = vFormat.intOr(MediaFormat.KEY_HEIGHT, 0)
            if (width <= 0 || height <= 0) return@withContext Result(false, "分辨率未知")
            val fps = vFormat.intOr(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(1, 120)
            val durationUs = vFormat.longOr(MediaFormat.KEY_DURATION, 0L)

            // 编码器能力检查
            val codecInfo = MediaCodecList.findEncoder(mime)
                ?: return@withContext Result(false, "设备无 $mime 硬件编码器")
            val caps = codecInfo.getCapabilitiesForType(mime)
            val sizeSupported = caps.videoCapabilities
                ?.isSizeSupported(width, height) ?: false
            if (!sizeSupported) {
                return@withContext Result(false, "编码器不支持 ${width}x$height")
            }

            encoder = MediaCodec.createEncoderByType(mime).apply {
                configure(
                    MediaFormat.createVideoFormat(mime, width, height).apply {
                        setInteger(
                            MediaFormat.KEY_COLOR_FORMAT,
                            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                        )
                        setInteger(MediaFormat.KEY_BIT_RATE, bitrate.coerceAtLeast(500_000))
                        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                        if (mime == "video/hevc") {
                            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                        }
                    },
                    null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
                )
            }
            val inputSurface = encoder.createInputSurface()

            decoder = MediaCodec.createDecoderByType(decMime).apply {
                configure(vFormat, inputSurface, null, 0)
            }

            // ---------- 音频轨（直通） ----------
            var aFormat: MediaFormat? = null
            if (audioFd != null) {
                audioExtractor = MediaExtractor().apply { setDataSource(audioFd.fileDescriptor) }
                val aTrack = (0 until audioExtractor.trackCount).firstOrNull {
                    audioExtractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                        ?.startsWith("audio/") == true
                }
                if (aTrack != null) {
                    audioExtractor.selectTrack(aTrack)
                    aFormat = audioExtractor.getTrackFormat(aTrack)
                }
            }

            muxer = MediaMuxer(
                outputFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            )

            decoder.start()
            encoder.start()

            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var muxerStarted = false
            var videoDone = false
            val info = MediaCodec.BufferInfo()
            var frames = 0L

            fun startMuxer(encFormat: MediaFormat) {
                if (muxerStarted) return
                videoTrackIndex = muxer!!.addTrack(encFormat)
                if (aFormat != null) audioTrackIndex = muxer!!.addTrack(aFormat)
                muxer.start()
                muxerStarted = true
            }

            // ---------- 主循环 ----------
            while (!videoDone) {
                // 送入解码输入
                val inIdx = decoder.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val buf = decoder.getInputBuffer(inIdx)
                    val size = if (buf != null) videoExtractor.readSampleData(buf, 0) else -1
                    if (size < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, size, videoExtractor.sampleTime, 0)
                        videoExtractor.advance()
                    }
                }

                // 解码输出 → Surface（不取数据，零拷贝）
                while (true) {
                    val outIdx = decoder.dequeueOutputBuffer(info, 0)
                    if (outIdx < 0) break
                    decoder.releaseOutputBuffer(outIdx, info.size != 0)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        encoder.signalEndOfInputStream()
                    }
                }

                // 编码输出 → Muxer
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(info, 0)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        startMuxer(encoder.outputFormat)
                        continue
                    }
                    if (outIdx < 0) break
                    if (outIdx >= 0) {
                        val buf = encoder.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            if (!muxerStarted) startMuxer(encoder.outputFormat)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer!!.writeSampleData(videoTrackIndex, buf, info)
                            frames++
                            if (durationUs > 0) {
                                onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            videoDone = true
                        }
                    }
                }
            }

            // ---------- 音频直通 ----------
            if (aFormat != null && audioTrackIndex >= 0) {
                val buf = ByteBuffer.allocateDirect(256 * 1024)
                val aInfo = MediaCodec.BufferInfo()
                while (true) {
                    buf.clear()
                    val size = audioExtractor!!.readSampleData(buf, 0)
                    if (size < 0) break
                    aInfo.offset = 0
                    aInfo.size = size
                    aInfo.presentationTimeUs = audioExtractor.sampleTime
                    aInfo.flags = audioExtractor.sampleFlags
                    muxer!!.writeSampleData(audioTrackIndex, buf, aInfo)
                    audioExtractor.advance()
                }
            }

            if (muxerStarted) muxer.stop()
            ForgeLogger.sys("HW", "零拷贝转码完成：${outputFile.name} · $frames 帧", 1)
            Result(true)
        } catch (t: Throwable) {
            ForgeLogger.sys("HW", "零拷贝转码失败: ${t.message}", 1)
            Result(false, t.message ?: t.javaClass.simpleName)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
            runCatching { videoFd.close() }
            runCatching { audioFd?.close() }
        }
    }

    private fun MediaFormat.intOr(key: String, def: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(def) else def

    private fun MediaFormat.longOr(key: String, def: Long): Long =
        if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(def) else def

    /** 查找硬件编码器（排除软件实现） */
    private object MediaCodecList {
        fun findEncoder(mime: String): MediaCodecInfo? {
            val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
            return list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                    !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                    !info.name.contains("sw", ignoreCase = true)
            } ?: list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
        }
    }
}
