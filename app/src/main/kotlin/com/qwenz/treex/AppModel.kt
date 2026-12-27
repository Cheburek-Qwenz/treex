package com.qwenz.treex

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.FileSource
import com.qwenz.treex.fs.LocalSource
import com.qwenz.treex.fs.Sort
import com.qwenz.treex.fs.Zip
import com.qwenz.treex.fs.comparatorFor
import com.qwenz.treex.root.RootLauncher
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

data class Clip(val paths: List<String>, val move: Boolean)

data class Task(val title: String, val item: String, val progress: Float?)

sealed interface Page {
    data object Home : Page
    data class Folder(val path: String) : Page
    data class Console(val directory: String) : Page
    data object Settings : Page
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
}

class AppModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("treex", 0)
    private val local: FileSource = LocalSource()
    private var session: RootLauncher.Session? = null

    // Settings

    var glass by mutableStateOf(preferences.getBoolean("glass", true))
        private set
    var appearance by mutableStateOf(Appearance.entries.getOrElse(preferences.getInt("appearance", 0)) { Appearance.System })
        private set
    var accent by mutableStateOf(Accent.entries.getOrElse(preferences.getInt("accent", 0)) { Accent.Blue })
        private set
    var sort by mutableStateOf(Sort.entries.getOrElse(preferences.getInt("sort", 0)) { Sort.Name })
        private set
    var showHidden by mutableStateOf(preferences.getBoolean("hidden", false))
        private set

    fun chooseGlass(value: Boolean) {
        glass = value
        preferences.edit().putBoolean("glass", value).apply()
    }

    fun chooseAppearance(value: Appearance) {
        appearance = value
        preferences.edit().putInt("appearance", value.ordinal).apply()
    }

    fun chooseAccent(value: Accent) {
        accent = value
        preferences.edit().putInt("accent", value.ordinal).apply()
    }

    fun chooseSort(value: Sort) {
        sort = value
        preferences.edit().putInt("sort", value.ordinal).apply()
        val order = comparatorFor(value)
        for (key in children.keys.toList()) children[key] = children.getValue(key).sortedWith(order)
    }

    fun chooseHidden(value: Boolean) {
        showHidden = value
        preferences.edit().putBoolean("hidden", value).apply()
        selection = emptySet()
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
        selection = emptySet()
    }

    // Places

    var places by mutableStateOf(emptyList<Place>())
        private set

    fun start(found: List<Place>) {
        places = found
        refresh()
        if (preferences.getBoolean("root", false) && rootState == RootState.Off) connectRoot()
    }

    private val mainStorage get() = places.firstOrNull { it.isVolume }?.path ?: "/storage/emulated/0"

    fun titleOf(page: Page): String = when (page) {
        Page.Home -> "Treex"
        Page.Settings -> "Настройки"
        is Page.Console -> "Консоль"
        is Page.Folder -> titleOfPath(page.path)
    }

    fun titleOfPath(path: String): String {
        if (Zip.isInside(path) && Zip.innerOf(path).isEmpty()) return File(Zip.archiveOf(path)).name
        if (path == "/") return "Корень"
        return places.firstOrNull { it.isVolume && it.path == path }?.title ?: File(path).name
    }

    // Root

    var rootState by mutableStateOf<RootState>(RootState.Off)
        private set

    private val root get() = session?.client?.takeUnless { it.closed }

    fun connectRoot(onReady: () -> Unit = {}) {
        if (rootState is RootState.On) return onReady()
        if (rootState == RootState.Connecting) return
        rootState = RootState.Connecting
        viewModelScope.launch {
            try {
                val started = withContext(Dispatchers.IO) {
                    RootLauncher.start(getApplication()) {
                        viewModelScope.launch {
                            if (session?.client?.closed == true) {
                                session = null
                                rootState = RootState.Failed("Root-сервер отключился")
                            }
                        }
                    }
                }
                session = started
                rootState = RootState.On(started.uid)
                preferences.edit().putBoolean("root", true).apply()
                refresh()
                onReady()
            } catch (error: Exception) {
                rootState = RootState.Failed(error.message ?: "Не удалось получить root")
                preferences.edit().putBoolean("root", false).apply()
                message = "Root не получен"
            }
        }
    }

    fun disconnectRoot() {
        val old = session
        session = null
        old?.close()
        rootState = RootState.Off
        preferences.edit().putBoolean("root", false).apply()
        refresh()
    }

    /** Shared storage is reachable directly, except the folders Android closes to every app. */
    private fun isOpen(path: String): Boolean =
        places.any { it.isVolume && (path == it.path || path.startsWith(it.path + "/")) && !path.startsWith(it.path + "/Android/") }

    private fun sourceFor(paths: List<String>): FileSource =
        if (paths.all(::isOpen)) local else root ?: local

    // Folder contents

    val children = mutableStateMapOf<String, List<Entry>>()
    private val denied = mutableStateMapOf<String, Boolean>()
    var expanded by mutableStateOf(emptySet<String>())
        private set
    var revision by mutableIntStateOf(0)
        private set
    private val loads = HashMap<String, Job>()

    /** Scroll position of every visited folder, so going back lands where the user left. */
    val scrolls = HashMap<String, Pair<Int, Int>>()

    fun isDenied(path: String) = path in denied

    fun refresh() {
        revision++
    }

    fun load(path: String) {
        loads.remove(path)?.cancel()
        loads[path] = viewModelScope.launch {
            val order = comparatorFor(sort)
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
    var task by mutableStateOf<Task?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    val isSelecting get() = selecting || selection.isNotEmpty()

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

    fun delete(paths: List<String>) {
        clearSelection()
        run("Удаление") { active, report -> sourceFor(paths).delete(paths, active, report) }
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

    private var taskJob: Job? = null

    fun cancelTask() {
        taskJob?.cancel()
    }

    private fun run(
        title: String,
        after: () -> Unit = {},
        work: (active: () -> Unit, report: (String, Float?) -> Unit) -> Unit,
    ) {
        if (task != null) {
            message = "Дождитесь окончания текущей операции"
            return
        }
        task = Task(title, "", null)
        taskJob = viewModelScope.launch {
            var succeeded = false
            try {
                withContext(Dispatchers.IO) {
                    work({ ensureActive() }) { item, progress -> task = Task(title, item, progress) }
                }
                succeeded = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "Операция не выполнена"
            } finally {
                task = null
                refresh()
                if (succeeded) after()
            }
        }
    }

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
        searchRunning = text.isNotBlank()
        if (text.isBlank()) return
        val folder = searchRoot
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

    fun stopCommand() {
        consoleJob?.cancel()
    }

    private fun print(text: String) {
        consoleText = (consoleText + text).takeLast(60_000)
    }

    override fun onCleared() {
        session?.close()
    }
}
