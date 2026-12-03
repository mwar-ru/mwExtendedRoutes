package ru.mwar.extendedroutes.service

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ru.mwar.extendedroutes.MainActivity
import ru.mwar.extendedroutes.data.CoreState

class MwTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        syncTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val running = CoreState.state.value.running

        if (!running && VpnService.prepare(this) != null) {
            // Если разрешение VpnService ещё не выдано — открываем MainActivity для мгновенного запроса и запуска
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_AUTO_START_VPN, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    2001,
                    launchIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
            return
        }

        val intent = Intent(this, MwVpnService::class.java).apply {
            action = if (running) MwVpnService.ACTION_STOP else MwVpnService.ACTION_START
        }
        if (running) {
            syncTileState(active = false, subtitleText = "Остановка...")
            startService(intent)
        } else {
            syncTileState(active = true, subtitleText = "Запуск...")
            startForegroundService(intent)
        }
    }

    private fun syncTileState(
        active: Boolean = CoreState.state.value.running,
        subtitleText: String? = null
    ) {
        val tile = qsTile ?: return
        tile.label = "mwExtendedRoutes"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitleText ?: if (active) "Активен" else "Выкл"
        }
        tile.updateTile()
    }
}
