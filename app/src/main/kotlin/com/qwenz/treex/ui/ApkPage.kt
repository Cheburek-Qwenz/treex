package com.qwenz.treex.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.qwenz.treex.AppModel
import com.qwenz.treex.fs.Zip
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

private class Report(val facts: List<Pair<String, String>>, val permissions: List<String>)

private fun analyse(context: Context, path: String): Report? = runCatching {
    val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES or
        PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
    @Suppress("DEPRECATION")
    val info = context.packageManager.getPackageArchiveInfo(path, flags) ?: return@runCatching null
    val app = info.applicationInfo
    var dex = 0
    val abis = sortedSetOf<String>()
    ZipFile(path).use { zip ->
        for (entry in zip.entries()) {
            val name = entry.name
            if (name.startsWith("classes") && name.endsWith(".dex")) dex++
            if (name.startsWith("lib/")) abis += name.substringAfter('/').substringBefore('/')
        }
    }
    val certificate = info.signingInfo?.apkContentsSigners?.firstOrNull()?.let { signature ->
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    @Suppress("DEPRECATION")
    val facts = listOfNotNull(
        "Пакет" to info.packageName,
        "Версия" to "${info.versionName} (${info.longVersionCode})",
        app?.let { "Минимальный Android" to "API ${it.minSdkVersion}" },
        app?.let { "Целевой Android" to "API ${it.targetSdkVersion}" },
        "Процессоры" to abis.joinToString().ifEmpty { "любые" },
        "Файлов dex" to dex.toString(),
        "Активности, службы" to "${info.activities?.size ?: 0}, ${info.services?.size ?: 0}",
        "Приёмники, провайдеры" to "${info.receivers?.size ?: 0}, ${info.providers?.size ?: 0}",
        "Размер" to Formatter.formatFileSize(context, File(path).length()),
        certificate?.let { "Подпись SHA-256" to it },
    )
    Report(facts, info.requestedPermissions?.sorted().orEmpty())
}.getOrNull()

/** What an APK is made of, without installing it. */
@Composable
fun ApkPage(model: AppModel, path: String, frame: Frame, show: (Dialog) -> Unit) {
    val context = LocalContext.current
    val report by produceState<Result<Report?>?>(null, path) {
        value = withContext(Dispatchers.IO) { Result.success(analyse(context, path)) }
    }
    fun copy(label: String, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        model.message = "$label: скопировано"
    }

    ListPage(File(path).name, frame) {
        val loaded = report
        if (loaded == null) {
            item("wait") { Note("Читаю…") }
            return@ListPage
        }
        val found = loaded.getOrNull()
        if (found == null) {
            item("broken") { Note("Это не получается разобрать как APK") }
            return@ListPage
        }
        item("facts") {
            Group(footer = "Нажмите на строку, чтобы скопировать значение.") {
                found.facts.forEachIndexed { index, (title, value) ->
                    GlasmioListRow(
                        title,
                        subtitle = value,
                        showTopSeparator = index > 0,
                        showDisclosure = false,
                        onClick = { copy(title, value) },
                    )
                }
            }
        }
        item("actions") {
            Group {
                GlasmioListRow("Установить", systemName = "arrow.down.circle", showTopSeparator = false, onClick = { show(Dialog.Install(path)) })
                GlasmioListRow("Открыть как папку", systemName = "folder", onClick = { model.openFolder(Zip.root(path)) })
            }
        }
        item("permissions") {
            Group("Разрешения: ${found.permissions.size}") {
                if (found.permissions.isEmpty()) GlasmioListRow("Не просит ничего", showTopSeparator = false)
                found.permissions.forEachIndexed { index, permission ->
                    GlasmioListRow(
                        permission.substringAfterLast('.'),
                        subtitle = permission,
                        showTopSeparator = index > 0,
                        showDisclosure = false,
                        onClick = { copy("Разрешение", permission) },
                    )
                }
            }
        }
    }
}
