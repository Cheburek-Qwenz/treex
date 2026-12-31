package com.qwenz.treex.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.Page
import com.qwenz.treex.RootState
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import io.github.neoruaa.glasmio.ui.GlasmioListRow

@Composable
fun Choice(title: String, chosen: Boolean, first: Boolean, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val accent = GlasmioTheme.colors.accent
    GlasmioListRow(
        title,
        leading = leading,
        showTopSeparator = !first,
        showDisclosure = false,
        onClick = onClick,
        trailing = { if (chosen) SfIcon("checkmark", "Выбрано", tint = accent, size = 18.dp) },
    )
}

@Composable
fun Toggle(title: String, checked: Boolean, first: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    GlasmioSwitchPreference(
        title = { Text(title) },
        switchContentDescription = title,
        checked = checked,
        onCheckedChange = onChange,
        isEnabled = enabled,
        showTopSeparator = !first,
        rowClickable = true,
    )
}

@Composable
fun SettingsPage(model: AppModel, frame: Frame) {
    val state = model.rootState
    ListPage("Настройки", frame) {
        item("turbo") {
            Group(footer = "Выключает стекло, фон, миниатюры и переходы. Ваши настройки оформления запоминаются.") {
                Toggle("Оптимизация", model.turbo, first = true) { model.chooseTurbo(it) }
            }
        }
        item("look") {
            Group {
                GlasmioListRow(
                    "Оформление",
                    subtitle = "Цвет, фон, стекло, вид списка, значок",
                    systemName = "paintbrush",
                    showTopSeparator = false,
                    onClick = { model.open(Page.LookSettings) },
                )
            }
        }
        item("bin") {
            Group(footer = "Удалённое лежит в корзине, пока вы её не очистите. Файлы из системных папок удаляются сразу.") {
                Toggle("Корзина", model.useBin, first = true) { model.chooseBin(it) }
            }
        }
        item("files") {
            Group("Файлы") {
                Toggle("Скрытые файлы", model.showHidden, first = true) { model.chooseHidden(it) }
                sortTitles.forEach { (sort, title) ->
                    Choice(title, model.sort == sort, first = false) { model.chooseSort(sort) }
                }
            }
        }
        item("root") {
            val status = when (state) {
                RootState.Off -> "Нужен для системных папок, чужих данных и консоли с правами root."
                RootState.Connecting -> "Жду разрешения от менеджера root…"
                is RootState.On -> "Сервер работает с правами root и закроется вместе с Treex."
                is RootState.Failed -> state.reason
            }
            Group("Root", status) {
                Toggle(
                    "Root-доступ",
                    state is RootState.On || state == RootState.Connecting,
                    first = true,
                    enabled = state != RootState.Connecting,
                ) { if (it) model.connectRoot() else model.disconnectRoot() }
            }
        }
        item("about") {
            Group("О приложении") {
                GlasmioListRow("Treex", detail = "0.10.0", showTopSeparator = false)
                GlasmioListRow("Интерфейс", detail = "Glasmio 0.1.7")
            }
        }
    }
}
