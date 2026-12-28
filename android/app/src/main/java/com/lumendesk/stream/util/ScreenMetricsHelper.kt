package com.lumendesk.stream.util

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

data class RealScreenSize(
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int
)

/**
 * Returns the TRUE full physical display size (including status bar, notch/cutout, and gesture bar)
 * so MediaProjection frames and AccessibilityService dispatchGesture coordinates are EXACTLY 1:1 pixel-aligned!
 */
object ScreenMetricsHelper {
    @Suppress("DEPRECATION")
    fun realSize(context: Context): RealScreenSize {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            RealScreenSize(
                widthPx = bounds.width().coerceAtLeast(1),
                heightPx = bounds.height().coerceAtLeast(1),
                densityDpi = dpi
            )
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            RealScreenSize(
                widthPx = dm.widthPixels.coerceAtLeast(1),
                heightPx = dm.heightPixels.coerceAtLeast(1),
                densityDpi = dm.densityDpi
            )
        }
    }
}
