package com.feringsapp.biliforge.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.feringsapp.biliforge.work.StorageCleaner
import com.feringsapp.biliforge.data.settings.AppSettings
import com.feringsapp.biliforge.ui.UiSettings
import com.feringsapp.biliforge.ui.components.OneLineItem
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.preference.ArrowPreference

/** 一级页：设置 */
@Composable
fun SettingsScreen(
    topPadding: Dp,
    onOpenConvert: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenLab: () -> Unit,
    onOpenFiles: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var clearTip by remember { mutableStateOf<String?>(null) }
    var treeUri by remember { mutableStateOf(AppSettings.outputTreeUri(ctx)) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            AppSettings.setOutputTreeUri(ctx, uri.toString())
            treeUri = uri.toString()
        }
    }

    val bottomSpace = 64.dp + 36.dp + WindowInsets.navigationBars
        .only(WindowInsetsSides.Bottom)
        .asPaddingValues()
        .calculateBottomPadding() + 16.dp

    val outputPath = treeUri?.let { absolutePathOf(it) } ?: AppSettings.outputDir(ctx)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding + 12.dp, bottom = bottomSpace),
    ) {
        item { SmallTitle("输出") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                ArrowPreference(
                    title = "输出目录",
                    summary = outputPath,
                    onClick = { picker.launch(null) },
                )
                if (treeUri != null) {
                    OneLineItem(
                        title = "恢复默认",
                        onClick = {
                            AppSettings.setOutputTreeUri(ctx, null)
                            treeUri = null
                        },
                    )
                }
            }
        }

        item { SmallTitle("存储") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                ArrowPreference(
                    title = "文件管理",
                    summary = "产物与占用",
                    onClick = onOpenFiles,
                )
                OneLineItem(
                    title = "清除缓存",
                    summary = clearTip ?: "清理中途文件与残留",
                    onClick = {
                        scope.launch {
                            val r = StorageCleaner.clearTemp(ctx)
                            clearTip = r.text
                        }
                    },
                )
            }
        }

        item { SmallTitle("通用") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                OneLineItem(
                    title = "合集模式",
                    summary = "合集约单独成组",
                    endActions = {
                        Switch(
                            checked = UiSettings.seasonMode,
                            onCheckedChange = {
                                UiSettings.seasonMode = it
                                AppSettings.setSeasonMode(ctx, it)
                            },
                        )
                    },
                )
            }
        }

        item { SmallTitle("外观") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                ArrowPreference(
                    title = "外观",
                    summary = "玻璃 · 字体 · 主题",
                    onClick = onOpenAppearance,
                )
            }
        }

        item { SmallTitle("实验室") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                ArrowPreference(
                    title = "实验室",
                    summary = "实验性功能",
                    onClick = onOpenLab,
                )
            }
        }

        item { SmallTitle("工具") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                ArrowPreference(title = "使用指南", summary = "操作流程", onClick = onOpenGuide)
                ArrowPreference(title = "格式转换", summary = "文件转 MP4", onClick = onOpenConvert)
            }
        }

        item { SmallTitle("关于") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                ArrowPreference(title = "关于 BiliForge", summary = "版本信息", onClick = onOpenAbout)
            }
        }
    }
}

/** SAF tree URI → 绝对路径（primary 卷 = /storage/emulated/0） */
private fun absolutePathOf(uriString: String): String = runCatching {
    val uri = Uri.parse(uriString)
    val docId = DocumentsContract.getTreeDocumentId(uri)
    val idx = docId.indexOf(':')
    if (idx < 0) return@runCatching uriString
    val volume = docId.substring(0, idx)
    val path = docId.substring(idx + 1).trimEnd('/')
    if (volume == "primary") {
        if (path.isEmpty()) "/storage/emulated/0" else "/storage/emulated/0/$path"
    } else {
        if (path.isEmpty()) "/storage/$volume" else "/storage/$volume/$path"
    }
}.getOrDefault(uriString)
