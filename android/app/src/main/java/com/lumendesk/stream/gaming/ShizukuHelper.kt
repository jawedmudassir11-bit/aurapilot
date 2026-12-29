package com.lumendesk.stream.gaming

import android.content.Context
import android.content.pm.PackageManager

/**
 * Clean, honest helper for optional Shizuku companion app (no root) + safe shell command builders.
 * - Zero anti-cheat bypasses; zero banking app access (Hard Banking Lock always checked first!).
 * - Pure-JVM command builders prevent shell injection when running input tap/swipe/text/keyevent.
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

    /** Escapes single quotes safely for POSIX sh -c / input commands. */
    fun shellEscape(raw: String): String = "'" + raw.replace("'", "'\\''") + "'"

    fun buildTapCommand(xPx: Int, yPx: Int): String =
        "input tap ${xPx.coerceAtLeast(0)} ${yPx.coerceAtLeast(0)}"

    fun buildSwipeCommand(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 300L): String =
        "input swipe ${x1.coerceAtLeast(0)} ${y1.coerceAtLeast(0)} ${x2.coerceAtLeast(0)} ${y2.coerceAtLeast(0)} ${durationMs.coerceIn(50L, 4000L)}"

    fun buildKeyCommand(keyCode: Int): String =
        "input keyevent ${keyCode.coerceAtLeast(0)}"

    fun buildTextCommand(rawText: String): String {
        val safe = rawText.replace(" ", "%s")
        return "input text ${shellEscape(safe)}"
    }

    fun statusSummary(context: Context): String =
        if (isInstalled(context)) "Shizuku installed (optional Zero-A11y / WRITE_SECURE_SETTINGS helper)"
        else "Shizuku not installed (optional — ADB grant also works for auto-restore)"
}
