package com.qwenz.treex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qwenz.treex.AppModel
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.ui.GlasmioTextField

@Composable
fun ConsolePage(model: AppModel, frame: Frame) {
    val colors = GlasmioTheme.colors
    var command by remember { mutableStateOf(TextFieldValue()) }
    val scroll = rememberScrollState()
    LaunchedEffect(model.consoleText) { scroll.scrollTo(scroll.maxValue) }

    val busy = model.consoleBusy
    val actions = remember(busy) {
        listOf(
            if (busy) {
                GlasmioHeaderAction("stop", "xmark", "Остановить", { model.stopCommand() }) { SfIcon("xmark", null) }
            } else {
                GlasmioHeaderAction("clear", "trash", "Очистить", { model.runCommand("clear") }) { SfIcon("trash", null) }
            },
        )
    }
    SideEffect { frame.header.actions = actions }

    fun send() {
        if (model.consoleBusy) return
        model.runCommand(command.text)
        command = TextFieldValue()
    }

    Column(
        Modifier.fillMaxSize()
            .background(colors.groupedBackground)
            .padding(top = frame.headerPadding.calculateTopPadding(), start = 16.dp, end = 16.dp)
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            model.consoleDirectory,
            style = GlasmioTheme.textStyles.footnote,
            color = colors.secondaryContent,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
        )
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(colors.elevatedBackground)
                .verticalScroll(scroll)
                .padding(16.dp),
        ) {
            SelectionContainer {
                Text(
                    model.consoleText.ifEmpty { "Введите команду, например ls -la" },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = if (model.consoleText.isEmpty()) colors.secondaryContent else colors.content,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlasmioTextField(
                command,
                { command = it },
                modifier = Modifier.weight(1f),
                placeholder = if (busy) "Выполняется…" else "Команда",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
        }
    }
}
