package com.feringsapp.biliforge.work

import android.content.Context
import com.feringsapp.biliforge.core.log.ForgeLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 任务产物清单：每次任务把「输出路径 + 中途临时文件」写进 App 私有目录的 JSON，
 * 用于「文件管理」展示占用，以及「清除缓存」清理中断任务的残留。
 */
object TaskLedger {

    data class Entry(
        val id: String,
        val type: String,
        val title: String,
        val outputPath: String? = null,
        val tempFiles: List<String> = emptyList(),
        val startedAt: Long = System.currentTimeMillis(),
        val finishedAt: Long? = null,
        val status: String = "RUNNING",
        val bytes: Long = 0L,
    ) {
        val isRunning: Boolean get() = status == "RUNNING"
    }

    private var dir: File? = null
    private val entries = ConcurrentHashMap<String, Entry>()

    fun attach(context: Context) {
        val d = File(context.filesDir, "task_ledger")
        d.mkdirs()
        dir = d
        load()
        // App 启动时，上次残留的 RUNNING 视为中断
        runCatching {
            entries.values.filter { it.isRunning }.forEach { e ->
                entries[e.id] = e.copy(status = "INTERRUPTED")
            }
            save()
        }
    }

    fun start(id: String, type: String, title: String, tempFiles: List<String>) {
        entries[id] = Entry(
            id = id,
            type = type,
            title = title,
            tempFiles = tempFiles,
            startedAt = System.currentTimeMillis(),
            status = "RUNNING",
        )
        save()
    }

    fun finish(id: String, status: String, outputPath: String? = null, bytes: Long = 0L) {
        val old = entries[id] ?: return
        entries[id] = old.copy(
            status = status,
            outputPath = outputPath ?: old.outputPath,
            finishedAt = System.currentTimeMillis(),
            bytes = bytes,
        )
        save()
    }

    fun all(): List<Entry> = entries.values.sortedByDescending { it.startedAt }

    fun doneEntries(): List<Entry> = all().filter { it.status == "DONE" && !it.outputPath.isNullOrBlank() }

    fun remove(id: String) {
        entries.remove(id)
        save()
    }

    fun clear() {
        entries.clear()
        save()
    }

    /** 中断 / 失败 / 取消的任务（其临时文件可清理） */
    fun staleEntries(): List<Entry> =
        all().filter { it.status == "INTERRUPTED" || it.status == "FAILED" || it.status == "CANCELLED" }

    /** 所有登记过的临时文件（去重） */
    fun allTempFiles(): List<String> =
        all().flatMap { it.tempFiles }.distinct()

    private fun file(): File? = dir?.let { File(it, "tasks.json") }

    private fun load() {
        val f = file() ?: return
        if (!f.exists()) return
        runCatching {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val e = Entry(
                    id = o.optString("id"),
                    type = o.optString("type"),
                    title = o.optString("title"),
                    outputPath = o.optString("outputPath").takeIf { it.isNotBlank() },
                    tempFiles = o.optJSONArray("tempFiles")?.let { a ->
                        (0 until a.length()).map { a.optString(it) }
                    } ?: emptyList(),
                    startedAt = o.optLong("startedAt"),
                    finishedAt = o.optLong("finishedAt").takeIf { it > 0 },
                    status = o.optString("status", "DONE"),
                    bytes = o.optLong("bytes"),
                )
                if (e.id.isNotBlank()) entries[e.id] = e
            }
        }
    }

    private fun save() {
        val f = file() ?: return
        runCatching {
            val arr = JSONArray()
            entries.values.sortedByDescending { it.startedAt }.forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("type", e.type)
                        put("title", e.title)
                        put("outputPath", e.outputPath ?: "")
                        put("tempFiles", JSONArray(e.tempFiles))
                        put("startedAt", e.startedAt)
                        put("finishedAt", e.finishedAt ?: 0L)
                        put("status", e.status)
                        put("bytes", e.bytes)
                    },
                )
            }
            f.writeText(arr.toString())
        }
    }
}
