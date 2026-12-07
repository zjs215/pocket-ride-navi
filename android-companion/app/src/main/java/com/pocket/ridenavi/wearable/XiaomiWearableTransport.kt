package com.pocket.ridenavi.wearable

import android.content.Context
import android.util.Log
import java.lang.reflect.Proxy

/**
 * 小米穿戴 SDK（xms-wearable-lib AAR）自适应传输层。
 *
 * - 当 app/libs/ 中放入 xms-wearable-lib_x.x_release.aar 时，自动通过反射绑定
 *   com.xiaomi.xms.wearable.Wearable（NodeApi / AuthApi / MessageApi）完成真机通信。
 * - 未放入 AAR 时，自动降级为本地调试模式，保证工程零报错编译并可测试高德通知解析。
 */
class XiaomiWearableTransport(private val appContext: Context) {

    private var onIncomingMessage: ((String) -> Unit)? = null
    private var wearableClass: Class<*>? = null

    init {
        wearableClass = try {
            Class.forName("com.xiaomi.xms.wearable.Wearable").also {
                SyncStateStore.sdkLoaded = true
                SyncStateStore.appendLog("已检测到 Xiaomi Wearable SDK")
            }
        } catch (_: ClassNotFoundException) {
            SyncStateStore.sdkLoaded = false
            SyncStateStore.appendLog("未放入 xms-wearable-lib AAR，当前处于本地调试模式")
            null
        }
    }

    fun isSdkAvailable(): Boolean = wearableClass != null

    fun setIncomingMessageListener(listener: (String) -> Unit) {
        onIncomingMessage = listener
    }

    /**
     * 刷新已连接的小米穿戴设备节点，并注册手环端消息回传监听（如 ping）。
     */
    fun refreshConnectedNode(onComplete: ((nodeId: String?, nodeName: String?) -> Unit)? = null) {
        val wClass = wearableClass
        if (wClass == null) {
            SyncStateStore.connectedNodeId = null
            SyncStateStore.connectedNodeName = "本地调试模式（未放 AAR）"
            SyncStateStore.notifyChanged()
            onComplete?.invoke(null, null)
            return
        }

        try {
            val nodeApi = wClass.getMethod("getNodeApi", Context::class.java).invoke(null, appContext)
            val task = nodeApi.javaClass.getMethod("getConnectedNodes").invoke(nodeApi)
            attachTaskCallbacks(
                task = task,
                onSuccess = { result ->
                    val list = result as? List<*>
                    val first = list?.firstOrNull()
                    if (first != null) {
                        val id = first.javaClass.getField("id").get(first) as? String
                        val name = first.javaClass.getField("name").get(first) as? String ?: "Xiaomi Band"
                        SyncStateStore.connectedNodeId = id
                        SyncStateStore.connectedNodeName = name
                        SyncStateStore.lastError = ""
                        SyncStateStore.appendLog("已连接设备: $name")
                        if (id != null) registerMessageListener(id)
                        SyncStateStore.notifyChanged()
                        onComplete?.invoke(id, name)
                    } else {
                        SyncStateStore.connectedNodeId = null
                        SyncStateStore.connectedNodeName = "未发现已连接手环"
                        SyncStateStore.notifyChanged()
                        onComplete?.invoke(null, null)
                    }
                },
                onFailure = { err ->
                    SyncStateStore.lastError = err
                    SyncStateStore.appendLog("获取设备失败: $err")
                    onComplete?.invoke(null, null)
                }
            )
        } catch (e: Exception) {
            val msg = e.cause?.message ?: e.message ?: "SDK 反射调用异常"
            Log.e(TAG, "refreshConnectedNode error", e)
            SyncStateStore.lastError = msg
            SyncStateStore.appendLog("节点刷新异常: $msg")
            onComplete?.invoke(null, null)
        }
    }

    /**
     * 申请小米运动健康设备通信授权（首次连接时需触发弹窗确认）。
     */
    fun requestPermissionIfNeeded(nodeId: String) {
        val wClass = wearableClass ?: return
        try {
            val authApi = wClass.getMethod("getAuthApi", Context::class.java).invoke(null, appContext)
            val permClass = Class.forName("com.xiaomi.xms.wearable.auth.Permission")
            val deviceManagerPerm = permClass.getField("DEVICE_MANAGER").get(null)
            val permArray = java.lang.reflect.Array.newInstance(permClass, 1)
            java.lang.reflect.Array.set(permArray, 0, deviceManagerPerm)

            val reqMethod = authApi.javaClass.getMethod("requestPermission", String::class.java, permArray.javaClass)
            val task = reqMethod.invoke(authApi, nodeId, permArray)
            attachTaskCallbacks(
                task = task,
                onSuccess = { SyncStateStore.appendLog("设备通信授权成功") },
                onFailure = { err -> SyncStateStore.appendLog("设备通信授权失败: $err") }
            )
        } catch (e: Exception) {
            Log.w(TAG, "requestPermission skipped: ${e.message}")
        }
    }

    /**
     * 发送 UTF-8 JSON 字符串到手环端 Vela .rpk。
     */
    fun sendMessage(json: String) {
        val wClass = wearableClass
        val nodeId = SyncStateStore.connectedNodeId
        if (wClass == null || nodeId == null) {
            Log.i(TAG, "[LocalDebug] -> Band: $json")
            SyncStateStore.appendLog("模拟发送: $json")
            return
        }

        try {
            val messageApi = wClass.getMethod("getMessageApi", Context::class.java).invoke(null, appContext)
            val task = messageApi.javaClass
                .getMethod("sendMessage", String::class.java, ByteArray::class.java)
                .invoke(messageApi, nodeId, json.toByteArray(Charsets.UTF_8))

            attachTaskCallbacks(
                task = task,
                onSuccess = { Log.d(TAG, "Sent OK: $json") },
                onFailure = { err ->
                    SyncStateStore.lastError = err
                    SyncStateStore.appendLog("发送失败: $err")
                }
            )
        } catch (e: Exception) {
            val msg = e.cause?.message ?: e.message ?: "发送异常"
            Log.e(TAG, "sendMessage error", e)
            SyncStateStore.appendLog("发送异常: $msg")
        }
    }

    private fun registerMessageListener(nodeId: String) {
        val wClass = wearableClass ?: return
        try {
            val messageApi = wClass.getMethod("getMessageApi", Context::class.java).invoke(null, appContext)
            val listenerIface = Class.forName("com.xiaomi.xms.wearable.message.OnMessageReceivedListener")
            val proxy = Proxy.newProxyInstance(listenerIface.classLoader, arrayOf(listenerIface)) { _, method, args ->
                if (method.name == "onMessageReceived" && args != null && args.size >= 2) {
                    val bytes = args[1] as? ByteArray
                    val text = bytes?.toString(Charsets.UTF_8).orEmpty()
                    if (text.isNotEmpty()) onIncomingMessage?.invoke(text)
                }
                null
            }
            messageApi.javaClass
                .getMethod("addListener", String::class.java, listenerIface)
                .invoke(messageApi, nodeId, proxy)
        } catch (e: Exception) {
            Log.w(TAG, "registerMessageListener skipped: ${e.message}")
        }
    }

    private fun attachTaskCallbacks(
        task: Any?,
        onSuccess: (Any?) -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (task == null) return
        val successIface = Class.forName("com.xiaomi.xms.wearable.tasks.OnSuccessListener")
        val failIface = Class.forName("com.xiaomi.xms.wearable.tasks.OnFailureListener")

        val successProxy = Proxy.newProxyInstance(successIface.classLoader, arrayOf(successIface)) { _, method, args ->
            if (method.name == "onSuccess") onSuccess(args?.firstOrNull())
            null
        }
        val failProxy = Proxy.newProxyInstance(failIface.classLoader, arrayOf(failIface)) { _, method, args ->
            if (method.name == "onFailure") {
                val ex = args?.firstOrNull() as? Throwable
                onFailure(ex?.message ?: "unknown error")
            }
            null
        }

        task.javaClass.getMethod("addOnSuccessListener", successIface).invoke(task, successProxy)
        task.javaClass.getMethod("addOnFailureListener", failIface).invoke(task, failProxy)
    }

    companion object {
        private const val TAG = "XiaomiWearableTransport"
    }
}
