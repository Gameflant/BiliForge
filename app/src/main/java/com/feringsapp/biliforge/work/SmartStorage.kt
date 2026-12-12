package com.feringsapp.biliforge.work

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.core.shizuku.IRemoteService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 智能存储的媒体类别 */
enum class MediaKind(val relativeDir: String) {
    VIDEO("Movies/BiliForge"),
    AUDIO("Music/BiliForge"),
    IMAGE("Pictures/BiliForge"),
}

/**
 * 智能存储：通过 MediaStore 把产物直接写入系统媒体库
 * （相册 / 音乐），并对媒体库可见，不占用自定义目录。
 */
object SmartStorage {

    /**
     * 把 shell 侧文件流式导入 MediaStore。
     * @return 生成的 content URI（失败返回 null）
     */
    suspend fun import(
        context: Context,
        remote: IRemoteService,
        remotePath: String,
        kind: MediaKind,
        mime: String,
        displayName: String,
    ): Uri? = withContext(Dispatchers.IO) {
        val total = runCatching { remote.fileSize(remotePath) }.getOrDefault(-1L)
        if (total <= 0L) return@withContext null

        val collection = when (kind) {
            MediaKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaKind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            MediaKind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, kind.relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = runCatching { context.contentResolver.insert(collection, values) }.getOrNull()
            ?: run {
                ForgeLogger.task("SmartStorage", "MediaStore.insert 失败: $displayName")
                return@withContext null
            }

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { os ->
                var offset = 0L
                while (offset < total) {
                    val bytes = remote.readChunk(remotePath, offset, 256 * 1024) ?: break
                    if (bytes.isEmpty()) break
                    os.write(bytes)
                    offset += bytes.size
                }
                os.flush()
            } ?: throw IllegalStateException("无法打开媒体库输出流")
        } catch (t: Throwable) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            ForgeLogger.task("SmartStorage", "写入失败: ${t.message}")
            return@withContext null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val publish = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            runCatching { context.contentResolver.update(uri, publish, null, null) }
        }
        ForgeLogger.task("SmartStorage", "已写入媒体库: $displayName")
        uri
    }

    /** 文件扩展名 → MIME */
    fun mimeOf(ext: String): String = when (ext.lowercase()) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "ass" -> "text/x-ssa"
        "srt" -> "application/x-subrip"
        else -> "application/octet-stream"
    }
}
