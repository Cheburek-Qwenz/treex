package com.qwenz.treex.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.qwenz.treex.MainActivity
import com.qwenz.treex.R

private const val CHANNEL = "servers"
private const val ID = 2
private const val STOP = "stop"

/** Its notification reminds that files are shared, and switches sharing off. */
class ServerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Серверы", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 2, Intent(this, ServerService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val what = listOfNotNull(Servers.ftp?.let { "FTP :${it.port}" }, Servers.mcp?.let { "MCP :${it.port}" }, Servers.web?.let { "браузер :${it.port}" }).joinToString(", ")
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tree)
            .setContentTitle("Файлы доступны по сети")
            .setContentText(what)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Выключить", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notification)
        if (intent?.action == STOP || !Servers.running) {
            Servers.stopAll()
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
