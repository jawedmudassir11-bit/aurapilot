package com.lumendesk.stream.driving

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lumendesk.stream.ui.MainActivity
import com.lumendesk.stream.ui.StreamState

/**
 * Zero-background-mic Quick Settings Tile ("LumenDesk Drive").
 * Pull down the shade and tap once to jump straight into Hands-Free Driving Mode
 * with zero 24/7 microphone indicator or idle battery drain!
 */
class DriveQuickTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val driving = StreamState.state.value.drivingMode
        qsTile?.apply {
            state = if (driving) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (driving) "Drive ON" else "Lumen Drive"
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            putExtra(MainActivity.EXTRA_DRIVING_TRIGGER, true)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this, 4210, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                startActivityAndCollapse(intent)
            }
        } catch (_: Throwable) {}
    }
}
