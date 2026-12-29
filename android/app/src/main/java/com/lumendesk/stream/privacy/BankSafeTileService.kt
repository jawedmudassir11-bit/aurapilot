package com.lumendesk.stream.privacy

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lumendesk.stream.accessibility.LumenAccessibilityService

/**
 * 1-tap Quick Settings Tile ("Lumen Bank"):
 * - When Accessibility is ON -> instantly turns it OFF via disableSelf() so UPI/banking apps open cleanly!
 * - When Accessibility is OFF -> opens Accessibility Settings so you can re-enable it in 1 tap after banking.
 */
class BankSafeTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val a11yOn = LumenAccessibilityService.isConnected()
        qsTile?.apply {
            state = if (a11yOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (a11yOn) "Pause A11y" else "Bank Safe"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (LumenAccessibilityService.isConnected()) {
            LumenAccessibilityService.disableForBanking(this)
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                label = "Bank Safe"
                updateTile()
            }
        } else {
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(i) } catch (_: Throwable) {}
        }
    }
}
