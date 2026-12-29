package com.qwenz.treex.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.qwenz.treex.AppModel
import com.qwenz.treex.fs.Zip
import com.qwenz.treex.ops.FtpSession
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import io.github.neoruaa.glasmio.ui.GlasmioListRow

@Composable
fun FtpPage(model: AppModel, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("treex", 0) }
    var host by remember { mutableStateOf(TextFieldValue(preferences.getString("ftp_host", "").orEmpty())) }
    var port by remember { mutableStateOf(TextFieldValue(preferences.getString("ftp_port", "21").orEmpty())) }
    var user by remember { mutableStateOf(TextFieldValue(preferences.getString("ftp_user", "anonymous").orEmpty())) }
    var password by remember { mutableStateOf(TextFieldValue()) }

    ListPage("FTP-клиент", frame) {
        if (!FtpSession.connected) {
            item("form") {
                GlasmioAlertFieldGroup {
                    GlasmioAlertTextField(host, { host = it }, placeholder = "Адрес сервера")
                    GlasmioAlertTextField(
                        port, { port = it }, placeholder = "Порт",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    GlasmioAlertTextField(user, { user = it }, placeholder = "Логин")
                    GlasmioAlertTextField(
                        password, { password = it }, placeholder = "Пароль",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
            }
            item("connect") {
                Group {
                    GlasmioListRow(
                        if (FtpSession.busy) "Подключаюсь…" else "Подключиться",
                        systemName = "network",
                        showTopSeparator = false,
                        showDisclosure = false,
                        onClick = {
                            val address = host.text.trim().removePrefix("ftp://").trimEnd('/')
                            val number = port.text.trim().toIntOrNull()?.takeIf { it in 1..65535 }
                            if (address.isEmpty() || number == null) {
                                model.message = "Проверьте адрес и порт"
                            } else {
                                preferences.edit().putString("ftp_host", address).putString("ftp_port", number.toString())
                                    .putString("ftp_user", user.text.trim()).apply()
                                FtpSession.connect(address, number, user.text.trim(), password.text)
                            }
                        },
                    )
                }
            }
            return@ListPage
        }
        item("tools") {
            Group(FtpSession.path) {
                GlasmioListRow(
                    "Отключиться", systemName = "xmark.circle", showTopSeparator = false, showDisclosure = false,
                    onClick = { FtpSession.disconnect() },
                )
                if (FtpSession.path != "/") {
                    GlasmioListRow("Наверх", systemName = "arrow.up", showDisclosure = false, onClick = { FtpSession.up() })
                }
                GlasmioListRow(
                    "Новая папка", systemName = "folder.badge.plus", showDisclosure = false,
                    onClick = { show(Dialog.RemoteFolder) },
                )
                // Files copied or cut in the browser can be sent here.
                val clip = model.clip?.paths?.takeUnless { paths -> paths.any(Zip::isInside) }
                if (clip != null) {
                    GlasmioListRow(
                        "Загрузить сюда скопированное (${clip.size})", systemName = "arrow.up.circle", showDisclosure = false,
                        onClick = { FtpSession.upload(clip) },
                    )
                }
            }
        }
        item("files") {
            Column(Modifier.padding(bottom = 20.dp)) {
                if (FtpSession.busy) Note("Загружаю список…")
                else if (FtpSession.files.isEmpty()) Note("Здесь пусто")
            }
        }
        val files = FtpSession.files
        items(files.size) { index ->
            val file = files[index]
            Column(Modifier.card(index == 0, index == files.lastIndex, GlasmioTheme.colors.elevatedBackground)) {
                GlasmioListRow(
                    file.name,
                    subtitle = if (file.isDirectory) null else Formatter.formatShortFileSize(context, file.size),
                    systemName = if (file.isDirectory) "folder" else "doc",
                    showTopSeparator = index > 0,
                    showDisclosure = file.isDirectory,
                    onClick = {
                        if (file.isDirectory) FtpSession.open(FtpSession.child(file.name)) else show(Dialog.RemoteFile(file))
                    },
                )
            }
        }
    }
}
