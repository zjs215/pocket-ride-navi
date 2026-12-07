package com.pocket.ridenavi.wearable

import com.pocket.ridenavi.model.NavPayload
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 内存态实时状态与日志缓存，供 MainActivity 与前台服务订阅展示。
 */
object SyncStateStore {

    interface Listener {
        fun onStateChanged()
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val rawLogs = ArrayDeque<String>(30)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Volatile var sdkLoaded: Boolean = false
    @Volatile var connectedNodeName: String = "未连接"
    @Volatile var connectedNodeId: String? = null
    @Volatile var lastPayload: NavPayload? = null
    @Volatile var lastError: String = ""

    fun addListener(l: Listener) {
        listeners.addIfAbsent(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    @Synchronized
    fun appendLog(line: String) {
        val ts = timeFmt.format(Date())
        if (rawLogs.size >= 25) rawLogs.removeFirst()
        rawLogs.addLast("[$ts] $line")
        notifyChanged()
    }

    @Synchronized
    fun getLogsText(): String = rawLogs.reversed().joinToString("\n")

    @Synchronized
    fun clearLogs() {
        rawLogs.clear()
        notifyChanged()
    }

    fun notifyChanged() {
        listeners.forEach { it.onStateChanged() }
    }
}
