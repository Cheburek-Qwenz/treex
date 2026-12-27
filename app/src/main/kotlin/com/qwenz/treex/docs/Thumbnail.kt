package com.qwenz.treex.docs

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.Size
import androidx.core.graphics.drawable.toBitmap
import com.qwenz.treex.fs.Kind
import java.io.File

/** A small picture of a photo, video, song cover or app; null when there is none. */
fun thumbnail(context: Context, file: File, kind: Kind, side: Int): Bitmap? = runCatching {
    val size = Size(side, side)
    when (kind) {
        Kind.Image -> ThumbnailUtils.createImageThumbnail(file, size, null)
        Kind.Video -> ThumbnailUtils.createVideoThumbnail(file, size, null)
        Kind.Audio -> ThumbnailUtils.createAudioThumbnail(file, size, null)
        Kind.App -> {
            val manager = context.packageManager
            manager.getPackageArchiveInfo(file.path, 0)?.applicationInfo?.let { info ->
                info.sourceDir = file.path
                info.publicSourceDir = file.path
                info.loadIcon(manager).toBitmap(side, side)
            }
        }
        else -> null
    }
}.getOrNull()
