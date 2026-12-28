package com.qwenz.treex.ui

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qwenz.treex.docs.thumbnail
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val cache = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Files that turned out to have no picture, so scrolling past them costs nothing again. */
private val missing: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val decoding = Dispatchers.IO.limitedParallelism(3)

@Composable
fun EntryIcon(entry: Entry, modifier: Modifier = Modifier, size: Dp = 34.dp) {
    // Optimization draws every file as its plain icon and decodes nothing.
    val visual = !LocalLook.current.lite &&
        (entry.kind == Kind.Image || entry.kind == Kind.Video || entry.kind == Kind.Audio || entry.kind == Kind.App)
    val context = LocalContext.current
    if (!visual) {
        val colorful = entry.isDirectory && LocalLook.current.colorfulFolders
        // The same folder keeps the same colour everywhere.
        val folder = if (colorful) Color.hsv(((entry.name.hashCode() and 0x7fffffff) % 360).toFloat(), .62f, .84f) else null
        KindIcon(entry.kind, modifier.size(size), folder)
        return
    }
    val pixels = if (size > 40.dp) 256 else 128
    val key = "${entry.path}:${entry.modified}:$pixels"
    val bitmap by produceState(cache.get(key), key) {
        value = cache.get(key)
        if (value == null && key !in missing) {
            value = withContext(decoding) {
                thumbnail(context, entry.file, entry.kind, pixels)?.asImageBitmap()?.also { cache.put(key, it) }
                    ?: run { missing.add(key); null }
            }
        }
    }
    Box(modifier.size(size)) {
        val ready = bitmap
        if (ready == null) {
            KindIcon(entry.kind, Modifier.size(size))
        } else {
            Image(ready, null, Modifier.size(size).clip(RoundedCornerShape(size / 5)), contentScale = ContentScale.Crop)
        }
    }
}

private fun tint(kind: Kind) = when (kind) {
    Kind.Folder -> Color(0xFF3E8EC4)
    Kind.Image -> Color(0xFF3E8EC4)
    Kind.Video -> Color(0xFF8467C7)
    Kind.Audio -> Color(0xFFC45B86)
    Kind.Archive -> Color(0xFFB98532)
    Kind.App -> Color(0xFF5B9A3C)
    Kind.Text -> Color(0xFF66787F)
    Kind.Document -> Color(0xFFC4604B)
    Kind.Other -> Color(0xFF8A9691)
}

/** Vector icons built once per size, with no image decoding and no font lookup. */
@Composable
fun KindIcon(kind: Kind, modifier: Modifier = Modifier, folder: Color? = null) {
    val accent = GlasmioTheme.colors.accent
    Box(
        modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val base = folder ?: accent
            val color = if (kind == Kind.Folder) lerp(base, Color.Black, .12f) else tint(kind)
            if (kind == Kind.Folder) {
                val back = Path().apply {
                    moveTo(w * .06f, h * .24f)
                    quadraticTo(w * .06f, h * .15f, w * .16f, h * .15f)
                    lineTo(w * .38f, h * .15f)
                    lineTo(w * .50f, h * .26f)
                    lineTo(w * .84f, h * .26f)
                    quadraticTo(w * .94f, h * .26f, w * .94f, h * .36f)
                    lineTo(w * .94f, h * .50f)
                    lineTo(w * .06f, h * .50f)
                    close()
                }
                val front = lerp(base, Color.White, .22f)
                onDrawBehind {
                    drawPath(back, color)
                    drawRoundRect(
                        front,
                        Offset(w * .06f, h * .34f),
                        androidx.compose.ui.geometry.Size(w * .88f, h * .51f),
                        CornerRadius(w * .10f),
                    )
                }
            } else {
                val sheet = Path().apply {
                    moveTo(w * .16f, h * .16f)
                    quadraticTo(w * .16f, h * .06f, w * .26f, h * .06f)
                    lineTo(w * .60f, h * .06f)
                    lineTo(w * .84f, h * .30f)
                    lineTo(w * .84f, h * .84f)
                    quadraticTo(w * .84f, h * .94f, w * .74f, h * .94f)
                    lineTo(w * .26f, h * .94f)
                    quadraticTo(w * .16f, h * .94f, w * .16f, h * .84f)
                    close()
                }
                val mark = mark(kind, w, h)
                onDrawBehind {
                    drawPath(sheet, color)
                    drawPath(mark, Color.White.copy(alpha = .92f))
                }
            }
        },
    )
}

private fun mark(kind: Kind, w: Float, h: Float) = Path().apply {
    fun bar(left: Float, top: Float, right: Float, bottom: Float) =
        addRect(androidx.compose.ui.geometry.Rect(w * left, h * top, w * right, h * bottom))
    when (kind) {
        Kind.Image -> {
            moveTo(w * .28f, h * .76f); lineTo(w * .45f, h * .50f); lineTo(w * .55f, h * .64f)
            lineTo(w * .62f, h * .56f); lineTo(w * .74f, h * .76f); close()
        }
        Kind.Video -> {
            moveTo(w * .39f, h * .46f); lineTo(w * .66f, h * .62f); lineTo(w * .39f, h * .78f); close()
        }
        Kind.Audio -> {
            addOval(androidx.compose.ui.geometry.Rect(w * .32f, h * .66f, w * .52f, h * .80f))
            bar(.47f, .44f, .52f, .73f)
            bar(.52f, .44f, .68f, .52f)
        }
        Kind.Archive -> for (step in 0..4) {
            val top = .14f + step * .14f
            bar(.40f, top, .48f, top + .07f)
            bar(.48f, top + .07f, .56f, top + .14f)
        }
        Kind.App -> addRoundRect(
            androidx.compose.ui.geometry.RoundRect(w * .34f, h * .48f, w * .66f, h * .78f, CornerRadius(w * .08f)),
        )
        Kind.Text, Kind.Document -> {
            bar(.30f, .46f, .70f, .52f)
            bar(.30f, .60f, .70f, .66f)
            bar(.30f, .74f, .56f, .80f)
        }
        else -> {}
    }
}
