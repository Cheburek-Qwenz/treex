package com.qwenz.treex.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.github.neoruaa.glasmio.core.GlasmioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The chosen picture, decoded once and no larger than the screen needs. */
@Composable
fun rememberWallpaper(version: Long): State<ImageBitmap?> {
    val context = LocalContext.current
    return produceState<ImageBitmap?>(null, version) {
        value = if (version == 0L) null else withContext(Dispatchers.IO) {
            val path = File(context.filesDir, "wallpaper").path
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
    }
}

/** Sits behind a page; the theme colour over it keeps the text readable. */
@Composable
fun Wallpaper(picture: ImageBitmap?) {
    if (picture == null) return
    val ground = GlasmioTheme.colors.groupedBackground
    Box(Modifier.fillMaxSize().background(ground)) {
        Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(ground.copy(alpha = LocalLook.current.dim)))
    }
}
