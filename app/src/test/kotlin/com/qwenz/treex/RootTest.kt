package com.qwenz.treex

import com.qwenz.treex.fs.Zip
import com.qwenz.treex.root.RootClient
import com.qwenz.treex.root.RootService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.Pipe
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException

/** The app and server ends talk over real pipes, as they do through su. */
class RootTest {
    @get:Rule val temp = TemporaryFolder()

    private fun connect(): RootClient {
        val up = Pipe.open()
        val down = Pipe.open()
        Thread {
            RootService("/bin/sh").serve(Channels.newInputStream(up.source()), Channels.newOutputStream(down.sink()))
        }.apply { isDaemon = true }.start()
        return RootClient(Channels.newInputStream(down.source()), Channels.newOutputStream(up.sink()))
    }

    @Test fun listsCreatesCopiesAndDeletes() {
        val client = connect()
        val root = temp.root.path
        client.create(root, "папка", true)
        client.create("$root/папка", "a.txt", false)
        File(root, "папка/a.txt").writeText("привет")
        repeat(1200) { File(root, "папка/f$it").createNewFile() }
        assertEquals(1201, client.list("$root/папка").size)

        client.create(root, "to", true)
        client.transfer(listOf("$root/папка"), "$root/to", false, {}) { _, _ -> }
        assertEquals("привет", File(root, "to/папка/a.txt").readText())

        client.rename("$root/to/папка", "b")
        client.delete(listOf("$root/to/b"), {}) { _, _ -> }
        assertFalse(File(root, "to/b").exists())

        val out = ByteArrayOutputStream()
        client.read("$root/папка/a.txt", out) {}
        assertEquals("привет", out.toString("UTF-8"))
        assertEquals(12L, client.size(listOf("$root/папка")) {})
    }

    @Test fun reportsErrorsAndProtectsSystemFolders() {
        val client = connect()
        assertThrows(IOException::class.java) { client.list("${temp.root}/нет") }
        assertThrows(IOException::class.java) { client.delete(listOf("/data"), {}) { _, _ -> } }
        assertThrows(IOException::class.java) { client.delete(listOf("${temp.root}/../../data"), {}) { _, _ -> } }
        assertThrows(IOException::class.java) { client.rename("/system", "x") }
        assertTrue(client.list(temp.root.path).isEmpty())
    }

    @Test fun consoleKeepsFolderAndStops() {
        val client = connect()
        temp.newFolder("sub")
        val text = StringBuilder()
        val (code, cwd) = client.exec(temp.root.path, "cd sub && echo ok; false", {}) { text.append(it) }
        assertEquals(1, code)
        assertEquals("ok\n", text.toString())
        assertTrue(cwd.endsWith("/sub"))

        val started = System.currentTimeMillis()
        var stop = false
        Thread { Thread.sleep(300); stop = true }.start()
        assertThrows(CancellationException::class.java) {
            client.exec("/", "sleep 20", { if (stop) throw CancellationException() }) {}
        }
        assertTrue(System.currentTimeMillis() - started < 5000)
        assertEquals(0, client.exec("/", "true", {}) {}.first)
    }

    @Test fun zipOpensAsFolderAndRefusesEscapes() {
        val archive = temp.newFile("a.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for ((name, text) in listOf("docs/a.txt" to "a", "docs/deep/b.txt" to "bb", "c.txt" to "c")) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        val top = Zip.list(Zip.root(archive.path))
        assertEquals(listOf("docs", "c.txt"), top.map { it.name })
        assertEquals(listOf("a.txt", "deep"), Zip.list(top[0].path).map { it.name })

        val out = temp.newFolder("out")
        Zip.extract(listOf(top[0].path, top[1].path), out, {}) {}
        Zip.extract(listOf(top[1].path), out, {}) {}
        assertEquals("bb", File(out, "docs/deep/b.txt").readText())
        assertEquals("c", File(out, "c (2).txt").readText())

        val evil = temp.newFile("e.zip")
        ZipOutputStream(evil.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("x/../../escaped.txt")); zip.write(1); zip.closeEntry()
        }
        assertThrows(IOException::class.java) { Zip.extract(listOf(Zip.root(evil.path)), out, {}) {} }
        assertFalse(File(temp.root, "escaped.txt").exists())
    }

    @Test fun overwritesAnExistingFileOnly() {
        val client = connect()
        val file = File(temp.root, "conf").apply { writeText("старое значение") }
        client.write(file.path, "новое".toByteArray())
        assertEquals("новое", file.readText())
        assertThrows(IOException::class.java) { client.write("${temp.root.path}/нет", ByteArray(1)) }
    }
}
