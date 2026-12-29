package com.qwenz.treex.fs

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** An APK, or a bundle of split APKs (.apks, .xapk, .apkm), prepared for installing. */
object Apks {
    private val bundles = setOf("apks", "xapk", "apkm")

    fun isInstallable(name: String): Boolean = name.substringAfterLast('.', "").lowercase().let { it == "apk" || it in bundles }

    /** Which entries of a bundle to install together. */
    fun choose(names: List<String>): List<String> {
        val apks = names.filter { it.endsWith(".apk", ignoreCase = true) }
        // Made by bundletool: one universal file, or splits next to fallbacks for old Android.
        apks.firstOrNull { it.substringAfterLast('/') == "universal.apk" }?.let { return listOf(it) }
        apks.filter { it.startsWith("splits/") }.takeIf { it.isNotEmpty() }?.let { return it }
        return apks.filterNot { it.startsWith("standalones/") }
    }

    /** The part that carries the app's name and icon. */
    fun base(parts: List<File>): File? =
        parts.firstOrNull { it.name.endsWith("base.apk") || it.name.endsWith("base-master.apk") }
            ?: parts.filterNot { it.name.substringAfter('-').let { own -> own.startsWith("config.") || own.startsWith("split_") } }
                .maxByOrNull { it.length() }
            ?: parts.maxByOrNull { it.length() }

    /** Unpacks what has to be installed into [folder]; a plain APK is returned as it is. */
    fun parts(source: File, folder: File, checkActive: () -> Unit, report: (String) -> Unit): List<File> {
        if (source.extension.lowercase() !in bundles) return listOf(source)
        ZipFile(source).use { zip ->
            val chosen = choose(zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList())
            if (chosen.isEmpty()) throw IOException("Внутри «${source.name}» нет APK")
            return chosen.mapIndexed { index, name ->
                checkActive()
                report(name.substringAfterLast('/'))
                // The number keeps names apart and the target inside the folder.
                File(folder, "$index-${name.substringAfterLast('/')}").also { extract(zip, name, it, checkActive) }
            }
        }
    }

    /** Game data of an XAPK: entry names under Android/obb/. */
    fun obbEntries(source: File): List<String> {
        if (source.extension.lowercase() !in bundles) return emptyList()
        return ZipFile(source).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith("Android/obb/") && it.name.endsWith(".obb") }
                .map { it.name }
                .filterNot { name -> name.split('/').any { it == ".." || it == "." } }
                .toList()
        }
    }

    fun extract(source: File, entry: String, target: File, checkActive: () -> Unit) =
        ZipFile(source).use { extract(it, entry, target, checkActive) }

    private fun extract(zip: ZipFile, name: String, target: File, checkActive: () -> Unit) {
        target.parentFile?.mkdirs()
        var complete = false
        try {
            zip.getInputStream(zip.getEntry(name)).use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        checkActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
            complete = true
        } finally {
            if (!complete) target.delete()
        }
    }

    fun quote(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    /**
     * A shell script that installs [parts] in one pm session. Each file is piped in,
     * because the package manager may not be allowed to open it itself.
     * Exit code 0 means installed.
     */
    fun installScript(parts: List<File>): String = buildString {
        append("s=\$(pm install-create -r) && i=\${s##*\\[} && i=\${i%%\\]*}")
        parts.forEachIndexed { index, file ->
            append(" && cat ${quote(file.path)} | pm install-write -S ${file.length()} \$i part$index.apk - >/dev/null")
        }
        append(" && pm install-commit \$i")
        // A failed session would keep its copy of the files until the next reboot.
        append(" || { [ -n \"\$i\" ] && pm install-abandon \$i >/dev/null 2>&1; false; }")
    }
}
