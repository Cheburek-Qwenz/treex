package com.qwenz.treex.ui

import android.util.LruCache
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import java.io.File
import java.io.RandomAccessFile

private const val WIDTH = 8
private const val BLOCK = 4096

/** The bytes of a file, read a block at a time as they scroll into view. */
@Composable
fun HexPage(path: String, frame: Frame) {
    val file = remember(path) { runCatching { RandomAccessFile(path, "r") }.getOrNull() }
    DisposableEffect(file) { onDispose { file?.close() } }
    val cache = remember(path) { LruCache<Long, ByteArray>(64) }
    val length = remember(file) { file?.length() ?: 0 }
    val rows = ((length + WIDTH - 1) / WIDTH).coerceAtMost(4_000_000).toInt()

    fun block(number: Long): ByteArray = cache.get(number) ?: runCatching {
        val start = number * BLOCK
        val bytes = ByteArray(minOf(BLOCK.toLong(), length - start).toInt())
        file!!.seek(start)
        file.readFully(bytes)
        bytes
    }.getOrDefault(ByteArray(0)).also { cache.put(number, it) }

    ListPage(File(path).name, frame) {
        if (file == null) {
            item("closed") { Note("Этот файл не получается прочитать") }
            return@ListPage
        }
        items(rows) { index ->
            val offset = index.toLong() * WIDTH
            val data = block(offset / BLOCK)
            val from = (offset % BLOCK).toInt()
            val part = if (from < data.size) data.copyOfRange(from, minOf(from + WIDTH, data.size)) else ByteArray(0)
            val hex = part.joinToString(" ") { "%02X".format(it.toInt() and 255) }.padEnd(WIDTH * 3 - 1)
            val text = String(CharArray(part.size) { (part[it].toInt() and 255).let { c -> if (c in 32..126) c.toChar() else '.' } })
            Text(
                "%08X  %s  %s".format(offset, hex, text),
                Modifier.padding(horizontal = 2.dp, vertical = 1.dp),
                style = GlasmioTheme.textStyles.caption1.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp),
                color = GlasmioTheme.colors.content,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
