package com.qwenz.treex.ops

import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qwenz.treex.fs.FileOps
import com.qwenz.treex.net.FtpClient
import com.qwenz.treex.net.Remote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The one connection to another FTP server. It survives moving between screens. */
object FtpSession {
    private var client: FtpClient? = null

    var connected by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var path by mutableStateOf("/")
        private set
    var files by mutableStateOf(emptyList<Remote>())
        private set

    fun child(name: String) = path.trimEnd('/') + "/" + name

    /** The protocol has one channel, so only one thing talks to the server at a time. */
    @Synchronized
    private fun <T> locked(block: (FtpClient) -> T): T = block(client ?: throw IOException("Нет соединения"))

    private fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        Hub.scope.launch {
            try {
                block()
            } catch (error: Exception) {
                Hub.message = error.message ?: "FTP не отвечает"
            } finally {
                busy = false
            }
        }
    }

    fun connect(host: String, port: Int, user: String, password: String) = task {
        val opened = withContext(Dispatchers.IO) { FtpClient(host, port, user, password) }
        client = opened
        path = "/"
        files = withContext(Dispatchers.IO) { locked { it.list("/") } }
        connected = true
    }

    fun open(folder: String) = task {
        val listed = withContext(Dispatchers.IO) { locked { it.list(folder) } }
        path = folder
        files = listed
    }

    fun up() = open(path.substringBeforeLast('/').ifEmpty { "/" })

    fun disconnect() {
        val old = client
        client = null
        connected = false
        files = emptyList()
        if (old != null) Hub.scope.launch(Dispatchers.IO) { runCatching { old.close() } }
    }

    fun makeFolder(name: String) = task {
        val folder = path
        files = withContext(Dispatchers.IO) { locked { it.makeFolder(child(name)); it.list(folder) } }
    }

    fun delete(remote: Remote) = task {
        val folder = path
        val target = child(remote.name)
        files = withContext(Dispatchers.IO) { locked { it.delete(target, remote.isDirectory); it.list(folder) } }
    }

    fun download(remote: Remote) {
        val source = child(remote.name)
        Hub.run("Скачивание", { Hub.message = "Скачано в Загрузки" }) { active, report ->
            @Suppress("DEPRECATION")
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            downloads.mkdirs()
            report(remote.name, null)
            locked { it.download(source, FileOps.uniqueTarget(downloads, remote.name, false), active) }
        }
    }

    fun upload(sources: List<String>) {
        val folder = path
        Hub.run("Загрузка на сервер", { open(folder) }) { active, report ->
            fun send(file: File, target: String) {
                active()
                report(file.name, null)
                if (file.isDirectory) {
                    // The folder may be there already; a real problem shows up on its first file.
                    runCatching { locked { it.makeFolder(target) } }
                    file.listFiles().orEmpty().forEach { send(it, "$target/${it.name}") }
                } else {
                    locked { it.upload(file, target, active) }
                }
            }
            sources.map(::File).forEach { send(it, folder.trimEnd('/') + "/" + it.name) }
        }
    }
}
