package com.qwenz.treex.ops

import android.content.Intent
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qwenz.treex.fs.Trash
import com.qwenz.treex.net.FtpServer
import com.qwenz.treex.net.Jail
import com.qwenz.treex.net.McpServer
import com.qwenz.treex.net.WebServer
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

const val FTP_PORT = 2121
const val MCP_PORT = 8765
const val WEB_PORT = 8080
const val FTP_USER = "treex"

/** The servers live as long as the process; a foreground service keeps it alive while one runs. */
object Servers {
    private val preferences get() = Hub.app.getSharedPreferences("treex", 0)

    var ftp by mutableStateOf<FtpServer?>(null)
        private set
    var mcp by mutableStateOf<McpServer?>(null)
        private set
    var web by mutableStateOf<WebServer?>(null)
        private set
    var readOnly by mutableStateOf(preferences.getBoolean("share_read_only", true))
        private set
    var downloadsOnly by mutableStateOf(preferences.getBoolean("share_downloads", false))
        private set
    var password by mutableStateOf(secret("ftp_password", 8))
        private set
    var token by mutableStateOf(secret("mcp_token", 32))
        private set

    val running get() = ftp != null || mcp != null || web != null

    private fun secret(key: String, length: Int, renew: Boolean = false): String {
        if (!renew) preferences.getString(key, null)?.let { return it }
        // No letters and digits that look alike: it is typed by hand.
        val letters = "abcdefghijkmnpqrstuvwxyz23456789"
        val random = SecureRandom()
        val value = String(CharArray(length) { letters[random.nextInt(letters.length)] })
        preferences.edit().putString(key, value).apply()
        return value
    }

    @Suppress("DEPRECATION")
    private val storage: File get() = Environment.getExternalStorageDirectory()

    private fun shared(): Jail = Jail(if (downloadsOnly) File(storage, Environment.DIRECTORY_DOWNLOADS) else storage)

    /** What a client deletes goes to the bin, so a slip on the computer can be undone. */
    private fun remove(file: File) {
        if (file.path.startsWith(storage.path + "/") && "/${Trash.FOLDER}" !in file.path) {
            Trash.move(storage, file)
        } else if (!file.deleteRecursively()) {
            throw IOException("Не удалось удалить")
        }
    }

    fun setFtp(on: Boolean) {
        ftp?.close()
        ftp = null
        if (on) start("FTP") { ftp = FtpServer(FTP_PORT, shared(), FTP_USER, password, readOnly, ::remove).also { it.start() } }
        update()
    }

    fun setMcp(on: Boolean) {
        mcp?.close()
        mcp = null
        if (on) start("MCP") { mcp = McpServer(MCP_PORT, shared(), token, readOnly, ::remove).also { it.start() } }
        update()
    }

    fun setWeb(on: Boolean) {
        web?.close()
        web = null
        if (on) start("веб-сервер") { web = WebServer(WEB_PORT, shared(), FTP_USER, password, readOnly).also { it.start() } }
        update()
    }

    private fun start(name: String, block: () -> Unit) {
        runCatching(block).onFailure { Hub.message = "Не получилось запустить $name: ${it.message}" }
    }

    fun stopAll() {
        setFtp(false)
        setMcp(false)
        setWeb(false)
    }

    /** Running servers take new settings by starting again. */
    private fun restart() {
        if (ftp != null) setFtp(true)
        if (mcp != null) setMcp(true)
        if (web != null) setWeb(true)
    }

    fun chooseReadOnly(value: Boolean) {
        readOnly = value
        preferences.edit().putBoolean("share_read_only", value).apply()
        restart()
    }

    fun chooseDownloadsOnly(value: Boolean) {
        downloadsOnly = value
        preferences.edit().putBoolean("share_downloads", value).apply()
        restart()
    }

    fun renewSecrets() {
        password = secret("ftp_password", 8, renew = true)
        token = secret("mcp_token", 32, renew = true)
        restart()
    }

    /** Addresses other devices can use, Wi-Fi first. */
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("ap")) 0 else 1 }
            .flatMap { face -> face.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress.orEmpty() } }
    }.getOrDefault(emptyList())

    private fun update() {
        val service = Intent(Hub.app, ServerService::class.java)
        if (running) runCatching { Hub.app.startForegroundService(service) }
        else Hub.app.stopService(service)
    }
}
