package com.pocket.ridenavi.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.pocket.ridenavi.R
import com.pocket.ridenavi.databinding.ActivityMainBinding
import com.pocket.ridenavi.model.NavPayload
import com.pocket.ridenavi.model.TurnType
import com.pocket.ridenavi.service.AmapNotificationListener
import com.pocket.ridenavi.service.NavigationSyncService
import com.pocket.ridenavi.telemetry.RideTelemetryTracker
import com.pocket.ridenavi.wearable.SyncStateStore
import com.pocket.ridenavi.wearable.WearableBridge
import java.util.Locale

class MainActivity : AppCompatActivity(), SyncStateStore.Listener {

    private lateinit var binding: ActivityMainBinding

    private val handler = Handler(Looper.getMainLooper())
    private var simRunning = false
    private val requestLocationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { renderUi() }
    private val requestBluetoothPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startSyncService()
            } else {
                Toast.makeText(this, "开启骑行同步需要附近设备权限", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val safeArea = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom)
            WindowInsetsCompat.CONSUMED
        }

        WearableBridge.ensureInit(this)

        binding.btnGrantPermission.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        binding.btnGrantLocation.setOnClickListener {
            requestLocationPermission.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }

        binding.btnBatteryWhitelist.setOnClickListener {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        binding.btnToggleService.setOnClickListener {
            if (NavigationSyncService.isRunning) {
                NavigationSyncService.stop(this)
                handler.postDelayed({ renderUi() }, 300)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) {
                requestBluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                startSyncService()
            }
        }

        binding.btnReconnectBand.setOnClickListener {
            WearableBridge.connectAndAuthorize(this)
            Toast.makeText(this, "正在刷新手环连接...", Toast.LENGTH_SHORT).show()
        }

        binding.btnResetTrip.setOnClickListener {
            RideTelemetryTracker.resetTrip()
            Toast.makeText(this, "本次骑行里程与均速已归零", Toast.LENGTH_SHORT).show()
        }

        binding.btnRunSimulation.setOnClickListener {
            runCyclingSimulation()
        }

        binding.btnCopyLogs.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val logs = getString(R.string.ride_listener_diagnostics, notificationListenerStatus()) +
                "\n" + SyncStateStore.getLogsText()
            cm.setPrimaryClip(ClipData.newPlainText("PocketRideLogs", logs))
            Toast.makeText(this, "已复制日志到剪贴板", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLogs.setOnClickListener {
            SyncStateStore.clearLogs()
        }

        binding.btnDiagnostics.setOnClickListener {
            setDiagnosticsExpanded(!binding.diagnosticsPanel.isVisible)
            if (binding.diagnosticsPanel.isVisible) {
                binding.root.post { binding.root.smoothScrollTo(0, binding.btnDiagnostics.top) }
            }
        }
        setDiagnosticsExpanded(savedInstanceState?.getBoolean(DIAGNOSTICS_EXPANDED) == true)
    }

    override fun onStart() {
        super.onStart()
        SyncStateStore.addListener(this)
    }

    override fun onResume() {
        super.onResume()
        AmapNotificationListener.syncBinding(this)
        renderUi()
    }

    override fun onStop() {
        SyncStateStore.removeListener(this)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(DIAGNOSTICS_EXPANDED, binding.diagnosticsPanel.isVisible)
    }

    override fun onStateChanged() {
        runOnUiThread { renderUi() }
    }

    private fun startSyncService() {
        NavigationSyncService.start(this)
        handler.postDelayed({ renderUi() }, 300)
    }

    private fun renderUi() {
        renderConnection()
        renderNavigation(SyncStateStore.lastPayload?.takeIf { it.state == 1 })
        if (binding.diagnosticsPanel.isVisible) renderDiagnostics()
    }

    private fun renderConnection() {
        val bandConnected = SyncStateStore.connectedNodeId != null
        binding.tvBandStatus.setText(if (bandConnected) R.string.ride_band_connected else R.string.ride_band_disconnected)
        binding.tvBandStatus.setTextColor(getColor(if (bandConnected) R.color.ride_accent else R.color.ride_muted))

        val running = NavigationSyncService.isRunning
        binding.tvSyncState.setText(if (running) R.string.ride_sync_active else R.string.ride_sync_inactive)
        binding.tvSyncState.setTextColor(getColor(if (running) R.color.ride_accent else R.color.ride_muted))
        binding.btnToggleService.setText(if (running) R.string.ride_stop_sync else R.string.ride_start_sync)
        binding.btnToggleService.backgroundTintList = ColorStateList.valueOf(
            getColor(if (running) R.color.ride_icon_background else R.color.ride_accent)
        )
        binding.btnToggleService.setTextColor(getColor(if (running) R.color.ride_accent else R.color.ride_on_accent))

        val locationGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val backgroundAllowed = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        renderPermission(binding.btnGrantPermission, binding.tvNotificationAccess, R.string.ride_notification_access, AmapNotificationListener.hasAccess(this))
        renderPermission(binding.btnGrantLocation, binding.tvLocationAccess, R.string.ride_location_access, locationGranted)
        renderPermission(binding.btnBatteryWhitelist, binding.tvBatteryAccess, R.string.ride_background_access, backgroundAllowed)
    }

    private fun renderPermission(row: View, status: TextView, @StringRes label: Int, granted: Boolean) {
        status.setText(if (granted) R.string.ride_permission_granted else R.string.ride_permission_missing)
        status.setTextColor(getColor(if (granted) R.color.ride_accent else R.color.ride_muted))
        val accessibleStatus = if (granted) R.string.ride_permission_granted else R.string.ride_permission_not_granted
        row.contentDescription = getString(R.string.ride_permission_description, getString(label), getString(accessibleStatus))
    }

    private fun renderNavigation(payload: NavPayload?) {
        binding.ivNavigationArrow.isVisible = payload != null
        if (payload != null) {
            val arrow = when (payload.turn) {
                TurnType.STRAIGHT -> R.drawable.nav_straight
                TurnType.LEFT -> R.drawable.nav_left
                TurnType.RIGHT -> R.drawable.nav_right
                TurnType.SLIGHT_LEFT -> R.drawable.nav_slight_left
                TurnType.SLIGHT_RIGHT -> R.drawable.nav_slight_right
                TurnType.UTURN -> R.drawable.nav_uturn
                TurnType.ROUNDABOUT -> R.drawable.nav_roundabout
                TurnType.DEST -> R.drawable.nav_arrive
                TurnType.REROUTE, TurnType.UNKNOWN -> R.drawable.nav_unknown
            }
            binding.ivNavigationArrow.setImageResource(arrow)
        }
        binding.tvPreview.text = when {
            payload == null -> getString(R.string.ride_navigation_idle)
            payload.distM < 0 || payload.turn == TurnType.DEST -> payload.turn.labelZh
            else -> getString(R.string.ride_navigation_turn, payload.turn.labelZh, payload.dist)
        }
        val headlineColor = when {
            payload == null -> R.color.ride_text
            payload.turn == TurnType.DEST -> R.color.ride_accent
            payload.distM in 0..30 -> R.color.ride_urgent
            payload.distM in 31..100 -> R.color.ride_warning
            else -> R.color.ride_accent
        }
        binding.tvPreview.setTextColor(getColor(headlineColor))

        binding.tvRideRoad.text = payload?.road ?: getString(R.string.ride_navigation_hint)
        binding.tvRideRoad.isVisible = binding.tvRideRoad.text.isNotBlank()
        binding.tvRideRemain.text = payload?.remain.orEmpty()
        binding.tvRideRemain.isVisible = binding.tvRideRemain.text.isNotBlank()

        val telemetry = payload?.takeIf { it.speedMps >= 0.0 }
        val blank = getString(R.string.ride_metric_unavailable)
        val locale = Locale.getDefault()
        binding.tvRideSpeed.text = telemetry?.let { String.format(locale, "%.1f", it.speedMps * 3.6) } ?: blank
        binding.tvRideAverage.text = telemetry?.let { String.format(locale, "%.1f", it.avgKmh) } ?: blank
        binding.tvRideTrip.text = telemetry?.let { String.format(locale, "%.2f", it.tripKm) } ?: blank
        binding.tvRideSpeedLabel.setText(if (telemetry?.paused == true) R.string.ride_paused_speed else R.string.ride_current_speed)
    }

    private fun setDiagnosticsExpanded(expanded: Boolean) {
        binding.diagnosticsPanel.isVisible = expanded
        binding.btnDiagnostics.setText(if (expanded) R.string.ride_hide_diagnostics else R.string.ride_show_diagnostics)
        if (expanded) renderDiagnostics()
    }

    private fun renderDiagnostics() {
        val sdkStatus = if (SyncStateStore.sdkLoaded) R.string.ride_sdk_loaded else R.string.ride_sdk_unavailable
        binding.tvStatus.text = getString(
            R.string.ride_sdk_status, getString(sdkStatus), SyncStateStore.connectedNodeName, notificationListenerStatus()
        )
        binding.tvLogs.text = SyncStateStore.getLogsText().ifEmpty { getString(R.string.ride_logs_empty) }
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

    private fun notificationListenerStatus(): String = getString(
        when {
            !AmapNotificationListener.hasAccess(this) -> R.string.ride_permission_not_granted
            AmapNotificationListener.isConnected -> R.string.ride_listener_connected
            else -> R.string.ride_listener_disconnected
        }
    )

    companion object {
        private const val DIAGNOSTICS_EXPANDED = "diagnostics_expanded"
    }
}
