package com.qwenz.treex.viewer

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val LARGEST = 4096

/** Failure and "still loading" are different things on screen. */
private class Decoded(val drawable: Drawable?)

private suspend fun decode(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
    Decoded(
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                var sample = 1
                while (max(info.size.width, info.size.height) / sample > LARGEST) sample *= 2
                decoder.setTargetSampleSize(sample)
            }
        }.getOrNull(),
    )
}

@Composable
fun ImageViewer(activity: ViewerActivity, playlist: Playlist) {
    val pager = rememberPagerState(playlist.start) { playlist.items.size }
    var zoomed by remember { mutableStateOf(false) }
    var bare by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { page ->
            Picture(playlist.items[page], pager.settledPage == page, { zoomed = it }) { bare = !bare }
        }
        if (!bare) {
            ViewerBar(activity, playlist.items[pager.currentPage], Color.White, Modifier.background(Color.Black.copy(alpha = .45f)))
        }
    }
}

@Composable
private fun Picture(item: Item, current: Boolean, onZoom: (Boolean) -> Unit, onTap: () -> Unit) {
    val context = LocalContext.current
    val decoded by produceState<Decoded?>(null, item.uri) { value = decode(context, item.uri) }
    var scale by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(current) {
        if (!current) {
            scale = 1f
            shift = Offset.Zero
        } else {
            onZoom(scale > 1f)
        }
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(item.uri) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else 2.5f
                        shift = Offset.Zero
                        onZoom(scale > 1f)
                    },
                )
            }
            .pointerInput(item.uri) {
                // A single finger on an unzoomed picture is left to the pager.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                            val limitX = size.width * (scale - 1f) / 2
                            val limitY = size.height * (scale - 1f) / 2
                            val moved = shift + event.calculatePan()
                            shift = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
                            onZoom(scale > 1f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val drawable = decoded?.drawable
        if (drawable != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                update = { view ->
                    view.setImageDrawable(drawable)
                    (drawable as? Animatable)?.start()
                },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = shift.x
                    translationY = shift.y
                },
            )
        } else {
            Text(if (decoded == null) "Открываю…" else "Не получилось открыть картинку", color = Color.White)
        }
    }
}
