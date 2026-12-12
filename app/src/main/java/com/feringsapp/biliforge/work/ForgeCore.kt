package com.feringsapp.biliforge.work

import android.content.Context
import android.util.Log
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.core.shizuku.IRemoteService
import com.feringsapp.biliforge.core.shizuku.RemoteFs
import com.feringsapp.biliforge.core.shizuku.ShizukuBridge
import com.feringsapp.biliforge.data.model.CacheBundle
import com.feringsapp.biliforge.data.settings.AppSettings
import com.feringsapp.biliforge.media.danmaku.AssWriter
import com.feringsapp.biliforge.media.danmaku.DanmakuParser
import com.feringsapp.biliforge.media.danmaku.SrtWriter
import com.feringsapp.biliforge.media.ffmpeg.AudioCodec
import com.feringsapp.biliforge.media.ffmpeg.Container
import com.feringsapp.biliforge.media.ffmpeg.FFmpegBin
import com.feringsapp.biliforge.media.ffmpeg.FFmpegEngine
import com.feringsapp.biliforge.media.ffmpeg.FfPaths
import com.feringsapp.biliforge.media.ffmpeg.TranscodePreset
import com.feringsapp.biliforge.media.ffmpeg.TranscodePresets
import com.feringsapp.biliforge.media.ffmpeg.TranscodeSpec
import com.feringsapp.biliforge.media.ffmpeg.VideoCodec
import com.feringsapp.biliforge.media.hw.HardwareTranscoder
import com.feringsapp.biliforge.ui.UiSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class DanmakuFormat(val ext: String, val label: String) {
    ASS("ass", "ASS"),
    SRT("srt", "SRT"),
}

/**
 * 任务引擎（单例）：
 *  - 把「扫描结果」编排成 ffmpeg 命令并执行
 *  - 输出目录：base/{Video|Music|ASS|Pictures}，合集另建 base/Compilations/{合集名}/
 *  - 产物落地后按设置走：智能存储（媒体库）/ SAF 目录 / 直接留在 shell 输出目录
 */
object ForgeCore {

    private const val TAG = "BiliForge/Core"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _tasks = MutableStateFlow<List<ForgeTask>>(emptyList())
    val tasks: StateFlow<List<ForgeTask>> = _tasks.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val gate = Semaphore(2)

    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /** 供其他模块取应用上下文（合集缓存等） */
    fun appContextOrNull(): Context? = appContext

    fun cancel(id: String) {
        jobs[id]?.cancel()
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.isActive } }
    }

    // ---------------- 输出路径与命名 ----------------

    enum class OutKind(val dir: String) {
        VIDEO("Video"),
        AUDIO("Music"),
        SUBTITLE("ASS"),
        PICTURE("Pictures"),
    }

    fun baseOutDir(): String =
        appContext?.let { AppSettings.outputDir(it) } ?: FfPaths.DEFAULT_OUTPUT_DIR

    /** 普通内容 → base/Video；合集内容 → base/Compilations/{合集名}/Video */
    private fun outDir(kind: OutKind, bundle: CacheBundle?): String {
        val base = baseOutDir()
        val seasonId = bundle?.item?.seasonId ?: 0L
        return if (seasonId > 0L && bundle != null) {
            val season = OutputNaming.sanitize(bundle.item.seasonTitle ?: "合集", 40)
            "$base/Compilations/$season/${kind.dir}"
        } else {
            "$base/${kind.dir}"
        }
    }

    /** 剧集名：合集用合集内标题，多P 用分P 标题，单集用视频标题 */
    fun episodeName(bundle: CacheBundle): String {
        val item = bundle.item
        return when {
            item.seasonId > 0L && !item.seasonEpisodeTitle.isNullOrBlank() -> item.seasonEpisodeTitle
            item.pageCount > 1 && item.partTitle.isNotBlank() -> item.partTitle
            else -> item.title
        }
    }

    private fun specTag(spec: TranscodeSpec): String {
        if (spec.kind == TranscodeSpec.Kind.AUDIO) {
            return "_" + when (spec.audioCodec) {
                AudioCodec.COPY -> "原始音轨"
                AudioCodec.AAC -> "AAC"
                AudioCodec.MP3 -> "MP3"
                AudioCodec.OPUS -> "Opus"
                AudioCodec.FLAC -> "FLAC"
            }
        }
        val res = if (spec.videoHeight > 0) "${spec.videoHeight}P" else "原始"
        val codec = when (spec.videoCodec) {
            VideoCodec.H264 -> "H264"
            VideoCodec.H265 -> "H265"
            VideoCodec.AV1 -> "AV1"
            VideoCodec.H264_HW -> "H264HW"
            VideoCodec.H265_HW -> "H265HW"
        }
        return "_${res}_$codec"
    }

    // ---------------- 任务入口 ----------------

    /** 合成：video.m4s + audio.m4s（或旧版 .blv）→ 无损 MP4 */
    fun enqueueMerge(bundle: CacheBundle) {
        val id = newId()
        val dir = outDir(OutKind.VIDEO, bundle)
        val out = "$dir/${OutputNaming.sanitize(episodeName(bundle))}.mp4"

        submit(ForgeTask(id, TaskType.MERGE, bundle.item.displayName, "无损封装"), dir) { _, svc ->
            val engine = FFmpegEngine(svc)
            val job = if (bundle.hasDash) {
                engine.mergeJob(
                    id = id,
                    videoPaths = bundle.videoTracks.map { it.path },
                    audioPaths = bundle.audioTracks.map { it.path },
                    output = out,
                )
            } else {
                val concatFlv = "${FfPaths.WORK_DIR}/$id.legacy.flv"
                engine.jobWith(
                    id = id,
                    args = listOf("-i", concatFlv, "-c", "copy", "-movflags", "+faststart"),
                    output = out,
                    preCommands = listOf(legacyConcatCommand(bundle.legacySegments.map { it.path }, concatFlv)),
                )
            }
            val r = engine.run(job, onSnapshot = { snap ->
                update(id) { it.copy(progress = snap.fraction, speed = snap.speed, note = noteOf(snap)) }
            })
            if (!r.ok) throw IllegalStateException("ffmpeg(exit=${r.exitCode}) ${r.logTail.takeLast(240)}")
            out
        }
    }

    /** 按规格转码（真实重编码），单条 */
    fun enqueueSpec(bundle: CacheBundle, rawSpec: TranscodeSpec) {
        // A 模式：选了软件 H.264/H.265 时自动改用硬件编码器（用户无需手动选）
        val spec = if (UiSettings.hwAccel && UiSettings.hwMode == "A" &&
            rawSpec.kind == TranscodeSpec.Kind.VIDEO
        ) {
            when (rawSpec.videoCodec) {
                VideoCodec.H264 -> rawSpec.copy(videoCodec = VideoCodec.H264_HW)
                VideoCodec.H265 -> rawSpec.copy(videoCodec = VideoCodec.H265_HW)
                else -> rawSpec
            }
        } else {
            rawSpec
        }
        val id = newId()
        val audioOnly = spec.kind == TranscodeSpec.Kind.AUDIO
        val ext = if (audioOnly) spec.audioCodec.ext else spec.container.ext
        val kind = if (audioOnly) OutKind.AUDIO else OutKind.VIDEO
        val dir = outDir(kind, bundle)
        val out = "$dir/${OutputNaming.sanitize(episodeName(bundle))}${specTag(spec)}.$ext"
        val subtitle = if (audioOnly) {
            "${spec.audioCodec.label}" + if (spec.audioKbps > 0) " ${spec.audioKbps}k" else ""
        } else {
            "${spec.videoCodec.label} ${if (spec.videoHeight > 0) "${spec.videoHeight}P" else "原始"}"
        }

        // B 方案（App 内零拷贝）适用条件：同分辨率 + MP4 + 视频 H.264/H.265 + 音频直通
        val useHwChain = !audioOnly &&
            UiSettings.hwAccel && UiSettings.hwMode == "B" &&
            spec.container == Container.MP4 &&
            bundle.hasDash && bundle.videoTracks.isNotEmpty() &&
            spec.videoHeight <= 0 &&
            (spec.videoCodec == VideoCodec.H264 || spec.videoCodec == VideoCodec.H264_HW ||
                spec.videoCodec == VideoCodec.H265 || spec.videoCodec == VideoCodec.H265_HW) &&
            (spec.audioCodec == AudioCodec.COPY || spec.audioCodec == AudioCodec.AAC)

        if (useHwChain) {
            enqueueHwChain(bundle, spec, id, out, dir, subtitle)
            return
        }

        submit(ForgeTask(id, TaskType.TRANSCODE, bundle.item.displayName, subtitle), dir) { _, svc ->
            val engine = FFmpegEngine(svc)
            val hasLegacy = !bundle.hasDash && bundle.legacySegments.isNotEmpty()
            val legacyPath = if (hasLegacy) "${FfPaths.WORK_DIR}/$id.legacy.flv" else null
            val pre = if (hasLegacy && legacyPath != null) {
                listOf(legacyConcatCommand(bundle.legacySegments.map { it.path }, legacyPath))
            } else {
                emptyList()
            }
            val job = engine.specJob(
                id = id,
                spec = spec,
                videoPaths = bundle.videoTracks.map { it.path },
                audioPaths = bundle.audioTracks.map { it.path },
                output = out,
                legacyConcatFlv = legacyPath,
                preCommands = pre,
            )
            val r = engine.run(job, onSnapshot = { snap ->
                update(id) { it.copy(progress = snap.fraction, speed = snap.speed, note = noteOf(snap)) }
            })
            if (!r.ok && spec.videoCodec.isHardware) {
                // 硬件编码器不可用 → 自动回退软件编码
                ForgeLogger.task("Core", "硬件编码失败，回退软件编码: ${r.logTail.takeLast(160)}")
                update(id) { it.copy(note = "回退软件编码…") }
                val softSpec = spec.copy(
                    videoCodec = if (spec.videoCodec == VideoCodec.H264_HW) VideoCodec.H264 else VideoCodec.H265,
                )
                val softJob = engine.specJob(
                    id = id + "-sw",
                    spec = softSpec,
                    videoPaths = bundle.videoTracks.map { it.path },
                    audioPaths = bundle.audioTracks.map { it.path },
                    output = out,
                    legacyConcatFlv = legacyPath,
                    preCommands = pre,
                )
                val r2 = engine.run(softJob, onSnapshot = { snap ->
                    update(id) { it.copy(progress = snap.fraction, speed = snap.speed, note = noteOf(snap)) }
                })
                if (!r2.ok) throw IllegalStateException("ffmpeg(exit=${r2.exitCode}) ${r2.logTail.takeLast(240)}")
                return@submit out
            }
            if (!r.ok) throw IllegalStateException("ffmpeg(exit=${r.exitCode}) ${r.logTail.takeLast(240)}")
            out
        }
    }

    /** B 方案：App 内 MediaCodec 零拷贝转码 */
    private fun enqueueHwChain(
        bundle: CacheBundle,
        spec: TranscodeSpec,
        id: String,
        out: String,
        dir: String,
        subtitle: String,
    ) {
        submit(ForgeTask(id, TaskType.TRANSCODE, bundle.item.displayName, "$subtitle · 零拷贝"), dir) { _, svc ->
            val ctx = appContext ?: throw IllegalStateException("应用上下文缺失")
            val videoPath = bundle.videoTracks.firstOrNull()?.path
                ?: throw IllegalStateException("无视频轨")
            val audioPath = bundle.audioTracks.firstOrNull()?.path

            update(id) { it.copy(note = "打开源文件…") }
            val vPfd = svc.openFile(videoPath) ?: throw IllegalStateException("无法打开视频轨")
            val aPfd = audioPath?.let { runCatching { svc.openFile(it) }.getOrNull() }

            val tmpDir = ctx.getExternalFilesDir(null) ?: ctx.cacheDir
            val tmp = java.io.File(tmpDir, "hw-$id.mp4")
            val mime = if (spec.videoCodec == VideoCodec.H265 || spec.videoCodec == VideoCodec.H265_HW) {
                "video/hevc"
            } else {
                "video/avc"
            }
            val bitrate = (if (spec.videoKbps > 0) spec.videoKbps else 8000) * 1000

            val r = HardwareTranscoder.run(vPfd, aPfd, tmp, mime, bitrate) { p ->
                update(id) {
                    it.copy(
                        progress = p * 0.92f,
                        note = "硬件转码 ${(p * 100).toInt()}%",
                    )
                }
            }
            if (!r.ok) {
                runCatching { tmp.delete() }
                throw IllegalStateException("硬件转码失败: ${r.message}")
            }

            update(id) { it.copy(progress = 0.95f, note = "写入输出…") }
            val cmd = listOf(
                "sh", "-c",
                "cp '" + tmp.absolutePath + "' '" + out + "'",
            )
            val h = svc.spawn(cmd.toTypedArray(), "/", null)
            if (h >= 0) {
                val deadline = System.currentTimeMillis() + 180_000
                while (svc.processAlive(h) && System.currentTimeMillis() < deadline) {
                    Thread.sleep(80)
                }
                runCatching { svc.killProcess(h) }
            }
            runCatching { tmp.delete() }
            out
        }
    }

    /** 批量：合集 / 多P 一键处理 */
    fun enqueueSpecAll(bundles: List<CacheBundle>, spec: TranscodeSpec) {
        bundles.forEach { enqueueSpec(it, spec) }
    }

    /** 提取音频（旧接口兼容） */
    fun enqueueExtractAudio(bundle: CacheBundle, mp3: Boolean) {
        enqueueSpec(
            bundle,
            TranscodeSpec(
                kind = TranscodeSpec.Kind.AUDIO,
                audioCodec = if (mp3) AudioCodec.MP3 else AudioCodec.COPY,
                audioKbps = 320,
            ),
        )
    }

    /** 提取封面（视频首帧） */
    fun enqueueExtractCover(bundle: CacheBundle, format: String) {
        val video = bundle.videoTracks.firstOrNull()?.path
            ?: bundle.legacySegments.firstOrNull()?.path
        if (video == null) {
            failFast(TaskType.EXTRACT_COVER, bundle.item.displayName, "该缓存没有视频轨")
            return
        }
        val ext = when (format.lowercase()) {
            "png" -> "png"
            "webp" -> "webp"
            else -> "jpg"
        }
        val id = newId()
        val dir = outDir(OutKind.PICTURE, bundle)
        val out = "$dir/${OutputNaming.sanitize(episodeName(bundle))}.$ext"

        submit(ForgeTask(id, TaskType.EXTRACT_COVER, bundle.item.displayName, ext.uppercase()), dir) { _, svc ->
            val engine = FFmpegEngine(svc)
            val args = when (ext) {
                "png" -> listOf("-i", video, "-map", "0:v:0", "-frames:v", "1")
                "webp" -> listOf(
                    "-i", video, "-map", "0:v:0", "-frames:v", "1",
                    "-c:v", "libwebp", "-q:v", "80",
                )
                else -> listOf("-i", video, "-map", "0:v:0", "-frames:v", "1", "-q:v", "2")
            }
            val job = engine.jobWith(id, args, out)
            val r = engine.run(job, onSnapshot = { snap ->
                update(id) { it.copy(progress = snap.fraction, note = noteOf(snap)) }
            })
            if (!r.ok) throw IllegalStateException("ffmpeg(exit=${r.exitCode}) ${r.logTail.takeLast(240)}")
            out
        }
    }

    /** 提取弹幕（danmaku.xml → ASS / SRT） */
    fun enqueueExtractDanmaku(bundle: CacheBundle, format: DanmakuFormat) {
        val xmlPath = bundle.danmakuPath
        if (xmlPath == null) {
            failFast(TaskType.EXTRACT_DANMAKU, bundle.item.displayName, "该缓存没有 danmaku.xml")
            return
        }
        val id = newId()
        val dir = outDir(OutKind.SUBTITLE, bundle)
        val out = "$dir/${OutputNaming.sanitize(episodeName(bundle))}.${format.ext}"
        submit(ForgeTask(id, TaskType.EXTRACT_DANMAKU, bundle.item.displayName, format.label), dir) { fs, _ ->
            val xml = fs.readText(xmlPath, 64 shl 20) ?: throw IllegalStateException("弹幕读取失败")
            update(id) { it.copy(progress = 0.35f, note = "解析中…") }
            val list = xml.byteInputStream(Charsets.UTF_8).use { DanmakuParser.parse(it) }
            update(id) { it.copy(progress = 0.7f, note = "${list.size} 条弹幕") }
            val content = when (format) {
                DanmakuFormat.ASS -> AssWriter.render(list, title = bundle.item.title)
                DanmakuFormat.SRT -> SrtWriter.render(list)
            }
            if (!fs.writeText(out, content)) throw IllegalStateException("写入失败: $out")
            out
        }
    }

    /** 转码任意本地文件（旧接口，格式转换页使用） */
    fun enqueueTranscode(input: String, preset: TranscodePreset, title: String) {
        val id = newId()
        val ext = when (preset.id) {
            "m4a" -> "m4a"
            "mp3" -> "mp3"
            else -> "mp4"
        }
        val dir = baseOutDir()
        val out = "$dir/${OutputNaming.sanitize(title)}_${preset.id}.$ext"
        submit(ForgeTask(id, TaskType.TRANSCODE, title, preset.label), dir) { _, svc ->
            val engine = FFmpegEngine(svc)
            val job = engine.transcodeJob(id, input, out, preset)
            val r = engine.run(job, onSnapshot = { snap ->
                update(id) { it.copy(progress = snap.fraction, speed = snap.speed, note = noteOf(snap)) }
            })
            if (!r.ok) throw IllegalStateException("ffmpeg(exit=${r.exitCode}) ${r.logTail.takeLast(240)}")
            out
        }
    }

    /** 旧接口：对缓存直接转码（ConvertScreen 兼容） */
    fun enqueueTranscodeBundle(bundle: CacheBundle, preset: TranscodePreset) {
        val id = newId()
        val ext = when (preset.id) {
            "m4a" -> "m4a"
            "mp3" -> "mp3"
            else -> "mp4"
        }
        val dir = outDir(if (ext == "m4a" || ext == "mp3") OutKind.AUDIO else OutKind.VIDEO, bundle)
        val out = "$dir/${OutputNaming.sanitize(episodeName(bundle))}_${preset.id}.$ext"
        submit(ForgeTask(id, TaskType.TRANSCODE, bundle.item.displayName, preset.label), dir) { _, svc ->
            val engine = FFmpegEngine(svc)
            val job = if (bundle.hasDash) {
                val args = ArrayList<String>(24)
                bundle.videoTracks.forEach { args += listOf("-i", it.path) }
                bundle.audioTracks.forEach { args += listOf("-i", it.path) }
                if (bundle.videoTracks.isNotEmpty() && !preset.audioOnly) {
                    args += listOf("-map", "0:v:0")
                }
                if (bundle.audioTracks.isNotEmpty()) {
                    args += listOf("-map", "${bundle.videoTracks.size}:a:0")
                }
                args += preset.videoArgs
                args += preset.audioArgs
                if (!preset.audioOnly) args += listOf("-movflags", "+faststart")
                engine.jobWith(id, args, out)
            } else {
                val concatFlv = "${FfPaths.WORK_DIR}/$id.legacy.flv"
                val pre = legacyConcatCommand(bundle.legacySegments.map { it.path }, concatFlv)
                val args = ArrayList<String>(16)
                args += listOf("-i", concatFlv)
                args += preset.videoArgs
                args += preset.audioArgs
                if (!preset.audioOnly) args += listOf("-movflags", "+faststart")
                engine.jobWith(id, args, out, preCommands = listOf(pre))
            }
            val r = engine.run(job, onSnapshot = { snap ->
                update(id) { it.copy(progress = snap.fraction, speed = snap.speed, note = noteOf(snap)) }
            })
            if (!r.ok) throw IllegalStateException("ffmpeg(exit=${r.exitCode}) ${r.logTail.takeLast(240)}")
            out
        }
    }

    /** 安装 ffmpeg 工具链 */
    fun enqueueInstallFfmpeg() {
        val id = newId()
        submit(ForgeTask(id, TaskType.INSTALL_FFMPEG, "安装 FFmpeg 工具链", "内置引擎 / 投放包")) { fs, svc ->
            val bin = FFmpegBin(svc, fs)
            val ctx = appContext

            var installed = false
            if (ctx != null) {
                val hasAsset = FFmpegBin.hasAsset(ctx.assets)
                if (hasAsset) {
                    update(id) { it.copy(progress = 0.15f, note = "解压内置引擎…") }
                    val r = bin.installFromAssets(ctx.assets)
                    installed = r.ok
                    if (r.ok) {
                        update(id) { it.copy(progress = 0.8f, note = r.message) }
                    } else {
                        Log.w(TAG, "asset install failed: ${r.message}")
                    }
                }
            }

            if (!installed) {
                update(id) { it.copy(progress = 0.2f, note = "从 ${FfPaths.STAGING_DIR} 安装…") }
                val r = bin.installFromStaging()
                if (!r.ok) throw IllegalStateException(r.message)
                update(id) { it.copy(progress = 0.8f, note = r.message) }
            }

            bin.probeVersion() ?: "(已安装，版本探测超时)"
        }
    }

    private val autoInstallTicket = java.util.concurrent.atomic.AtomicBoolean(false)

    fun maybeAutoInstall() {
        val ctx = appContext ?: return
        if (!autoInstallTicket.compareAndSet(false, true)) return
        scope.launch {
            val svc = ShizukuBridge.service.value ?: run {
                autoInstallTicket.set(false)
                return@launch
            }
            val fs = RemoteFs(svc)
            val bin = FFmpegBin(svc, fs)
            if (bin.isInstalled()) return@launch
            val hasAsset = FFmpegBin.hasAsset(ctx.assets)
            val hasStaging = fs.exists(FfPaths.STAGING_FFMPEG) ||
                fs.exists(FfPaths.STAGING_ARCHIVE) ||
                fs.exists(FfPaths.STAGING_ARCHIVE_ALT)
            if (hasAsset || hasStaging) {
                enqueueInstallFfmpeg()
            } else {
                autoInstallTicket.set(false)
            }
        }
    }

    /** 手动导出：把已完成任务产物拷到 SAF 指定位置 */
    fun enqueueExport(remotePath: String, targetUri: android.net.Uri, displayName: String) {
        val id = newId()
        submit(ForgeTask(id, TaskType.EXPORT, displayName, "导出到所选位置")) { fs, svc ->
            val ctx = appContext ?: throw IllegalStateException("应用上下文缺失")
            val total = fs.size(remotePath)
            if (total <= 0L) throw IllegalStateException("源文件不存在：$remotePath")
            val out = ctx.contentResolver.openOutputStream(targetUri, "wt")
                ?: throw IllegalStateException("无法写入所选位置")
            out.use { os ->
                var offset = 0L
                var lastTick = 0L
                while (offset < total) {
                    val bytes = svc.readChunk(remotePath, offset, 192 * 1024) ?: break
                    if (bytes.isEmpty()) break
                    os.write(bytes)
                    offset += bytes.size
                    val now = System.currentTimeMillis()
                    if (now - lastTick > 150 || offset >= total) {
                        lastTick = now
                        val mb = offset / 1048576.0
                        val totalMb = total / 1048576.0
                        update(id) {
                            it.copy(
                                progress = (offset.toFloat() / total).coerceIn(0f, 1f),
                                note = String.format(Locale.US, "%.1f / %.1f MB", mb, totalMb),
                            )
                        }
                    }
                }
                os.flush()
            }
            targetUri.toString()
        }
    }

    // ---------------- 产物落地 ----------------

    /**
     * 任务产物落地：
     *  - 智能存储开启 → 写入系统媒体库并删除源文件
     *  - 设置了 SAF 输出目录 → 复制到该目录并删除源文件
     *  - 否则保持 shell 输出目录
     */
    private suspend fun finalizeOutput(path: String): String {
        val ctx = appContext ?: return path
        val svc = ShizukuBridge.service.value ?: return path
        val fileName = path.substringAfterLast('/')
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val kind = kindOfExt(ext) ?: return path

        // ① 智能存储
        if (UiSettings.labEnabled && UiSettings.smartStorage) {
            val uri = SmartStorage.import(ctx, svc, path, kind, SmartStorage.mimeOf(ext), fileName)
            if (uri != null) {
                runCatching { svc.deleteRecursive(path) }
                ForgeLogger.task("Core", "智能存储 → $uri")
                return uri.toString()
            }
            return path
        }

        // ② SAF 输出目录
        val tree = AppSettings.outputTreeUri(ctx)
        if (tree != null) {
            val ok = SafExporter.export(
                ctx, svc, path, android.net.Uri.parse(tree), fileName, SmartStorage.mimeOf(ext),
            )
            if (ok) {
                runCatching { svc.deleteRecursive(path) }
                return "$tree/$fileName"
            }
        }
        return path
    }

    private fun kindOfExt(ext: String): MediaKind? = when (ext) {
        "mp4", "mkv", "mov", "webm" -> MediaKind.VIDEO
        "mp3", "m4a", "ogg", "flac", "wav" -> MediaKind.AUDIO
        "jpg", "jpeg", "png", "webp" -> MediaKind.IMAGE
        else -> null
    }

    // ---------------- 内部 ----------------

    private fun submit(
        task: ForgeTask,
        dirHint: String? = null,
        block: suspend (RemoteFs, IRemoteService) -> String,
    ) {
        _tasks.update { it + task }
        ForgeLogger.task("Core", "任务入队 [${task.type.label}] ${task.title}")
        appContext?.let { ForgeTaskService.ensure(it) }
        // 登记产物清单（输出 + 中途临时文件）
        TaskLedger.start(task.id, task.type.code, task.title, tempFilesOf(task.id))

        val job = scope.launch {
            gate.withPermit {
                val svc = ShizukuBridge.service.value
                if (svc == null) {
                    ForgeLogger.task("Core", "任务失败 ${task.id}: Shizuku 服务未连接")
                    update(task.id) {
                        it.copy(status = ForgeTask.Status.FAILED, error = "Shizuku 文件服务未连接")
                    }
                    return@withPermit
                }
                update(task.id) { it.copy(status = ForgeTask.Status.RUNNING, note = "启动…") }
                ForgeLogger.task("Core", "开始执行 ${task.id} [${task.type.label}]")
                runCatching {
                    val base = baseOutDir()
                    val dir = dirHint ?: base
                    svc.mkdirs(base)
                    svc.mkdirs("$base/Video")
                    svc.mkdirs("$base/Music")
                    svc.mkdirs("$base/ASS")
                    svc.mkdirs("$base/Pictures")
                    if (dir != base) svc.mkdirs(dir)
                }
                try {
                    val outPath = block(RemoteFs(svc), svc)
                    val finalPath = finalizeOutput(outPath)
                    ForgeLogger.task("Core", "完成 ${task.id} → $finalPath")
                    val bytes = runCatching { svc.fileSize(outPath) }.getOrDefault(0L)
                    TaskLedger.finish(task.id, "DONE", finalPath, bytes)
                    update(task.id) {
                        it.copy(status = ForgeTask.Status.DONE, progress = 1f, outputPath = finalPath, note = "完成")
                    }
                } catch (c: CancellationException) {
                    ForgeLogger.task("Core", "取消 ${task.id}")
                    TaskLedger.finish(task.id, "CANCELLED")
                    update(task.id) { it.copy(status = ForgeTask.Status.CANCELLED, note = "已取消") }
                    throw c
                } catch (t: Throwable) {
                    ForgeLogger.task("Core", "失败 ${task.id}: ${t.message ?: t.javaClass.simpleName}")
                    TaskLedger.finish(task.id, "FAILED")
                    Log.w(TAG, "task failed: ${task.id}", t)
                    update(task.id) {
                        it.copy(status = ForgeTask.Status.FAILED, error = t.message ?: t.javaClass.simpleName)
                    }
                }
            }
        }
        jobs[task.id] = job
        job.invokeOnCompletion { jobs.remove(task.id) }
    }

    /** 该任务可能产生的中途文件（清理缓存时按此删除） */
    private fun tempFilesOf(id: String): List<String> {
        val ctx = appContext
        val list = mutableListOf(
            "${FfPaths.WORK_DIR}/$id.v.list",
            "${FfPaths.WORK_DIR}/$id.a.list",
            "${FfPaths.WORK_DIR}/$id.legacy.flv",
            "${FfPaths.LOG_DIR}/$id.log",
            "${FfPaths.LOG_DIR}/$id.progress",
            "${FfPaths.LOG_DIR}/$id-sw.log",
            "${FfPaths.LOG_DIR}/$id-sw.progress",
        )
        ctx?.getExternalFilesDir(null)?.let { list += "${it.absolutePath}/hw-$id.mp4" }
        ctx?.let { list += "${it.cacheDir.absolutePath}/hw-$id.mp4" }
        return list
    }

    private fun update(id: String, block: (ForgeTask) -> ForgeTask) {
        _tasks.update { list -> list.map { if (it.id == id) block(it) else it } }
    }

    private fun failFast(type: TaskType, title: String, message: String) {
        _tasks.update {
            it + ForgeTask(newId(), type, title, status = ForgeTask.Status.FAILED, error = message)
        }
    }

    private fun newId(): String =
        "t" + System.currentTimeMillis().toString(36) + UUID.randomUUID().toString().substring(0, 4)

    private fun noteOf(snap: FFmpegEngine.Snapshot): String {
        val done = fmtUs(snap.processedUs)
        val speed = String.format(Locale.US, "%.2fx", snap.speed)
        return if (snap.totalUs > 0) "$done / ${fmtUs(snap.totalUs)} · $speed" else "$done · $speed"
    }

    private fun fmtUs(us: Long): String {
        val s = us / 1_000_000
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    /** shell 端：拼接旧版 .blv 分片（自动跳过后继分片的 FLV 头），输出单一 FLV */
    private fun legacyConcatCommand(segments: List<String>, out: String): List<String> {
        val sb = StringBuilder(": > ").append(shq(out)).append("; ")
        segments.forEachIndexed { i, seg ->
            if (i == 0) {
                sb.append("cat ").append(shq(seg)).append(" >> ").append(shq(out)).append("; ")
            } else {
                sb.append("if [ \"$(head -c 3 ").append(shq(seg)).append(")\" = \"FLV\" ]; then tail -c +14 ")
                    .append(shq(seg)).append(" >> ").append(shq(out))
                    .append("; else cat ").append(shq(seg)).append(" >> ").append(shq(out)).append("; fi; ")
            }
        }
        return listOf("sh", "-c", sb.toString())
    }

    private fun shq(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
