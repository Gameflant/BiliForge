package com.feringsapp.biliforge.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.feringsapp.biliforge.data.settings.AppSettings
import com.feringsapp.biliforge.ui.UiSettings
import com.feringsapp.biliforge.ui.components.OneLineItem
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/** 二级页：实验室 */
@Composable
fun LabScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current

    var showWarning by remember { mutableStateOf(false) }
    var showSmartNotice by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            SmallTopAppBar(
                title = "实验室",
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
            item { SmallTitle("总开关") }
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    OneLineItem(
                        title = "启用实验室功能",
                        summary = "实验性功能",
                        endActions = {
                            Switch(
                                checked = UiSettings.labEnabled,
                                onCheckedChange = { v ->
                                    if (v) {
                                        showWarning = true
                                    } else {
                                        UiSettings.labEnabled = false
                                        AppSettings.setLabEnabled(ctx, false)
                                        UiSettings.smartStorage = false
                                        AppSettings.setSmartStorage(ctx, false)
                                        UiSettings.hwAccel = false
                                        AppSettings.setHwAccel(ctx, false)
                                    }
                                },
                            )
                        },
                    )
                }
            }

            if (UiSettings.labEnabled) {
                item { SmallTitle("实验功能") }
                item {
                    Card(Modifier.padding(horizontal = 16.dp)) {
                        OneLineItem(
                            title = "智能存储",
                            summary = "直存相册 / 音乐",
                            endActions = {
                                Switch(
                                    checked = UiSettings.smartStorage,
                                    onCheckedChange = { v ->
                                        if (v) {
                                            showSmartNotice = true
                                        } else {
                                            UiSettings.smartStorage = false
                                            AppSettings.setSmartStorage(ctx, false)
                                        }
                                    },
                                )
                            },
                        )
                    }
                }

                item { SmallTitle("转码加速") }
                item {
                    Card(Modifier.padding(horizontal = 16.dp)) {
                        OneLineItem(
                            title = "启用硬件加速",
                            summary = "SoC 编解码单元",
                            endActions = {
                                Switch(
                                    checked = UiSettings.hwAccel,
                                    onCheckedChange = {
                                        UiSettings.hwAccel = it
                                        AppSettings.setHwAccel(ctx, it)
                                    },
                                )
                            },
                        )
                        if (UiSettings.hwAccel) {
                            OneLineItem(
                                title = "ffmpeg 硬件编码",
                                summary = "兼容好 · 约 2~4 倍",
                                onClick = {
                                    UiSettings.hwMode = "A"
                                    AppSettings.setHwMode(ctx, "A")
                                },
                                endActions = {
                                    RadioButton(
                                        selected = UiSettings.hwMode == "A",
                                        onClick = {
                                            UiSettings.hwMode = "A"
                                            AppSettings.setHwMode(ctx, "A")
                                        },
                                    )
                                },
                            )
                            OneLineItem(
                                title = "零拷贝链路",
                                summary = "最快 · 同分辨率 MP4",
                                onClick = {
                                    UiSettings.hwMode = "B"
                                    AppSettings.setHwMode(ctx, "B")
                                },
                                endActions = {
                                    RadioButton(
                                        selected = UiSettings.hwMode == "B",
                                        onClick = {
                                            UiSettings.hwMode = "B"
                                            AppSettings.setHwMode(ctx, "B")
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    ConfirmDialog(
        show = showWarning,
        title = "警告",
        message = "实验室功能可能不稳定，请谨慎选择使用",
        onDismiss = { showWarning = false },
        onConfirm = {
            UiSettings.labEnabled = true
            AppSettings.setLabEnabled(ctx, true)
            showWarning = false
        },
    )

    ConfirmDialog(
        show = showSmartNotice,
        title = "使用须知",
        message = "为节省存储空间，启用智能存储后文件将不会输出到自定义目录中，如有需要，请关闭智能存储",
        onDismiss = { showSmartNotice = false },
        onConfirm = {
            UiSettings.smartStorage = true
            AppSettings.setSmartStorage(ctx, true)
            showSmartNotice = false
        },
    )
}

/** 二次确认弹窗：标题居中 + 说明 + 底部「取消 / 确认」并排 */
@Composable
private fun ConfirmDialog(
    show: Boolean,
    title: String,
    message: String,
    confirmText: String = "确认",
    dismissText: String = "取消",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    WindowDialog(
        show = show,
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = message,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    text = dismissText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(confirmText)
                }
            }
        }
    }
}
