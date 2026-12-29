package com.lumendesk.stream.privacy

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.service.StreamForegroundService

/**
 * 1-tap Quick Settings Tile ("Bank Safe"):
 * - When Accessibility or Screen Capture is ON -> triggers Full Zero-Trace Bank Shutdown!
 * - When OFF -> auto-restores via WRITE_SECURE_SETTINGS (if granted) or opens Accessibility Settings in 1 tap.
 */
class BankSafeTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val active = LumenAccessibilityService.isConnected() || StreamForegroundService.hasWarmProjection()
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (active) "Bank Safe" else "Resume A11y"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val active = LumenAccessibilityService.isConnected() || StreamForegroundService.hasWarmProjection()
        if (active) {
            BankSafeManager.triggerZeroTraceShutdown(this)
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                label = "Resume A11y"
                updateTile()
            }
        } else if (!SecureAccessibilityToggle.enableOwnService(this)) {
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(i) } catch (_: Throwable) {}
        } else {
            qsTile?.apply {
                state = Tile.STATE_ACTIVE
                label = "Bank Safe"
                updateTile()
            }
        }
    }
}
