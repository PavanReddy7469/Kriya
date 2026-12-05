package com.pavan.kriya.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.pavan.kriya.safety.KriyaAccessibilityState
import com.pavan.kriya.safety.KriyaPauseManager
import com.pavan.kriya.safety.PauseResumeOutcome

/**
 * Quick Settings tile to toggle "Pause Kriya" / "Resume Kriya" for banking/UPI apps.
 */
class KriyaPauseTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val state = KriyaPauseManager.getState(this)
        val outcome = if (state == KriyaAccessibilityState.ACTIVE) {
            KriyaPauseManager.pause(this)
        } else {
            KriyaPauseManager.resume(this)
        }
        val msg = when (outcome) {
            is PauseResumeOutcome.Success -> outcome.message
            is PauseResumeOutcome.NeedsPermission -> outcome.message
        }
        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        refreshTile()
    }

    private fun refreshTile() {
        val state = KriyaPauseManager.getState(this)
        qsTile?.apply {
            this.state = if (state == KriyaAccessibilityState.ACTIVE) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (state == KriyaAccessibilityState.ACTIVE) "Pause Kriya" else "Resume Kriya"
            updateTile()
        }
    }
}
