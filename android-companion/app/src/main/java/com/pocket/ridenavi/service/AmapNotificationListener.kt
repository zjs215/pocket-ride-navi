package com.pocket.ridenavi.service

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.pocket.ridenavi.model.NavPayload
import com.pocket.ridenavi.model.TurnType
import com.pocket.ridenavi.parser.AmapNotificationParser
import com.pocket.ridenavi.telemetry.RideTelemetryTracker
import com.pocket.ridenavi.wearable.SyncStateStore
import com.pocket.ridenavi.wearable.WearableBridge

class AmapNotificationListener : NotificationListenerService() {

    private var lastSignature: String = ""
    private var lastTurn: TurnType = TurnType.UNKNOWN
    private var lastSentAtMs: Long = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = this
        bindingHandler.removeCallbacksAndMessages(null)
        bindingPending = false
        reportBinding("通知监听服务已就绪")
        WearableBridge.connectAndAuthorize(applicationContext)
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        handleDisconnection()
    }

    override fun onDestroy() {
        handleDisconnection()
        super.onDestroy()
    }

    private fun handleDisconnection(recover: Boolean = NavigationSyncService.isRunning) {
        if (connected !== this) return
        connected = null
        reportBinding("通知监听服务已断开")
        if (recover) syncBinding(applicationContext)
    }

    private fun refreshActiveNotifications() {
        val notifications = try {
            activeNotifications
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot read active notifications", e)
            handleDisconnection(recover = true)
            return
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Notification listener unavailable", e)
            handleDisconnection(recover = true)
            return
        }
        notifications.orEmpty()
            .filter { it.packageName == AMAP_PKG }
            .sortedByDescending { it.postTime }
            .forEach { onNotificationPosted(it) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != AMAP_PKG) return
        val n = sbn.notification ?: return

        val texts = mutableListOf<String>()
        n.extras?.let { extras ->
            listOf(
                Notification.EXTRA_TITLE,
                Notification.EXTRA_TEXT,
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_BIG_TEXT
            ).forEach { key ->
                extras.getCharSequence(key)?.toString()?.takeIf { it.isNotBlank() }?.let(texts::add)
            }
        }
        texts.addAll(extractRemoteViewsTexts(n.contentView))
        texts.addAll(extractRemoteViewsTexts(n.bigContentView))

        val distinctTexts = texts.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinctTexts.isEmpty()) return

        Log.d(TAG, "Raw Amap texts: $distinctTexts")
        SyncStateStore.appendLog("高德原始: ${distinctTexts.joinToString(" | ")}")

        val parsed = AmapNotificationParser.parse(distinctTexts) ?: return
        val payload = parsed.withTelemetry(RideTelemetryTracker.getSnapshot())
        val now = System.currentTimeMillis()
        val elapsed = now - lastSentAtMs
        val sig = payload.contentSignature()
        val turnChanged = payload.turn != lastTurn

        // 动态变速推送策略（近密远疏 + 静止降频）
        val minIntervalMs = when {
            turnChanged -> 400L
            payload.paused -> PAUSED_HEARTBEAT_MS
            payload.distM in 0..150 -> NEAR_TURN_INTERVAL_MS
            payload.distM > 300 -> LONG_STRAIGHT_INTERVAL_MS
            else -> DEFAULT_INTERVAL_MS
        }

        if (!turnChanged && sig == lastSignature && elapsed < HEARTBEAT_RESEND_MS) return
        if (elapsed < minIntervalMs) return

        lastSignature = sig
        lastTurn = payload.turn
        lastSentAtMs = now
        WearableBridge.sendPayload(applicationContext, payload)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != AMAP_PKG) return
        lastSignature = ""
        lastTurn = TurnType.UNKNOWN
        SyncStateStore.appendLog("高德导航通知已关闭，推送结束指令")
        WearableBridge.sendPayload(applicationContext, NavPayload.stopped())
    }

    @Suppress("DEPRECATION")
    private fun extractRemoteViewsTexts(rv: RemoteViews?): List<String> {
        if (rv == null) return emptyList()
        return try {
            val view = rv.apply(applicationContext, FrameLayout(applicationContext))
            val out = mutableListOf<String>()
            fun walk(v: View) {
                if (v is TextView && !v.text.isNullOrBlank()) {
                    out.add(v.text.toString().trim())
                }
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
            }
            walk(view)
            out
        } catch (e: Exception) {
            Log.w(TAG, "RemoteViews inspect failed: ${e.message}")
            emptyList()
        }
    }

    companion object {
        private val bindingHandler = Handler(Looper.getMainLooper())
        private var connected: AmapNotificationListener? = null
        private var bindingPending = false

        val isConnected: Boolean get() = connected != null

        fun hasAccess(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java)
                ?.isNotificationListenerAccessGranted(listenerComponent(context)) == true

        private fun listenerComponent(context: Context) =
            ComponentName(context, AmapNotificationListener::class.java)

        fun syncBinding(context: Context) {
            if (!hasAccess(context)) return
            val listener = connected
            if (listener != null) {
                listener.refreshActiveNotifications()
                return
            }
            if (bindingPending) return

            val app = context.applicationContext
            val component = listenerComponent(app)
            bindingPending = true
            requestBinding(component, reset = false)
            bindingHandler.postDelayed({
                if (!hasAccess(app)) {
                    bindingPending = false
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    requestBinding(component, reset = true)
                    bindingHandler.postDelayed({
                        bindingPending = false
                        if (hasAccess(app)) reportBinding("通知权限已开启，系统尚未连接监听服务")
                    }, BIND_TIMEOUT_MS)
                } else {
                    bindingPending = false
                    reportBinding("通知权限已开启，系统尚未连接监听服务")
                }
            }, BIND_TIMEOUT_MS)
        }

        private fun requestBinding(component: ComponentName, reset: Boolean) {
            try {
                if (reset && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    requestUnbind(component)
                }
                requestRebind(component)
                reportBinding(if (reset) "通知监听连接超时，已请求重新建立连接" else "已请求系统连接通知监听")
            } catch (e: RuntimeException) {
                Log.w(TAG, "Cannot request listener binding", e)
                reportBinding("通知监听连接请求失败")
            }
        }

        private fun reportBinding(message: String) {
            Log.i(TAG, message)
            SyncStateStore.appendLog(message)
        }

        private const val TAG = "PocketRideListener"
        private const val AMAP_PKG = "com.autonavi.minimap"
        private const val BIND_TIMEOUT_MS = 3000L
        private const val NEAR_TURN_INTERVAL_MS = 1000L
        private const val DEFAULT_INTERVAL_MS = 1500L
        private const val LONG_STRAIGHT_INTERVAL_MS = 2500L
        private const val HEARTBEAT_RESEND_MS = 5000L
        private const val PAUSED_HEARTBEAT_MS = 10000L
    }
}
