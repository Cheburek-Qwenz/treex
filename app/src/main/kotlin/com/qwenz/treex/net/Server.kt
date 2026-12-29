package com.qwenz.treex.net

import java.io.Closeable
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/** Accepts connections and serves each on its own thread; closing it drops all of them. */
abstract class Server(port: Int, clients: Int = 8) : Closeable {
    private val socket = ServerSocket(port)
    private val open = ConcurrentHashMap.newKeySet<Socket>()
    private val slots = Semaphore(clients)
    val port: Int get() = socket.localPort

    protected abstract fun serve(client: Socket)

    fun start() {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                if (!slots.tryAcquire()) {
                    client.close()
                    continue
                }
                open += client
                thread(isDaemon = true) {
                    try {
                        client.use(::serve)
                    } catch (_: Exception) {
                        // A broken connection only ends that client.
                    } finally {
                        open -= client
                        slots.release()
                    }
                }
            }
        }
    }

    override fun close() {
        runCatching { socket.close() }
        open.forEach { runCatching { it.close() } }
    }
}
