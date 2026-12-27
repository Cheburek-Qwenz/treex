package com.qwenz.treex.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.qwenz.treex.MainActivity
import com.qwenz.treex.R
import com.qwenz.treex.Task
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CHANNEL = "operations"
private const val ID = 1
private const val STOP = "stop"

/** Keeps the process working while a long operation runs and the app is in the background. */
class OpsService : Service() {
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Операции с файлами", NotificationManager.IMPORTANCE_LOW),
        )
        // A started foreground service must show its notification even if the work is already over.
        startForeground(ID, notification(Hub.task), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == STOP) Hub.cancel()
        watcher?.cancel()
        watcher = Hub.scope.launch {
            while (true) {
                val task = Hub.task ?: break
                manager.notify(ID, notification(task))
                delay(500)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(task: Task?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, OpsService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val progress = task?.progress
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tree)
            .setContentTitle(task?.title ?: "Treex")
            .setContentText(task?.item.orEmpty())
            .setProgress(100, ((progress ?: 0f) * 100).toInt(), progress == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Стоп", stop).build())
            .build()
    }

    /** Android limits how long a data service may run. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Hub.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        watcher?.cancel()
    }
}
