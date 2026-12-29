package com.lumendesk.stream.privacy

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.lumendesk.stream.service.StreamForegroundService
import com.lumendesk.stream.ui.StreamState

data class BankDiagnosticsReport(
    val captureActive: Boolean,
    val overlayActive: Boolean,
    val lumenA11yOn: Boolean,
    val otherA11yApps: List<String>,
    val developerOptionsOn: Boolean,
    val usbDebuggingOn: Boolean,
    val hasWriteSecureSettings: Boolean
) {
    fun summaryText(): String {
        val blockers = mutableListOf<String>()
        if (captureActive) blockers.add("Screen capture ON")
        if (overlayActive) blockers.add("Overlay ring ON")
        if (lumenA11yOn) blockers.add("LumenDesk A11y ON")
        if (otherA11yApps.isNotEmpty()) blockers.add("Other A11y: ${otherA11yApps.take(3).joinToString(", ")}")
        if (usbDebuggingOn) blockers.add("USB Debugging ON")
        else if (developerOptionsOn) blockers.add("Dev Options ON")
        return if (blockers.isEmpty()) {
            "ALL CLEAR — zero common banking blockers active! (Swipe-close & reopen bank app if cached.)"
        } else {
            "Blockers found: ${blockers.joinToString(" · ")}"
        }
    }
}

/**
 * 4-Check "Why Is My Bank Blocking Me?" Diagnostics Inspector.
 * Checks EVERY real culprit (capture, overlay, ANY enabled Accessibility service, Dev Options/ADB).
 */
object BankDiagnostics {
    fun inspect(context: Context): BankDiagnosticsReport {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val pm = context.packageManager
        val enabledList = try {
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
        } catch (_: Throwable) { emptyList() }

        var lumenOn = false
        val others = mutableListOf<String>()
        for (info in enabledList) {
            val svcPkg = info.resolveInfo?.serviceInfo?.packageName.orEmpty()
            if (svcPkg == context.packageName) {
                lumenOn = true
            } else if (svcPkg.isNotEmpty()) {
                val appLabel = try {
                    info.resolveInfo.loadLabel(pm).toString().ifBlank { svcPkg }
                } catch (_: Throwable) { svcPkg }
                if (appLabel !in others) others.add(appLabel)
            }
        }
        val devOn = try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        } catch (_: Throwable) { false }
        val adbOn = try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        } catch (_: Throwable) { false }

        return BankDiagnosticsReport(
            captureActive = StreamForegroundService.hasWarmProjection(),
            overlayActive = StreamState.state.value.isRingActive,
            lumenA11yOn = lumenOn,
            otherA11yApps = others,
            developerOptionsOn = devOn,
            usbDebuggingOn = adbOn,
            hasWriteSecureSettings = SecureAccessibilityToggle.hasPermission(context)
        )
    }
}
