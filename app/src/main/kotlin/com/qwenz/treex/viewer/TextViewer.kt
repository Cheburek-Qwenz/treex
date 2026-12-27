package com.qwenz.treex.viewer

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qwenz.treex.ops.Hub
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The editor stays smooth up to this size; bigger files are only read. */
private const val EDITABLE = 256 * 1024
private const val READABLE = 4 * 1024 * 1024

private class Loaded(val text: String?, val exact: Boolean, val size: Int, val cut: Boolean)

private fun read(context: Context, item: Item): Loaded {
    val bytes = ByteArrayOutputStream()
    var cut = false
    context.contentResolver.openInputStream(item.uri)?.use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            val room = READABLE - bytes.size()
            bytes.write(buffer, 0, minOf(read, room))
            if (read > room) {
                cut = true
                break
            }
        }
    } ?: throw IOException()
    val data = bytes.toByteArray()
    // Text that does not survive a round trip must not be saved over the original.
    val exact = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
    return Loaded(exact ?: String(data), exact != null && 0.toByte() !in data, data.size, cut)
}

private fun save(item: Item, content: ByteArray) {
    val root = item.rootPath
    if (root != null) {
        val client = Hub.root ?: throw IOException("Root-сервер не запущен")
        client.write(root, content)
        return
    }
    val file = item.file ?: throw IOException("Этот файл открыт только для чтения")
    val draft = File.createTempFile(".treex", ".tmp", file.parentFile)
    try {
        draft.writeBytes(content)
        Files.move(draft.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        draft.delete()
    }
}

@Composable
fun TextViewer(activity: ViewerActivity, item: Item) {
    val context = LocalContext.current
    val loaded by produceState<Loaded?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { read(context, item) }.getOrElse { Loaded(null, false, 0, false) }
        }
    }
    val colors = GlasmioTheme.colors
    Column(Modifier.fillMaxSize().background(colors.groupedBackground).imePadding()) {
        val file = loaded
        when {
            file == null -> ViewerBar(activity, item)
            file.text == null -> {
                ViewerBar(activity, item)
                Note("Не получилось прочитать файл")
            }
            item.writable && file.exact && file.size <= EDITABLE -> Editor(activity, item, file.text)
            else -> Reader(activity, item, file)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(24.dp), style = GlasmioTheme.textStyles.subheadline, color = GlasmioTheme.colors.secondaryContent)
}

@Composable
private fun codeStyle() = TextStyle(
    color = GlasmioTheme.colors.content,
    fontFamily = FontFamily.Monospace,
    fontSize = 14.sp,
    lineHeight = 20.sp,
)

@Composable
private fun Reader(activity: ViewerActivity, item: Item, file: Loaded) {
    val lines = remember(file) { file.text.orEmpty().split('\n').flatMap { it.chunked(2000).ifEmpty { listOf("") } } }
    ViewerBar(activity, item)
    if (file.cut) Note("Показано начало файла: первые 4 МБ.")
    else if (item.writable) Note("Только чтение: файл слишком большой для правки или это не текст в UTF-8.")
    val style = codeStyle()
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
        items(lines.size) { Text(lines[it], style = style) }
    }
}

@Composable
private fun Editor(activity: ViewerActivity, item: Item, original: String) {
    val colors = GlasmioTheme.colors
    val scope = rememberCoroutineScope()
    val state = remember { TextFieldState(original) }
    var saved by remember { mutableStateOf(original) }
    var note by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    val dirty by remember { derivedStateOf { !state.text.contentEquals(saved) } }

    fun write(then: () -> Unit = {}) {
        val text = state.text.toString()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { save(item, text.toByteArray()) }
                saved = text
                note = null
                Hub.changed()
                then()
            } catch (error: Exception) {
                note = "Не сохранено: ${error.message ?: "нет доступа"}"
            }
        }
    }

    fun back() {
        if (dirty) {
            asked = true
            leaving = true
        } else {
            activity.finish()
        }
    }

    BackHandler(dirty) { back() }
    ViewerBar(activity, item, onBack = ::back) {
        RoundButton("checkmark", "Сохранить", ink = colors.accent, enabled = dirty) { write() }
    }
    note?.let { Note(it) }
    BasicTextField(
        state = state,
        textStyle = codeStyle(),
        cursorBrush = SolidColor(colors.accent),
        modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp),
    )
    if (asked) {
        GlasmioAlertDialog(
            visible = leaving,
            onDismissRequest = { leaving = false },
            title = "Сохранить изменения?",
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                Choice("Не сохранять", colors.destructive) { activity.finish() }
                Choice("Сохранить", colors.accent) {
                    leaving = false
                    write { activity.finish() }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Choice(text: String, ink: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).clip(RoundedCornerShape(50)).background(GlasmioTheme.colors.content.copy(alpha = .08f))
            .clickable(onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = GlasmioTheme.textStyles.headline, color = ink)
    }
}
