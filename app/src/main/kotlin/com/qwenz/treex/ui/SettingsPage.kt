package com.qwenz.treex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.qwenz.treex.Accent
import com.qwenz.treex.Appearance
import com.qwenz.treex.AppModel
import com.qwenz.treex.RootState
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import io.github.neoruaa.glasmio.ui.GlasmioListRow

@Composable
private fun Choice(title: String, chosen: Boolean, first: Boolean, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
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
private fun Toggle(title: String, checked: Boolean, first: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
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
    val dark = GlasmioTheme.colors.isDark
    val state = model.rootState
    ListPage("Настройки", frame) {
        item("theme") {
            Group("Тема") {
                Appearance.entries.forEach { option ->
                    Choice(option.title, model.appearance == option, option.ordinal == 0) { model.chooseAppearance(option) }
                }
            }
        }
        item("glass") {
            Group(footer = "Если список дёргается при прокрутке, выключите стекло: панели станут непрозрачными.") {
                Toggle("Жидкое стекло", model.glass, first = true) { model.chooseGlass(it) }
            }
        }
        item("accent") {
            Group("Цвет") {
                Accent.entries.forEach { option ->
                    val color = Color(if (dark) option.dark else option.light)
                    Choice(
                        option.title,
                        model.accent == option,
                        option.ordinal == 0,
                        leading = { Box(Modifier.size(24.dp).clip(CircleShape).background(color)) },
                    ) { model.chooseAccent(option) }
                }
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
                GlasmioListRow("Treex", detail = "0.3.0", showTopSeparator = false)
                GlasmioListRow("Интерфейс", detail = "Glasmio 0.1.7")
            }
        }
    }
}
