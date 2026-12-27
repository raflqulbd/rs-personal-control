package com.rstailors.personalcontrol

import android.app.*
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class CameraSessionService : Service() {
    companion object {
        const val ACTION_START = "com.rstailors.personalcontrol.START_CAMERA_SESSION"
        const val ACTION_STOP = "com.rstailors.personalcontrol.STOP_CAMERA_SESSION"
        private const val CHANNEL = "rs_camera_session"
        private const val ID = 721
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        startForeground(ID, buildNotification())
        return START_NOT_STICKY
    }
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "RS Companion camera session", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Visible status while the user-approved camera session is active"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun buildNotification(): Notification {
        val stop = Intent(this, CameraSessionService::class.java).setAction(ACTION_STOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val pending = PendingIntent.getService(this, ID, stop, flags)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("RS Companion — camera session active")
            .setContentText("The approved session is active. Tap Stop to end it.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", pending)
            .build()
    }
    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
    }
    override fun onDestroy() { stopForegroundCompat(); super.onDestroy() }
}