package com.lumendesk.stream.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

data class ThermalRecommendation(
    val effectiveFps: Float,
    val effectiveMaxEdge: Int,
    val throttled: Boolean,
    val reason: String
)

/**
 * Adaptive Thermal & Battery Guard — automatically dials down stream FPS & resolution
 * when the phone gets warm or battery drops under 20% so gameplay stays smooth and cool!
 */
object ThermalBatteryGuard {
    fun evaluate(context: Context, requestedFps: Float, requestedMaxEdge: Int): ThermalRecommendation {
        val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (scale > 0) (level * 100 / scale) else 100
        val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.currentThermalStatus
        } else 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermal >= PowerManager.THERMAL_STATUS_SEVERE) {
            return ThermalRecommendation(0.5f, 720, true, "High heat — throttled to 0.5 FPS / 720p")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermal >= PowerManager.THERMAL_STATUS_MODERATE) {
            return ThermalRecommendation(minOf(requestedFps, 1f), minOf(requestedMaxEdge, 1080), true, "Warm — balanced 1 FPS / 1080p")
        }
        if (pct < 20 && !charging) {
            return ThermalRecommendation(0.5f, minOf(requestedMaxEdge, 720), true, "Battery $pct% — eco 0.5 FPS / 720p")
        }
        return ThermalRecommendation(requestedFps, requestedMaxEdge, false, "Normal")
    }
}
