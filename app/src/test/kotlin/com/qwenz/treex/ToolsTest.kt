package com.qwenz.treex

import com.qwenz.treex.fs.Archive
import com.qwenz.treex.fs.BatchRename
import com.qwenz.treex.fs.Duplicates
import com.qwenz.treex.fs.Trash
import com.qwenz.treex.fs.digests
import com.qwenz.treex.fs.largest
import com.qwenz.treex.fs.measure
import com.qwenz.treex.fs.treemap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class ToolsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String, text: String = path) = File(temp.root, path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    @Test fun binKeepsAndRestores() {
        val note = file("docs/note.txt", "one")
        Trash.move(temp.root, note, now = 5)
        file("docs/note.txt", "two")
        Trash.move(temp.root, note, now = 5)
        assertEquals(2, Trash.list(temp.root).size)
        file("docs/note.txt", "three")
        val first = Trash.list(temp.root).first { it.id == "5" }
        assertEquals("note (2).txt", Trash.restore(first).name)
        assertEquals("three", note.readText())
        Trash.list(temp.root).forEach { Trash.purge(it) }
        assertTrue(Trash.list(temp.root).isEmpty())
        assertThrows(IOException::class.java) { Trash.move(temp.root, temp.root) }
    }

    @Test fun packsFoldersWithoutOverwriting() {
        file("a/inner/x.txt", "xx")
        file("out/a.zip", "old")
        val zip = Archive.pack(listOf(File(temp.root, "a")), File(temp.root, "out"), "a")
        assertEquals("a (2).zip", zip.name)
        ZipFile(zip).use { assertEquals("xx", it.getInputStream(it.getEntry("a/inner/x.txt")).reader().readText()) }
        assertEquals(setOf("a.zip", "a (2).zip"), File(temp.root, "out").list()!!.toSet())
    }

    @Test fun renamesManyAtOnce() {
        val files = listOf(file("r/b.jpg", "b"), file("r/a.jpg", "a"))
        val names = BatchRename.names(files, "photo {n}")
        assertEquals(listOf("photo 1.jpg", "photo 2.jpg"), names)
        BatchRename.apply(files, names)
        assertEquals("b", File(temp.root, "r/photo 1.jpg").readText())
        // Swapping two names works, a clash with a bystander changes nothing.
        val now = listOf(File(temp.root, "r/photo 1.jpg"), File(temp.root, "r/photo 2.jpg"))
        BatchRename.apply(now, listOf("photo 2.jpg", "photo 1.jpg"))
        assertEquals("a", now[0].readText())
        file("r/busy.jpg")
        assertThrows(IOException::class.java) { BatchRename.apply(now, listOf("new.jpg", "busy.jpg")) }
        assertTrue(now[0].exists())
        assertThrows(IOException::class.java) { BatchRename.apply(now, listOf("same.jpg", "same.jpg")) }
    }

    @Test fun findsIdenticalFiles() {
        val big = "z".repeat(200_000)
        file("d/one", big)
        file("d/sub/two", big)
        file("d/other", big.dropLast(1) + "y")
        file("d/small", "q")
        val found = Duplicates.find(File(temp.root, "d"))
        assertEquals(1, found.size)
        assertEquals(listOf("one", "two"), found[0].files.map { it.name })
    }

    @Test fun leavesAppFilesOutOfDuplicates() {
        file("own/.hidden", "same")
        file("own/Android/data", "same")
        file("own/visible", "same")
        assertTrue(Duplicates.find(File(temp.root, "own")).isEmpty())
    }

    @Test fun checksumsMatchKnownValues() {
        assertEquals(listOf("900150983cd24fb0d6963f7d28e17f72"), digests(file("abc", "abc"), listOf("MD5")))
    }

    @Test fun measuresDeepTreesAndFindsTheLargest() {
        for (a in 0 until 6) for (b in 0 until 6) for (c in 1..5) file("p/$a/$b/$c", "x".repeat(c + a))
        file("p/loose", "x".repeat(100))
        var tops = 0
        val node = measure(File(temp.root, "p"), partial = { tops++ })
        assertEquals(6, tops)
        assertEquals(100L + (0 until 6).sumOf { a -> 6L * (1..5).sumOf { it + a } }, node.size)
        assertEquals(listOf("loose", "5"), node.largest(2).map { it.name })
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            measure(File(temp.root, "p"), checkActive = { throw java.util.concurrent.CancellationException() })
        }
    }

    @Test fun measuresAndLaysOut() {
        file("m/big/x", "1234567890")
        file("m/small", "1")
        val node = measure(File(temp.root, "m"))
        assertEquals(11L, node.size)
        assertEquals(listOf("big", "small"), node.children!!.map { it.name })
        assertEquals(10L, node.find("${temp.root.path}/m/big")!!.size)
        val blocks = treemap(listOf(6, 6, 4, 3, 2, 2, 1), 6f, 4f)
        assertEquals(7, blocks.size)
        assertEquals(24f, blocks.sumOf { (it.width * it.height).toDouble() }.toFloat(), .01f)
        assertFalse(blocks.any { it.x + it.width > 6.01f || it.y + it.height > 4.01f })
    }
}
