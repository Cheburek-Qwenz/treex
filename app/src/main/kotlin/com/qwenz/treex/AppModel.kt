package com.qwenz.treex

import com.qwenz.treex.fs.entryOf
import com.qwenz.treex.fs.searchContent
import android.app.Application
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qwenz.treex.fs.Apks
import com.qwenz.treex.fs.Archive
import com.qwenz.treex.fs.BatchRename
import com.qwenz.treex.fs.Copies
import com.qwenz.treex.fs.Duplicates
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.FileOps
import com.qwenz.treex.fs.Node
import com.qwenz.treex.fs.Trash
import com.qwenz.treex.fs.Trashed
import com.qwenz.treex.fs.measure
import com.qwenz.treex.fs.loadUsage
import com.qwenz.treex.fs.saveUsage
import com.qwenz.treex.fs.FileSource
import com.qwenz.treex.fs.LocalSource
import com.qwenz.treex.fs.Sort
import com.qwenz.treex.fs.Zip
import com.qwenz.treex.fs.comparatorFor
import com.qwenz.treex.ops.Hub
import com.qwenz.treex.root.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class Place(val path: String, val title: String, val icon: String, val isVolume: Boolean)

/** Another app asked for a file. */
data class PickRequest(val multiple: Boolean, val accepts: (String) -> Boolean, val onPick: (List<String>) -> Unit, val onCancel: () -> Unit)

data class Clip(val paths: List<String>, val move: Boolean)

data class Task(val title: String, val item: String, val progress: Float?)

sealed interface Page {
    data object Home : Page
    data class Folder(val path: String) : Page
    data class Console(val directory: String) : Page
    data object Settings : Page
    data object LookSettings : Page
    data class Usage(val path: String) : Page
    data object Duplicates : Page
    data object Bin : Page
    data object Apps : Page
    data object Servers : Page
    data object Ftp : Page
    data object Recent : Page
    data class Hex(val path: String) : Page
    data class Apk(val path: String) : Page
}

enum class Tab { Browse, Settings }

sealed interface RootState {
    data object Off : RootState
    data object Connecting : RootState
    data class On(val uid: Int) : RootState
    data class Failed(val reason: String) : RootState
}

enum class Appearance(val title: String) { System("Как в системе"), Light("Светлая"), Dark("Тёмная") }

enum class Accent(val title: String, val light: Long, val dark: Long) {
    Blue("Синий", 0xFF007AFF, 0xFF0A84FF),
    Green("Зелёный", 0xFF1C7554, 0xFF63C79B),
    Orange("Оранжевый", 0xFFE8720C, 0xFFFF9F0A),
    Purple("Фиолетовый", 0xFF8944AB, 0xFFBF5AF2),
    Pink("Розовый", 0xFFD6336C, 0xFFFF6B9D),
    Red("Красный", 0xFFD70015, 0xFFFF453A),
    Graphite("Графит", 0xFF48484A, 0xFFAEAEB2),
    Custom("Свой", 0, 0),
}

class AppModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("treex", 0)
    private val local: FileSource = LocalSource()

    // Settings

    var surfaces by mutableStateOf(Surfaces.load(preferences))
        private set

    fun chooseSurfaces(value: Surfaces) {
        surfaces = value
        value.save(preferences)
    }

    var reversed by mutableStateOf(preferences.getBoolean("reversed", false))
        private set

    var appearance by mutableStateOf(Appearance.entries.getOrElse(preferences.getInt("appearance", 0)) { Appearance.System })
        private set
    var accent by mutableStateOf(Accent.entries.getOrElse(preferences.getInt("accent", 0)) { Accent.Blue })
        private set
    var sort by mutableStateOf(Sort.entries.getOrElse(preferences.getInt("sort", 0)) { Sort.Name })
        private set
    var showHidden by mutableStateOf(preferences.getBoolean("hidden", false))
        private set

    fun chooseAppearance(value: Appearance) {
        appearance = value
        preferences.edit().putInt("appearance", value.ordinal).apply()
    }

    fun chooseAccent(value: Accent) {
        accent = value
        preferences.edit().putInt("accent", value.ordinal).apply()
    }

    fun choosePreset(preset: Preset) {
        chooseAppearance(preset.appearance)
        chooseAccent(preset.accent)
        chooseSurfaces(preset.surfaces)
        chooseLook(preset.look(look))
    }

    fun chooseSort(value: Sort) {
        sort = value
        preferences.edit().putInt("sort", value.ordinal).apply()
        resort()
    }

    fun chooseReversed(value: Boolean) {
        reversed = value
        preferences.edit().putBoolean("reversed", value).apply()
        resort()
    }

    private fun resort() {
        val order = comparatorFor(sort, reversed)
        for (key in children.keys.toList()) children[key] = children.getValue(key).sortedWith(order)
    }

    fun chooseHidden(value: Boolean) {
        showHidden = value
        preferences.edit().putBoolean("hidden", value).apply()
        selection = emptySet()
    }

    var look by mutableStateOf(Look.load(preferences))
        private set
    var useBin by mutableStateOf(preferences.getBoolean("bin", true))
        private set
    var favorites by mutableStateOf(preferences.getString("favorites", "").orEmpty().split('\n').filter { it.isNotEmpty() })
        private set
    var icon by mutableStateOf(AppIcon.entries.getOrElse(preferences.getInt("icon", 0)) { AppIcon.Forest })
        private set

    fun chooseLook(value: Look) {
        look = value
        value.save(preferences)
    }

    /** One switch that gives up the looks for speed; the chosen settings stay as they were. */
    var turbo by mutableStateOf(preferences.getBoolean("turbo", false))
        private set

    fun chooseTurbo(value: Boolean) {
        turbo = value
        preferences.edit().putBoolean("turbo", value).apply()
        message = if (value) "Оптимизация включена: без стекла, фона, миниатюр и переходов" else "Оптимизация выключена"
    }

    fun chooseBin(value: Boolean) {
        useBin = value
        preferences.edit().putBoolean("bin", value).apply()
    }

    fun chooseIcon(value: AppIcon) {
        icon = value
        preferences.edit().putInt("icon", value.ordinal).apply()
        value.apply(getApplication())
    }

    fun toggleFavorite(path: String) {
        favorites = if (path in favorites) favorites - path else favorites + path
        preferences.edit().putString("favorites", favorites.joinToString("\n")).apply()
    }

    /** Copies the picture into the app, so it stays even if the original is deleted. */
    fun chooseWallpaper(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)!!.use { input ->
                        File(app.filesDir, "wallpaper").outputStream().use(input::copyTo)
                    }
                }.isSuccess
            }
            if (copied) chooseLook(look.copy(wallpaper = System.currentTimeMillis()))
            else message = "Не получилось взять эту картинку"
        }
    }

    // Navigation: every tab keeps its own stack of page keys.

    private val pages = HashMap<String, Page>()
    private var sequence = 0
    private fun key(tab: Tab, level: Int, page: Page): String =
        "${tab.name}:$level:${sequence++}".also { pages[it] = page }

    val stacks = Tab.entries.associateWith { tab ->
        mutableStateListOf(key(tab, 0, if (tab == Tab.Browse) Page.Home else Page.Settings))
    }
    var tab by mutableStateOf(Tab.Browse)
        private set

    fun pageOf(key: String): Page = pages[key] ?: Page.Home

    val currentKey: String get() = stacks.getValue(tab).last()
    val currentPage: Page get() = pageOf(currentKey)

    /** The folder new items and pastes go to; null on the pages that are not a real folder. */
    val currentFolder: String?
        get() = (currentPage as? Page.Folder)?.path?.takeUnless(Zip::isInside)

    fun open(page: Page) {
        if (currentPage == page) return
        leave()
        val stack = stacks.getValue(tab)
        stack.add(key(tab, stack.size, page))
    }

    fun pop(retained: Int = stacks.getValue(tab).size - 1) {
        val stack = stacks.getValue(tab)
        if (retained < 1) return
        leave()
        while (stack.size > retained) stack.removeAt(stack.lastIndex)
    }

    fun selectTab(value: Tab) {
        leave()
        if (value == tab) pop(1) else tab = value
    }

    fun openFolder(path: String) {
        closeSearch()
        if (tab != Tab.Browse) selectTab(Tab.Browse)
        open(Page.Folder(path))
    }

    private fun leave() {
        clearSelection()
    }

    // Places

    var places by mutableStateOf(emptyList<Place>())
        private set

    fun start(found: List<Place>) {
        places = found
        refresh()
        if (Hub.rootWanted && rootState == RootState.Off) connectRoot()
    }

    private val mainStorage get() = places.firstOrNull { it.isVolume }?.path ?: "/storage/emulated/0"

    fun titleOf(page: Page): String = when (page) {
        Page.Home -> "Treex"
        Page.Settings -> "Настройки"
        Page.LookSettings -> "Оформление"
        is Page.Usage -> if (places.any { it.isVolume && it.path == page.path }) "Место" else File(page.path).name
        Page.Duplicates -> "Дубликаты"
        Page.Bin -> "Корзина"
        Page.Apps -> "Приложения"
        Page.Servers -> "Серверы"
        Page.Ftp -> "FTP-клиент"
        Page.Recent -> "Недавние"
        is Page.Hex -> File(page.path).name
        is Page.Apk -> "Разбор APK"
        is Page.Console -> "Консоль"
        is Page.Folder -> titleOfPath(page.path)
    }

    fun titleOfPath(path: String): String {
        if (Zip.isInside(path) && Zip.innerOf(path).isEmpty()) return File(Zip.archiveOf(path)).name
        if (path == "/") return "Корень"
        return places.firstOrNull { it.isVolume && it.path == path }?.title ?: File(path).name
    }

    // Root

    val rootState get() = Hub.rootState

    private val root get() = Hub.root

    fun connectRoot(onReady: () -> Unit = {}) = Hub.connectRoot(onReady)

    fun disconnectRoot() = Hub.disconnectRoot()

    /** Shared storage is reachable directly, except the folders Android closes to every app. */
    fun isOpen(path: String): Boolean =
        places.any { it.isVolume && (path == it.path || path.startsWith(it.path + "/")) && !path.startsWith(it.path + "/Android/") }

    private fun sourceFor(paths: List<String>): FileSource =
        if (paths.all(::isOpen)) local else root ?: local

    // Folder contents

    val children = mutableStateMapOf<String, List<Entry>>()
    private val denied = mutableStateMapOf<String, Boolean>()
    var expanded by mutableStateOf(emptySet<String>())
        private set
    private var reloads by mutableIntStateOf(0)
    val revision get() = reloads + Hub.changes
    private val loads = HashMap<String, Job>()

    /** Scroll position of every visited folder, so going back lands where the user left. */
    val scrolls = HashMap<String, Pair<Int, Int>>()

    fun isDenied(path: String) = path in denied

    fun refresh() {
        reloads++
    }

    fun load(path: String) {
        loads.remove(path)?.cancel()
        loads[path] = viewModelScope.launch {
            val order = comparatorFor(sort, reversed)
            val source = root
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val list = if (Zip.isInside(path)) {
                        Zip.list(path)
                    } else {
                        local.list(path) ?: source?.list(path) { ensureActive() }
                    }
                    list?.sortedWith(order)
                }
            }
            val list = result.getOrNull()
            if (list == null) denied[path] = true else denied.remove(path)
            children[path] = list.orEmpty()
            if (selection.isNotEmpty() && path == currentFolder) {
                val present = list.orEmpty().map { it.path }.toSet()
                selection = selection.filter { File(it).parent != path || it in present }.toSet()
            }
        }
    }

    fun toggle(path: String) {
        if (path in expanded) {
            expanded = expanded.filterNot { it == path || it.startsWith("$path/") }.toSet()
            // A selected item must never be hidden inside a closed branch.
            selection = selection.filterNot { it.startsWith("$path/") }.toSet()
        } else {
            expanded = expanded + path
            load(path)
        }
    }

    // Selection and clipboard

    var selection by mutableStateOf(emptySet<String>())
        private set
    var selecting by mutableStateOf(false)
        private set
    var clip by mutableStateOf<Clip?>(null)
        private set
    val task get() = Hub.task
    var message
        get() = Hub.message
        set(value) {
            Hub.message = value
        }

    val isSelecting get() = selecting || selection.isNotEmpty()

    /** A finger is sliding over the items to select them. */
    var dragSelecting by mutableStateOf(false)

    fun startSelecting() {
        selecting = true
    }

    fun select(path: String) {
        selection = if (path in selection) selection - path else selection + path
    }

    fun selectAll() {
        val path = (currentPage as? Page.Folder)?.path ?: return
        selection = children[path].orEmpty().filter { showHidden || !it.isHidden }.map { it.path }.toSet()
    }

    fun setSelected(paths: Set<String>) {
        selecting = true
        selection = paths
    }

    fun clearSelection() {
        selecting = false
        selection = emptySet()
    }

    /** Selected paths without items already covered by a selected parent folder. */
    fun selectedRoots(): List<String> =
        selection.filterNot { path ->
            generateSequence(File(path).parent) { File(it).parent }.any { it in selection }
        }

    fun take(move: Boolean) {
        clip = Clip(selectedRoots(), move)
        clearSelection()
    }

    fun dropClip() {
        clip = null
    }

    fun paste() {
        val taken = clip ?: return
        val target = currentFolder ?: return
        if (taken.paths.any(Zip::isInside)) {
            extract(taken.paths, target) { clip = null }
            return
        }
        run(if (taken.move) "Перемещение" else "Копирование") { active, report ->
            sourceFor(taken.paths + target).transfer(taken.paths, target, taken.move, active, report)
            if (taken.move) clip = null
        }
    }

    /** [paths] are places inside an archive. */
    fun extract(paths: List<String>, target: String, done: () -> Unit = {}) {
        clearSelection()
        run("Распаковка") { active, report ->
            Zip.extract(paths, File(target), active) { report(it, null) }
            done()
        }
    }

    private fun volumeOf(path: String): String? =
        places.firstOrNull { it.isVolume && path.startsWith(it.path + "/") }?.path

    /** The bin exists only for files we can reach ourselves and that are not in it already. */
    fun canBin(paths: List<String>): Boolean =
        useBin && paths.all { isOpen(it) && volumeOf(it) != null && "/${Trash.FOLDER}" !in it }

    fun delete(paths: List<String>, forever: Boolean = !canBin(paths)) {
        clearSelection()
        if (forever) {
            run("Удаление") { active, report -> sourceFor(paths).delete(paths, active, report) }
            return
        }
        run("В корзину") { active, report ->
            for (path in paths) {
                active()
                report(File(path).name, null)
                Trash.move(File(volumeOf(path)!!), File(path))
            }
        }
    }

    fun compress(paths: List<String>, name: String) {
        val target = currentFolder ?: return
        clearSelection()
        if (!paths.all(::isOpen) || !isOpen(target)) {
            message = "Архивировать можно только файлы из памяти телефона"
            return
        }
        run("Сжатие") { active, report -> Archive.pack(paths.map(::File), File(target), name, active, report) }
    }

    fun batchRename(paths: List<String>, names: List<String>) {
        clearSelection()
        if (!paths.all(::isOpen)) {
            message = "Переименовать пачкой можно только в памяти телефона"
            return
        }
        run("Переименование") { _, _ -> BatchRename.apply(paths.map(::File), names) }
    }

    // Tools

    /** Counts returns to the app, so that lists owned by the system are read again. */
    var resumed by mutableIntStateOf(0)

    var usage by mutableStateOf<Node?>(null)
        private set
    var scanning by mutableStateOf<String?>(null)
        private set
    private var scanJob: Job? = null
    private var scanningVolume = ""
    private var scanned = -1

    /** Measures the volume of [path] unless a fresh enough map is already here. */
    fun measureUsage(path: String, again: Boolean = false) {
        val volume = places.firstOrNull { it.isVolume && (path == it.path || path.startsWith(it.path + "/")) }?.path ?: return
        // A map that is here already, or is being made right now, is not made twice.
        val current = scanned == revision && (usage?.path == volume || (scanJob?.isActive == true && scanningVolume == volume))
        if (!again && current) return
        scanningVolume = volume
        scanJob?.cancel()
        scanned = revision
        if (usage?.path != volume) usage = null
        scanning = "…"
        val cache = File(getApplication<Application>().cacheDir, "usage-" + volume.hashCode().toString(16))
        scanJob = viewModelScope.launch {
            var last = 0L
            // The map from last time is on screen at once, while it is being counted again.
            if (usage == null) usage = withContext(Dispatchers.IO) { loadUsage(cache) }?.takeIf { it.path == volume }
            // With nothing on screen yet, show the folders as they are finished.
            val live = usage == null
            usage = withContext(Dispatchers.IO) {
                measure(
                    File(volume),
                    checkActive = { ensureActive() },
                    report = {
                        val now = System.nanoTime()
                        if (now - last > 100_000_000) {
                            last = now
                            scanning = it
                        }
                    },
                    partial = { if (live) usage = it },
                ).also { saveUsage(it, cache) }
            }
            scanning = null
        }
    }

    var duplicates by mutableStateOf<List<Copies>?>(null)
        private set
    var duplicateSearch by mutableStateOf<String?>(null)
        private set
    var extras by mutableStateOf(emptySet<String>())
        private set
    private var duplicateJob: Job? = null

    /** A split app is saved as one .apks archive, which installers understand. */
    fun saveApk(label: String, version: String, files: List<String>) {
        val downloads = File(mainStorage, Environment.DIRECTORY_DOWNLOADS)
        val stem = "$label $version".trim().replace('/', '-')
        run("Сохранение APK") { active, report ->
            downloads.mkdirs()
            if (files.size == 1) {
                val target = FileOps.uniqueTarget(downloads, "$stem.apk", false)
                report(target.name, null)
                File(files[0]).copyTo(target)
            } else {
                val packed = Archive.pack(files.map(::File), downloads, "$stem.apks.zip", active, report)
                packed.renameTo(FileOps.uniqueTarget(downloads, "$stem.apks", false))
            }
            message = "Сохранено в Загрузки"
        }
    }

    fun findDuplicates() {
        duplicateJob?.cancel()
        duplicates = null
        extras = emptySet()
        duplicateSearch = "…"
        val volume = mainStorage
        duplicateJob = viewModelScope.launch {
            var last = 0L
            duplicates = withContext(Dispatchers.IO) {
                Duplicates.find(File(volume), { ensureActive() }) {
                    val now = System.nanoTime()
                    if (now - last > 100_000_000) {
                        last = now
                        duplicateSearch = it
                    }
                }
            }
            duplicateSearch = null
        }
    }

    fun stopDuplicates() {
        duplicateJob?.cancel()
        duplicateSearch = null
    }

    fun markExtra(path: String) {
        extras = if (path in extras) extras - path else extras + path
    }

    /** Keeps the first copy of every group. */
    fun markAllExtras() {
        extras = duplicates.orEmpty().flatMap { group -> group.files.drop(1).map { it.path } }.toSet()
    }

    fun deleteExtras() {
        val groups = duplicates ?: return
        if (task != null) {
            message = "Дождитесь окончания текущей операции"
            return
        }
        if (groups.any { group -> group.files.all { it.path in extras } }) {
            message = "Оставьте хотя бы одну копию в каждой группе"
            return
        }
        val gone = extras
        delete(gone.toList())
        duplicates = groups.map { it.copy(files = it.files.filter { file -> file.path !in gone }) }
            .filter { it.files.size > 1 }
        extras = emptySet()
    }

    suspend fun binContents(): List<Trashed> = withContext(Dispatchers.IO) {
        places.filter { it.isVolume }.flatMap { Trash.list(File(it.path)) }.sortedByDescending { it.deleted }
    }

    fun restore(entry: Trashed) = run("Восстановление") { _, _ -> Trash.restore(entry) }

    fun purge(entries: List<Trashed>) = run("Удаление") { active, report ->
        entries.forEach { Trash.purge(it, active) { name -> report(name, null) } }
    }

    fun rename(path: String, name: String) {
        clearSelection()
        run("Переименование") { _, _ -> sourceFor(listOf(path)).rename(path, name) }
    }

    fun create(name: String, folder: Boolean) {
        val target = currentFolder ?: return
        run("Создание") { _, _ -> sourceFor(listOf(target)).create(target, name, folder) }
    }

    suspend fun sizeOf(paths: List<String>): Long? = withContext(Dispatchers.IO) {
        runCatching { sourceFor(paths).size(paths) { ensureActive() } }.getOrNull()
    }

    /** Puts a file that other apps cannot reach (in an archive, or root-only) into the cache. */
    fun materialize(path: String, then: (File) -> Unit) {
        val direct = File(path)
        if (!Zip.isInside(path) && isOpen(path) && direct.canRead()) return then(direct)
        var result: File? = null
        run("Открытие", { result?.let(then) }) { active, report ->
            val folder = File(getApplication<Application>().cacheDir, "open")
            folder.deleteRecursively()
            folder.mkdirs()
            val target = File(folder, File(path).name)
            if (Zip.isInside(path)) {
                Zip.extract(listOf(path), folder, active) { report(it, null) }
            } else {
                val client = root ?: throw IOException("Нужен root, чтобы прочитать этот файл")
                target.outputStream().use { client.read(path, it, active) }
            }
            result = target
        }
    }

    /** An APK waiting for the install window. */
    var installRequest by mutableStateOf<String?>(null)

    /** Returns to a folder already on the stack, or opens it. */
    fun goTo(path: String) {
        val stack = stacks.getValue(tab)
        val index = stack.indexOfLast { (pageOf(it) as? Page.Folder)?.path == path }
        if (index >= 0) pop(index + 1) else openFolder(path)
    }

    /** "/a/b/c" as tappable steps, starting at the storage volume it is on. */
    fun crumbs(path: String): List<Pair<String, String>> {
        val real = if (Zip.isInside(path)) Zip.archiveOf(path) else path
        val volume = places.firstOrNull { it.isVolume && (real == it.path || real.startsWith(it.path + "/")) }
        val start = volume?.path ?: "/"
        val steps = mutableListOf(start to (volume?.title ?: "Корень"))
        var current = start.trimEnd('/')
        for (name in real.removePrefix(start).split('/').filter { it.isNotEmpty() }) {
            current = "$current/$name"
            steps += current to name
        }
        if (Zip.isInside(path)) {
            steps[steps.lastIndex] = Zip.root(real) to steps.last().second
            var inner = Zip.root(real)
            for (name in Zip.innerOf(path).split('/').filter { it.isNotEmpty() }) {
                inner = Zip.child(inner, name)
                steps += inner to name
            }
        }
        return steps
    }

    fun setMode(path: String, mode: String) = run("Права доступа") { active, _ ->
        val client = root ?: throw IOException("Нужен root")
        val output = StringBuilder()
        val (code, _) = client.exec("/", "chmod $mode ${Apks.quote(path)}", active) { output.append(it) }
        if (code != 0) throw IOException(output.toString().trim().ifEmpty { "Не получилось сменить права" })
    }

    suspend fun modeOf(path: String): String = withContext(Dispatchers.IO) {
        val client = root ?: return@withContext ""
        runCatching {
            val output = StringBuilder()
            client.exec("/", "stat -c %a ${Apks.quote(path)}", { ensureActive() }) { output.append(it) }
            output.toString().trim()
        }.getOrDefault("")
    }

    fun cancelTask() = Hub.cancel()

    private fun run(
        title: String,
        after: () -> Unit = {},
        work: (active: () -> Unit, report: (String, Float?) -> Unit) -> Unit,
    ) = Hub.run(title, after, work)

    // Search

    var searching by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var searchRoot by mutableStateOf("")
        private set
    val results = mutableStateListOf<Entry>()
    var searchRunning by mutableStateOf(false)
        private set
    private var searchJob: Job? = null

    /** Look inside text files instead of at names. */
    var insideFiles by mutableStateOf(false)
        private set

    /** For what was found inside a file: the line that has it. */
    val foundLines = mutableStateMapOf<String, String>()

    /** Only folders the app reads itself can be looked into. */
    val canSearchInside get() = !Zip.isInside(searchRoot) && File(searchRoot).canRead()

    fun chooseInsideFiles(value: Boolean) {
        insideFiles = value
        val text = query
        query = ""
        search(text)
    }

    // Picking a file for another app

    var picker by mutableStateOf<PickRequest?>(null)

    fun pick(paths: List<String>) {
        val request = picker ?: return
        if (paths.any { !isOpen(it) || Zip.isInside(it) || !File(it).isFile || !request.accepts(it) }) {
            message = "Отдать можно только подходящие файлы из памяти телефона"
            return
        }
        request.onPick(paths)
    }

    fun openSearch() {
        clearSelection()
        searchRoot = currentFolder ?: mainStorage
        searching = true
    }

    fun closeSearch() {
        searchJob?.cancel()
        searching = false
        searchRunning = false
        query = ""
        results.clear()
    }

    fun search(text: String) {
        if (text == query) return
        query = text
        searchJob?.cancel()
        results.clear()
        foundLines.clear()
        searchRunning = text.isNotBlank()
        if (text.isBlank()) return
        val folder = searchRoot
        if (insideFiles && canSearchInside) {
            searchJob = viewModelScope.launch {
                delay(350)
                withContext(Dispatchers.IO) {
                    searchContent(File(folder), text.trim(), showHidden, { ensureActive() }) { found ->
                        val entry = entryOf(found.file)
                        launch(Dispatchers.Main) {
                            foundLines[entry.path] = "строка ${found.line}: ${found.text}"
                            results.add(entry)
                        }
                    }
                }
                searchRunning = false
            }
            return
        }
        val source = sourceFor(listOf(folder))
        searchJob = viewModelScope.launch {
            delay(200)
            try {
                withContext(Dispatchers.IO) {
                    source.search(folder, text.trim(), showHidden, { ensureActive() }) { batch ->
                        launch(Dispatchers.Main) { results.addAll(batch) }
                    }
                }
            } catch (error: IOException) {
                message = error.message
            }
            searchRunning = false
        }
    }

    // Console

    var consoleText by mutableStateOf("")
        private set
    var consoleDirectory by mutableStateOf("")
        private set
    var consoleBusy by mutableStateOf(false)
        private set
    private var consoleJob: Job? = null

    fun openConsole(directory: String = currentFolder ?: mainStorage) {
        consoleDirectory = directory
        open(Page.Console(directory))
    }

    fun runCommand(command: String) {
        if (command.isBlank() || consoleBusy) return
        if (command.trim() == "clear") {
            consoleText = ""
            return
        }
        val client = root
        consoleBusy = true
        print("${if (client != null) "#" else "$"} $command\n")
        val directory = consoleDirectory
        consoleJob = viewModelScope.launch {
            try {
                val (code, cwd) = runInterruptible(Dispatchers.IO) {
                    val active = { ensureActive() }
                    val output: (String) -> Unit = { launch(Dispatchers.Main) { print(it) } }
                    client?.exec(directory, command, active, output)
                        ?: Shell.run("/system/bin/sh", directory, command, active, output)
                }
                consoleDirectory = cwd
                if (code != 0) launch { print("[код $code]\n") }
            } catch (cancelled: CancellationException) {
                print("[остановлено]\n")
                throw cancelled
            } catch (error: Exception) {
                print("${error.message}\n")
            } finally {
                consoleBusy = false
                refresh()
            }
        }
    }

    /** Runs a shell script in its own folder, with root if it is on. */
    fun runScript(path: String) {
        val folder = File(path).parent ?: return
        clearSelection()
        openConsole(folder)
        runCommand("sh ${Apks.quote(path)}")
    }

    fun stopCommand() {
        consoleJob?.cancel()
    }

    private fun print(text: String) {
        consoleText = (consoleText + text).takeLast(60_000)
    }
}
