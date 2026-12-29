package com.qwenz.treex.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import com.qwenz.treex.fs.digests
import com.qwenz.treex.fs.Trashed
import com.qwenz.treex.fs.BatchRename
import androidx.compose.runtime.rememberCoroutineScope
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import android.content.ClipboardManager
import android.content.ClipData
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.RootState
import com.qwenz.treex.fs.FileOps
import com.qwenz.treex.fs.Zip
import com.qwenz.treex.net.Remote
import com.qwenz.treex.ops.ApkInfo
import com.qwenz.treex.ops.FtpSession
import com.qwenz.treex.ops.Installer
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import java.io.File

sealed interface Dialog {
    data class Create(val folder: Boolean) : Dialog
    data class Rename(val path: String) : Dialog
    data class Delete(val paths: List<String>) : Dialog
    data class Info(val paths: List<String>) : Dialog
    data class Install(val path: String) : Dialog
    data class RemoteFile(val file: Remote) : Dialog
    data object RemoteFolder : Dialog
    data class GoTo(val from: String) : Dialog
    data class Mode(val path: String) : Dialog
    data class Compress(val paths: List<String>) : Dialog
    data class RenameMany(val paths: List<String>) : Dialog
    data class Extras(val paths: List<String>) : Dialog
    data class Binned(val entry: Trashed) : Dialog
    data class EmptyBin(val entries: List<Trashed>) : Dialog
    data class App(val app: InstalledApp) : Dialog
}

/** Keeps the last dialog composed after it closes, so Glasmio can animate it away. */
@Composable
fun Dialogs(model: AppModel, dialog: Dialog?, show: (Dialog) -> Unit, dismiss: () -> Unit) {
    var last by remember { mutableStateOf<Dialog?>(null) }
    var session by remember { mutableIntStateOf(0) }
    if (dialog != null && dialog != last) {
        last = dialog
        session++
    }
    val shown = last ?: return
    val visible = dialog != null
    key(session) {
        when (shown) {
            is Dialog.Create -> NameDialog(
                visible, if (shown.folder) "Новая папка" else "Новый файл", "", "Создать", dismiss,
            ) { model.create(it, shown.folder) }

            is Dialog.Rename -> NameDialog(
                visible, "Переименовать", remember { File(shown.path).name }, "Переименовать", dismiss,
            ) { model.rename(shown.path, it) }

            is Dialog.Delete -> DeleteDialog(model, visible, shown.paths, dismiss)

            is Dialog.Extras -> DeleteDialog(model, visible, shown.paths, dismiss) { model.deleteExtras() }

            is Dialog.RemoteFile -> ActionsDialog(
                visible,
                shown.file.name,
                null,
                dismiss,
                listOf(
                    "Скачать в Загрузки" to { FtpSession.download(shown.file) },
                    "Удалить на сервере" to { FtpSession.delete(shown.file) },
                ),
            )

            Dialog.RemoteFolder -> NameDialog(visible, "Новая папка на сервере", "", "Создать", dismiss) { FtpSession.makeFolder(it) }

            is Dialog.Install -> InstallDialog(model, visible, shown.path, dismiss)

            is Dialog.GoTo -> FieldDialog(
                visible, "Перейти по пути", shown.from, "Перейти", "/storage/emulated/0",
                { it.startsWith("/") }, dismiss,
            ) { model.openFolder(it.trimEnd('/').ifEmpty { "/" }) }

            is Dialog.Mode -> ModeDialog(model, visible, shown.path, dismiss)

            is Dialog.Compress -> NameDialog(
                visible,
                "Сжать в ZIP",
                remember { (shown.paths.singleOrNull()?.let { File(it).nameWithoutExtension } ?: "Архив") + ".zip" },
                "Сжать",
                dismiss,
            ) { model.compress(shown.paths, it) }

            is Dialog.RenameMany -> RenameManyDialog(model, visible, shown.paths, dismiss)

            is Dialog.Binned -> ActionsDialog(
                visible,
                shown.entry.item.name,
                shown.entry.original,
                dismiss,
                listOf(
                    "Восстановить" to { model.restore(shown.entry) },
                    "Удалить навсегда" to { model.purge(listOf(shown.entry)) },
                ),
            )

            is Dialog.EmptyBin -> ActionsDialog(
                visible,
                "Очистить корзину?",
                "Объектов: ${shown.entries.size}. Вернуть их будет нельзя.",
                dismiss,
                listOf("Удалить навсегда" to { model.purge(shown.entries) }),
            )

            is Dialog.App -> AppDialog(model, visible, shown.app, dismiss)

            is Dialog.Info -> InfoDialog(model, visible, shown.paths, dismiss)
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
    TreexDialog(
        visible = visible,
        onDismissRequest = dismiss,
        title = title,
    ) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(value, { value = it }, placeholder = "Имя", modifier = Modifier.focusRequester(focus))
        }
        Buttons {
            DialogButton("Отмена", onClick = dismiss)
            DialogButton(confirm, primary = true, enabled = FileOps.validName(value.text.trim())) {
                dismiss()
                onConfirm(value.text.trim())
            }
        }
    }
}

/** One line of text that is checked before the button lights up. */
@Composable
private fun FieldDialog(
    visible: Boolean,
    title: String,
    initial: String,
    confirm: String,
    hint: String,
    valid: (String) -> Boolean,
    dismiss: () -> Unit,
    message: String? = null,
    onConfirm: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    TreexDialog(visible = visible, onDismissRequest = dismiss, title = title, message = message) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(value, { value = it }, placeholder = hint, modifier = Modifier.focusRequester(focus))
        }
        Buttons {
            DialogButton("Отмена", onClick = dismiss)
            DialogButton(confirm, primary = true, enabled = valid(value.text.trim())) {
                dismiss()
                onConfirm(value.text.trim())
            }
        }
    }
}

@Composable
private fun ModeDialog(model: AppModel, visible: Boolean, path: String, dismiss: () -> Unit) {
    val current by produceState("", path) { value = model.modeOf(path) }
    FieldDialog(
        visible, "Права доступа", current, "Применить", "755",
        { it.matches(Regex("[0-7]{3,4}")) }, dismiss,
        message = File(path).name + "\nТри цифры: владелец, группа, остальные. 4 читать, 2 менять, 1 запускать.",
    ) {
        model.clearSelection()
        model.setMode(path, it)
    }
}

@Composable
private fun InstallDialog(model: AppModel, visible: Boolean, path: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    var loaded by remember { mutableStateOf(false) }
    val info by produceState<ApkInfo?>(null, path) {
        value = withContext(Dispatchers.IO) { Installer.info(context, file) }
        loaded = true
    }
    val found = info
    val message = when {
        found != null -> buildList {
            add(found.packageName)
            add("Версия: ${found.version}")
            found.installed?.let { add("Сейчас стоит: $it") }
            add(Formatter.formatFileSize(context, file.length()))
        }.joinToString("\n")
        loaded -> "Не получилось прочитать, что внутри"
        else -> "Читаю…"
    }
    val rooted = model.rootState is RootState.On
    fun install(withRoot: Boolean) {
        dismiss()
        Installer.install(context, file, found!!.packageName, withRoot)
    }
    TreexDialog(visible = visible, onDismissRequest = dismiss, title = found?.label ?: file.name, message = message) {
        Buttons {
            DialogButton(if (found?.installed != null) "Обновить" else "Установить", primary = true, enabled = found != null) {
                install(false)
            }
        }
        if (rooted) {
            Buttons { DialogButton("Установить через root", enabled = found != null) { install(true) } }
        }
        Buttons {
            DialogButton("Открыть как папку") {
                dismiss()
                model.openFolder(Zip.root(path))
            }
        }
        Buttons { DialogButton("Отмена", onClick = dismiss) }
    }
}

@Composable
private fun InfoDialog(model: AppModel, visible: Boolean, paths: List<String>, dismiss: () -> Unit) {
    val context = LocalContext.current
    val size by produceState<Long?>(null, paths) { value = model.sizeOf(paths) }
    val single = paths.singleOrNull()?.let(::File)
    var sums by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val file = single?.takeIf { it.isFile && it.canRead() }
    val lines = buildList {
        add("Размер: " + (size?.let { Formatter.formatFileSize(context, it) } ?: "считаю…"))
        if (single != null) {
            formatDate(single.lastModified()).takeIf { it.isNotEmpty() }?.let { add("Изменён: $it") }
            add(single.path)
        }
        sums?.let { add(""); add(it) }
    }
    TreexDialog(
        visible = visible,
        onDismissRequest = dismiss,
        title = single?.name ?: "Объектов: ${paths.size}",
        message = lines.joinToString("\n"),
    ) {
        Buttons {
            if (file != null) {
                if (sums == null || sums == COUNTING) {
                    DialogButton("Суммы", enabled = sums == null) {
                        sums = COUNTING
                        scope.launch {
                            val names = listOf("MD5", "SHA-1", "SHA-256")
                            sums = withContext(Dispatchers.IO) {
                                runCatching {
                                    names.zip(digests(file, names) { ensureActive() }).joinToString("\n") { "${it.first}: ${it.second}" }
                                }.getOrElse { "Не получилось прочитать файл" }
                            }
                        }
                    }
                } else {
                    DialogButton("Копировать") {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(file.name, sums))
                        model.message = "Суммы скопированы"
                    }
                }
            }
            DialogButton("Готово", primary = true, onClick = dismiss)
        }
    }
}

private const val COUNTING = "Считаю суммы…"

@Composable
private fun DeleteDialog(
    model: AppModel,
    visible: Boolean,
    paths: List<String>,
    dismiss: () -> Unit,
    delete: () -> Unit = { model.delete(paths) },
) {
    val bin = remember(paths) { model.canBin(paths) }
    ActionsDialog(
        visible,
        if (paths.size == 1) "Удалить «${File(paths[0]).name}»?" else "Удалить объекты: ${paths.size}?",
        if (bin) "Отправится в корзину." else "Мимо корзины: вернуть не получится.",
        dismiss,
        listOf((if (bin) "В корзину" else "Удалить навсегда") to delete),
    )
}

/** A title, a column of actions and a way out. */
@Composable
private fun ActionsDialog(
    visible: Boolean,
    title: String,
    message: String?,
    dismiss: () -> Unit,
    actions: List<Pair<String, () -> Unit>>,
) {
    TreexDialog(visible = visible, onDismissRequest = dismiss, title = title, message = message) {
        for ((label, action) in actions) {
            Buttons {
                DialogButton(label, destructive = label.startsWith("Удалить") || label == "В корзину") {
                    dismiss()
                    action()
                }
            }
        }
        Buttons { DialogButton("Отмена", onClick = dismiss) }
    }
}

@Composable
private fun RenameManyDialog(model: AppModel, visible: Boolean, paths: List<String>, dismiss: () -> Unit) {
    val files = remember(paths) { paths.map(::File).sortedBy { it.name.lowercase() } }
    var template by remember { mutableStateOf(TextFieldValue("{name} {n}")) }
    var find by remember { mutableStateOf(TextFieldValue()) }
    var replace by remember { mutableStateOf(TextFieldValue()) }
    val names = BatchRename.names(files, template.text, find.text, replace.text)
    val valid = names.all(FileOps::validName) && names.toSet().size == names.size
    val preview = names.take(3).joinToString("\n") + if (names.size > 3) "\n…" else ""
    TreexDialog(
        visible = visible,
        onDismissRequest = dismiss,
        title = "Переименовать: ${files.size}",
        message = "{name} это старое имя, {n} номер по порядку.\n\n" +
            if (valid) preview else "Имена повторяются или пустые",
    ) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(template, { template = it }, placeholder = "Шаблон")
            GlasmioAlertTextField(find, { find = it }, placeholder = "Найти в имени")
            GlasmioAlertTextField(replace, { replace = it }, placeholder = "Заменить на")
        }
        Buttons {
            DialogButton("Отмена", onClick = dismiss)
            DialogButton("Готово", primary = true, enabled = valid) {
                dismiss()
                model.batchRename(files.map { it.path }, names)
            }
        }
    }
}

@Composable
private fun AppDialog(model: AppModel, visible: Boolean, app: InstalledApp, dismiss: () -> Unit) {
    val context = LocalContext.current
    fun start(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { model.message = "Не получилось открыть" }
    }
    val own = app.packageName == context.packageName
    ActionsDialog(
        visible,
        app.label,
        app.packageName,
        dismiss,
        listOfNotNull(
            "Сохранить APK в Загрузки" to { model.saveApk(app.label, app.version, app.files) },
            if (own) null else "Открыть" to {
                context.packageManager.getLaunchIntentForPackage(app.packageName)?.let(::start)
                Unit
            },
            "О приложении" to {
                start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
            },
            if (own || app.system) null else "Удалить приложение" to {
                start(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
            },
        ),
    )
}

@Composable
private fun Buttons(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun RowScope.DialogButton(
    text: String,
    primary: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val fill = if (primary) colors.accent else colors.content.copy(alpha = .08f)
    val ink = when {
        primary -> colors.groupedBackground
        destructive -> colors.destructive
        else -> colors.content
    }
    Box(
        Modifier.weight(1f)
            .alpha(if (enabled) 1f else .4f)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = GlasmioTheme.textStyles.headline, color = ink)
    }
}
