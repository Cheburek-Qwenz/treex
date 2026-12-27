package com.qwenz.treex.viewer

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qwenz.treex.ops.Hub
import io.github.neoruaa.glasmio.core.GlasmioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** PdfRenderer serves one page at a time and must not be closed under a page being drawn. */
private class Document(private val renderer: PdfRenderer) {
    private val gate = Mutex()
    private var closed = false
    val pages = renderer.pageCount

    suspend fun render(index: Int, width: Int): Bitmap? = gate.withLock {
        withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            runCatching {
                renderer.openPage(index).use { page ->
                    val height = (width.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, width * 4)
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(android.graphics.Color.WHITE)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }.getOrNull()
        }
    }

    fun close() {
        Hub.scope.launch {
            gate.withLock {
                closed = true
                renderer.close()
            }
        }
    }
}

@Composable
fun PdfViewer(activity: ViewerActivity, item: Item) {
    val context = LocalContext.current
    val document = remember(item.uri) {
        runCatching {
            val descriptor = context.contentResolver.openFileDescriptor(item.uri, "r")!!
            try {
                Document(PdfRenderer(descriptor))
            } catch (error: Exception) {
                descriptor.close()
                throw error
            }
        }.getOrNull()
    }
    DisposableEffect(document) { onDispose { document?.close() } }
    val colors = GlasmioTheme.colors
    Column(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        ViewerBar(activity, item)
        if (document == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Не получилось открыть PDF. Возможно, он под паролем.", color = colors.secondaryContent)
            }
            return@Column
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = constraints.maxWidth.coerceIn(1, 2048)
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(document.pages) { index ->
                    val page by produceState<Bitmap?>(null, index, width) { value = document.render(index, width) }
                    val ready = page
                    if (ready == null) {
                        Box(Modifier.fillMaxWidth().aspectRatio(.707f).background(Color.White))
                    } else {
                        Image(ready.asImageBitmap(), "Страница ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    }
                }
            }
        }
    }
}
