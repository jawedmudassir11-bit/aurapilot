package com.lumendesk.stream.gaming

import android.content.Context
import android.content.pm.PackageManager

/**
 * Clean, honest detection for optional Shizuku companion app (no root).
 * Note: LumenDesk deliberately never uses Shizuku to circumvent anti-cheat systems.
 */
object ShizukuHelper {
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: Throwable) {
        false
    }
}
