package com.qwenz.treex.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.qwenz.treex.AppModel
import com.qwenz.treex.ops.FTP_PORT
import com.qwenz.treex.ops.FTP_USER
import com.qwenz.treex.ops.MCP_PORT
import com.qwenz.treex.ops.Servers
import com.qwenz.treex.ops.WEB_PORT
import io.github.neoruaa.glasmio.ui.GlasmioListRow

@Composable
fun ServersPage(model: AppModel, frame: Frame) {
    val context = LocalContext.current
    fun copy(label: String, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        model.message = "$label: скопировано"
    }
    // Read again whenever a server is switched.
    val address = remember(Servers.ftp, Servers.mcp, Servers.web) { Servers.addresses().firstOrNull() }

    ListPage("Серверы", frame) {
        item("share") {
            Group("Что раздавать", "«Только чтение» не даёт клиентам ничего менять и удалять. Удалённое ими уходит в корзину.") {
                Choice("Всю память", !Servers.downloadsOnly, first = true) { Servers.chooseDownloadsOnly(false) }
                Choice("Только Загрузки", Servers.downloadsOnly, first = false) { Servers.chooseDownloadsOnly(true) }
                Toggle("Только чтение", Servers.readOnly, first = false) { Servers.chooseReadOnly(it) }
            }
        }
        item("web") {
            Group("В браузере", "Откройте адрес на компьютере в той же сети Wi-Fi: скачать и, если не «только чтение», загрузить. Не шифруется.") {
                Toggle("Доступ из браузера", Servers.web != null, first = true) { Servers.setWeb(it) }
                if (Servers.web != null) {
                    val url = "http://${address ?: "127.0.0.1"}:$WEB_PORT"
                    GlasmioListRow("Адрес", detail = url, onClick = { copy("Адрес", url) })
                    GlasmioListRow("Логин", detail = FTP_USER, onClick = { copy("Логин", FTP_USER) })
                    GlasmioListRow("Пароль", detail = Servers.password, onClick = { copy("Пароль", Servers.password) })
                }
            }
        }
        item("ftp") {
            Group("FTP", "Для проводника на компьютере. FTP не шифруется: включайте только в своей сети Wi-Fi.") {
                Toggle("FTP-сервер", Servers.ftp != null, first = true) { Servers.setFtp(it) }
                if (Servers.ftp != null) {
                    val url = "ftp://${address ?: "нет сети"}:$FTP_PORT"
                    GlasmioListRow("Адрес", detail = url, onClick = { copy("Адрес", url) })
                    GlasmioListRow("Логин", detail = FTP_USER, onClick = { copy("Логин", FTP_USER) })
                    GlasmioListRow("Пароль", detail = Servers.password, onClick = { copy("Пароль", Servers.password) })
                }
            }
        }
        item("mcp") {
            Group("MCP", "Даёт ИИ-ассистенту на компьютере работать с файлами телефона. Команду вставьте в терминал с Claude Code.") {
                Toggle("MCP-сервер", Servers.mcp != null, first = true) { Servers.setMcp(it) }
                if (Servers.mcp != null) {
                    val url = "http://${address ?: "127.0.0.1"}:$MCP_PORT/mcp"
                    GlasmioListRow("Адрес", subtitle = url, onClick = { copy("Адрес", url) })
                    GlasmioListRow("Токен", subtitle = Servers.token, onClick = { copy("Токен", Servers.token) })
                    GlasmioListRow(
                        "Скопировать команду",
                        systemName = "terminal",
                        onClick = {
                            copy("Команда", "claude mcp add --transport http treex $url --header \"Authorization: Bearer ${Servers.token}\"")
                        },
                    )
                }
            }
        }
        item("secrets") {
            Group {
                GlasmioListRow(
                    "Новые пароль и токен",
                    systemName = "arrow.clockwise",
                    showTopSeparator = false,
                    showDisclosure = false,
                    onClick = {
                        Servers.renewSecrets()
                        model.message = "Старые пароль и токен больше не действуют"
                    },
                )
            }
        }
    }
}
