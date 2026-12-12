package com.feringsapp.biliforge.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.data.model.CacheBundle
import com.feringsapp.biliforge.media.ffmpeg.AudioCodec
import com.feringsapp.biliforge.media.ffmpeg.Container
import com.feringsapp.biliforge.media.ffmpeg.TranscodeOptions
import com.feringsapp.biliforge.media.ffmpeg.TranscodeSpec
import com.feringsapp.biliforge.media.ffmpeg.VideoCodec
import com.feringsapp.biliforge.ui.UiSettings
import com.feringsapp.biliforge.ui.components.HeroCard
import com.feringsapp.biliforge.ui.components.OneLineItem
import com.feringsapp.biliforge.ui.components.SelectorRow
import com.feringsapp.biliforge.ui.vm.LibraryViewModel
import com.feringsapp.biliforge.work.DanmakuFormat
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 二级页：缓存处理（视频 / 音频 / 其他 三种模式） */
@Composable
fun CacheActionScreen(bundle: CacheBundle, onBack: () -> Unit) {
    ForgeLogger.render("CacheActionScreen")
    val vm: LibraryViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val info = state.mediaInfo[bundle.item.dir]

    var tab by rememberSaveable { mutableStateOf(0) }
    var expanded by remember { mutableStateOf<String?>(null) }

    // ---- 视频参数 ----
    // A 模式下 H.264/H.265 自动走硬件编码器，列表不再重复显示硬件项
    val codecOptions = remember(UiSettings.hwAccel, UiSettings.hwMode) {
        if (UiSettings.hwAccel && UiSettings.hwMode == "A") {
            listOf(VideoCodec.H264, VideoCodec.H265, VideoCodec.AV1)
        } else {
            VideoCodec.entries.toList()
        }
    }
    val resolutions = remember(info?.height) { TranscodeOptions.resolutions(info?.height ?: 0) }
    var resIdx by remember(info?.height) { mutableStateOf(resolutions.lastIndex.coerceAtLeast(0)) }
    val bitrates = remember(info?.bitrateKbps) {
        listOf(0) + TranscodeOptions.videoBitrates(info?.bitrateKbps ?: 0)
    }
    var brIdx by remember(info?.bitrateKbps) { mutableStateOf(0) }
    var codecIdx by remember { mutableStateOf(0) }
    var containerIdx by remember { mutableStateOf(0) }
    val container = Container.entries[containerIdx.coerceIn(0, Container.entries.lastIndex)]

    val audioCodecs = remember(container) { TranscodeOptions.audioCodecsFor(container) }
    var aCodecIdx by remember(container) { mutableStateOf(0) }
    val aCodec = audioCodecs[aCodecIdx.coerceIn(0, audioCodecs.lastIndex)]
    val aKbpsList = remember(aCodec) { TranscodeOptions.audioBitrates(aCodec) }
    var aKbpsIdx by remember(aCodec) {
        mutableStateOf(aKbpsList.indexOf(192).let { if (it >= 0) it else aKbpsList.lastIndex.coerceAtLeast(0) })
    }

    // ---- 音频参数 ----
    val audioFormats = listOf(AudioCodec.AAC, AudioCodec.MP3, AudioCodec.OPUS, AudioCodec.FLAC)
    var aFmtIdx by remember { mutableStateOf(1) }
    val aFmt = audioFormats[aFmtIdx.coerceIn(0, audioFormats.lastIndex)]
    val aFmtKbps = remember(aFmt) { TranscodeOptions.audioBitrates(aFmt) }
    var aFmtKbpsIdx by remember(aFmt) {
        mutableStateOf(aFmtKbps.indexOf(192).let { if (it >= 0) it else aFmtKbps.lastIndex.coerceAtLeast(0) })
    }

    // ---- 其他 ----
    val coverFormats = listOf("jpg", "png", "webp")
    var coverIdx by remember { mutableStateOf(0) }

    fun toggle(key: String) {
        expanded = if (expanded == key) null else key
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            SmallTopAppBar(
                title = bundle.item.title,
                subtitle = buildString {
                    append(info?.durationText ?: "--:--")
                    if (info != null) {
                        append(" · ").append(info.resolutionText)
                        if (info.codec != null) append(" · ").append(info.codecText)
                    }
                },
                navigationIcon = {
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .clip(CircleShape)
                            .clickable { onBack() }
                            .padding(8.dp),
                    ) {
                        Icon(imageVector = MiuixIcons.Back, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
        ) {
            item {
                HeroCard(
                    title = bundle.item.title,
                    subtitle = "${info?.durationText ?: "--:--"} · ${info?.resolutionText ?: "--"}" +
                        (info?.bitrateKbps?.takeIf { it > 0 }?.let { " · $it kbps" } ?: ""),
                    icon = MiuixIcons.Play,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            item {
                TabRow(
                    tabs = listOf("视频", "音频", "其他"),
                    selectedTabIndex = tab,
                    onTabSelected = { tab = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            when (tab) {
                // ================= 视频 =================
                0 -> {
                    item {
                        Card(Modifier.padding(horizontal = 16.dp)) {
                            OneLineItem(
                                title = "直接合成",
                                summary = "不转码 · 音视频直拼",
                                onClick = { vm.merge(bundle) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(10.dp)) }
                    item {
                        Card(Modifier.padding(horizontal = 16.dp)) {
                            SelectorRow(
                                title = "分辨率",
                                value = resolutions.getOrNull(resIdx)?.label ?: "原始",
                                expanded = expanded == "res",
                                onToggle = { toggle("res") },
                                options = resolutions.map { it.label },
                                selectedIndex = resIdx,
                                onSelect = { resIdx = it; expanded = null },
                            )
                            SelectorRow(
                                title = "编码",
                                value = codecLabel(codecOptions[codecIdx.coerceIn(0, codecOptions.lastIndex)]),
                                expanded = expanded == "codec",
                                onToggle = { toggle("codec") },
                                options = codecOptions.map { codecLabel(it) },
                                selectedIndex = codecIdx.coerceIn(0, codecOptions.lastIndex),
                                onSelect = { codecIdx = it; expanded = null },
                            )
                            SelectorRow(
                                title = "码率",
                                value = bitrateLabel(bitrates[brIdx], info?.bitrateKbps ?: 0),
                                expanded = expanded == "br",
                                onToggle = { toggle("br") },
                                options = bitrates.map { bitrateLabel(it, info?.bitrateKbps ?: 0) },
                                selectedIndex = brIdx,
                                onSelect = { brIdx = it; expanded = null },
                            )
                            SelectorRow(
                                title = "格式",
                                value = container.label,
                                expanded = expanded == "container",
                                onToggle = { toggle("container") },
                                options = Container.entries.map { it.label },
                                selectedIndex = containerIdx,
                                onSelect = { containerIdx = it; expanded = null },
                            )
                            SelectorRow(
                                title = "音频格式",
                                value = aCodec.label,
                                expanded = expanded == "acodec",
                                onToggle = { toggle("acodec") },
                                options = audioCodecs.map { it.label },
                                selectedIndex = aCodecIdx.coerceIn(0, audioCodecs.lastIndex),
                                onSelect = { aCodecIdx = it; expanded = null },
                            )
                            SelectorRow(
                                title = "音频码率",
                                value = kbpsLabel(aKbpsList.getOrNull(aKbpsIdx) ?: 0),
                                expanded = expanded == "akbps",
                                onToggle = { toggle("akbps") },
                                options = aKbpsList.map { kbpsLabel(it) },
                                selectedIndex = aKbpsIdx.coerceIn(0, aKbpsList.lastIndex.coerceAtLeast(0)),
                                onSelect = { aKbpsIdx = it; expanded = null },
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = {
                                val spec = TranscodeSpec(
                                    kind = TranscodeSpec.Kind.VIDEO,
                                    videoCodec = codecOptions[codecIdx.coerceIn(0, codecOptions.lastIndex)],
                                    videoHeight = resolutions.getOrNull(resIdx)?.height ?: 0,
                                    videoKbps = bitrates[brIdx],
                                    container = container,
                                    audioCodec = aCodec,
                                    audioKbps = aKbpsList.getOrNull(aKbpsIdx) ?: 192,
                                )
                                ForgeLogger.ui2("CacheAction", "开始转码: $spec")
                                vm.transcodeSpec(bundle, spec)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Text("开始转码")
                        }
                    }
                }

                // ================= 音频 =================
                1 -> {
                    item {
                        Card(Modifier.padding(horizontal = 16.dp)) {
                            SelectorRow(
                                title = "格式",
                                value = audioFormatLabel(aFmt),
                                expanded = expanded == "afmt",
                                onToggle = { toggle("afmt") },
                                options = audioFormats.map { audioFormatLabel(it) },
                                selectedIndex = aFmtIdx.coerceIn(0, audioFormats.lastIndex),
                                onSelect = { aFmtIdx = it; expanded = null },
                            )
                            SelectorRow(
                                title = "码率",
                                value = kbpsLabel(aFmtKbps.getOrNull(aFmtKbpsIdx) ?: 0),
                                expanded = expanded == "afmtkbps",
                                onToggle = { toggle("afmtkbps") },
                                options = aFmtKbps.map { kbpsLabel(it) },
                                selectedIndex = aFmtKbpsIdx.coerceIn(0, aFmtKbps.lastIndex.coerceAtLeast(0)),
                                onSelect = { aFmtKbpsIdx = it; expanded = null },
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = {
                                vm.transcodeSpec(
                                    bundle,
                                    TranscodeSpec(
                                        kind = TranscodeSpec.Kind.AUDIO,
                                        audioCodec = aFmt,
                                        audioKbps = aFmtKbps.getOrNull(aFmtKbpsIdx) ?: 192,
                                    ),
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Text("提取音频")
                        }
                    }
                }

                // ================= 其他 =================
                else -> {
                    item {
                        Card(Modifier.padding(horizontal = 16.dp)) {
                            SelectorRow(
                                title = "封面格式",
                                value = coverFormats[coverIdx].uppercase(),
                                expanded = expanded == "cover",
                                onToggle = { toggle("cover") },
                                options = coverFormats.map { it.uppercase() },
                                selectedIndex = coverIdx,
                                onSelect = { coverIdx = it; expanded = null },
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = { vm.extractCover(bundle, coverFormats[coverIdx]) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Text("提取封面")
                        }
                    }
                    item { SmallTitle("弹幕") }
                    item {
                        Card(Modifier.padding(horizontal = 16.dp)) {
                            OneLineItem(
                                title = "ASS 弹幕",
                                onClick = { vm.extractDanmaku(bundle, DanmakuFormat.ASS) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }
}

private fun codecLabel(codec: VideoCodec): String {
    val hwA = UiSettings.hwAccel && UiSettings.hwMode == "A"
    return when (codec) {
        VideoCodec.H264 -> if (hwA) "H.264 · 硬件" else "H.264"
        VideoCodec.H265 -> if (hwA) "H.265 · 硬件" else "H.265 / HEVC"
        VideoCodec.AV1 -> "AV1"
        VideoCodec.H264_HW -> "H.264 硬件"
        VideoCodec.H265_HW -> "H.265 硬件"
    }
}

private fun bitrateLabel(kbps: Int, source: Int): String = when {
    kbps <= 0 -> "自动"
    source > 0 && kbps == source -> "源 $kbps kbps"
    else -> "$kbps kbps"
}

private fun kbpsLabel(kbps: Int): String = if (kbps <= 0) "自动" else "$kbps kbps"

private fun audioFormatLabel(codec: AudioCodec): String = when (codec) {
    AudioCodec.AAC -> "M4A"
    AudioCodec.MP3 -> "MP3"
    AudioCodec.OPUS -> "Opus"
    AudioCodec.FLAC -> "FLAC"
    AudioCodec.COPY -> "原始"
}
