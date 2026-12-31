package com.qwenz.treex

import com.qwenz.treex.fs.Token
import com.qwenz.treex.fs.highlight
import com.qwenz.treex.fs.languageOf
import com.qwenz.treex.fs.occurrences
import com.qwenz.treex.fs.recentFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CodeTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun colored(name: String, text: String) =
        highlight(text, languageOf(name)!!).map { it.token to text.substring(it.start, it.end) }

    @Test
    fun kotlinAndShell() {
        assertEquals(
            listOf(Token.Keyword to "val", Token.Text to "\"a // b \\\" c\"", Token.Number to "42", Token.Comment to "// yes"),
            colored("a.kt", "val x = \"a // b \\\" c\" + 42 // yes"),
        )
        assertEquals(listOf(Token.Keyword to "echo", Token.Comment to "# done"), colored("a.sh", "echo a#b # done"))
    }

    @Test
    fun keysAndMarkup() {
        assertEquals(listOf(Token.Name to "\"a\"", Token.Text to "\"b\""), colored("a.json", "{\"a\": \"b\"}"))
        assertEquals(listOf(Token.Name to "ro.debug", Token.Number to "1"), colored("build.prop", "ro.debug=1"))
        assertEquals(
            listOf(Token.Keyword to "<a", Token.Name to "href", Token.Text to "\"x\"", Token.Keyword to ">", Token.Keyword to "</a", Token.Keyword to ">"),
            colored("a.xml", "<a href=\"x\">hi</a>"),
        )
        assertNull(languageOf("notes.txt"))
    }

    @Test
    fun unfinishedTextNeverRunsPastTheEnd() {
        for (name in listOf("a.kt", "a.xml", "a.json", "a.lua", "a.sh")) {
            for (text in listOf("\"", "\"\\", "/*", "<!--", "<a b=\"", "'", "--[[", "#")) {
                val spans = highlight(text, languageOf(name)!!)
                assertTrue("$name $text", spans.all { it.start < it.end && it.end <= text.length })
            }
        }
    }

    @Test
    fun occurrencesIgnoreCase() {
        assertEquals(listOf(0, 4), occurrences("Abc abc", "ABC"))
        assertEquals(emptyList<Int>(), occurrences("abc", ""))
    }

    @Test
    fun recentKeepsTheNewest() {
        val root = temporary.newFolder("storage")
        fun file(path: String, time: Long) = File(root, path).apply {
            parentFile!!.mkdirs()
            writeText("x")
            setLastModified(time)
        }
        file("a", 1_000_000)
        file("d/b", 3_000_000)
        file("c", 2_000_000)
        file("Android/data/x", 9_000_000)
        file(".hidden", 9_000_000)
        assertEquals(listOf("b", "c"), recentFiles(root, limit = 2).map { it.name })
    }
}
