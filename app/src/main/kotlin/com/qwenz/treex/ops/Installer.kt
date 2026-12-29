package com.qwenz.treex.ops

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Environment
import com.qwenz.treex.fs.Apks
import java.io.File
import java.io.IOException

/** What the install window shows about a file. */
data class ApkInfo(val label: String, val packageName: String, val version: String, val installed: String?)

object Installer {
    /** Reads the name and version, or null when the file is not something Android can install. */
    fun info(context: Context, source: File): ApkInfo? = runCatching {
        val folder = File(context.cacheDir, "peek").apply { deleteRecursively(); mkdirs() }
        val apk = if (source.extension.lowercase() == "apk") source else {
            val names = java.util.zip.ZipFile(source).use { zip -> zip.entries().asSequence().map { it.name to it.size }.toList() }
            val chosen = Apks.choose(names.map { it.first })
            val sizes = names.toMap()
            val main = chosen.firstOrNull { it.endsWith("base.apk") || it.endsWith("base-master.apk") }
                ?: chosen.filterNot { it.substringAfterLast('/').let { own -> own.startsWith("config.") || own.startsWith("split_") } }
                    .maxByOrNull { sizes[it] ?: 0L }
                ?: return@runCatching null
            File(folder, "base.apk").also { Apks.extract(source, main, it) {} }
        }
        val manager = context.packageManager
        val info = manager.getPackageArchiveInfo(apk.path, 0) ?: return@runCatching null
        val app = info.applicationInfo?.apply {
            sourceDir = apk.path
            publicSourceDir = apk.path
        }
        val installed = runCatching { manager.getPackageInfo(info.packageName, 0).versionName }.getOrNull()
        ApkInfo(
            label = app?.loadLabel(manager)?.toString() ?: info.packageName,
            packageName = info.packageName,
            version = info.versionName.orEmpty(),
            installed = installed,
        ).also { folder.deleteRecursively() }
    }.getOrNull()

    /** Hands the files to Android, which asks the user to confirm, or installs them with root. */
    fun install(context: Context, source: File, packageName: String, withRoot: Boolean) {
        val app = context.applicationContext
        var failure: String? = null
        Hub.run("Установка", { Hub.message = failure ?: if (withRoot) "Установлено" else Hub.message }) { active, report ->
            val folder = File(app.cacheDir, "install")
            folder.deleteRecursively()
            folder.mkdirs()
            val parts = Apks.parts(source, folder, active) { report(it, null) }
            failure = copyObb(source, packageName, active) { report(it, null) }
            if (withRoot) {
                val client = Hub.root ?: throw IOException("Root-сервер не подключён")
                report("pm install", null)
                val output = StringBuilder()
                val (code, _) = client.exec("/", Apks.installScript(parts), active) { output.append(it) }
                folder.deleteRecursively()
                if (code != 0) throw IOException("Не установилось: " + output.toString().trim().takeLast(300))
            } else {
                session(app, parts, active)
                folder.deleteRecursively()
            }
        }
    }

    private fun session(app: Context, parts: List<File>, active: () -> Unit) {
        val installer = app.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        var committed = false
        try {
            installer.openSession(id).use { session ->
                parts.forEachIndexed { index, file ->
                    session.openWrite("part$index.apk", 0, file.length()).use { output ->
                        file.inputStream().use { input ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                active()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                        session.fsync(output)
                    }
                }
                // Mutable, because Android adds the result to the intent.
                val result = PendingIntent.getBroadcast(
                    app,
                    id,
                    Intent(app, InstallReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(result.intentSender)
                committed = true
            }
        } finally {
            if (!committed) runCatching { installer.abandonSession(id) }
        }
    }

    /** Returns what went wrong, if game data could not be put in place. */
    private fun copyObb(source: File, packageName: String, active: () -> Unit, report: (String) -> Unit): String? {
        val entries = Apks.obbEntries(source)
        if (entries.isEmpty()) return null
        @Suppress("DEPRECATION")
        val storage = Environment.getExternalStorageDirectory()
        return runCatching {
            for (entry in entries) {
                // Only the app's own data folder is written to.
                if (!entry.startsWith("Android/obb/$packageName/")) continue
                active()
                report(entry.substringAfterLast('/'))
                Apks.extract(source, entry, File(storage, entry), active)
            }
        }.exceptionOrNull()?.let { "Приложение ставится, но данные игры (OBB) скопировать не получилось" }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { Hub.message = "Не получилось показать окно установки" }
            }
            PackageInstaller.STATUS_SUCCESS -> Hub.message = "Установлено"
            PackageInstaller.STATUS_FAILURE_ABORTED -> Hub.message = "Установка отменена"
            else -> Hub.message = "Не установилось: " +
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        }
    }
}
