package com.qwenz.treex

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qwenz.treex.fs.Entry
import com.qwenz.treex.fs.FileOps
import com.qwenz.treex.fs.Sort
import com.qwenz.treex.fs.comparatorFor
import com.qwenz.treex.fs.flattenTree
import com.qwenz.treex.fs.listEntries
import com.qwenz.treex.fs.searchTree
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class Place(val path: String, val title: String, val icon: String, val isVolume: Boolean)

data class Clip(val paths: List<String>, val move: Boolean)

data class Task(val title: String, val item: String, val progress: Float?)

class ExplorerModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("treex", 0)

    var places by mutableStateOf(emptyList<Place>())
        private set
    var current by mutableStateOf("")
        private set
    private val children = mutableStateMapOf<String, List<Entry>>()
    private val denied = mutableStateMapOf<String, Boolean>()
    private var expanded by mutableStateOf(emptySet<String>())

    var sort by mutableStateOf(Sort.entries.getOrElse(preferences.getInt("sort", 0)) { Sort.Name })
        private set
    var showHidden by mutableStateOf(preferences.getBoolean("hidden", false))
        private set

    var glass by mutableStateOf(preferences.getBoolean("glass", true))
        private set

    val rows by derivedStateOf { flattenTree(current, children, expanded, showHidden) }
    val isLoading get() = current !in children
    val isDenied get() = current in denied

    var selection by mutableStateOf(emptySet<String>())
        private set
    var clip by mutableStateOf<Clip?>(null)
        private set
    var task by mutableStateOf<Task?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    var searching by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    val results = mutableStateListOf<Entry>()
    var searchRunning by mutableStateOf(false)
        private set

    /** Scroll position of every visited folder, so going back lands where the user left. */
    val scrolls = HashMap<String, Pair<Int, Int>>()

    private val loads = HashMap<String, Job>()
    private var searchJob: Job? = null
    private var taskJob: Job? = null

    fun start(found: List<Place>) {
        places = found
        if (current.isEmpty()) enter(found.first().path) else refresh()
    }

    /** The storage volume that contains [path]; the tree trunk starts there. */
    fun volumeOf(path: String): Place? =
        places.filter { it.isVolume && (path == it.path || path.startsWith(it.path + "/")) }
            .maxByOrNull { it.path.length }

    fun titleOf(path: String): String =
        volumeOf(path)?.takeIf { it.path == path }?.title ?: File(path).name

    fun ancestors(): List<String> {
        val top = volumeOf(current)?.path ?: return emptyList()
        return generateSequence(File(current).parent) { File(it).parent }
            .takeWhile { it == top || it.startsWith("$top/") }
            .toList()
            .asReversed()
    }

    fun enter(path: String) {
        closeSearch()
        selection = emptySet()
        current = path
        load(path)
        expanded.filter { it.startsWith("$path/") }.forEach(::load)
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

    /** True when Back was used up inside the explorer. */
    fun back(): Boolean {
        when {
            searching -> closeSearch()
            selection.isNotEmpty() -> selection = emptySet()
            else -> {
                val parent = ancestors().lastOrNull() ?: return false
                enter(parent)
            }
        }
        return true
    }

    val canGoBack get() = searching || selection.isNotEmpty() || ancestors().isNotEmpty()

    fun refresh() {
        if (current.isEmpty()) return
        load(current)
        expanded.filter { it.startsWith("$current/") }.forEach(::load)
    }

    private fun load(path: String) {
        loads.remove(path)?.cancel()
        loads[path] = viewModelScope.launch {
            val order = comparatorFor(sort)
            val list = withContext(Dispatchers.IO) { listEntries(File(path))?.sortedWith(order) }
            if (list == null) denied[path] = true else denied.remove(path)
            children[path] = list.orEmpty()
            if (path == current && selection.isNotEmpty()) {
                selection = selection.filter { File(it).exists() }.toSet()
            }
        }
    }

    fun chooseSort(value: Sort) {
        sort = value
        preferences.edit().putInt("sort", value.ordinal).apply()
        val order = comparatorFor(value)
        for (key in children.keys.toList()) children[key] = children.getValue(key).sortedWith(order)
    }

    fun toggleHidden() {
        showHidden = !showHidden
        preferences.edit().putBoolean("hidden", showHidden).apply()
        selection = emptySet()
    }

    fun toggleGlass() {
        glass = !glass
        preferences.edit().putBoolean("glass", glass).apply()
    }

    fun select(path: String) {
        selection = if (path in selection) selection - path else selection + path
    }

    fun selectAll() {
        selection = rows.filter { it.depth == 0 }.map { it.entry.path }.toSet()
    }

    fun clearSelection() {
        selection = emptySet()
    }

    /** Selected paths without items already covered by a selected parent folder. */
    fun selectedRoots(): List<String> =
        selection.filterNot { path ->
            generateSequence(File(path).parent) { File(it).parent }.any { it in selection }
        }

    fun take(move: Boolean) {
        clip = Clip(selectedRoots(), move)
        selection = emptySet()
    }

    fun dropClip() {
        clip = null
    }

    fun paste() {
        val taken = clip ?: return
        val target = File(current)
        val title = if (taken.move) "Перемещение" else "Копирование"
        run(title) { active, report ->
            val sources = taken.paths.map(::File)
            val total = sources.sumOf { FileOps.totalBytes(it, active) }.coerceAtLeast(1)
            var done = 0L
            var last = 0L
            for (source in sources) {
                if (!source.exists()) continue
                report(source.name, done.toFloat() / total)
                val onBytes: (Long) -> Unit = { bytes ->
                    done += bytes
                    val now = System.nanoTime()
                    if (now - last > 100_000_000) {
                        last = now
                        report(source.name, done.toFloat() / total)
                    }
                }
                if (taken.move) FileOps.move(source, target, active, onBytes)
                else FileOps.copy(source, target, active, onBytes)
            }
            if (taken.move) clip = null
        }
    }

    fun delete(paths: List<String>) {
        selection = emptySet()
        run("Удаление") { active, report ->
            var last = 0L
            for (path in paths) {
                FileOps.delete(File(path), active) { name ->
                    val now = System.nanoTime()
                    if (now - last > 100_000_000) {
                        last = now
                        report(name, null)
                    }
                }
            }
        }
    }

    fun rename(path: String, name: String) = quick {
        FileOps.rename(File(path), name)
        selection = emptySet()
    }

    fun create(name: String, folder: Boolean) = quick {
        FileOps.create(File(current), name, folder)
    }

    fun cancelTask() {
        taskJob?.cancel()
    }

    private fun quick(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            message = error.message
        }
        refresh()
    }

    private fun run(
        title: String,
        work: (active: () -> Unit, report: (String, Float?) -> Unit) -> Unit,
    ) {
        if (task != null) {
            message = "Дождитесь окончания текущей операции"
            return
        }
        task = Task(title, "", null)
        taskJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    work({ ensureActive() }) { item, progress -> task = Task(title, item, progress) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "Операция не выполнена"
            } finally {
                task = null
                refresh()
            }
        }
    }

    fun openSearch() {
        selection = emptySet()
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
        val root = File(current)
        searchJob = viewModelScope.launch {
            delay(200)
            withContext(Dispatchers.IO) {
                searchTree(root, text.trim(), showHidden, 500, { ensureActive() }) { batch ->
                    launch(Dispatchers.Main) { results.addAll(batch) }
                }
            }
            searchRunning = false
        }
    }
}
