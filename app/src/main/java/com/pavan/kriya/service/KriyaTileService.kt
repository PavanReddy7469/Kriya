package com.pavan.kriya.service

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.pavan.kriya.MainActivity

/**
 * Quick Settings tile ("Kriya") that opens the floating command box.
 */
class KriyaTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (BubbleService.isRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "Kriya"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (Settings.canDrawOverlays(this)) {
            val intent = Intent(this, BubbleService::class.java).apply {
                action = BubbleService.ACTION_OPEN_COMMAND_BOX
            }
            ContextCompat.startForegroundService(this, intent)
        } else {
            val setupIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivityAndCollapse(setupIntent)
        }
    }
}
