package com.qwenz.treex.net

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.Socket
import java.security.MessageDigest

private const val MAX_BODY = 8 * 1024 * 1024
private const val MAX_READ = 256 * 1024

private class Tool(
    val name: String,
    val description: String,
    val writes: Boolean,
    val arguments: List<Pair<String, String>>,
    val required: Int,
    val run: (Map<*, *>) -> String,
)

/**
 * The Model Context Protocol over plain HTTP, so an AI assistant on the computer can work
 * with the phone's files. Every request needs the token; browsers are turned away.
 */
class McpServer(
    port: Int,
    private val jail: Jail,
    private val token: String,
    private val readOnly: Boolean,
    private val remove: (File) -> Unit = { if (!it.deleteRecursively()) throw IOException("Не удалось удалить") },
) : Server(port) {
    private val tools = listOf(
        Tool("list_directory", "List files and folders. Paths start at the shared folder, '/' is its root.", false, listOf("path" to "string"), 1) { a ->
            val folder = jail.resolve(a.text("path"))
            val items = folder.listFiles() ?: throw IOException("Not a readable folder")
            items.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                .take(2000).joinToString("\n") { if (it.isDirectory) "${it.name}/" else "${it.name}\t${it.length()}" }
        },
        Tool("read_file", "Read a text file, at most 256 KB at a time from a byte offset.", false, listOf("path" to "string", "offset" to "integer"), 1) { a ->
            val file = jail.resolve(a.text("path"))
            if (!file.isFile) throw IOException("No such file")
            val offset = (a["offset"] as? Number)?.toLong()?.coerceAtLeast(0) ?: 0
            RandomAccessFile(file, "r").use { input ->
                input.seek(offset)
                val bytes = ByteArray(minOf(MAX_READ.toLong(), maxOf(0, input.length() - offset)).toInt())
                input.readFully(bytes)
                if (bytes.any { it == 0.toByte() }) throw IOException("Binary file, ${input.length()} bytes")
                val rest = input.length() - offset - bytes.size
                String(bytes) + if (rest > 0) "\n[$rest more bytes, continue at offset ${offset + bytes.size}]" else ""
            }
        },
        Tool("search", "Find files by a part of their name under a folder.", false, listOf("path" to "string", "query" to "string"), 2) { a ->
            val query = a.text("query")
            jail.resolve(a.text("path")).walkTopDown().filter { it.name.contains(query, ignoreCase = true) }
                .take(200).joinToString("\n") { jail.virtual(it) }.ifEmpty { "Nothing found" }
        },
        Tool("file_info", "Size, type and modification time of a file or folder.", false, listOf("path" to "string"), 1) { a ->
            val file = jail.resolve(a.text("path"))
            if (!file.exists()) throw IOException("No such file")
            Json.write(
                mapOf(
                    "path" to jail.virtual(file),
                    "folder" to file.isDirectory,
                    "size" to if (file.isDirectory) file.walkTopDown().filter { it.isFile }.sumOf { it.length() } else file.length(),
                    "modified" to java.time.Instant.ofEpochMilli(file.lastModified()).toString(),
                ),
            )
        },
        Tool("write_file", "Create or replace a text file.", true, listOf("path" to "string", "content" to "string"), 2) { a ->
            val file = jail.resolve(a.text("path"))
            file.writeText(a.text("content"))
            "Written ${file.length()} bytes"
        },
        Tool("make_directory", "Create a folder.", true, listOf("path" to "string"), 1) { a ->
            if (!jail.resolve(a.text("path")).mkdirs()) throw IOException("Cannot create the folder")
            "Created"
        },
        Tool("move", "Move or rename. Nothing is overwritten.", true, listOf("from" to "string", "to" to "string"), 2) { a ->
            val from = jail.resolve(a.text("from"))
            val to = jail.resolve(a.text("to"))
            if (from == jail.root || to.exists() || !from.renameTo(to)) throw IOException("Cannot move")
            "Moved"
        },
        Tool("delete", "Delete a file or folder. It goes to the Treex bin when possible.", true, listOf("path" to "string"), 1) { a ->
            val file = jail.resolve(a.text("path"))
            if (file == jail.root || !file.exists()) throw IOException("Cannot delete")
            remove(file)
            "Deleted"
        },
    ).filter { !readOnly || !it.writes }

    private fun Map<*, *>.text(name: String): String = this[name] as? String ?: throw IOException("Missing argument: $name")

    override fun serve(client: Socket) {
        client.soTimeout = 30_000
        val input = BufferedInputStream(client.getInputStream())
        val request = readLine(input) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            if (headers.size > 100) return
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
        }
        fun answer(status: String, body: String = "") {
            val bytes = body.toByteArray()
            client.getOutputStream().apply {
                write(
                    ("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n" +
                        "Connection: close\r\n\r\n").toByteArray(),
                )
                write(bytes)
                flush()
            }
        }
        // A web page in a browser must not be able to talk to the phone.
        if ("origin" in headers) return answer("403 Forbidden")
        val given = headers["authorization"].orEmpty().toByteArray()
        if (!MessageDigest.isEqual(given, "Bearer $token".toByteArray())) return answer("401 Unauthorized")
        if (!request.startsWith("POST ")) return answer("405 Method Not Allowed")
        val length = headers["content-length"]?.toIntOrNull() ?: return answer("411 Length Required")
        if (length !in 0..MAX_BODY) return answer("413 Payload Too Large")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val more = input.read(body, read, length - read)
            if (more < 0) return
            read += more
        }
        val message = runCatching { Json.parse(String(body)) as Map<*, *> }.getOrNull()
            ?: return answer("400 Bad Request", Json.write(error(null, -32700, "Parse error")))
        // Notifications have no id and expect no reply.
        if ("id" !in message) return answer("202 Accepted")
        answer("200 OK", Json.write(respond(message)))
    }

    private fun readLine(input: InputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next < 0) return null
            if (next == '\n'.code) return bytes.toString("UTF-8").trimEnd('\r')
            if (bytes.size() > 16_384) return null
            bytes.write(next)
        }
    }

    private fun error(id: Any?, code: Int, text: String) =
        mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to code, "message" to text))

    private fun respond(message: Map<*, *>): Map<String, Any?> {
        val id = message["id"]
        val params = message["params"] as? Map<*, *> ?: emptyMap<String, Any>()
        fun result(value: Any) = mapOf("jsonrpc" to "2.0", "id" to id, "result" to value)
        return when (message["method"]) {
            "initialize" -> result(
                mapOf(
                    "protocolVersion" to (params["protocolVersion"] ?: "2025-06-18"),
                    "capabilities" to mapOf("tools" to emptyMap<String, Any>()),
                    "serverInfo" to mapOf("name" to "treex", "version" to "0.10.0"),
                ),
            )
            "ping" -> result(emptyMap<String, Any>())
            "tools/list" -> result(
                mapOf(
                    "tools" to tools.map { tool ->
                        mapOf(
                            "name" to tool.name,
                            "description" to tool.description,
                            "inputSchema" to mapOf(
                                "type" to "object",
                                "properties" to tool.arguments.associate { it.first to mapOf("type" to it.second) },
                                "required" to tool.arguments.take(tool.required).map { it.first },
                            ),
                        )
                    },
                ),
            )
            "tools/call" -> {
                val tool = tools.firstOrNull { it.name == params["name"] } ?: return error(id, -32602, "Unknown tool")
                val arguments = params["arguments"] as? Map<*, *> ?: emptyMap<String, Any>()
                var failed = false
                val text = try {
                    tool.run(arguments)
                } catch (error: Exception) {
                    failed = true
                    error.message ?: "Failed"
                }
                result(mapOf("content" to listOf(mapOf("type" to "text", "text" to text)), "isError" to failed))
            }
            else -> error(id, -32601, "Method not found")
        }
    }
}
