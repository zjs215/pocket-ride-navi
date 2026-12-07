package com.pocket.ridenavi.wearable

import android.content.Context
import com.pocket.ridenavi.model.BandConfig
import com.pocket.ridenavi.model.NavPayload
import org.json.JSONObject

object WearableBridge {

    @Volatile
    private var transport: XiaomiWearableTransport? = null

    fun ensureInit(context: Context): XiaomiWearableTransport {
        val existing = transport
        if (existing != null) return existing
        return synchronized(this) {
            transport ?: XiaomiWearableTransport(context.applicationContext).also { t ->
                t.setIncomingMessageListener { incoming ->
                    handleBandMessage(incoming)
                }
                transport = t
            }
        }
    }

    fun connectAndAuthorize(context: Context) {
        val t = ensureInit(context)
        t.refreshConnectedNode { nodeId, _ ->
            if (nodeId != null) {
                t.requestPermissionIfNeeded(nodeId)
            }
        }
    }

    fun sendPayload(context: Context, payload: NavPayload) {
        SyncStateStore.lastPayload = payload
        SyncStateStore.notifyChanged()
        ensureInit(context).sendMessage(payload.toJsonString())
    }

    fun sendConfig(context: Context, config: BandConfig) {
        ensureInit(context).sendMessage(config.toJsonString())
    }

    private fun handleBandMessage(raw: String) {
        try {
            val obj = JSONObject(raw)
            if (obj.optString("t") == "ping") {
                SyncStateStore.appendLog("收到手环 ping，回推最新状态")
                val latest = SyncStateStore.lastPayload ?: NavPayload.stopped()
                transport?.sendMessage(latest.toJsonString())
            }
        } catch (_: Exception) {
            SyncStateStore.appendLog("收到手环消息: $raw")
        }
    }
}
