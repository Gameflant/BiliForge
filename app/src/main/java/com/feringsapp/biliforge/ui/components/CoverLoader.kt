package com.feringsapp.biliforge.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.feringsapp.biliforge.core.shizuku.IRemoteService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 缓存封面加载（shell 侧 cover.jpg → 缩略 Bitmap，采样解码 + LRU 缓存） */
object CoverLoader {

    private val cache = LruCache<String, Bitmap>(48)

    suspend fun load(remote: IRemoteService, path: String): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(path)?.let { return@withContext it }
        val size = runCatching { remote.fileSize(path) }.getOrDefault(-1L)
        if (size <= 0L || size > (3 shl 20)) return@withContext null
        val bytes = runCatching { remote.readChunk(path, 0, size.toInt()) }.getOrNull()
            ?: return@withContext null

        // 先读尺寸，再按目标大小采样解码（封面卡片 ~78x52dp，300px 足够）
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 300 && bounds.outHeight / (sample * 2) >= 200) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull() ?: return@withContext null
        cache.put(path, bmp)
        bmp
    }
}
