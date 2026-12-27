package com.qwenz.treex.docs

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.qwenz.treex.R
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.FileOps
import com.qwenz.treex.fs.entryOf
import com.qwenz.treex.fs.kindOf
import com.qwenz.treex.fs.listEntries
import com.qwenz.treex.fs.searchTree
import java.io.File
import java.io.FileNotFoundException

const val DOCUMENTS = "com.qwenz.treex.documents"

fun mimeOf(name: String): String = when (val extension = name.substringAfterLast('.', "").lowercase()) {
    "apk" -> "application/vnd.android.package-archive"
    "kt", "kts", "md", "log", "ini", "cfg", "conf", "toml", "gradle", "sh", "lua", "smali", "properties" -> "text/plain"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
}

private val rootColumns = arrayOf(
    Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY,
    Root.COLUMN_ICON, Root.COLUMN_FLAGS, Root.COLUMN_AVAILABLE_BYTES,
)
private val documentColumns = arrayOf(
    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE,
    Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
)

/**
 * Treex inside the system "Open" and "Save" windows. A document id is an absolute path,
 * and only paths inside the storage volumes are ever served.
 */
class TreexDocuments : DocumentsProvider() {

    override fun onCreate() = true

    private fun volumes(): List<Pair<String, String>> {
        val context = context ?: return emptyList()
        if (!Environment.isExternalStorageManager()) return emptyList()
        return context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
            volume.directory?.let { it.path to volume.getDescription(context) }
        }
    }

    private fun fileOf(id: String): File {
        val file = File(id).canonicalFile
        val inside = volumes().any { (root, _) -> file.path == root || file.path.startsWith("$root/") }
        if (!inside) throw FileNotFoundException("Нет такого документа")
        return file
    }

    private fun isVolume(file: File) = volumes().any { it.first == file.path }

    private fun MatrixCursor.add(entry: Entry) {
        var flags = 0
        if (!isVolume(entry.file)) {
            flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE
        }
        flags = flags or if (entry.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        val mime = if (entry.isDirectory) Document.MIME_TYPE_DIR else mimeOf(entry.name)
        if (mime.startsWith("image/") || mime.startsWith("video/")) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, entry.path)
            .add(Document.COLUMN_DISPLAY_NAME, entry.name)
            .add(Document.COLUMN_SIZE, if (entry.isDirectory) null else entry.size)
            .add(Document.COLUMN_MIME_TYPE, mime)
            .add(Document.COLUMN_LAST_MODIFIED, entry.modified)
            .add(Document.COLUMN_FLAGS, flags)
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: rootColumns)
        for ((path, title) in volumes()) {
            cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, path)
                .add(Root.COLUMN_DOCUMENT_ID, path)
                .add(Root.COLUMN_TITLE, "Treex")
                .add(Root.COLUMN_SUMMARY, title)
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(
                    Root.COLUMN_FLAGS,
                    Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_SEARCH or
                        Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_LOCAL_ONLY,
                )
                .add(Root.COLUMN_AVAILABLE_BYTES, File(path).usableSpace)
        }
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val file = fileOf(documentId)
        if (!file.exists()) throw FileNotFoundException("Файла уже нет")
        return MatrixCursor(projection ?: documentColumns).apply { add(entryOf(file)) }
    }

    private fun childrenUri(directory: File): Uri = DocumentsContract.buildChildDocumentsUri(DOCUMENTS, directory.path)

    private fun changed(directory: File?) {
        if (directory != null) context?.contentResolver?.notifyChange(childrenUri(directory), null)
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val directory = fileOf(parentDocumentId)
        val cursor = MatrixCursor(projection ?: documentColumns)
        listEntries(directory).orEmpty()
            .sortedWith(compareBy<Entry> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .forEach { cursor.add(it) }
        cursor.setNotificationUri(context?.contentResolver, childrenUri(directory))
        return cursor
    }

    override fun querySearchDocuments(rootId: String, query: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: documentColumns)
        searchTree(fileOf(rootId), query, false, 100, {}) { batch -> batch.forEach { cursor.add(it) } }
        return cursor
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        runCatching { fileOf(documentId).path.startsWith(fileOf(parentDocumentId).path + "/") }.getOrDefault(false)

    override fun getDocumentType(documentId: String): String {
        val file = fileOf(documentId)
        return if (file.isDirectory) Document.MIME_TYPE_DIR else mimeOf(file.name)
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileOf(documentId), ParcelFileDescriptor.parseMode(mode))

    override fun openDocumentThumbnail(documentId: String, sizeHint: Point, signal: CancellationSignal?): AssetFileDescriptor {
        val context = context ?: throw FileNotFoundException()
        val file = fileOf(documentId)
        val bitmap = thumbnail(context, file, kindOf(file.name), sizeHint.x.coerceIn(64, 512))
            ?: throw FileNotFoundException("Нет миниатюры")
        val cache = File.createTempFile("thumb", ".png", context.cacheDir)
        try {
            cache.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val descriptor = ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY)
            return AssetFileDescriptor(descriptor, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        } finally {
            // The open descriptor keeps the bytes.
            cache.delete()
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val directory = fileOf(parentDocumentId)
        val folder = mimeType == Document.MIME_TYPE_DIR
        val name = displayName.replace('/', '_').trim().takeIf(FileOps::validName) ?: "файл"
        val target = FileOps.uniqueTarget(directory, name, folder)
        FileOps.create(directory, target.name, folder)
        changed(directory)
        return target.path
    }

    private fun movable(id: String): File = fileOf(id).also {
        if (isVolume(it)) throw FileNotFoundException("Накопитель целиком изменить нельзя")
    }

    override fun deleteDocument(documentId: String) {
        val file = movable(documentId)
        FileOps.delete(file)
        revokeDocumentPermission(documentId)
        changed(file.parentFile)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val file = movable(documentId)
        val renamed = FileOps.rename(file, displayName)
        changed(file.parentFile)
        return renamed.path
    }

    override fun moveDocument(sourceDocumentId: String, sourceParentDocumentId: String, targetParentDocumentId: String): String {
        val file = movable(sourceDocumentId)
        val target = fileOf(targetParentDocumentId)
        val moved = FileOps.move(file, target)
        changed(file.parentFile)
        changed(target)
        return moved.path
    }
}
