package com.qwenz.treex.root

import java.io.File
import java.util.concurrent.TimeUnit

/** Runs one console command and reports the folder it ended in, so `cd` carries over. */
object Shell {
    private const val MARK = '\u0001'

    fun run(
        shell: String,
        directory: String,
        command: String,
        checkActive: () -> Unit,
        onOutput: (String) -> Unit,
    ): Pair<Int, String> {
        val start = File(directory).takeIf { it.isDirectory } ?: File("/")
        val script = "$command\n__code=\$?\nprintf '\\001%s' \"\$PWD\"\nexit \$__code"
        val process = ProcessBuilder(shell, "-c", script)
            .directory(start)
            .redirectErrorStream(true)
            .redirectInput(File("/dev/null"))
            .start()
        val cwd = StringBuilder()
        var marked = false
        val reader = Thread {
            runCatching {
                val input = process.inputStream.reader()
                val buffer = CharArray(4096)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    val text = String(buffer, 0, read)
                    if (marked) {
                        cwd.append(text)
                    } else {
                        val mark = text.indexOf(MARK)
                        if (mark < 0) {
                            onOutput(text)
                        } else {
                            marked = true
                            if (mark > 0) onOutput(text.substring(0, mark))
                            cwd.append(text, mark + 1, text.length)
                        }
                    }
                }
            }
        }
        reader.isDaemon = true
        reader.start()
        try {
            while (!process.waitFor(40, TimeUnit.MILLISECONDS)) checkActive()
        } catch (error: Throwable) {
            killTree(process)
            throw error
        }
        reader.join(500) // A background child may keep the pipe open.
        return process.exitValue() to (cwd.toString().ifEmpty { start.path })
    }

    /** Also stops what the shell started; without this `sleep 100` would outlive Stop. */
    private fun killTree(process: Process) {
        val pid = runCatching {
            process.javaClass.getDeclaredField("pid").apply { isAccessible = true }.getInt(process)
        }.getOrNull()
        if (pid != null) {
            val children = HashMap<Int, MutableList<Int>>()
            for (name in File("/proc").list().orEmpty()) {
                val child = name.toIntOrNull() ?: continue
                val stat = runCatching { File("/proc/$name/stat").readText() }.getOrNull() ?: continue
                val parent = stat.substring(stat.lastIndexOf(')') + 2).split(' ')[1].toInt()
                children.getOrPut(parent) { ArrayList() }.add(child)
            }
            val all = ArrayList<Int>()
            fun collect(id: Int) {
                children[id]?.forEach(::collect)
                all.add(id)
            }
            children[pid]?.forEach(::collect)
            if (all.isNotEmpty()) {
                runCatching { ProcessBuilder(listOf("kill", "-9") + all.map(Int::toString)).start().waitFor() }
            }
        }
        process.destroyForcibly()
    }
}
