package com.pocket.ridenavi.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.pocket.ridenavi.model.NavPayload
import com.pocket.ridenavi.parser.AmapNotificationParser
import com.pocket.ridenavi.wearable.SyncStateStore
import com.pocket.ridenavi.wearable.WearableBridge

class AmapNotificationListener : NotificationListenerService() {

    private var lastSignature: String = ""
    private var lastSentAtMs: Long = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        WearableBridge.connectAndAuthorize(applicationContext)
        SyncStateStore.appendLog("通知监听服务已就绪")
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

        val payload = AmapNotificationParser.parse(distinctTexts) ?: return
        val now = System.currentTimeMillis()
        val sig = payload.contentSignature()

        if (sig == lastSignature && now - lastSentAtMs < HEARTBEAT_RESEND_MS) return
        if (now - lastSentAtMs < MIN_PUSH_INTERVAL_MS) return

        lastSignature = sig
        lastSentAtMs = now
        WearableBridge.sendPayload(applicationContext, payload)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != AMAP_PKG) return
        lastSignature = ""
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
        private const val TAG = "PocketRideListener"
        private const val AMAP_PKG = "com.autonavi.minimap"
        private const val MIN_PUSH_INTERVAL_MS = 800L
        private const val HEARTBEAT_RESEND_MS = 5000L
    }
}
