package ru.mwar.extendedroutes.service

import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ru.mwar.extendedroutes.data.CoreState

class MwTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val running = CoreState.state.value.running
        if (!running && VpnService.prepare(this) != null) {
            return
        }
        val intent = Intent(this, MwVpnService::class.java).apply {
            action = if (running) MwVpnService.ACTION_STOP else MwVpnService.ACTION_START
        }
        if (running) {
            startService(intent)
        } else {
            startForegroundService(intent)
        }
        syncTileState(!running)
    }

    private fun syncTileState(active: Boolean = CoreState.state.value.running) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
