package com.qwenz.treex

import com.qwenz.treex.fs.Apks
import com.qwenz.treex.root.Shell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApksTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun choosesTheRightParts() {
        assertEquals(listOf("universal.apk"), Apks.choose(listOf("toc.pb", "universal.apk")))
        assertEquals(
            listOf("splits/base-master.apk"),
            Apks.choose(listOf("splits/base-master.apk", "standalones/standalone-hdpi.apk")),
        )
        assertEquals(
            listOf("base.apk", "split_config.arm64_v8a.apk"),
            Apks.choose(listOf("base.apk", "split_config.arm64_v8a.apk", "icon.png")),
        )
    }

    @Test
    fun unpacksABundleAndListsGameData() {
        val bundle = temporary.newFile("game.xapk")
        ZipOutputStream(bundle.outputStream()).use { zip ->
            for (name in listOf("com.example.apk", "config.ru.apk", "Android/obb/com.example/main.1.obb", "Android/obb/../x.obb")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(name.toByteArray())
            }
        }
        val parts = Apks.parts(bundle, temporary.newFolder("out"), {}, {})
        assertEquals(listOf("0-com.example.apk", "1-config.ru.apk"), parts.map { it.name })
        assertEquals("0-com.example.apk", Apks.base(parts)?.name)
        assertEquals(listOf("Android/obb/com.example/main.1.obb"), Apks.obbEntries(bundle))
    }

    /** Runs the install script against a stand-in for pm that records what it was given. */
    private fun install(commit: Int): Pair<Int, List<String>> {
        val folder = temporary.newFolder()
        val log = File(folder, "log")
        val apk = File(folder, "it's a \$(test).apk").apply { writeText("12345") }
        val pm = """
            pm() {
              case "${'$'}1" in
                install-create) echo "Success: created install session [42]";;
                install-write) echo "write ${'$'}3 ${'$'}4 ${'$'}5 ${'$'}(cat)" >> ${Apks.quote(log.path)};;
                install-commit) echo "commit ${'$'}2" >> ${Apks.quote(log.path)}; return $commit;;
                install-abandon) echo "abandon ${'$'}2" >> ${Apks.quote(log.path)};;
              esac
            }
        """.trimIndent()
        val (code, _) = Shell.run("/bin/sh", folder.path, pm + "\n" + Apks.installScript(listOf(apk)), {}, {})
        return code to log.readLines()
    }

    @Test
    fun installScriptPipesEveryPart() {
        assertEquals(0 to listOf("write 5 42 part0.apk 12345", "commit 42"), install(0))
    }

    @Test
    fun failedInstallAbandonsTheSession() {
        val (code, log) = install(1)
        assertNotEquals(0, code)
        assertEquals("abandon 42", log.last())
    }
}
