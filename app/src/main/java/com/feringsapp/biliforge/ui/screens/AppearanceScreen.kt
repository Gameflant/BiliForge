package com.feringsapp.biliforge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.feringsapp.biliforge.data.settings.AppSettings
import com.feringsapp.biliforge.ui.ThemePalette
import com.feringsapp.biliforge.ui.UiSettings
import com.feringsapp.biliforge.ui.components.OneLineItem
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 二级页：外观（液态玻璃 / 字体 / 主题色 / 封面显示） */
@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            SmallTopAppBar(
                title = "外观",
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
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
        ) {
            item { SmallTitle("液态玻璃") }
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    OneLineItem(
                        title = "液态玻璃底栏",
                        summary = "毛玻璃底栏",
                        endActions = {
                            Switch(
                                checked = UiSettings.glassEnabled,
                                onCheckedChange = {
                                    UiSettings.glassEnabled = it
                                    AppSettings.setGlassEnabled(ctx, it)
                                },
                            )
                        },
                    )
                    OneLineItem(
                        title = "折射",
                        summary = "边缘透镜",
                        enabled = UiSettings.glassEnabled,
                        endActions = {
                            Switch(
                                checked = UiSettings.glassRefraction,
                                enabled = UiSettings.glassEnabled,
                                onCheckedChange = {
                                    UiSettings.glassRefraction = it
                                    AppSettings.setGlassRefraction(ctx, it)
                                },
                            )
                        },
                    )
                    OneLineItem(
                        title = "倾斜光斑",
                        summary = "随重力",
                        enabled = UiSettings.glassEnabled,
                        endActions = {
                            Switch(
                                checked = UiSettings.glassTiltLight,
                                enabled = UiSettings.glassEnabled,
                                onCheckedChange = {
                                    UiSettings.glassTiltLight = it
                                    AppSettings.setGlassTiltLight(ctx, it)
                                },
                            )
                        },
                    )
                    OneLineItem(
                        title = "内阴影",
                        summary = "边缘暗角",
                        enabled = UiSettings.glassEnabled,
                        endActions = {
                            Switch(
                                checked = UiSettings.glassInnerShadow,
                                enabled = UiSettings.glassEnabled,
                                onCheckedChange = {
                                    UiSettings.glassInnerShadow = it
                                    AppSettings.setGlassInnerShadow(ctx, it)
                                },
                            )
                        },
                    )
                }
            }

            item { SmallTitle("字体") }
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("字号", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurface)
                            Box(Modifier.weight(1f))
                            Text(
                                text = "${(UiSettings.fontScale * 100).toInt()}%",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = UiSettings.fontScale,
                            onValueChange = { v -> UiSettings.fontScale = v },
                            onValueChangeFinished = {
                                AppSettings.setFontScale(ctx, UiSettings.fontScale)
                            },
                            valueRange = 0.85f..1.3f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item { SmallTitle("主题色") }
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ThemePalette.presets.forEachIndexed { index, preset ->
                            val selected = UiSettings.themeColorIndex == index
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(preset.color)
                                    .then(
                                        if (selected) {
                                            Modifier.border(
                                                width = 3.dp,
                                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                                shape = CircleShape,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable {
                                        UiSettings.themeColorIndex = index
                                        AppSettings.setThemeColorIndex(ctx, index)
                                    },
                            )
                        }
                    }
                }
            }

            item { SmallTitle("提取页") }
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    OneLineItem(
                        title = "显示封面",
                        summary = "提取页缩略图",
                        endActions = {
                            Switch(
                                checked = UiSettings.showCover,
                                onCheckedChange = {
                                    UiSettings.showCover = it
                                    AppSettings.setShowCover(ctx, it)
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}
