package com.flowzx.android.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.flowzx.android.FlowzxApp
import com.flowzx.android.MainActivity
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
            } else {
                openApp()
            }
        }
        syncTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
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
