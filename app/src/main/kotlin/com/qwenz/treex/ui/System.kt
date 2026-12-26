package com.qwenz.treex.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.qwenz.treex.Place
import com.qwenz.treex.fs.Entry
import java.io.File

fun places(context: Context): List<Place> {
    val main = Environment.getExternalStorageDirectory().path
    val volumes = context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
        val path = volume.directory?.path ?: return@mapNotNull null
        Place(path, volume.getDescription(context), if (volume.isPrimary) "internaldrive" else "sdcard", true)
    }.sortedByDescending { it.path == main }
    val folders = listOf(
        Triple(Environment.DIRECTORY_DOWNLOADS, "Загрузки", "arrow.down.circle"),
        Triple(Environment.DIRECTORY_DCIM, "Камера", "camera"),
        Triple(Environment.DIRECTORY_PICTURES, "Картинки", "photo"),
        Triple(Environment.DIRECTORY_MUSIC, "Музыка", "music.note"),
        Triple(Environment.DIRECTORY_DOCUMENTS, "Документы", "doc"),
    ).mapNotNull { (name, title, icon) ->
        val folder = File(main, name)
        if (folder.isDirectory) Place(folder.path, title, icon, false) else null
    }
    return volumes.ifEmpty { listOf(Place(main, "Память", "internaldrive", true)) } + folders
}

fun freeSpace(context: Context, path: String): String? = runCatching {
    "Свободно " + Formatter.formatShortFileSize(context, StatFs(path).availableBytes)
}.getOrNull()

private fun mimeOf(file: File): String = when (val extension = file.extension.lowercase()) {
    "apk" -> "application/vnd.android.package-archive"
    "kt", "kts", "md", "log", "ini", "cfg", "conf", "toml", "gradle", "sh", "lua", "smali", "properties" -> "text/plain"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"
}

private fun uriOf(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

fun openFile(context: Context, entry: Entry, onError: (String) -> Unit) {
    try {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriOf(context, entry.file), mimeOf(entry.file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onError("Нет приложения, которое открывает такие файлы")
    } catch (_: IllegalArgumentException) {
        onError("Этот файл нельзя передать другому приложению")
    }
}

fun shareFiles(context: Context, files: List<File>, onError: (String) -> Unit) {
    if (files.any { it.isDirectory }) return onError("Папки нельзя отправить, выберите только файлы")
    try {
        val uris = ArrayList(files.map { uriOf(context, it) })
        val type = files.map(::mimeOf).distinct().singleOrNull() ?: "*/*"
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.type = type
        send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null))
    } catch (_: IllegalArgumentException) {
        onError("Эти файлы нельзя передать другому приложению")
    } catch (_: RuntimeException) {
        onError("Слишком много файлов для одной отправки")
    }
}
