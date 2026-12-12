package com.feringsapp.biliforge.data.scanner

import android.content.Context
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.work.ForgeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 合集联网反查（对齐源 1.0.4 实现）：
 *  - `x/web-interface/view?aid=` + buvid3 Cookie + Referer/UA，规避风控 412
 *  - 一次请求拿到整个合集的剧集表 → 所有本地剧集批量回填（不再逐条请求）
 *  - 内存缓存 + SharedPreferences 磁盘缓存（biliforge_seasons）
 */
object SeasonResolver {

    data class SeasonInfo(
        val seasonId: Long,
        val title: String,
        val total: Int,
        /** 合集内全部剧集：aid → 合集内标题 */
        val episodes: Map<Long, String>,
    ) {
        fun episodeTitle(avid: Long): String? = episodes[avid]
    }

    private const val PREFS = "biliforge_seasons"
    private const val API = "https://api.bilibili.com/x/web-interface/view?aid="

    private val memCache = ConcurrentHashMap<Long, SeasonInfo?>()

    private val userAgents = listOf(
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15",
    )

    suspend fun resolve(avid: Long): SeasonInfo? = withContext(Dispatchers.IO) {
        if (avid <= 0) return@withContext null
        memCache[avid]?.let { return@withContext it }

        val ctx = ForgeCore.appContextOrNull()

        // ① 磁盘缓存
        ctx?.let { c ->
            loadFromDisk(c, avid)?.let { info ->
                rememberAll(info)
                return@withContext info
            }
        }

        // ② 网络（3 次尝试，指数退避）
        var result: SeasonInfo? = null
        for (attempt in 0..2) {
            result = runCatching { fetch(avid) }.getOrNull()
            if (result != null) break
            if (attempt < 2) delay(600L * (attempt + 1))
        }

        memCache[avid] = result
        if (result != null) {
            rememberAll(result)
            ctx?.let { c -> saveToDisk(c, result) }
            ForgeLogger.ui2("Season", "avid=$avid → 合集「${result.title}」共 ${result.episodes.size} 集")
        } else {
            ForgeLogger.ui2("Season", "avid=$avid → 无合集")
        }
        result
    }

    /** 合集内所有 aid 共享同一结果，后续请求直接命中 */
    private fun rememberAll(info: SeasonInfo) {
        memCache[info.seasonId]?.let { }
        info.episodes.keys.forEach { aid -> memCache[aid] = info }
    }

    private fun fetch(avid: Long): SeasonInfo? {
        val conn = (URL(API + avid).openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 9000
            requestMethod = "GET"
            setRequestProperty("User-Agent", userAgents.random())
            setRequestProperty("Referer", "https://www.bilibili.com/")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            // 随机 buvid3，规避无 Cookie 风控（412）
            setRequestProperty(
                "Cookie",
                "buvid3=" + UUID.randomUUID().toString() + "infoc",
            )
        }
        val body = try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
        if (body.isBlank()) return null

        val root = JSONObject(body)
        if (root.optInt("code", -1) != 0) return null
        val data = root.optJSONObject("data") ?: return null
        val season = data.optJSONObject("ugc_season") ?: return null

        val sid = season.optLong("id", 0L)
        if (sid <= 0L) return null
        val title = season.optString("title").ifBlank { "合集 $sid" }
        val total = season.optInt("ep_count", 0)

        val episodes = LinkedHashMap<Long, String>()
        val sections = season.optJSONArray("sections")
        if (sections != null) {
            for (i in 0 until sections.length()) {
                val eps = sections.optJSONObject(i)?.optJSONArray("episodes") ?: continue
                for (j in 0 until eps.length()) {
                    val ep = eps.optJSONObject(j) ?: continue
                    val epAid = ep.optLong("aid", -1L)
                    if (epAid <= 0L) continue
                    episodes[epAid] = ep.optString("title").takeIf { it.isNotBlank() } ?: "P${episodes.size + 1}"
                }
            }
        }
        if (episodes.isEmpty()) return null
        return SeasonInfo(sid, title, if (total > 0) total else episodes.size, episodes)
    }

    private fun loadFromDisk(ctx: Context, avid: Long): SeasonInfo? = runCatching {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("a$avid", null) ?: return null
        val o = JSONObject(raw)
        val epsObj = o.optJSONObject("eps") ?: return null
        val eps = LinkedHashMap<Long, String>()
        val keys = epsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            eps[id] = epsObj.optString(k)
        }
        if (eps.isEmpty()) return null
        SeasonInfo(o.optLong("sid", 0L), o.optString("title"), o.optInt("total", eps.size), eps)
    }.getOrNull()

    private fun saveToDisk(ctx: Context, info: SeasonInfo) {
        runCatching {
            val eps = JSONObject()
            info.episodes.forEach { (k, v) -> eps.put(k.toString(), v) }
            val json = JSONObject().apply {
                put("sid", info.seasonId)
                put("title", info.title)
                put("total", info.total)
                put("eps", eps)
            }.toString()
            val editor = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            info.episodes.keys.forEach { aid -> editor.putString("a$aid", json) }
            editor.apply()
        }
    }
}
