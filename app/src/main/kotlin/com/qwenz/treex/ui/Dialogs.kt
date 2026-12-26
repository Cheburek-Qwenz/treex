package com.qwenz.treex.ui

import android.text.format.Formatter
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.qwenz.treex.ExplorerModel
import com.qwenz.treex.fs.FileOps
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

sealed interface Dialog {
    data class Create(val folder: Boolean) : Dialog
    data class Rename(val path: String) : Dialog
    data class Delete(val paths: List<String>) : Dialog
    data class Info(val paths: List<String>) : Dialog
}

/** Keeps the last dialog composed after it closes, so Glasmio can animate it away. */
@Composable
fun Dialogs(model: ExplorerModel, dialog: Dialog?, dismiss: () -> Unit) {
    var last by remember { mutableStateOf<Dialog?>(null) }
    var session by remember { mutableIntStateOf(0) }
    if (dialog != null && dialog != last) {
        last = dialog
        session++
    }
    val shown = last ?: return
    val visible = dialog != null
    val cancel = GlasmioAlertButtonSpec("Отмена", dismiss, role = GlasmioAlertButtonRole.Cancel)

    key(session) {
        when (shown) {
            is Dialog.Create -> NameDialog(
                visible, if (shown.folder) "Новая папка" else "Новый файл", "", "Создать", dismiss,
            ) { model.create(it, shown.folder) }

            is Dialog.Rename -> NameDialog(
                visible, "Переименовать", remember { File(shown.path).name }, "Переименовать", dismiss,
            ) { model.rename(shown.path, it) }

            is Dialog.Delete -> GlasmioAlertDialog(
                visible = visible,
                onDismissRequest = dismiss,
                title = if (shown.paths.size == 1) "Удалить «${File(shown.paths[0]).name}»?" else "Удалить объекты: ${shown.paths.size}?",
                message = "Корзины нет, вернуть удалённое не получится.",
                buttons = listOf(
                    cancel,
                    GlasmioAlertButtonSpec("Удалить", { dismiss(); model.delete(shown.paths) }, role = GlasmioAlertButtonRole.Destructive),
                ),
            )

            is Dialog.Info -> InfoDialog(visible, shown.paths, dismiss)
        }
    }
}

@Composable
private fun NameDialog(
    visible: Boolean,
    title: String,
    initial: String,
    confirm: String,
    dismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    // The name is selected without the extension, ready to be typed over.
    var value by remember {
        val end = initial.lastIndexOf('.').takeIf { it > 0 } ?: initial.length
        mutableStateOf(TextFieldValue(initial, TextRange(0, end)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    GlasmioAlertDialog(
        visible = visible,
        onDismissRequest = dismiss,
        title = title,
        buttons = listOf(
            GlasmioAlertButtonSpec("Отмена", dismiss, role = GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec(confirm, { dismiss(); onConfirm(value.text.trim()) }, enabled = FileOps.validName(value.text.trim())),
        ),
    ) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(value, { value = it }, placeholder = "Имя", modifier = Modifier.focusRequester(focus))
        }
    }
}

@Composable
private fun InfoDialog(visible: Boolean, paths: List<String>, dismiss: () -> Unit) {
    val context = LocalContext.current
    val size by produceState<Long?>(null, paths) {
        value = withContext(Dispatchers.IO) {
            runCatching { paths.sumOf { path -> FileOps.totalBytes(File(path)) { ensureActive() } } }.getOrNull()
        }
    }
    val single = paths.singleOrNull()?.let(::File)
    val lines = buildList {
        add("Размер: " + (size?.let { Formatter.formatFileSize(context, it) } ?: "считаю…"))
        if (single != null) {
            add("Изменён: " + formatDate(single.lastModified()))
            add(single.path)
        }
    }
    GlasmioAlertDialog(
        visible = visible,
        onDismissRequest = dismiss,
        title = single?.name ?: "Объектов: ${paths.size}",
        message = lines.joinToString("\n"),
        buttons = listOf(GlasmioAlertButtonSpec("Готово", dismiss)),
    )
}
