package com.whale.ime.ui.deepseek

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException
import java.util.UUID
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.flow.single
import kotlinx.serialization.Serializable

@Serializable
internal data class DeepSeekDocument(
    val id: String,
    val name: String,
    val purpose: String,
    val remoteId: String? = null,
    val expiresAt: Long? = null,
    val keyFingerprint: String? = null,
)

internal data class DeepSeekDocumentEntry(val uri: Uri, val name: String, val directory: Boolean)

internal class DeepSeekDocuments(private val context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("deepseek_documents", Context.MODE_PRIVATE)
    private val folder = File(context.noBackupFilesDir, "deepseek_documents")

    val allFilesGranted: Boolean get() = Environment.isExternalStorageManager()

    val tree: Uri?
        get() = prefs.getString("folder", null)?.let(Uri::parse)?.takeIf { uri ->
            resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }

    fun setTree(uri: Uri) {
        val previous = tree
        if (uri == previous) return
        require(DocumentsContract.isTreeUri(uri))
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs.edit().putString("folder", uri.toString()).apply()
        if (previous != null) release(previous)
    }

    fun clearTree() {
        val previous = tree
        prefs.edit().remove("folder").apply()
        if (previous != null) release(previous)
    }

    private fun release(uri: Uri) {
        // 自动备份也可能使用同一目录；保留它的读写授权。
        if (resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }) return
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun children(tree: Uri, parent: Uri?): List<DeepSeekDocumentEntry> {
        val parentId = parent?.let(DocumentsContract::getDocumentId) ?: DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS)
        return resolver.query(uri, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val name = cursor.getString(1) ?: continue
                    val directory = cursor.getString(2) == Document.MIME_TYPE_DIR
                    val virtual = cursor.getInt(3) and Document.FLAG_VIRTUAL_DOCUMENT != 0
                    if (!directory && (virtual || purpose(name) == null)) continue
                    add(DeepSeekDocumentEntry(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, directory))
                }
            }.sortedWith(directoryOrder)
        } ?: throw IOException("无法打开文件目录")
    }

    fun sharedStorageChildren(parent: Uri?): List<DeepSeekDocumentEntry> {
        check(allFilesGranted)
        val roots = context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
            val directory = volume.directory ?: return@mapNotNull null
            DeepSeekDocumentEntry(Uri.fromFile(directory), volume.getDescription(context), directory = true)
        }.distinctBy { it.uri }
        if (parent == null && roots.size != 1) return roots
        val path = (parent ?: roots.single().uri).path ?: throw IOException("目录不存在")
        val files = File(path).listFiles() ?: throw IOException("无法打开目录")
        return files.mapNotNull { file ->
            if (file.isHidden) return@mapNotNull null
            val directory = file.isDirectory
            if (!directory && (!file.isFile || purpose(file.name) == null)) return@mapNotNull null
            DeepSeekDocumentEntry(Uri.fromFile(file), file.name, directory)
        }.sortedWith(directoryOrder)
    }

    fun localFile(id: String): File {
        require(id.length == 36 && UUID.fromString(id).toString() == id)
        return File(folder, "$id.upload")
    }

    fun deleteLocal(document: DeepSeekDocument?) {
        document?.let { runCatching { localFile(it.id).delete() } }
    }

    suspend fun ensureUploaded(key: String, document: DeepSeekDocument): DeepSeekDocument {
        val fingerprint = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(key.encodeToByteArray()),
        )
        if (document.remoteId != null && document.keyFingerprint == fingerprint &&
            (document.expiresAt ?: Long.MAX_VALUE) > System.currentTimeMillis() / 1000) return document
        return DeepSeekClient.uploadDocument(key, document, localFile(document.id)).single()
            .copy(keyFingerprint = fingerprint)
    }

    fun import(entry: DeepSeekDocumentEntry): DeepSeekDocument {
        val purpose = checkNotNull(purpose(entry.name)) { "DeepSeek 暂不支持这个文件格式" }
        val limit = if (purpose == "user_data") 32L * MIB else 100L * MIB
        check(folder.isDirectory || folder.mkdirs()) { "无法保存文件草稿" }
        val document = DeepSeekDocument(UUID.randomUUID().toString(), entry.name, purpose)
        val target = localFile(document.id)
        try {
            val input = resolver.openInputStream(entry.uri) ?: throw IOException("无法读取文件")
            input.use { source ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= limit) { "文件超出 ${limit / MIB} MB 上限" }
                        output.write(buffer, 0, count)
                    }
                    check(total > 0) { "文件是空的" }
                }
            }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
        return document
    }

    private companion object {
        const val MIB = 1024 * 1024
        val directoryOrder = compareByDescending<DeepSeekDocumentEntry> { it.directory }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        val paged = setOf("pdf", "doc", "docx", "ppt", "pptx")
        val plain = setOf("txt", "md", "markdown", "csv", "tsv", "json", "jsonl", "xml", "html",
            "htm", "log", "yaml", "yml", "toml", "ini", "xls", "xlsx", "epub", "mobi",
            "py", "js", "ts", "kt", "java", "c", "h", "cpp", "cs", "go", "rs", "sql", "sh")

        fun purpose(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
            in paged -> "text_recognition"
            in plain -> "user_data"
            else -> null
        }
    }
}
