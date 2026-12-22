package com.flowzx.android.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.flowzx.android.FlowzxApp
import com.flowzx.android.MainActivity
import com.flowzx.android.R
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.TrafficStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File

/**
 * FlowZX Android VpnService backed by real native Xray-core (libv2ray.aar).
 * Establishes the Android TUN interface (disallowing our own package to prevent routing loops)
 * and passes tunFd directly into CoreController.startLoop(configJson, tunFd).
 */
class FlowzxVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.flowzx.android.vpn.START"
        const val ACTION_STOP = "com.flowzx.android.vpn.STOP"
        private const val CHANNEL_ID = "flowzx_vpn_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var coreController: CoreController? = null
    private var statsJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            else -> startTunnel()
        }
        return START_STICKY
    }

    private fun ensureGeoAssets() {
        val dir = filesDir
        for (assetName in listOf("geoip.dat", "geosite.dat")) {
            val outFile = File(dir, assetName)
            if (!outFile.exists() || outFile.length() == 0L) {
                runCatching {
                    assets.open(assetName).use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
    }

    private fun startTunnel() {
        val repo = (application as FlowzxApp).repository
        val selected = repo.servers.value.find { it.id == repo.selectedServerId.value }
        val settings = repo.settings.value
        val rules = repo.rules.value

        repo.setConnectionState(ConnectionState.CONNECTING)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(selected?.name ?: "Direct"))

        scope.launch {
            try {
                ensureGeoAssets()
                Libv2ray.initCoreEnv(filesDir.absolutePath, "")

                val builder = Builder()
                    .setSession("FlowZX")
                    .setMtu(settings.mtu)
                    .addAddress("172.19.0.1", 30)
                    .addRoute("0.0.0.0", 0)
                    // TUN 网段内的虚拟地址，:53 由内核接管。不能用 1.1.1.1 等公共 DNS：
                    // 系统「私人 DNS（自动）」会对其改用 DoT :853，绕过接管
                    .addDnsServer("172.19.0.2")

                if (settings.ipv6Enabled) {
                    builder.addAddress("fdfe:dcba:9876::1", 126)
                    builder.addRoute("::", 0)
                }

                // Critical: exclude our own app so Xray-core's outbound sockets bypass TUN (no routing loop)
                runCatching { builder.addDisallowedApplication(packageName) }

                // Apply enabled Android per-app direct rules (package_name -> direct) at OS VPN level
                for (rule in rules) {
                    if (rule.enabled && rule.type == "package_name" && rule.action == "direct" && rule.value.isNotBlank()) {
                        runCatching { builder.addDisallowedApplication(rule.value.trim()) }
                    }
                }

                tunInterface?.close()
                val pfd = builder.establish()
                if (pfd == null) {
                    repo.setConnectionState(ConnectionState.ERROR)
                    repo.appendLog("ERROR", "Failed to establish Android TUN interface")
                    stopSelf()
                    return@launch
                }
                tunInterface = pfd

                for ((dns, viaProxy) in listOf(settings.remoteDns to true, settings.directDns to false)) {
                    DnsAddress.error(dns, viaProxy)?.let { repo.appendLog("WARN", "DNS $dns 已回退默认：$it") }
                }
                val configJson = XrayConfigBuilder.build(selected, settings, rules, repo.servers.value)
                repo.appendLog(
                    "INFO",
                    "Starting Xray-core ${Libv2ray.checkVersionX()} (node=${selected?.name ?: "Direct"}, mode=${settings.proxyMode.label})"
                )

                val callback = object : CoreCallbackHandler {
                    override fun onEmitStatus(p0: Long, p1: String?): Long {
                        if (!p1.isNullOrBlank()) {
                            repo.appendLog("INFO", "[core] $p1")
                        }
                        return 0L
                    }

                    override fun startup(): Long = 0L
                    override fun shutdown(): Long = 0L
                }

                coreController?.let { runCatching { it.stopLoop() } }
                val controller = Libv2ray.newCoreController(callback)
                coreController = controller
                controller.startLoop(configJson, pfd.fd)

                repo.setConnectionState(ConnectionState.CONNECTED)
                repo.appendLog(
                    "INFO",
                    "Connected! TUN fd=${pfd.fd}, MTU=${settings.mtu}, DNS=${settings.remoteDns}"
                )

                startStatsPolling(controller, repo)
            } catch (e: Exception) {
                repo.setConnectionState(ConnectionState.ERROR)
                repo.appendLog("ERROR", "Core start failed: ${e.message}")
                stopTunnel()
            }
        }
    }

    private fun startStatsPolling(
        controller: CoreController,
        repo: com.flowzx.android.data.FlowzxRepository
    ) {
        statsJob?.cancel()
        val connectedAt = System.currentTimeMillis()
        statsJob = scope.launch {
            var totalUp = 0L
            var totalDown = 0L
            val downHist = ArrayDeque<Long>(32)
            val upHist = ArrayDeque<Long>(32)
            while (isActive && controller.isRunning) {
                delay(1000)
                var upDelta = 0L
                var downDelta = 0L
                val rawStats = runCatching { controller.queryAllOutboundTrafficStats() }.getOrDefault("")
                if (rawStats.isNotBlank()) {
                    for (item in rawStats.split(";")) {
                        val parts = item.split(",")
                        if (parts.size == 3) {
                            val dir = parts[1].lowercase()
                            val value = parts[2].toLongOrNull() ?: 0L
                            if (dir == "uplink") upDelta += value
                            else if (dir == "downlink") downDelta += value
                        }
                    }
                }
                totalUp += upDelta
                totalDown += downDelta
                if (downHist.size >= 30) downHist.removeFirst()
                if (upHist.size >= 30) upHist.removeFirst()
                downHist.addLast(downDelta)
                upHist.addLast(upDelta)
                repo.updateTraffic(
                    TrafficStats(
                        upSpeedBps = upDelta,
                        downSpeedBps = downDelta,
                        totalUpBytes = totalUp,
                        totalDownBytes = totalDown,
                        activeConnections = if (upDelta > 0 || downDelta > 0) 1 else 0,
                        connectedSinceMs = connectedAt,
                        downHistory = downHist.toList(),
                        upHistory = upHist.toList()
                    )
                )
            }
        }
    }

    private fun stopTunnel() {
        val repo = (application as FlowzxApp).repository
        statsJob?.cancel()
        statsJob = null
        coreController?.let { ctrl ->
            runCatching { if (ctrl.isRunning) ctrl.stopLoop() }
        }
        coreController = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        repo.setConnectionState(ConnectionState.DISCONNECTED)
        repo.updateTraffic(TrafficStats())
        repo.appendLog("INFO", "VPN tunnel disconnected")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FlowZX VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(nodeName: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("FlowZX 已连接")
            .setContentText("当前节点：$nodeName")
            .setSmallIcon(R.drawable.ic_flowzx_tile)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }
}
