package com.flowzx.android.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.flowzx.android.FlowzxApp
import com.flowzx.android.MainActivity
import com.flowzx.android.R
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class FlowzxTileService : TileService() {

    private val repo get() = (application as FlowzxApp).repository
    private var scope: CoroutineScope? = null

    /** 面板展开期间持续跟随连接状态，而不是只在展开瞬间读一次。 */
    override fun onStartListening() {
        super.onStartListening()
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { s ->
            s.launch {
                combine(repo.connectionState, repo.activeNodeName, repo.selectedServerId, repo.servers) { state, active, id, servers ->
                    state to (active ?: servers.find { it.id == id }?.name)
                }.collect { (state, node) -> syncTile(state, node) }
            }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val state = repo.connectionState.value
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING) {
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

    private fun syncTile(state: ConnectionState, node: String?) {
        val tile = qsTile ?: return
        tile.state = when (state) {
            ConnectionState.CONNECTED, ConnectionState.CONNECTING -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "FlowZX"
        val subtitle = when (state) {
            ConnectionState.CONNECTED -> node ?: str(R.string.connected)
            ConnectionState.CONNECTING -> str(R.string.connecting)
            ConnectionState.ERROR -> str(R.string.connect_failed)
            ConnectionState.DISCONNECTED -> node ?: str(R.string.disconnected)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = subtitle
        tile.contentDescription = "FlowZX $subtitle"
        tile.updateTile()
    }
}
