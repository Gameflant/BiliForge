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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.feringsapp.biliforge.core.shizuku.ShizukuBridge
import com.feringsapp.biliforge.ui.components.OneLineItem
import com.feringsapp.biliforge.work.StorageCleaner
import com.feringsapp.biliforge.work.TaskLedger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FileItem(
    val path: String,
    val name: String,
    val size: Long,
    val time: Long,
    val temp: Boolean,
    val remote: Boolean,
)

/** 二级页：文件管理（BiliForge 产物 + 中途临时文件） */
@Composable
fun FileManagerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var outputs by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var temps by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    var tip by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refresh) {
        loading = true
        val (out, tmp) = withContext(Dispatchers.IO) {
            val svc = ShizukuBridge.service.value
            val outList = ArrayList<FileItem>()
            val seen = HashSet<String>()
            TaskLedger.doneEntries().forEach { e ->
                val p = e.outputPath ?: return@forEach
                if (!seen.add(p)) return@forEach
                if (p.startsWith("content://")) {
                    outList += FileItem(p, "媒体库 · ${e.title}", e.bytes, e.finishedAt ?: 0L, false, true)
                } else if (p.startsWith("file://")) {
                    outList += FileItem(p, p.substringAfterLast('/'), 0L, e.finishedAt ?: 0L, false, false)
                } else {
                    val size = svc?.let { runCatching { it.fileSize(p) }.getOrDefault(-1L) } ?: -1L
                    if (size > 0) {
                        outList += FileItem(p, p.substringAfterLast('/'), size, e.finishedAt ?: 0L, false, false)
                    }
                }
            }
            val tempList = ArrayList<FileItem>()
            TaskLedger.allTempFiles().forEach { p ->
                val size = svc?.let { runCatching { it.fileSize(p) }.getOrDefault(-1L) } ?: -1L
                if (size > 0) {
                    tempList += FileItem(p, p.substringAfterLast('/'), size, 0L, true, false)
                }
            }
            outList to tempList
        }
        outputs = out
        temps = tmp
        loading = false
    }

    fun delete(item: FileItem) {
        scope.launch {
            val ok = StorageCleaner.deleteOne(ctx, item.path)
            tip = if (ok) "已删除" else "删除失败"
            refresh++
        }
    }

    fun clearAllTemp() {
        scope.launch {
            val r = StorageCleaner.clearTemp(ctx)
            tip = r.text
            refresh++
        }
    }

    val totalOut = outputs.sumOf { it.size }
    val totalTemp = temps.sumOf { it.size }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            SmallTopAppBar(
                title = "文件管理",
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
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text = "输出文件 ${outputs.size} 个 · ${fmtSize(totalOut)}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "临时文件 ${temps.size} 个 · ${fmtSize(totalTemp)}",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        )
                        tip?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                        }
                    }
                }
            }

            item { SmallTitle("输出文件") }
            if (outputs.isEmpty() && !loading) {
                item {
                    Card(Modifier.padding(horizontal = 16.dp)) {
                        OneLineItem(title = "暂无产物", summary = "完成一次任务后会显示在这里")
                    }
                }
            }
            items(outputs, key = { it.path }) { item ->
                FileRow(item, onDelete = { delete(item) })
            }

            item { SmallTitle("临时文件") }
            if (temps.isEmpty() && !loading) {
                item {
                    Card(Modifier.padding(horizontal = 16.dp)) {
                        OneLineItem(title = "暂无临时文件")
                    }
                }
            }
            items(temps, key = { it.path }) { item ->
                FileRow(item, onDelete = { delete(item) })
            }

            if (temps.isNotEmpty()) {
                item {
                    Button(
                        onClick = { clearAllTemp() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text("清理全部临时文件")
                    }
                }
            }
        }
    }
}

@Composable
private fun FileRow(item: FileItem, onDelete: () -> Unit) {
    Card(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        if (item.size > 0) append(fmtSize(item.size))
                        if (item.time > 0) {
                            if (isNotEmpty()) append(" · ")
                            append(shortTime(item.time))
                        }
                        if (item.remote) {
                            if (isNotEmpty()) append(" · ")
                            append("媒体库")
                        }
                    },
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
            Icon(
                imageVector = MiuixIcons.Delete,
                contentDescription = "删除",
                tint = MiuixTheme.colorScheme.error,
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable { onDelete() },
            )
        }
    }
}

private fun fmtSize(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / 1048576.0)
    b >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    else -> "$b B"
}

private fun shortTime(ms: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ms))
