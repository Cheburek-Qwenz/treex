package com.qwenz.treex.ui

import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.icons.SfIcon
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.Page
import com.qwenz.treex.RootState
import com.qwenz.treex.ops.Servers
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.preference.GlasmioPreferenceGroupTitle
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import java.io.File

@Composable
fun Group(title: String? = null, footer: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 20.dp)) {
        if (title != null) GlasmioPreferenceGroupTitle(title)
        GlasmioGroupedList { content() }
        if (footer != null) {
            Text(
                footer,
                Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                style = GlasmioTheme.textStyles.footnote,
                color = GlasmioTheme.colors.secondaryContent,
            )
        }
    }
}

@Composable
fun HomePage(model: AppModel, frame: Frame) {
    val context = LocalContext.current
    val volumes = model.places.filter { it.isVolume }
    val folders = model.places.filterNot { it.isVolume }
    val state = model.rootState
    val turbo = model.turbo
    val accent = GlasmioTheme.colors.accent
    val actions = remember(turbo, accent) {
        val icon = if (turbo) "bolt.fill" else "bolt"
        listOf(
            GlasmioHeaderAction("turbo", icon, "Оптимизация", { model.chooseTurbo(!model.turbo) }) {
                if (turbo) SfIcon("bolt.fill", null, tint = accent) else SfIcon("bolt", null)
            },
        )
    }
    SideEffect { frame.header.actions = actions }
    ListPage("Treex", frame) {
        item("volumes") {
            Group("Хранилище") {
                volumes.forEachIndexed { index, place ->
                    GlasmioListRow(
                        place.title,
                        subtitle = freeSpace(context, place.path),
                        systemName = place.icon,
                        showTopSeparator = index > 0,
                        onClick = { model.openFolder(place.path) },
                    )
                }
            }
        }
        if (folders.isNotEmpty()) item("folders") {
            Group("Папки") {
                folders.forEachIndexed { index, place ->
                    GlasmioListRow(
                        place.title,
                        systemName = place.icon,
                        showTopSeparator = index > 0,
                        onClick = { model.openFolder(place.path) },
                    )
                }
            }
        }
        val favorites = model.favorites.filter { File(it).isDirectory || !model.isOpen(it) }
        if (favorites.isNotEmpty()) item("favorites") {
            Group("Избранное") {
                favorites.forEachIndexed { index, path ->
                    GlasmioListRow(
                        File(path).name,
                        subtitle = File(path).parent,
                        systemName = "star",
                        showTopSeparator = index > 0,
                        onClick = { model.openFolder(path) },
                    )
                }
            }
        }
        if (model.picker == null) item("tools") {
            Group("Инструменты") {
                GlasmioListRow(
                    "Недавние файлы",
                    systemName = "clock",
                    showTopSeparator = false,
                    onClick = { model.open(Page.Recent) },
                )
                GlasmioListRow(
                    "Что занимает место",
                    systemName = "chart.pie",
                    onClick = { model.open(Page.Usage(volumes.first().path)) },
                )
                GlasmioListRow("Дубликаты", systemName = "doc.on.doc", onClick = { model.open(Page.Duplicates) })
                GlasmioListRow("Приложения", systemName = "square.grid.2x2", onClick = { model.open(Page.Apps) })
                GlasmioListRow("Корзина", systemName = "trash", onClick = { model.open(Page.Bin) })
            }
        }
        if (model.picker == null) item("network") {
            Group("Сеть") {
                GlasmioListRow(
                    "Серверы и доступ по Wi-Fi",
                    subtitle = if (Servers.running) "Работают" else null,
                    systemName = "antenna.radiowaves.left.and.right",
                    showTopSeparator = false,
                    onClick = { model.open(Page.Servers) },
                )
                GlasmioListRow("FTP-клиент", systemName = "network", onClick = { model.open(Page.Ftp) })
            }
        }
        if (model.picker == null) item("root") {
            val status = when (state) {
                RootState.Off -> "Treex попросит root при первом открытии. Разрешите его в Magisk или KernelSU."
                RootState.Connecting -> "Жду разрешения от менеджера root…"
                is RootState.On -> "Root-сервер работает."
                is RootState.Failed -> state.reason
            }
            Group("Root", status) {
                GlasmioListRow(
                    "Корень системы",
                    systemName = "externaldrive",
                    showTopSeparator = false,
                    onClick = { model.connectRoot { model.openFolder("/") } },
                )
                GlasmioListRow(
                    "Данные приложений",
                    systemName = "lock.open",
                    onClick = { model.connectRoot { model.openFolder("/data/data") } },
                )
                GlasmioListRow("Консоль", systemName = "terminal", onClick = { model.openConsole() })
            }
        }
    }
}
