package com.pocket.ridenavi.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.pocket.ridenavi.telemetry.RideTelemetryTracker
import com.pocket.ridenavi.ui.MainActivity
import com.pocket.ridenavi.wearable.SyncStateStore
import com.pocket.ridenavi.wearable.WearableBridge
import java.util.Locale

/**
 * 前台保活服务：防止骑行锁屏期间系统回收进程，同时驱动手机端骑行码表采集。
 */
class NavigationSyncService : Service(), SyncStateStore.Listener {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        SyncStateStore.addListener(this)
        WearableBridge.connectAndAuthorize(this)
        val connectedDeviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val foregroundType = if (RideTelemetryTracker.start(this)) {
            connectedDeviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            connectedDeviceType
        }
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), foregroundType)
        isRunning = true
        AmapNotificationListener.syncBinding(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        RideTelemetryTracker.stop()
        SyncStateStore.removeListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStateChanged() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, NavigationSyncService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val payload = SyncStateStore.lastPayload
        val content = if (payload != null && payload.state == 1) {
            val spdText = if (payload.speedMps >= 0.0) {
                String.format(Locale.getDefault(), " · %.1f km/h", payload.speedMps * 3.6)
            } else ""
            "${payload.dist} ${payload.turn.labelZh}$spdText · ${payload.road}"
        } else {
            "手环状态：${SyncStateStore.connectedNodeName}（等待高德导航）"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("口袋骑行同步中")
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止同步", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "骑行导航同步保活", NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    companion object {
        private const val CHANNEL_ID = "pocket_ride_sync_channel"
        private const val NOTIF_ID = 1001
        private const val ACTION_STOP = "com.pocket.ridenavi.STOP_SYNC"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, NavigationSyncService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NavigationSyncService::class.java))
        }
    }
}
