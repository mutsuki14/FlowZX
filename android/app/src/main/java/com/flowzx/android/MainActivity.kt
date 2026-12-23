package com.flowzx.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.flowzx.android.data.QrImage
import com.flowzx.android.i18n.I18n
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.ui.FlowzxNavHost
import com.flowzx.android.ui.theme.FlowzxConduitTheme
import com.flowzx.android.vpn.FlowzxVpnService
import kotlinx.coroutines.launch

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
        if (savedInstanceState == null) handleImport(intent)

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
                val rtl = I18n.resources?.configuration?.layoutDirection == View.LAYOUT_DIRECTION_RTL
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    FlowzxNavHost(
                        repository = repository,
                        onToggleVpn = { toggleVpn() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleImport(intent)
    }

    /** 外部应用传来的内容只交给界面预填，必须由用户确认才会导入。 */
    private fun handleImport(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val repository = (application as FlowzxApp).repository
        val image = if (intent.action == Intent.ACTION_SEND) IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) else null
        when {
            intent.action == Intent.ACTION_VIEW -> intent.dataString?.let(repository::requestImport)
            intent.action != Intent.ACTION_SEND -> Unit
            image != null -> lifecycleScope.launch {
                val text = QrImage.decode(this@MainActivity, image)
                if (text != null) repository.requestImport(text) else repository.notify(str(R.string.image_no_qr))
            }
            else -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let(repository::requestImport)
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
