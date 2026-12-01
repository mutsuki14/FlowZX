package com.flowzx.android.vpn

import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.flowzx.android.FlowzxApp
import com.flowzx.android.model.ConnectionState

class FlowzxTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val repo = (application as FlowzxApp).repository
        val isConnected = repo.connectionState.value == ConnectionState.CONNECTED
        if (isConnected) {
            startService(Intent(this, FlowzxVpnService::class.java).apply {
                action = FlowzxVpnService.ACTION_STOP
            })
        } else {
            val prepare = VpnService.prepare(this)
            if (prepare == null) {
                startForegroundService(Intent(this, FlowzxVpnService::class.java).apply {
                    action = FlowzxVpnService.ACTION_START
                })
            }
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val repo = (application as FlowzxApp).repository
        val connected = repo.connectionState.value == ConnectionState.CONNECTED
        tile.state = if (connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "FlowZX"
        tile.updateTile()
    }
}
