package com.qwenz.treex.root

import android.content.Context
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Starts [RootMain] through `su` and connects to it. Blocks while the root manager asks the user. */
object RootLauncher {
    class Session(val client: RootClient, val uid: Int, private val process: Process) {
        fun close() = process.destroy()
    }

    // su may drop the environment, and app_process cannot start without these.
    private val environment = listOf(
        "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_ART_ROOT", "ANDROID_I18N_ROOT", "ANDROID_TZDATA_ROOT",
        "ANDROID_RUNTIME_ROOT", "BOOTCLASSPATH", "DEX2OATBOOTCLASSPATH", "SYSTEMSERVERCLASSPATH", "EXTERNAL_STORAGE",
    )

    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    fun start(context: Context, onClose: () -> Unit): Session {
        val exports = environment.mapNotNull { key -> System.getenv(key)?.let { "export $key=${quote(it)}" } }
        val script = (exports + listOf(
            "export CLASSPATH=${quote(context.applicationInfo.sourceDir)}",
            "exec /system/bin/app_process /system/bin --nice-name=treex_root ${RootMain::class.java.name}",
        )).joinToString("; ")

        var failure = "su не найден: на этом телефоне нет root"
        // -M puts the server into the global mount namespace (Magisk, KernelSU).
        for (prefix in listOf(listOf("su", "-M", "-c"), listOf("su", "-c"))) {
            val process = try {
                ProcessBuilder(prefix + script).start()
            } catch (_: IOException) {
                continue
            }
            val errors = StringBuffer()
            drain(process, errors)
            var uid = -1
            val ready = CountDownLatch(1)
            val handshake = Thread {
                runCatching {
                    // Read byte by byte: what follows the greeting belongs to the protocol.
                    val line = StringBuilder()
                    while (true) {
                        val byte = process.inputStream.read()
                        if (byte < 0) break
                        if (byte != '\n'.code) {
                            line.append(byte.toChar())
                        } else if (line.startsWith(Wire.READY)) {
                            uid = line.substring(Wire.READY.length).trim().toInt()
                            break
                        } else {
                            errors.append(line).append('\n')
                            line.setLength(0)
                        }
                    }
                }
                ready.countDown()
            }
            handshake.isDaemon = true
            handshake.start()
            val answered = ready.await(60, TimeUnit.SECONDS)
            if (uid == 0) {
                val client = RootClient(process.inputStream, process.outputStream, onClose)
                return Session(client, uid, process)
            }
            process.destroy()
            failure = when {
                !answered -> "Нет ответа от su за 60 секунд. Разрешите Treex в менеджере root."
                uid > 0 -> "su запустил сервер без прав root (uid $uid)"
                errors.isNotBlank() -> errors.toString().trim().takeLast(300)
                else -> "su отказал. Разрешите Treex в менеджере root."
            }
        }
        throw IOException(failure)
    }

    private fun drain(process: Process, into: StringBuffer) {
        val thread = Thread {
            runCatching {
                process.errorStream.bufferedReader().forEachLine {
                    if (into.length < 4000) into.append(it).append('\n')
                }
            }
        }
        thread.isDaemon = true
        thread.start()
    }
}
