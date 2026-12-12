package com.feringsapp.biliforge.data.model

import java.util.Locale

/** 媒体文件的探测信息（时长 / 分辨率 / 编码 / 码率） */
data class MediaInfo(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    /** 视频编码（h264 / hevc / av1 / vp9 …） */
    val codec: String? = null,
    /** 视频码率 kbps（探测不到为 0） */
    val bitrateKbps: Int = 0,
    /** 音频编码（aac / mp3 / opus …） */
    val audioCodec: String? = null,
    /** 音频码率 kbps */
    val audioKbps: Int = 0,
    val fps: Double = 0.0,
) {
    val durationText: String
        get() {
            if (durationMs <= 0) return "--:--"
            val totalSec = durationMs / 1000
            val h = totalSec / 3600
            val m = totalSec % 3600 / 60
            val s = totalSec % 60
            return if (h > 0) {
                String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.US, "%02d:%02d", m, s)
            }
        }

    val resolutionText: String
        get() = when {
            width <= 0 || height <= 0 -> "读取中…"
            height >= 2160 -> "4K"
            height >= 1440 -> "2K"
            height >= 1080 -> "1080P"
            height >= 720 -> "720P"
            height >= 480 -> "480P"
            height >= 360 -> "360P"
            else -> "${width}×${height}"
        }

    /** 视频编码展示名 */
    val codecText: String
        get() = when (codec?.lowercase()) {
            null, "" -> "--"
            "h264", "avc1" -> "H.264"
            "hevc", "h265", "hev1", "hvc1" -> "H.265"
            "av1", "av01" -> "AV1"
            "vp9", "vp09" -> "VP9"
            "vp8" -> "VP8"
            "mpeg4" -> "MPEG-4"
            else -> codec.uppercase()
        }

    val audioCodecText: String
        get() = when (audioCodec?.lowercase()) {
            null, "" -> "--"
            "aac" -> "AAC"
            "mp3" -> "MP3"
            "opus" -> "Opus"
            "vorbis" -> "Vorbis"
            "flac" -> "FLAC"
            "ac3" -> "AC3"
            else -> audioCodec.uppercase()
        }

    /** 剪辑软件兼容性提示所需：是否非 H.264 */
    val needsH264ForEditing: Boolean
        get() = codec?.lowercase()?.let { it != "h264" && it != "avc1" } ?: false
}
