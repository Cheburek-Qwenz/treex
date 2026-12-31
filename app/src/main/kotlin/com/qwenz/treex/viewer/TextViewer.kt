package com.qwenz.treex.viewer

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qwenz.treex.fs.Language
import com.qwenz.treex.fs.Token
import com.qwenz.treex.fs.highlight
import com.qwenz.treex.fs.languageOf
import com.qwenz.treex.fs.occurrences
import com.qwenz.treex.ops.Hub
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/** Above this many characters the editor stops colouring: it redoes the whole text on every key. */
private const val COLOURED = 60_000

private fun inks(dark: Boolean): Map<Token, Color> = if (dark) {
    mapOf(
        Token.Comment to Color(0xFF7F8C98), Token.Text to Color(0xFFFC8A6A), Token.Number to Color(0xFFD9C97C),
        Token.Keyword to Color(0xFFFF7AB2), Token.Name to Color(0xFF6BDFFF),
    )
} else {
    mapOf(
        Token.Comment to Color(0xFF5D6C79), Token.Text to Color(0xFFC41A16), Token.Number to Color(0xFF1C00CF),
        Token.Keyword to Color(0xFFAD3DA4), Token.Name to Color(0xFF0B6E99),
    )
}

/** The text with its syntax colours, every match marked and the current one marked more. */
private fun painted(
    text: String,
    language: Language?,
    inks: Map<Token, Color>,
    matches: List<Int>,
    matchLength: Int,
    current: Int,
    mark: Color,
): AnnotatedString = buildAnnotatedString {
    append(text)
    if (language != null && text.length <= COLOURED) {
        highlight(text, language).forEach { addStyle(SpanStyle(color = inks.getValue(it.token)), it.start, it.end) }
    }
    for (at in matches) {
        if (at + matchLength <= text.length) {
            addStyle(SpanStyle(background = mark.copy(alpha = if (at == current) .55f else .22f)), at, at + matchLength)
        }
    }
}

/** A one-line field with a grey hint while it is empty. */
@Composable
private fun SmallField(value: String, hint: String, modifier: Modifier, onChange: (String) -> Unit) {
    val colors = GlasmioTheme.colors
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = GlasmioTheme.textStyles.subheadline.copy(color = colors.content),
        cursorBrush = SolidColor(colors.accent),
        modifier = modifier.clip(RoundedCornerShape(50)).background(colors.content.copy(alpha = .08f))
            .padding(horizontal = 14.dp, vertical = 9.dp),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, style = GlasmioTheme.textStyles.subheadline, color = colors.secondaryContent)
                field()
            }
        },
    )
}

@Composable
private fun TextButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick).alpha(if (enabled) 1f else .35f)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        style = GlasmioTheme.textStyles.subheadline,
        color = colors.accent,
    )
}

@Composable
private fun FindRow(query: String, onQuery: (String) -> Unit, index: Int, count: Int, step: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        SmallField(query, "Найти", Modifier.weight(1f), onQuery)
        Text(
            if (query.isEmpty()) "" else "${if (count == 0) 0 else index + 1}/$count",
            style = GlasmioTheme.textStyles.footnote,
            color = GlasmioTheme.colors.secondaryContent,
        )
        RoundButton("chevron.up", "Предыдущее", size = 36.dp, enabled = count > 0) { step(-1) }
        RoundButton("chevron.down", "Следующее", size = 36.dp, enabled = count > 0) { step(1) }
    }
}

@Composable
private fun Reader(activity: ViewerActivity, item: Item, file: Loaded) {
    // Very long lines are cut into pieces; only the first piece carries the line's number.
    val lines = remember(file) {
        file.text.orEmpty().split('\n').flatMapIndexed { number, line ->
            line.chunked(2000).ifEmpty { listOf("") }.mapIndexed { part, piece -> (if (part == 0) number + 1 else null) to piece }
        }
    }
    val language = remember(item) { languageOf(item.name) }
    val inks = inks(GlasmioTheme.colors.isDark)
    val colors = GlasmioTheme.colors
    var finding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var index by remember { mutableIntStateOf(0) }
    val matches = remember(query, lines) {
        if (query.isEmpty()) emptyList()
        else lines.flatMapIndexed { line, (_, text) -> occurrences(text, query).map { line to it } }.take(5000)
    }
    val list = rememberLazyListState()
    LaunchedEffect(matches, index) { matches.getOrNull(index)?.let { list.scrollToItem(maxOf(0, it.first - 4)) } }
    ViewerBar(activity, item) {
        RoundButton("magnifyingglass", "Найти в тексте") {
            finding = !finding
            if (!finding) query = ""
        }
    }
    if (finding) {
        FindRow(query, { query = it; index = 0 }, index, matches.size) { index = (index + it).mod(matches.size) }
    }
    if (file.cut) Note("Показано начало файла: первые 4 МБ.")
    else if (item.writable) Note("Только чтение: файл слишком большой для правки или это не текст в UTF-8.")
    val style = codeStyle()
    val digits = lines.size.toString().length
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 12.dp), state = list) {
        items(lines.size) { line ->
            val (number, text) = lines[line]
            val here = matches.getOrNull(index)
            val shown = painted(
                text, language, inks,
                if (query.isEmpty()) emptyList() else occurrences(text, query),
                query.length, if (here?.first == line) here.second else -1, colors.accent,
            )
            Row {
                Text((number?.toString() ?: "").padStart(digits), style = style, color = colors.secondaryContent)
                Text(shown, Modifier.padding(start = 10.dp), style = style)
            }
        }
    }
}

@Composable
private fun Editor(activity: ViewerActivity, item: Item, original: String) {
    val colors = GlasmioTheme.colors
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("treex", 0) }
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf(TextFieldValue(original)) }
    var saved by remember { mutableStateOf(original) }
    var note by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    val dirty = value.text != saved

    val history = remember { mutableStateListOf<TextFieldValue>() }
    var remembered by remember { mutableLongStateOf(0L) }
    fun change(next: TextFieldValue, separate: Boolean = false) {
        if (next.text != value.text) {
            // Typing in one go is taken back in one go.
            val now = SystemClock.uptimeMillis()
            if (separate || now - remembered > 700 || history.isEmpty()) {
                history.add(value)
                if (history.size > 40) history.removeAt(0)
            }
            remembered = if (separate) 0L else now
        }
        value = next
    }

    var wrap by remember { mutableStateOf(preferences.getBoolean("editor_wrap", false)) }
    var finding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var index by remember { mutableIntStateOf(0) }
    val matches = remember(query, value.text) { occurrences(value.text, query) }
    if (index >= matches.size) index = 0
    val current = matches.getOrNull(index) ?: -1

    fun write(then: () -> Unit = {}) {
        val text = value.text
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        RoundButton("magnifyingglass", "Найти в тексте", size = 36.dp) {
            finding = !finding
            if (!finding) query = ""
        }
        RoundButton("arrow.uturn.backward", "Отменить правку", size = 36.dp, enabled = history.isNotEmpty()) {
            value = history.removeAt(history.lastIndex)
            remembered = 0L
        }
        TextButton(if (wrap) "Перенос строк: да" else "Перенос строк: нет") {
            wrap = !wrap
            preferences.edit().putBoolean("editor_wrap", wrap).apply()
        }
    }
    if (finding) {
        FindRow(query, { query = it; index = 0 }, index, matches.size) { index = (index + it).mod(matches.size) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            SmallField(replacement, "Заменить на", Modifier.weight(1f)) { replacement = it }
            TextButton("Заменить", current >= 0) {
                val text = value.text.replaceRange(current, current + query.length, replacement)
                change(TextFieldValue(text, TextRange(current + replacement.length)), separate = true)
            }
            TextButton("Все", matches.isNotEmpty()) {
                val text = value.text.replace(query, replacement, ignoreCase = true)
                change(TextFieldValue(text), separate = true)
            }
        }
    }
    note?.let { Note(it) }

    val language = remember(item) { languageOf(item.name) }
    val inks = inks(colors.isDark)
    val mark = colors.accent
    val shown = remember(value.text, matches, current, inks, mark) {
        painted(value.text, language, inks, matches, query.length, current, mark)
    }
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(current, query) {
        val result = layout
        if (current >= 0 && result != null && current < result.layoutInput.text.length) {
            val box = result.getBoundingBox(current)
            vertical.animateScrollTo(maxOf(0, box.top.toInt() - vertical.viewportSize / 4))
            horizontal.animateScrollTo(maxOf(0, box.left.toInt() - horizontal.viewportSize / 3))
        }
    }
    val style = codeStyle()
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()) {
        val height = maxHeight
        Row(Modifier.fillMaxSize().verticalScroll(vertical).padding(horizontal = 12.dp)) {
            if (!wrap) {
                val count = value.text.count { it == '\n' } + 1
                val numbers = remember(count) {
                    val width = count.toString().length
                    (1..count).joinToString("\n") { it.toString().padStart(width) }
                }
                Text(numbers, Modifier.padding(end = 10.dp), style = style, color = colors.secondaryContent)
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val space = maxWidth
                Box(if (wrap) Modifier else Modifier.horizontalScroll(horizontal)) {
                    BasicTextField(
                        value = value,
                        onValueChange = { change(it) },
                        textStyle = style,
                        cursorBrush = SolidColor(colors.accent),
                        visualTransformation = {
                            TransformedText(shown.takeIf { own -> own.text == it.text } ?: it, OffsetMapping.Identity)
                        },
                        onTextLayout = { layout = it },
                        // Fills the screen, so a tap below or beside a short text still lands in it.
                        modifier = (if (wrap) Modifier.fillMaxWidth() else Modifier.widthIn(min = space))
                            .heightIn(min = height),
                    )
                }
            }
        }
    }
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
private fun androidx.compose.foundation.layout.RowScope.Choice(text: String, ink: Color, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).clip(RoundedCornerShape(50)).background(GlasmioTheme.colors.content.copy(alpha = .08f))
            .clickable(onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = GlasmioTheme.textStyles.headline, color = ink)
    }
}
