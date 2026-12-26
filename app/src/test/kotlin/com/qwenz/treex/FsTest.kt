package com.qwenz.treex

import com.qwenz.treex.fs.FileOps
import com.qwenz.treex.fs.Sort
import com.qwenz.treex.fs.comparatorFor
import com.qwenz.treex.fs.flattenTree
import com.qwenz.treex.fs.listEntries
import com.qwenz.treex.fs.naturalCompare
import com.qwenz.treex.fs.searchTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class FsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String, text: String = "x") =
        File(temp.root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    @Test fun numbersSortByValue() {
        val names = listOf("f10", "F2", "f1", "a", "f02b")
        assertEquals(listOf("a", "f1", "F2", "f02b", "f10"), names.sortedWith(::naturalCompare))
    }

    @Test fun treeKeepsFoldersFirstAndMarksBranches() {
        file("z.txt"); file("a/inner.txt"); file("b/other.txt"); file(".hidden")
        val root = temp.root.path
        fun load(path: String) = listEntries(File(path))!!.sortedWith(comparatorFor(Sort.Name))
        val a = File(temp.root, "a").path
        val rows = flattenTree(root, mapOf(root to load(root), a to load(a)), setOf(a), showHidden = false)
        assertEquals(listOf("a", "inner.txt", "b", "z.txt"), rows.map { it.entry.name })
        assertEquals(listOf(0, 1, 0, 0), rows.map { it.depth })
        assertEquals(1L, rows[1].guides)
    }

    @Test fun copyNeverOverwrites() {
        val source = file("from/note.txt", "new")
        val existing = file("to/note.txt", "old")
        val copied = FileOps.copy(source, existing.parentFile!!)
        assertEquals("note (2).txt", copied.name)
        assertEquals("old", existing.readText())
        assertEquals("new", copied.readText())
    }

    @Test fun folderCannotGoInsideItself() {
        file("dir/sub/a")
        val dir = File(temp.root, "dir")
        assertThrows(Exception::class.java) { FileOps.copy(dir, File(dir, "sub")) }
        assertThrows(Exception::class.java) { FileOps.move(dir, dir) }
        assertTrue(File(dir, "sub/a").exists())
    }

    @Test fun cancelledCopyLeavesNothingBehind() {
        val source = file("from/big", "y".repeat(1_000_000))
        val to = temp.newFolder("to")
        var calls = 0
        assertThrows(IllegalStateException::class.java) {
            FileOps.copy(source, to, checkActive = { check(++calls < 3) })
        }
        assertEquals(0, to.list()!!.size)
        assertTrue(source.exists())
    }

    @Test fun deletingLinkKeepsItsDestination() {
        val kept = file("real/keep")
        val holder = temp.newFolder("holder")
        Files.createSymbolicLink(File(holder, "link").toPath(), kept.parentFile!!.toPath())
        FileOps.delete(holder)
        assertFalse(holder.exists())
        assertTrue(kept.exists())
    }

    @Test fun renameRefusesTakenName() {
        val a = file("a.txt"); file("b.txt")
        assertThrows(Exception::class.java) { FileOps.rename(a, "b.txt") }
        assertThrows(Exception::class.java) { FileOps.rename(a, "../c") }
        assertEquals("c.txt", FileOps.rename(a, "c.txt").name)
    }

    @Test fun searchFindsNestedAndSkipsHidden() {
        file("x/y/report.pdf"); file(".git/report"); file("Report.txt")
        val found = ArrayList<String>()
        searchTree(temp.root, "report", false, 100, {}) { batch -> found += batch.map { it.name } }
        assertEquals(listOf("Report.txt", "report.pdf"), found)
    }
}
