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
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.TrafficStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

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
    private var startJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stop(ConnectionState.DISCONNECTED)
            else -> start()
        }
        return START_STICKY
    }

    private fun start() {
        val repo = (application as FlowzxApp).repository
        repo.setConnectionState(ConnectionState.CONNECTING)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("FlowZX 正在连接", ""))
        val previous = startJob
        startJob = scope.launch {
            previous?.cancelAndJoin()
            try {
                connect(repo)
            } catch (e: CancellationException) {
                teardown()
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                repo.appendLog("ERROR", "连接失败：$message")
                stop(ConnectionState.ERROR, message)
            }
        }
    }

    /** 任何一步失败都抛异常并整体停止，不允许在没有可用节点时以直连方式“连上”。 */
    private suspend fun connect(repo: FlowzxRepository) {
        repo.awaitLoaded()
        val settings = repo.settings.value
        val rules = repo.rules.value
        val node = repo.servers.value.find { it.id == repo.selectedServerId.value }
        val label = if (settings.proxyMode == ProxyMode.DIRECT) "直连" else node?.name ?: "未选择"

        val geo = GeoAssets.prepare(this)
        Libv2ray.initCoreEnv(filesDir.absolutePath, "")

        for ((dns, viaProxy) in listOf(settings.remoteDns to true, settings.directDns to false)) {
            DnsAddress.error(dns, viaProxy)?.let { repo.appendLog("WARN", "DNS $dns 已回退默认：$it") }
        }
        if (node != null && settings.proxyMode != ProxyMode.DIRECT && OutboundBuilder.ignoresInsecure(node)) {
            repo.appendLog("WARN", "内核已不支持跳过证书校验，${node.name} 将按正常证书校验连接")
        }
        val canMatchApps = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val configJson = XrayConfigBuilder.build(
            node, settings, rules, repo.servers.value, geo,
            uidOf = if (canMatchApps) ::uidOf else null,
            warn = { repo.appendLog("WARN", it) }
        )
        val apps = PerAppPlan.of(settings, rules, packageName) { uidOf(it) != null }

        teardown()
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
        // 本应用始终不进 VPN（两种名单都保证），否则内核自身的连接会回环
        apps.allowed.forEach { builder.addAllowedApplication(it) }
        apps.disallowed.forEach { builder.addDisallowedApplication(it) }

        val pfd = builder.establish() ?: error("系统拒绝创建 VPN，请重新授权")
        tunInterface = pfd
        repo.appendLog("INFO", "Starting ${Libv2ray.checkVersionX()} (node=$label, mode=${settings.proxyMode.label})")

        val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
            override fun onEmitStatus(p0: Long, p1: String?): Long {
                if (!p1.isNullOrBlank()) repo.appendLog("INFO", "[core] $p1")
                return 0L
            }

            override fun startup(): Long = 0L
            override fun shutdown(): Long = 0L
        })
        if (canMatchApps) controller.registerProcessFinder(ConnectionOwnerFinder(this))
        coreController = controller
        controller.startLoop(configJson, pfd.fd)
        currentCoroutineContext().ensureActive()

        repo.setConnectionState(ConnectionState.CONNECTED)
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification("FlowZX 已连接", "当前节点：$label"))
        repo.appendLog("INFO", "Connected! MTU=${settings.mtu}, DNS=${settings.remoteDns}")
        startStatsPolling(controller, repo)
    }

    private fun uidOf(pkg: String): Int? = runCatching { packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()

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

    private fun stop(state: ConnectionState, error: String? = null) {
        startJob?.cancel()
        teardown()
        val repo = (application as FlowzxApp).repository
        repo.setConnectionState(state, error)
        repo.updateTraffic(TrafficStats())
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Synchronized
    private fun teardown() {
        statsJob?.cancel()
        statsJob = null
        coreController?.let { ctrl -> runCatching { if (ctrl.isRunning) ctrl.stopLoop() } }
        coreController = null
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    /** 用户在系统设置里断开，或其他 VPN 接管。 */
    override fun onRevoke() = stop(ConnectionState.DISCONNECTED)

    override fun onDestroy() {
        scope.cancel()
        teardown()
        val repo = (application as FlowzxApp).repository
        if (repo.connectionState.value != ConnectionState.ERROR) {
            repo.setConnectionState(ConnectionState.DISCONNECTED)
        }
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

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_flowzx_tile)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }
}
