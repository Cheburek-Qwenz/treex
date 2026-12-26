package com.qwenz.treex.fs

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

enum class Kind { Folder, Image, Video, Audio, Archive, App, Text, Document, Other }

data class Entry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
    val kind: Kind = if (isDirectory) Kind.Folder else kindOf(name),
) {
    val isHidden: Boolean get() = name.startsWith('.')
    val file: File get() = File(path)
}

private val kinds: Map<String, Kind> = buildMap {
    fun add(kind: Kind, list: String) = list.split(' ').forEach { put(it, kind) }
    add(Kind.Image, "jpg jpeg png gif webp bmp heic heif avif svg")
    add(Kind.Video, "mp4 mkv webm avi mov 3gp ts m4v")
    add(Kind.Audio, "mp3 flac ogg wav m4a aac opus mid")
    add(Kind.Archive, "zip rar 7z tar gz xz bz2 jar zst")
    add(Kind.App, "apk apks xapk apkm")
    add(Kind.Text, "txt md log json xml yml yaml ini cfg conf properties kt kts java c h cpp py js ts sh lua css html smali toml gradle csv")
    add(Kind.Document, "pdf doc docx xls xlsx ppt pptx odt ods odp rtf epub fb2")
}

fun kindOf(name: String): Kind = kinds[name.substringAfterLast('.', "").lowercase()] ?: Kind.Other

/** Reads attributes once; follows links so a link to a folder opens as a folder. */
fun entryOf(file: File): Entry {
    val path = file.toPath()
    val attrs = try {
        Files.readAttributes(path, BasicFileAttributes::class.java)
    } catch (_: IOException) {
        // Broken link: describe the link itself.
        try {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: IOException) {
            null
        }
    }
    val directory = attrs?.isDirectory == true
    return Entry(
        path = file.path,
        name = file.name,
        isDirectory = directory,
        size = if (directory) 0 else attrs?.size() ?: 0,
        modified = attrs?.lastModifiedTime()?.toMillis() ?: 0,
    )
}

/** Returns null when the folder cannot be read. */
fun listEntries(directory: File): List<Entry>? {
    val names = directory.list() ?: return null
    return ArrayList<Entry>(names.size).apply {
        for (name in names) add(entryOf(File(directory, name)))
    }
}
