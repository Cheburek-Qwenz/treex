package com.qwenz.treex

import com.qwenz.treex.net.FtpClient
import com.qwenz.treex.net.FtpServer
import com.qwenz.treex.net.Jail
import com.qwenz.treex.net.Json
import com.qwenz.treex.net.McpServer
import com.qwenz.treex.net.WebServer
import com.qwenz.treex.fs.Found
import com.qwenz.treex.fs.searchContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.Socket

class NetTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun jsonRoundTrip() {
        val value = mapOf("a" to listOf(1L, true, null, "кавычка \" и\nстрока"), "b" to mapOf<String, Any>())
        assertEquals(value, Json.parse(Json.write(value)))
        assertThrows(IOException::class.java) { Json.parse("[".repeat(500)) }
        assertThrows(IOException::class.java) { Json.parse("{\"a\":") }
    }

    private fun http(port: Int, head: String, body: String = ""): String = Socket("127.0.0.1", port).use { socket ->
        socket.getOutputStream().write("$head\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray())
        socket.getInputStream().readBytes().decodeToString()
    }

    @Test
    fun webServerAsksForThePasswordAndNeverReplaces() {
        val shared = temporary.newFolder("shared")
        File(shared, "<x> & y.txt").writeText("hello")
        File(temporary.root, "secret").writeText("no")
        val auth = "Authorization: Basic " + java.util.Base64.getEncoder().encodeToString("treex:pw".toByteArray())
        WebServer(0, Jail(shared), "treex", "pw", readOnly = false).use { server ->
            server.start()
            assertTrue(http(server.port, "GET / HTTP/1.1").startsWith("HTTP/1.1 401"))
            val page = http(server.port, "GET / HTTP/1.1\r\n$auth")
            assertTrue(page, "&lt;x&gt; &amp; y.txt" in page)
            val file = http(server.port, "GET /%3Cx%3E%20%26%20y.txt HTTP/1.1\r\n$auth\r\nRange: bytes=1-3")
            assertTrue(file, file.startsWith("HTTP/1.1 206") && file.endsWith("ell"))
            assertTrue(http(server.port, "GET /%2e%2e/secret HTTP/1.1\r\n$auth").startsWith("HTTP/1.1 404"))
            repeat(2) { assertTrue(http(server.port, "PUT /new.txt HTTP/1.1\r\n$auth", "data").startsWith("HTTP/1.1 201")) }
            assertEquals("data", File(shared, "new (2).txt").readText())
            val foreign = http(server.port, "PUT /bad.txt HTTP/1.1\r\n$auth\r\nHost: phone\r\nOrigin: http://evil", "x")
            assertTrue(foreign, foreign.startsWith("HTTP/1.1 403"))
            assertFalse(File(shared, "bad.txt").exists())
        }
        WebServer(0, Jail(shared), "treex", "pw", readOnly = true).use { server ->
            server.start()
            assertTrue(http(server.port, "PUT /no.txt HTTP/1.1\r\n$auth", "x").startsWith("HTTP/1.1 403"))
        }
    }

    @Test
    fun searchInsideFiles() {
        val folder = temporary.newFolder("docs")
        File(folder, "a.txt").writeText("one\ntwo Needle three")
        File(folder, "bin").writeBytes(byteArrayOf(0) + "needle".toByteArray())
        val found = mutableListOf<Found>()
        searchContent(folder, "needle", showHidden = false, checkActive = {}) { found += it }
        assertEquals(listOf("a.txt" to 2), found.map { it.file.name to it.line })
    }

    @Test
    fun jailStopsClimbingOut() {
        val jail = Jail(temporary.newFolder("shared"))
        assertThrows(IOException::class.java) { jail.resolve("/../secret") }
        assertEquals("/", jail.virtual(jail.resolve("/a/..")))
    }

    @Test
    fun ftpServerAndClientTogether() {
        val shared = temporary.newFolder("shared")
        val local = temporary.newFolder("local")
        FtpServer(0, Jail(shared), "treex", "secret", readOnly = false).use { server ->
            server.start()
            assertThrows(IOException::class.java) { FtpClient("127.0.0.1", server.port, "treex", "wrong") }
            FtpClient("127.0.0.1", server.port, "treex", "secret").use { client ->
                val source = File(local, "файл с пробелом.bin").apply { writeBytes(ByteArray(200_000) { it.toByte() }) }
                client.makeFolder("/папка")
                client.upload(source, "/папка/${source.name}")
                val listed = client.list("/папка").single()
                assertEquals(source.name, listed.name)
                assertEquals(200_000L, listed.size)
                val back = File(local, "back.bin")
                client.download("/папка/${source.name}", back)
                assertTrue(back.readBytes().contentEquals(source.readBytes()))
                assertThrows(IOException::class.java) { client.download("/../local/back.bin", File(local, "x")) }
                client.delete("/папка/${source.name}", folder = false)
                client.delete("/папка", folder = true)
                assertTrue(shared.list()!!.isEmpty())
                assertThrows(IOException::class.java) { client.makeFolder("/a\r\nDELE b") }
            }
        }
    }

    @Test
    fun readOnlyFtpRefusesWrites() {
        val shared = temporary.newFolder("shared")
        File(shared, "keep.txt").writeText("x")
        FtpServer(0, Jail(shared), "treex", "secret", readOnly = true).use { server ->
            server.start()
            FtpClient("127.0.0.1", server.port, "treex", "secret").use { client ->
                assertThrows(IOException::class.java) { client.delete("/keep.txt", folder = false) }
                assertThrows(IOException::class.java) { client.makeFolder("/new") }
                assertEquals(listOf("keep.txt"), client.list("/").map { it.name })
            }
        }
    }

    private fun post(port: Int, body: String, token: String = "t0ken", extra: String = ""): Pair<String, String> =
        Socket("127.0.0.1", port).use { socket ->
            val bytes = body.toByteArray()
            socket.getOutputStream().write(
                "POST /mcp HTTP/1.1\r\nAuthorization: Bearer $token\r\n${extra}Content-Length: ${bytes.size}\r\n\r\n".toByteArray() + bytes,
            )
            val response = socket.getInputStream().readBytes().decodeToString()
            response.substringBefore("\r\n") to response.substringAfter("\r\n\r\n")
        }

    private fun call(port: Int, tool: String, arguments: Map<String, Any>): Pair<String, Boolean> {
        val request = mapOf("jsonrpc" to "2.0", "id" to 1, "method" to "tools/call", "params" to mapOf("name" to tool, "arguments" to arguments))
        val answer = Json.parse(post(port, Json.write(request)).second) as Map<*, *>
        val result = answer["result"] as Map<*, *>
        return ((result["content"] as List<*>)[0] as Map<*, *>)["text"] as String to (result["isError"] as Boolean)
    }

    @Test
    fun mcpWorksWithTheTokenOnly() {
        val shared = temporary.newFolder("shared")
        File(shared, "note.txt").writeText("привет")
        McpServer(0, Jail(shared), "t0ken", readOnly = false).use { server ->
            server.start()
            val hello = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}"""
            assertTrue("401" in post(server.port, hello, token = "bad").first)
            assertTrue("403" in post(server.port, hello, extra = "Origin: http://evil.example\r\n").first)
            assertTrue("2025-03-26" in post(server.port, hello).second)
            assertTrue("202" in post(server.port, """{"jsonrpc":"2.0","method":"notifications/initialized"}""").first)
            assertTrue("write_file" in post(server.port, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""").second)
            assertEquals("привет" to false, call(server.port, "read_file", mapOf("path" to "/note.txt")))
            assertFalse(call(server.port, "write_file", mapOf("path" to "/new.txt", "content" to "1")).second)
            assertEquals("1", File(shared, "new.txt").readText())
            assertTrue(call(server.port, "read_file", mapOf("path" to "../../etc/passwd")).second)
        }
        McpServer(0, Jail(shared), "t0ken", readOnly = true).use { server ->
            server.start()
            val listed = post(server.port, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""").second
            assertTrue("read_file" in listed)
            assertFalse("write_file" in listed)
        }
    }
}
