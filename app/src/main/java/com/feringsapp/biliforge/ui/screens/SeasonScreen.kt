package com.feringsapp.biliforge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.feringsapp.biliforge.data.model.CacheBundle
import com.feringsapp.biliforge.data.model.SeasonGroup
import com.feringsapp.biliforge.media.ffmpeg.TranscodeOptions
import com.feringsapp.biliforge.media.ffmpeg.TranscodeSpec
import com.feringsapp.biliforge.media.ffmpeg.VideoCodec
import com.feringsapp.biliforge.ui.components.OneLineItem
import com.feringsapp.biliforge.ui.components.SelectorRow
import com.feringsapp.biliforge.ui.vm.LibraryViewModel
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 二级页：合集 / 多P 批量处理 */
@Composable
fun SeasonScreen(
    group: SeasonGroup,
    onBack: () -> Unit,
    onOpenBundle: (CacheBundle) -> Unit,
) {
    val vm: LibraryViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()

    var expanded by remember { mutableStateOf<String?>(null) }
    var resIdx by remember { mutableStateOf(0) }
    var codecIdx by remember { mutableStateOf(0) }

    val firstInfo = state.mediaInfo[group.bundles.firstOrNull()?.item?.dir]
    val resolutions = remember(firstInfo?.height) { TranscodeOptions.resolutions(firstInfo?.height ?: 0) }

    fun toggle(key: String) {
        expanded = if (expanded == key) null else key
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            SmallTopAppBar(
                title = group.title,
                subtitle = "${group.cachedCount} / ${group.total} 集",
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
                        value = VideoCodec.entries[codecIdx].label,
                        expanded = expanded == "codec",
                        onToggle = { toggle("codec") },
                        options = VideoCodec.entries.map { it.label },
                        selectedIndex = codecIdx,
                        onSelect = { codecIdx = it; expanded = null },
                    )
                }
            }
            item {
                Button(
                    onClick = {
                        vm.transcodeSpecAll(
                            group.bundles,
                            TranscodeSpec(
                                kind = TranscodeSpec.Kind.VIDEO,
                                videoCodec = VideoCodec.entries[codecIdx],
                                videoHeight = resolutions.getOrNull(resIdx)?.height ?: 0,
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text("全部转码")
                }
            }

            item { SmallTitle("剧集") }
            itemsIndexed(group.bundles, key = { _, b -> b.item.dir }) { index, bundle ->
                Card(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenBundle(bundle) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(width = 34.dp, height = 34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF33507E), Color(0xFF18233A)),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${index + 1}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = vm.episodeNameOf(bundle),
                                fontSize = 15.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = MiuixIcons.Play,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun LibraryViewModel.episodeNameOf(bundle: CacheBundle): String {
    val item = bundle.item
    return when {
        item.seasonId > 0L && !item.seasonEpisodeTitle.isNullOrBlank() -> item.seasonEpisodeTitle
        item.pageCount > 1 && item.partTitle.isNotBlank() -> item.partTitle
        else -> item.title
    }
}
