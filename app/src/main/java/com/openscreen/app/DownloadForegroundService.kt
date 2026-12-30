package com.mybaze.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.util.Locale

class DownloadForegroundService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private lateinit var downloadManager: TorrentDownloadManager

    companion object {
        const val CHANNEL_ID = "my_baze_downloads_channel"
        const val NOTIFICATION_ID = 1001
    }

    override fun onCreate() {
        super.onCreate()
        downloadManager = TorrentDownloadManager.get(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = createNotification("My Baze Downloads", "Preparing downloads...", 0, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        serviceScope.launch {
            while (true) {
                val tasks = downloadManager.getTasks()
                val active = tasks.filter { it.status == "Downloading..." || it.status == "Starting..." || it.status == "Finding metadata..." }
                if (active.isEmpty()) {
                    stopSelf()
                    break
                }
                val current = active.first()
                val title = current.title
                val progress = current.progress.toInt()
                val statusText = "${current.status} (${String.format(Locale.ROOT, "%.1f", current.progress)}% · ${current.speed} · ${current.peers} peers)"
                updateNotification(title, statusText, progress)

                delay(1_000)
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceJob.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads & Streaming",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows active torrent and media download progress"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(title: String, text: String, progress: Int, indeterminate: Boolean): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, progress, indeterminate)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(title: String, text: String, progress: Int) {
        val notification = createNotification(title, text, progress, progress <= 0)
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, notification)
    }
}
