package com.feringsapp.biliforge.ui.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.core.shizuku.RemoteFs
import com.feringsapp.biliforge.core.shizuku.ShizukuBridge
import com.feringsapp.biliforge.data.model.CacheBundle
import com.feringsapp.biliforge.data.model.MediaInfo
import com.feringsapp.biliforge.data.scanner.BiliCacheScanner
import com.feringsapp.biliforge.data.scanner.SeasonResolver
import com.feringsapp.biliforge.media.ffmpeg.FFmpegBin
import com.feringsapp.biliforge.media.ffmpeg.MediaProbe
import com.feringsapp.biliforge.media.ffmpeg.TranscodeSpec
import com.feringsapp.biliforge.ui.UiSettings
import com.feringsapp.biliforge.work.DanmakuFormat
import com.feringsapp.biliforge.work.ForgeCore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class LibraryViewModel : ViewModel() {

    data class UiState(
        val scanning: Boolean = false,
        val scannedParts: Int = 0,
        val root: String? = null,
        val bundles: List<CacheBundle> = emptyList(),
        val error: String? = null,
        val query: String = "",
        val lastScanAt: Long = 0L,
        val mediaInfo: Map<String, MediaInfo> = emptyMap(),
        val resolvingSeasons: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun scan() {
        if (_state.value.scanning) return
        ForgeLogger.ui1("Library", "开始扫描缓存")
        viewModelScope.launch {
            val svc = ShizukuBridge.service.value
            if (svc == null) {
                _state.update { it.copy(error = "Shizuku 文件服务未就绪，请先在主页完成授权") }
                return@launch
            }
            _state.update { it.copy(scanning = true, error = null, scannedParts = 0) }
            try {
                val fs = RemoteFs(svc)
                val root = fs.findBiliRoot() ?: throw IllegalStateException(
                    "未找到 B 站缓存目录（确认已用哔哩哔哩客户端缓存过视频）"
                )
                val found = BiliCacheScanner(fs).scan(root) { p ->
                    _state.update { s -> s.copy(scannedParts = p.scannedParts) }
                }
                ForgeLogger.ui1("Library", "扫描完成：${found.size} 个缓存")
                _state.update {
                    it.copy(
                        scanning = false,
                        bundles = found,
                        root = root,
                        lastScanAt = System.currentTimeMillis(),
                        mediaInfo = emptyMap(),
                    )
                }
                probeAll(fs, found)
                resolveSeasons(found)
            } catch (t: Throwable) {
                ForgeLogger.ui1("Library", "扫描失败：${t.message}")
                _state.update {
                    it.copy(scanning = false, error = t.message ?: t.javaClass.simpleName)
                }
            }
        }
    }

    /** 扫描完成后异步探测每个缓存的时长 / 分辨率 / 编码 / 码率（并发 3，需 FFmpeg 就绪） */
    private fun probeAll(fs: RemoteFs, bundles: List<CacheBundle>) {
        viewModelScope.launch {
            val svc = ShizukuBridge.service.value ?: return@launch
            if (!FFmpegBin(svc, fs).isInstalled()) return@launch
            ForgeLogger.ui2("Probe", "开始探测 ${bundles.size} 项媒体信息")
            val gate = Semaphore(3)
            bundles.forEach { bundle ->
                launch {
                    gate.withPermit {
                        runCatching {
                            val path = bundle.videoTracks.firstOrNull()?.path
                                ?: bundle.legacySegments.firstOrNull()?.path
                                ?: return@withPermit
                            val info = MediaProbe.probe(svc, path) ?: return@withPermit
                            _state.update { st ->
                                st.copy(mediaInfo = st.mediaInfo + (bundle.item.dir to info))
                            }
                        }.onFailure { ForgeLogger.ui2("Probe", "探测失败: ${it.message}") }
                    }
                }
            }
        }
    }

    /** 联网反查合集（并发 3），把结果写回 bundle */
    private fun resolveSeasons(bundles: List<CacheBundle>) {
        if (!UiSettings.seasonMode) return
        val targets = bundles.filter { it.item.avid != null && !it.item.seasonResolved }
        if (targets.isEmpty()) return
        // 按 avid 去重：同一合集只请求一次
        val avids = targets.mapNotNull { it.item.avid }.distinct()
        ForgeLogger.ui2("Season", "开始反查合集：${avids.size} 个 avid")
        _state.update { it.copy(resolvingSeasons = true) }
        viewModelScope.launch {
            val gate = Semaphore(2)
            avids.map { avid ->
                launch {
                    gate.withPermit {
                        runCatching {
                            val info = SeasonResolver.resolve(avid)
                            if (info != null) {
                                // 一次请求覆盖整个合集：批量回填所有本地剧集
                                applySeason(info)
                            } else {
                                markResolved(avid, null)
                            }
                        }.onFailure { ForgeLogger.ui2("Season", "反查失败: ${it.message}") }
                    }
                }
            }.forEach { it.join() }
            _state.update { it.copy(resolvingSeasons = false) }
        }
    }

    private fun applySeason(info: SeasonResolver.SeasonInfo) {
        _state.update { st ->
            st.copy(
                bundles = st.bundles.map { b ->
                    val avid = b.item.avid
                    if (avid != null && info.episodes.containsKey(avid)) {
                        b.copy(
                            item = b.item.copy(
                                seasonId = info.seasonId,
                                seasonTitle = info.title,
                                seasonTotal = info.total,
                                seasonEpisodeTitle = info.episodeTitle(avid),
                                seasonResolved = true,
                            ),
                        )
                    } else {
                        b
                    }
                },
            )
        }
    }

    private fun markResolved(avid: Long, info: SeasonResolver.SeasonInfo?) {
        _state.update { st ->
            st.copy(
                bundles = st.bundles.map { x ->
                    if (x.item.avid != avid) x else x.copy(
                        item = x.item.copy(
                            seasonId = info?.seasonId ?: 0L,
                            seasonTitle = info?.title,
                            seasonTotal = info?.total ?: 0,
                            seasonEpisodeTitle = info?.episodeTitle(avid),
                            seasonResolved = true,
                        ),
                    )
                },
            )
        }
    }

    fun setQuery(q: String) = _state.update { it.copy(query = q) }

    fun merge(bundle: CacheBundle) = ForgeCore.enqueueMerge(bundle)

    fun extractAudio(bundle: CacheBundle, mp3: Boolean) =
        ForgeCore.enqueueExtractAudio(bundle, mp3)

    fun extractDanmaku(bundle: CacheBundle, format: DanmakuFormat) =
        ForgeCore.enqueueExtractDanmaku(bundle, format)

    fun extractCover(bundle: CacheBundle, format: String) =
        ForgeCore.enqueueExtractCover(bundle, format)

    fun transcode(bundle: CacheBundle, preset: com.feringsapp.biliforge.media.ffmpeg.TranscodePreset) =
        ForgeCore.enqueueTranscodeBundle(bundle, preset)

    fun transcodeSpec(bundle: CacheBundle, spec: TranscodeSpec) =
        ForgeCore.enqueueSpec(bundle, spec)

    fun transcodeSpecAll(bundles: List<CacheBundle>, spec: TranscodeSpec) =
        ForgeCore.enqueueSpecAll(bundles, spec)
}
