package com.flowzx.android

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.ui.FlowzxNavHost
import com.flowzx.android.ui.theme.FlowzxConduitTheme
import com.flowzx.android.vpn.FlowzxVpnService

class MainActivity : ComponentActivity() {

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                startVpnService()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as FlowzxApp).repository

        setContent {
            val settings by repository.settings.collectAsState()
            val amoled = settings.themeMode == ThemeMode.AMOLED
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK, ThemeMode.AMOLED -> true
                ThemeMode.LIGHT -> false
            }
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            FlowzxConduitTheme(darkTheme = darkTheme, amoled = amoled) {
                FlowzxNavHost(
                    repository = repository,
                    onToggleVpn = { toggleVpn() }
                )
            }
        }
    }

    private fun toggleVpn() {
        val repository = (application as FlowzxApp).repository
        if (repository.connectionState.value == ConnectionState.CONNECTED ||
            repository.connectionState.value == ConnectionState.CONNECTING
        ) {
            startService(Intent(this, FlowzxVpnService::class.java).apply {
                action = FlowzxVpnService.ACTION_STOP
            })
        } else {
            val prepareIntent = VpnService.prepare(this)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                startVpnService()
            }
        }
    }

    private fun startVpnService() {
        startForegroundService(Intent(this, FlowzxVpnService::class.java).apply {
            action = FlowzxVpnService.ACTION_START
        })
    }
}
