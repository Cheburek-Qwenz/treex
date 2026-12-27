package com.qwenz.treex.docs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.util.Size
import androidx.core.graphics.drawable.toBitmap
import com.qwenz.treex.fs.Kind
import java.io.File

private fun cover(file: File, side: Int): Bitmap? {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(file.path)
        val bytes = reader.embeddedPicture ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } finally {
        reader.release()
    }
}

/** A small picture of a photo, video, song cover or app; null when there is none. */
fun thumbnail(context: Context, file: File, kind: Kind, side: Int): Bitmap? = runCatching {
    val size = Size(side, side)
    when (kind) {
        Kind.Image -> ThumbnailUtils.createImageThumbnail(file, size, null)
        Kind.Video -> ThumbnailUtils.createVideoThumbnail(file, size, null)
        // Only the cover inside the file: the system helper also borrows any picture from the folder.
        Kind.Audio -> cover(file, side)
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
