package com.flowzx.android.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.flowzx.android.FlowzxApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Starts FlowzxVpnService automatically after device boot when enabled in Settings.
 */
class FlowzxBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (context.applicationContext as FlowzxApp).repository
                val settings = repo.loadSettingsBlocking()
                if (settings.autoStartOnBoot && VpnService.prepare(context) == null) {
                    repo.appendLog("INFO", "Boot completed: auto-starting FlowZX VPN")
                    runCatching {
                        context.startForegroundService(
                            Intent(context, FlowzxVpnService::class.java).apply {
                                this.action = FlowzxVpnService.ACTION_START
                            }
                        )
                    }.onFailure { err ->
                        repo.appendLog("WARN", "Boot auto-start blocked by OS: ${err.message}")
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
