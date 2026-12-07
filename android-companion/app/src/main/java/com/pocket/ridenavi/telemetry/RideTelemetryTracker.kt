package com.pocket.ridenavi.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.pocket.ridenavi.model.TelemetrySnapshot
import com.pocket.ridenavi.wearable.SyncStateStore

/**
 * 手机端骑行码表追踪器（基于系统原生 LocationManager，不依赖 GMS，适配全部国产安卓机型）。
 * 计算实时速度（m/s）、均速（km/h）、累计里程（km）与红灯静止自动暂停状态。
 */
object RideTelemetryTracker {

    private const val STOP_SPEED_MPS = 0.42 // ~1.5 km/h
    private const val AUTO_PAUSE_DELAY_MS = 5000L

    private var locationManager: LocationManager? = null
    private var isListening = false

    private var lastLocation: Location? = null
    private var totalDistanceM = 0.0
    private var movingTimeMs = 0L
    private var lastTickMs = 0L
    private var lowSpeedSinceMs = 0L

    @Volatile
    private var currentSnapshot = TelemetrySnapshot()

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            updateFromLocation(location)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    fun getSnapshot(): TelemetrySnapshot = currentSnapshot

    @Synchronized
    fun resetTrip() {
        lastLocation = null
        totalDistanceM = 0.0
        movingTimeMs = 0L
        lastTickMs = 0L
        lowSpeedSinceMs = 0L
        currentSnapshot = TelemetrySnapshot(
            speedMps = if (isListening) 0.0 else -1.0,
            avgKmh = 0.0,
            tripKm = 0.0,
            paused = false
        )
        SyncStateStore.appendLog("骑行码表已重置")
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(context: Context): Boolean {
        if (isListening) return true
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fineGranted) {
            SyncStateStore.appendLog("未授予精确定位权限，跳过手机码表采集（不影响高德通知同步）")
            return false
        }

        val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        locationManager = lm
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            else -> null
        } ?: run {
            SyncStateStore.appendLog("系统 GPS 未开启，跳过手机码表采集")
            return false
        }

        lm.requestLocationUpdates(provider, 1000L, 1f, listener, Looper.getMainLooper())
        isListening = true
        SyncStateStore.appendLog("手机骑行码表已启动（$provider）")
        return true
    }

    @Synchronized
    fun stop() {
        if (!isListening) return
        locationManager?.removeUpdates(listener)
        isListening = false
        SyncStateStore.appendLog("手机骑行码表已停止")
    }

    @Synchronized
    private fun updateFromLocation(loc: Location) {
        val now = System.currentTimeMillis()
        if (loc.hasAccuracy() && loc.accuracy > 35f) return

        val prev = lastLocation
        var rawSpeed = if (loc.hasSpeed()) loc.speed.toDouble() else 0.0

        if (prev != null) {
            val dtMs = (now - lastTickMs).coerceAtLeast(1L)
            val segDist = prev.distanceTo(loc).toDouble()
            // 过滤漂移跳点（骑行瞬时速度不超过 25 m/s ≈ 90 km/h）
            if (segDist in 1.5..(dtMs / 1000.0 * 25.0 + 5.0)) {
                if (!loc.hasSpeed()) {
                    rawSpeed = segDist / (dtMs / 1000.0)
                }
                if (rawSpeed >= STOP_SPEED_MPS) {
                    totalDistanceM += segDist
                    movingTimeMs += dtMs
                }
            }
        }

        val paused = if (rawSpeed < STOP_SPEED_MPS) {
            if (lowSpeedSinceMs == 0L) lowSpeedSinceMs = now
            (now - lowSpeedSinceMs) >= AUTO_PAUSE_DELAY_MS
        } else {
            lowSpeedSinceMs = 0L
            false
        }

        val smoothSpeed = if (paused) {
            0.0
        } else if (currentSnapshot.speedMps >= 0.0) {
            0.7 * rawSpeed + 0.3 * currentSnapshot.speedMps
        } else {
            rawSpeed
        }

        val avgKmh = if (movingTimeMs >= 3000L) {
            (totalDistanceM / (movingTimeMs / 1000.0)) * 3.6
        } else {
            0.0
        }

        lastLocation = loc
        lastTickMs = now
        currentSnapshot = TelemetrySnapshot(
            speedMps = smoothSpeed.coerceAtLeast(0.0),
            avgKmh = avgKmh,
            tripKm = totalDistanceM / 1000.0,
            paused = paused
        )
    }
}
