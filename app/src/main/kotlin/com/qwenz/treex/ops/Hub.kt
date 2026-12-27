package com.qwenz.treex.ops

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qwenz.treex.RootState
import com.qwenz.treex.Task
import com.qwenz.treex.root.RootLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What must outlive a single screen: the running file operation and the root server.
 * Closing the window does not stop a copy, and the picker and viewers see the same root.
 */
object Hub {
    lateinit var app: Application
    val scope = MainScope()
    private val preferences get() = app.getSharedPreferences("treex", 0)

    var task by mutableStateOf<Task?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    /** Grows whenever files may have changed, so open folders reload. */
    var changes by mutableIntStateOf(0)
        private set

    /** Pictures or tracks the viewer can step through. Too long for an Intent. */
    var playlist: List<String> = emptyList()

    fun changed() {
        changes++
    }

    // File operations

    private var job: Job? = null
    private var notifier: Job? = null

    fun cancel() {
        job?.cancel()
    }

    fun run(
        title: String,
        after: () -> Unit = {},
        work: (active: () -> Unit, report: (String, Float?) -> Unit) -> Unit,
    ) {
        if (task != null) {
            message = "Дождитесь окончания текущей операции"
            return
        }
        task = Task(title, "", null)
        job = scope.launch {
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
                changes++
                if (succeeded) after()
            }
        }
        // Only an operation that takes a while needs a notification.
        notifier?.cancel()
        notifier = scope.launch {
            delay(700)
            if (task != null) runCatching { app.startForegroundService(Intent(app, OpsService::class.java)) }
        }
    }

    // Root

    var rootState by mutableStateOf<RootState>(RootState.Off)
        private set
    private var session: RootLauncher.Session? = null

    val root get() = session?.client?.takeUnless { it.closed }

    val rootWanted get() = preferences.getBoolean("root", false)

    fun connectRoot(onReady: () -> Unit = {}) {
        if (rootState is RootState.On) return onReady()
        if (rootState == RootState.Connecting) return
        rootState = RootState.Connecting
        scope.launch {
            try {
                val started = withContext(Dispatchers.IO) {
                    RootLauncher.start(app) {
                        scope.launch {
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
                changes++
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
        changes++
    }
}
