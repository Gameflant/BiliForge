package com.feringsapp.biliforge.work

import android.content.Context
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.core.shizuku.RemoteFs
import com.feringsapp.biliforge.core.shizuku.ShizukuBridge
import com.feringsapp.biliforge.media.ffmpeg.FfPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 存储清理：删除任务中途文件、残留日志、App 侧临时文件 */
object StorageCleaner {

    data class Result(val count: Int, val bytes: Long) {
        val text: String
            get() = if (count == 0) "无需清理" else "已清理 $count 个文件 · ${fmt(bytes)}"
    }

    suspend fun clearTemp(context: Context): Result = withContext(Dispatchers.IO) {
        val svc = ShizukuBridge.service.value
        var count = 0
        var bytes = 0L

        // ① 登记过的临时文件
        TaskLedger.allTempFiles().forEach { p ->
            val size = svc?.let { runCatching { it.fileSize(p) }.getOrDefault(-1L) } ?: -1L
            if (size > 0 && svc != null && runCatching { svc.deleteRecursive(p) }.getOrDefault(false)) {
                count++
                bytes += size
            }
        }

        // ② work / logs 目录残留
        if (svc != null) {
            val fs = RemoteFs(svc)
            listOf(FfPaths.WORK_DIR, FfPaths.LOG_DIR).forEach { dir ->
                runCatching { fs.listDir(dir) }.getOrNull()?.forEach { entry ->
                    val p = "$dir/${entry.name}"
                    val size = runCatching { svc.fileSize(p) }.getOrDefault(-1L)
                    if (size > 0 && runCatching { svc.deleteRecursive(p) }.getOrDefault(false)) {
                        count++
                        bytes += size
                    }
                }
            }
        }

        // ③ App 侧零拷贝临时文件
        listOfNotNull(context.getExternalFilesDir(null), context.cacheDir).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("hw-")) {
                    val size = f.length()
                    if (f.delete()) {
                        count++
                        bytes += size
                    }
                }
            }
        }

        // ④ 中断 / 失败的任务记录
        TaskLedger.staleEntries().forEach { TaskLedger.remove(it.id) }

        ForgeLogger.task("Storage", "清理完成：$count 个文件 ${fmt(bytes)}")
        Result(count, bytes)
    }

    /** 删除单个文件（shell 路径 / 媒体库 URI） */
    suspend fun deleteOne(context: Context, path: String): Boolean = withContext(Dispatchers.IO) {
        if (path.startsWith("content://")) {
            runCatching {
                context.contentResolver.delete(android.net.Uri.parse(path), null, null) > 0
            }.getOrDefault(false)
        } else {
            val svc = ShizukuBridge.service.value ?: return@withContext false
            runCatching { svc.deleteRecursive(path) }.getOrDefault(false)
        }
    }

    private fun fmt(b: Long): String = when {
        b >= 1L shl 30 -> String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0)
        b >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
        b >= 1L shl 10 -> String.format(java.util.Locale.US, "%.0f KB", b / 1024.0)
        else -> "$b B"
    }
}
