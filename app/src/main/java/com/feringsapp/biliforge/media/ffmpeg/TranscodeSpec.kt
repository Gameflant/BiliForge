package com.feringsapp.biliforge.media.ffmpeg

/** 视频编码（全部为真实重编码） */
enum class VideoCodec(val ffName: String, val label: String) {
    H264("libx264", "H.264"),
    H265("libx265", "H.265 / HEVC"),
    AV1("libsvtav1", "AV1"),
    H264_HW("h264_mediacodec", "H.264 硬件"),
    H265_HW("hevc_mediacodec", "H.265 硬件"),
    ;
    val isHardware: Boolean get() = this == H264_HW || this == H265_HW
}

/** 容器格式 */
enum class Container(val ext: String, val label: String, val mux: String) {
    MP4("mp4", "MP4", "mp4"),
    MKV("mkv", "MKV", "matroska"),
    MOV("mov", "MOV", "mov"),
}

/** 音频编码 */
enum class AudioCodec(
    val ffName: String,
    val label: String,
    val ext: String,
    val mux: String,
    /** 该编码最高实用码率（kbps），0 = 无损（不设码率） */
    val maxKbps: Int,
) {
    COPY("copy", "原始音轨", "m4a", "mp4", 0),
    AAC("aac", "AAC", "m4a", "mp4", 512),
    MP3("libmp3lame", "MP3", "mp3", "mp3", 320),
    OPUS("libopus", "Opus", "ogg", "ogg", 510),
    FLAC("flac", "FLAC", "flac", "flac", 0),
    ;
}

/** 一个分辨率档位 */
data class ResolutionOption(val height: Int, val label: String)

/** 一次转码请求：预设方案即保存的 TranscodeSpec */
data class TranscodeSpec(
    val kind: Kind = Kind.VIDEO,
    // ---- 视频 ----
    val videoCodec: VideoCodec = VideoCodec.H264,
    /** 目标高度；0 = 保持源分辨率 */
    val videoHeight: Int = 0,
    /** 目标码率 kbps；0 = 按编码自动 CRF */
    val videoKbps: Int = 0,
    val container: Container = Container.MP4,
    // ---- 音频 ----
    val audioCodec: AudioCodec = AudioCodec.AAC,
    val audioKbps: Int = 192,
    // ---- 其他 ----
    val coverFormat: String = "jpg",
) {
    enum class Kind { VIDEO, AUDIO }
}

/** 选项生成：所有上限以「视频实际缓存档位」为准（智能判断） */
object TranscodeOptions {

    /** 可转码的分辨率：最低 360P，最高为源分辨率 */
    fun resolutions(sourceHeight: Int): List<ResolutionOption> {
        val base = if (sourceHeight > 0) sourceHeight else 1080
        val all = listOf(
            360 to "360P",
            480 to "480P",
            720 to "720P",
            1080 to "1080P",
            1440 to "2K",
            2160 to "4K",
        )
        val list = all.filter { it.first <= base }.map { ResolutionOption(it.first, it.second) }
        // 源分辨率非标准时补一档「原始」
        return if (list.isEmpty()) listOf(ResolutionOption(base, "原始")) else list
    }

    /** 视频码率档位：常见档位 + 源码率（不超过源） */
    fun videoBitrates(sourceKbps: Int): List<Int> {
        val tiers = listOf(800, 1500, 2500, 4000, 6000, 8000, 12000)
        if (sourceKbps <= 0) return tiers
        val out = tiers.filter { it < sourceKbps }.toMutableList()
        out += sourceKbps
        return out
    }

    /** 音频码率档位（跨编码时自动取该编码支持的最高档） */
    fun audioBitrates(codec: AudioCodec): List<Int> {
        if (codec.maxKbps <= 0) return emptyList()
        return listOf(64, 96, 128, 192, 256, 320, 384, 512)
            .filter { it <= codec.maxKbps }
    }

    /** 音频编码在给定容器下的可用列表 */
    fun audioCodecsFor(container: Container): List<AudioCodec> = when (container) {
        Container.MP4, Container.MOV -> listOf(AudioCodec.AAC, AudioCodec.MP3, AudioCodec.FLAC)
        Container.MKV -> listOf(AudioCodec.AAC, AudioCodec.MP3, AudioCodec.OPUS, AudioCodec.FLAC)
    }
}
