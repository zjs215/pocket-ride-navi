package com.pocket.ridenavi.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.pocket.ridenavi.R
import com.pocket.ridenavi.model.NavPayload
import com.pocket.ridenavi.model.TurnType
import com.pocket.ridenavi.service.AmapNotificationListener
import com.pocket.ridenavi.service.NavigationSyncService
import com.pocket.ridenavi.telemetry.RideTelemetryTracker
import com.pocket.ridenavi.wearable.SyncStateStore
import com.pocket.ridenavi.wearable.WearableBridge
import java.util.Locale

class MainActivity : AppCompatActivity(), SyncStateStore.Listener {

    private lateinit var tvStatus: TextView
    private lateinit var tvPreview: TextView
    private lateinit var tvLogs: TextView
    private lateinit var btnToggleService: Button

    private val handler = Handler(Looper.getMainLooper())
    private var simRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvPreview = findViewById(R.id.tvPreview)
        tvLogs = findViewById(R.id.tvLogs)
        btnToggleService = findViewById(R.id.btnToggleService)

        WearableBridge.ensureInit(this)

        findViewById<Button>(R.id.btnGrantPermission).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnGrantLocation).setOnClickListener {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQ_LOCATION
            )
        }

        findViewById<Button>(R.id.btnBatteryWhitelist).setOnClickListener {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        btnToggleService.setOnClickListener {
            if (NavigationSyncService.isRunning) {
                NavigationSyncService.stop(this)
            } else {
                NavigationSyncService.start(this)
            }
            handler.postDelayed({ renderUi() }, 300)
        }

        findViewById<Button>(R.id.btnReconnectBand).setOnClickListener {
            WearableBridge.connectAndAuthorize(this)
            Toast.makeText(this, "正在刷新手环连接...", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnResetTrip).setOnClickListener {
            RideTelemetryTracker.resetTrip()
            Toast.makeText(this, "本次骑行里程与均速已归零", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnRunSimulation).setOnClickListener {
            runCyclingSimulation()
        }

        findViewById<Button>(R.id.btnCopyLogs).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("PocketRideLogs", SyncStateStore.getLogsText()))
            Toast.makeText(this, "已复制日志到剪贴板", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnClearLogs).setOnClickListener {
            SyncStateStore.clearLogs()
        }
    }

    override fun onStart() {
        super.onStart()
        SyncStateStore.addListener(this)
        renderUi()
    }

    override fun onStop() {
        SyncStateStore.removeListener(this)
        super.onStop()
    }

    override fun onStateChanged() {
        runOnUiThread { renderUi() }
    }

    private fun renderUi() {
        val permOk = isNotificationListenerEnabled()
        val locOk = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val sdkText = if (SyncStateStore.sdkLoaded) "已加载" else "未放 AAR（调试模式）"

        tvStatus.text = buildString {
            appendLine("通知使用权：${if (permOk) "已授权" else "未授权"}  |  定位码表：${if (locOk) "已授权" else "未授权"}")
            appendLine("穿戴 SDK：$sdkText")
            append("手环设备：${SyncStateStore.connectedNodeName}")
        }

        btnToggleService.text = if (NavigationSyncService.isRunning) {
            "4. 停止骑行保活同步服务"
        } else {
            "4. 启动骑行保活同步服务"
        }

        val p = SyncStateStore.lastPayload
        tvPreview.text = if (p == null || p.state == 0) {
            "实时解析预览：待机中（等待高德骑行导航）"
        } else {
            val metrics = if (p.speedMps >= 0.0) {
                String.format(
                    Locale.getDefault(),
                    "\n速度 %.1f km/h · 均速 %.1f · 里程 %.2f km%s",
                    p.speedMps * 3.6, p.avgKmh, p.tripKm, if (p.paused) " [暂停]" else ""
                )
            } else ""
            "【${p.turn.labelZh}】 ${p.dist}\n${p.road}\n${p.remain}$metrics"
        }

        val logs = SyncStateStore.getLogsText()
        tvLogs.text = logs.ifEmpty { "暂无日志" }
    }

    private fun runCyclingSimulation() {
        if (simRunning) return
        simRunning = true
        Toast.makeText(this, "开始 5 步骑行模拟（每 3 秒切换，观察手环平滑倒数）", Toast.LENGTH_SHORT).show()

        val steps = listOf(
            NavPayload(1, TurnType.STRAIGHT, "350米", 350, "沿中关村南大街直行", "剩余2.1公里 9分钟", 6.8, 22.1, 4.15, false),
            NavPayload(1, TurnType.LEFT, "95米", 95, "左转进入知春路", "剩余1.8公里 8分钟", 5.5, 21.8, 4.42, false),
            NavPayload(1, TurnType.LEFT, "25米", 25, "左转进入知春路", "剩余1.7公里 8分钟", 4.2, 21.5, 4.49, false),
            NavPayload(1, TurnType.RIGHT, "60米", 60, "右转进入学知桥辅路", "剩余0.4公里 2分钟", 5.0, 21.6, 5.80, false),
            NavPayload(1, TurnType.DEST, "到达", 0, "已到达目的地附近", "导航即将结束", 0.0, 21.4, 6.20, true),
            NavPayload.stopped()
        )

        steps.forEachIndexed { idx, payload ->
            handler.postDelayed({
                WearableBridge.sendPayload(this, payload)
                if (idx == steps.lastIndex) simRunning = false
            }, idx * 3000L)
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val cn = ComponentName(this, AmapNotificationListener::class.java).flattenToString()
        return flat.contains(cn)
    }

    companion object {
        private const val REQ_LOCATION = 2001
    }
}
