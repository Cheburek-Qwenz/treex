package com.qwenz.treex.root

import android.system.Os
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import kotlin.system.exitProcess

/**
 * Entry point of the root process:
 * `su -c "CLASSPATH=<base.apk> exec app_process /system/bin com.qwenz.treex.root.RootMain"`.
 * It exits by itself as soon as the app closes its end of the pipe.
 */
object RootMain {
    @JvmStatic
    fun main(args: Array<String>) {
        // stdout carries the protocol, so stray prints go to stderr instead.
        val output = FileOutputStream(FileDescriptor.out)
        System.setOut(System.err)
        output.write("${Wire.READY} ${Os.geteuid()}\n".toByteArray())
        output.flush()
        RootService("/system/bin/sh", ::adopt).serve(System.`in`, output)
        exitProcess(0)
    }

    private fun adopt(file: File) {
        // Shared storage refuses chown; that is fine there.
        runCatching {
            val parent = Os.stat(file.parent ?: return)
            Os.lchown(file.path, parent.st_uid, parent.st_gid)
        }
    }
}
