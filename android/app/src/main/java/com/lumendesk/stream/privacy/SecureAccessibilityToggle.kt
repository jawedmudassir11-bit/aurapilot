package com.lumendesk.stream.privacy

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.lumendesk.stream.accessibility.LumenAccessibilityService

/**
 * Official Android WRITE_SECURE_SETTINGS helper (same documented mechanism used by Tasker/MacroDroid).
 * Zero root, zero spoofing: lets LumenDesk cleanly toggle ONLY its own AccessibilityService entry
 * while preserving every other enabled Accessibility service untouched!
 */
object SecureAccessibilityToggle {
    const val ADB_GRANT_CMD = "adb shell pm grant com.lumendesk.stream android.permission.WRITE_SECURE_SETTINGS"

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Pure-JVM: removes ONLY [target] from a colon-delimited ENABLED_ACCESSIBILITY_SERVICES string. */
    fun removeServiceEntry(currentList: String?, target: String): String {
        val tNorm = target.trim()
        return currentList.orEmpty()
            .split(":")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(tNorm, ignoreCase = true) }
            .joinToString(":")
    }

    /** Pure-JVM: adds [target] to a colon-delimited ENABLED_ACCESSIBILITY_SERVICES string without duplicates. */
    fun addServiceEntry(currentList: String?, target: String): String {
        val tNorm = target.trim()
        val parts = currentList.orEmpty()
            .split(":")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (parts.none { it.equals(tNorm, ignoreCase = true) }) parts.add(tNorm)
        return parts.joinToString(":")
    }

    private fun componentFlat(context: Context): String =
        ComponentName(context, LumenAccessibilityService::class.java).flattenToString()

    fun disableOwnService(context: Context): Boolean {
        if (!hasPermission(context)) return false
        return try {
            val cr = context.contentResolver
            val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val updated = removeServiceEntry(cur, componentFlat(context))
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun enableOwnService(context: Context): Boolean {
        if (!hasPermission(context)) return false
        return try {
            val cr = context.contentResolver
            val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val updated = addServiceEntry(cur, componentFlat(context))
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
