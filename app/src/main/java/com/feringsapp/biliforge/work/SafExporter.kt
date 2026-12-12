package com.feringsapp.biliforge.work

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.feringsapp.biliforge.core.log.ForgeLogger
import com.feringsapp.biliforge.core.shizuku.IRemoteService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把 shell 侧文件流式导出到用户通过系统文件选择器指定的目录（SAF） */
object SafExporter {

    suspend fun export(
        context: Context,
        remote: IRemoteService,
        remotePath: String,
        treeUri: Uri,
        fileName: String,
        mime: String,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)

            // 同名文件先删除（覆盖语义）
            findChild(context, dirUri, fileName)?.let {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) }
            }

            val newUri = DocumentsContract.createDocument(
                context.contentResolver, dirUri, mime, fileName,
            ) ?: run {
                ForgeLogger.task("SAF", "创建文件失败: $fileName")
                return@withContext false
            }

            val total = remote.fileSize(remotePath)
            if (total <= 0L) return@withContext false

            context.contentResolver.openOutputStream(newUri, "wt")?.use { os ->
                var offset = 0L
                while (offset < total) {
                    val bytes = remote.readChunk(remotePath, offset, 256 * 1024) ?: break
                    if (bytes.isEmpty()) break
                    os.write(bytes)
                    offset += bytes.size
                }
                os.flush()
            } ?: return@withContext false

            ForgeLogger.task("SAF", "已导出: $fileName")
            true
        } catch (t: Throwable) {
            ForgeLogger.task("SAF", "导出失败: ${t.message}")
            false
        }
    }

    private fun findChild(context: Context, dirUri: Uri, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            dirUri, DocumentsContract.getDocumentId(dirUri),
        )
        context.contentResolver.query(
            children,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) {
                    return DocumentsContract.buildDocumentUriUsingTree(dirUri, c.getString(0))
                }
            }
        }
        return null
    }
}
