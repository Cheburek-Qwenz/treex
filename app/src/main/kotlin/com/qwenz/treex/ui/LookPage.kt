package com.qwenz.treex.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qwenz.treex.Accent
import com.qwenz.treex.AppIcon
import com.qwenz.treex.AppModel
import com.qwenz.treex.Appearance
import com.qwenz.treex.Bars
import com.qwenz.treex.Material
import com.qwenz.treex.Motion
import com.qwenz.treex.Preset
import com.qwenz.treex.Density
import com.qwenz.treex.accentColor
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioSlider

@Composable
fun LookPage(model: AppModel, frame: Frame) {
    val look = model.look
    val dark = GlasmioTheme.colors.isDark
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) model.chooseWallpaper(uri)
    }
    ListPage("Оформление", frame) {
        item("presets") {
            Group("Готовые темы", "Меняет цвет, панели и список. Ваш фон остаётся.") {
                Preset.entries.forEach { preset ->
                    GlasmioListRow(
                        preset.title,
                        subtitle = preset.hint,
                        leading = {
                            Box(
                                Modifier.size(24.dp).clip(RoundedCornerShape(7.dp))
                                    .background(accentColor(preset.accent, look.hue, dark)),
                            )
                        },
                        showTopSeparator = preset.ordinal != 0,
                        showDisclosure = false,
                        onClick = { model.choosePreset(preset) },
                        trailing = {
                            if (preset.matches(model.appearance, model.accent, model.surfaces, model.look)) {
                                SfIcon("checkmark", "Выбрано", tint = GlasmioTheme.colors.accent, size = 18.dp)
                            }
                        },
                    )
                }
            }
        }
        item("theme") {
            Group("Тема") {
                Appearance.entries.forEach { option ->
                    Choice(option.title, model.appearance == option, option.ordinal == 0) { model.chooseAppearance(option) }
                }
                Toggle("Чистый чёрный", look.black, first = false) { model.chooseLook(look.copy(black = it)) }
            }
        }
        item("accent") {
            Group("Цвет") {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Accent.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            row.forEach { option -> Swatch(option, model.accent == option, look.hue, dark) { model.chooseAccent(option) } }
                        }
                    }
                    if (model.accent == Accent.Custom) {
                        // The theme is rebuilt only when the finger lifts.
                        var hue by remember { mutableFloatStateOf(look.hue) }
                        Box(
                            Modifier.fillMaxWidth().padding(top = 2.dp).clip(CircleShape)
                                .background(Brush.horizontalGradient(rainbow)).height(8.dp),
                        )
                        GlasmioSlider(
                            value = hue,
                            onValueChange = { hue = it },
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Оттенок" },
                            valueRange = 0f..359f,
                            trackConfiguration = null,
                            thumbTintColor = accentColor(Accent.Custom, hue, dark),
                            onValueChangeFinished = { model.chooseLook(look.copy(hue = hue)) },
                        )
                    }
                }
            }
        }
        item("surfaces") {
            val surfaces = model.surfaces
            Group(
                "Стекло и панели",
                if (model.turbo) "Сейчас включена оптимизация: всё сплошное, что бы здесь ни было выбрано."
                else "Блюр — самое тяжёлое. Прозрачные и сплошные панели его не считают.",
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Kind("Нижняя панель и кнопки", Bars.entries.map { it.title.removePrefix("Жидкое ").replaceFirstChar(Char::uppercase) }, surfaces.bars.ordinal) {
                        model.chooseSurfaces(surfaces.copy(bars = Bars.entries[it]))
                    }
                    Kind("Меню", materials, surfaces.menus.ordinal) {
                        model.chooseSurfaces(surfaces.copy(menus = Material.entries[it]))
                    }
                    Kind("Диалоги", materials, surfaces.dialogs.ordinal) {
                        model.chooseSurfaces(surfaces.copy(dialogs = Material.entries[it]))
                    }
                    if (surfaces.menus != Material.Solid || surfaces.dialogs != Material.Solid) {
                        Amount("Плотность панелей", surfaces.opacity, .35f..1f) { model.chooseSurfaces(model.surfaces.copy(opacity = it)) }
                    }
                    if (surfaces.menus == Material.Glass || surfaces.dialogs == Material.Glass) {
                        Amount("Размытие", surfaces.blur, 0f..30f) { model.chooseSurfaces(model.surfaces.copy(blur = it)) }
                        Amount("Преломление на краях", surfaces.lens, 0f..2f) { model.chooseSurfaces(model.surfaces.copy(lens = it)) }
                    }
                    Amount("Скругление списков и окон", surfaces.corners, 8f..34f) {
                        model.chooseSurfaces(model.surfaces.copy(corners = it))
                    }
                    Amount("Затемнение под окнами", surfaces.scrim, 0f..0.7f) { model.chooseSurfaces(model.surfaces.copy(scrim = it)) }
                }
                Toggle("Обводка панелей", surfaces.outline, first = false) { model.chooseSurfaces(surfaces.copy(outline = it)) }
                if (model.turbo) {
                    GlasmioListRow("Выключить оптимизацию", systemName = "bolt.slash", showDisclosure = false, onClick = { model.chooseTurbo(false) })
                }
            }
        }
        item("motion") {
            val surfaces = model.surfaces
            Group("Живость", "Потяните открытое меню или окно пальцем: оно растянется и вернётся.") {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Kind("Появление меню и окон", Motion.entries.map { it.title }, surfaces.motion.ordinal) {
                        model.chooseSurfaces(surfaces.copy(motion = Motion.entries[it]))
                    }
                    Amount("Растяжение", surfaces.stretch, 0f..3f) { model.chooseSurfaces(model.surfaces.copy(stretch = it)) }
                }
                Toggle("Вибрация при выделении", look.vibrate, first = false) { model.chooseLook(look.copy(vibrate = it)) }
            }
        }
        item("wallpaper") {
            Group("Фон") {
                GlasmioListRow(
                    if (look.wallpaper == 0L) "Выбрать картинку" else "Другая картинка",
                    systemName = "photo",
                    showTopSeparator = false,
                    onClick = { picture.launch("image/*") },
                )
                if (look.wallpaper != 0L) {
                    GlasmioListRow(
                        "Убрать фон",
                        systemName = "xmark.circle",
                        showDisclosure = false,
                        onClick = { model.chooseLook(look.copy(wallpaper = 0)) },
                    )
                    var dim by remember { mutableFloatStateOf(look.dim) }
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Приглушить", style = GlasmioTheme.textStyles.body, color = GlasmioTheme.colors.content)
                        GlasmioSlider(
                            value = dim,
                            onValueChange = { dim = it },
                            modifier = Modifier.fillMaxWidth(),
                            valueRange = 0f..0.85f,
                            trackConfiguration = null,
                            onValueChangeFinished = { model.chooseLook(look.copy(dim = dim)) },
                        )
                    }
                }
            }
        }
        item("list") {
            Group("Список файлов") {
                Choice("Дерево", !look.grid, first = true) { model.chooseLook(look.copy(grid = false)) }
                Choice("Сетка", look.grid, first = false) { model.chooseLook(look.copy(grid = true)) }
                Toggle("Линии дерева", look.treeLines, first = false, enabled = !look.grid) {
                    model.chooseLook(look.copy(treeLines = it))
                }
                Toggle("Разноцветные папки", look.colorfulFolders, first = false) {
                    model.chooseLook(look.copy(colorfulFolders = it))
                }
                Toggle("Дата под именем", look.showDate, first = false) { model.chooseLook(look.copy(showDate = it)) }
                Toggle("Размер файла справа", look.showSize, first = false) { model.chooseLook(look.copy(showSize = it)) }
            }
        }
        item("density") {
            Group("Размер строк") {
                Density.entries.forEach { option ->
                    Choice(option.title, look.density == option, option.ordinal == 0) {
                        model.chooseLook(look.copy(density = option))
                    }
                }
            }
        }
        item("icon") {
            Group("Значок приложения", "Если после смены значок пропал с рабочего стола, верните его из списка приложений.") {
                AppIcon.entries.forEach { option ->
                    Choice(
                        option.title,
                        model.icon == option,
                        option.ordinal == 0,
                        leading = { Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(Color(option.color))) },
                    ) { model.chooseIcon(option) }
                }
            }
        }
    }
}

private val materials = listOf("Стекло", "Прозрачные", "Сплошные")

@Composable
private fun Kind(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = GlasmioTheme.textStyles.body, color = GlasmioTheme.colors.content)
        Segments(options, selected, onSelect = onSelect)
    }
}

/** A named slider that applies when the finger lifts. */
@Composable
private fun Amount(title: String, current: Float, range: ClosedFloatingPointRange<Float>, onChosen: (Float) -> Unit) {
    var value by remember(current) { mutableFloatStateOf(current) }
    Column {
        Text(title, style = GlasmioTheme.textStyles.body, color = GlasmioTheme.colors.content)
        GlasmioSlider(
            value = value,
            onValueChange = { value = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
            valueRange = range,
            trackConfiguration = null,
            onValueChangeFinished = { onChosen(value) },
        )
    }
}

private val rainbow = (0..6).map { Color.hsv(it * 60f % 360f, .75f, .9f) }

@Composable
private fun Swatch(option: Accent, chosen: Boolean, hue: Float, dark: Boolean, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    Box(
        Modifier.size(52.dp)
            .semantics { contentDescription = option.title }
            .clip(CircleShape)
            .border(2.dp, if (chosen) colors.content else Color.Transparent, CircleShape)
            .clickable(onClick = onClick)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val fill = if (option == Accent.Custom) Brush.sweepGradient(rainbow)
        else accentColor(option, hue, dark).let { Brush.linearGradient(listOf(it, it)) }
        Box(Modifier.size(40.dp).clip(CircleShape).background(fill))
    }
}
