package com.flowzx.android.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.flowzx.android.FlowzxApp
import com.flowzx.android.MainActivity
import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.i18n.str
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.TrafficStats
import com.flowzx.android.ui.components.formatSpeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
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
    private var running: Plan? = null
    private val canMatchApps = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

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
        startForeground(NOTIFICATION_ID, buildNotification(str(R.string.notif_connecting), ""))
        val previous = startJob
        startJob = scope.launch {
            previous?.cancelAndJoin()
            try {
                Libv2ray.initCoreEnv(filesDir.absolutePath, "")
                repo.awaitLoaded()
                apply(repo, plan(repo))
                coroutineScope {
                    launch { Failover(repo, scope, ::canProbe).run() }
                    watchChanges(repo)
                }
            } catch (e: CancellationException) {
                teardown()
                throw e
            } catch (e: Exception) {
                if (!isActive) return@launch teardown() // 用户已断开，不再报错
                val message = e.message ?: e.javaClass.simpleName
                repo.appendLog("ERROR", str(R.string.connect_failed_reason, message))
                stop(ConnectionState.ERROR, message)
            }
        }
    }

    /** 一次连接的全部参数；[key] 相同说明对运行中的连接没有影响。 */
    private class Plan(
        val config: String,
        val apps: PerAppPlan,
        val settings: AppSettings,
        val label: String,
        val warnings: List<String>
    ) {
        val key = listOf(config, apps.allowed, apps.disallowed, settings.mtu, settings.ipv6Enabled)
    }

    /** 只计算、不改动现有连接。没有可用节点时抛异常，不允许以直连方式“连上”。 */
    private fun plan(repo: FlowzxRepository): Plan {
        val settings = repo.settings.value
        val rules = repo.rules.value
        val direct = settings.proxyMode == ProxyMode.DIRECT
        val node = repo.servers.value.find { it.id == repo.selectedServerId.value }
        val warnings = ArrayList<String>()
        for ((dns, viaProxy) in listOf(settings.remoteDns to true, settings.directDns to false)) {
            DnsAddress.error(dns, viaProxy)?.let { warnings += str(R.string.dns_fallback, dns, it) }
        }
        if (node != null && !direct && OutboundBuilder.ignoresInsecure(node)) {
            warnings += str(R.string.insecure_ignored, node.name)
        }
        val config = XrayConfigBuilder.build(
            node, settings, rules, repo.servers.value, GeoAssets.prepare(this),
            uidOf = if (canMatchApps) ::uidOf else null,
            warn = { warnings += it }
        )
        val apps = PerAppPlan.of(settings, rules, packageName) { uidOf(it) != null }
        return Plan(config, apps, settings, if (direct) str(R.string.direct) else node?.name ?: str(R.string.not_selected), warnings)
    }

    private suspend fun apply(repo: FlowzxRepository, plan: Plan) {
        plan.warnings.forEach { repo.appendLog("WARN", it) }
        val settings = plan.settings
        // 先停内核、保留旧 TUN：新 TUN 建立前流量停在旧网卡里，不会漏成直连
        stopCore()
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
        plan.apps.allowed.forEach { builder.addAllowedApplication(it) }
        plan.apps.disallowed.forEach { builder.addDisallowedApplication(it) }

        val pfd = builder.establish() ?: error(str(R.string.vpn_refused))
        runCatching { tunInterface?.close() }
        tunInterface = pfd
        repo.appendLog("INFO", "Starting ${Libv2ray.checkVersionX()} (node=${plan.label}, mode=${settings.proxyMode.label})")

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
        controller.startLoop(plan.config, pfd.fd)
        currentCoroutineContext().ensureActive()

        running = plan
        repo.setActiveNodeName(plan.label)
        repo.setConnectionState(ConnectionState.CONNECTED)
        updateNotification(str(R.string.notif_connected), plan.label)
        repo.appendLog("INFO", "Connected! MTU=${settings.mtu}, DNS=${settings.remoteDns}")
        startStatsPolling(controller, repo, plan.label)
    }

    /** 连接期间节点、模式、规则或设置变化时自动应用；新配置不可用则保留现有连接并说明原因。 */
    private suspend fun watchChanges(repo: FlowzxRepository) {
        combine(repo.servers, repo.selectedServerId, repo.rules, repo.settings) { _, _, _, _ -> }
            .conflate()
            .collect {
                delay(600) // 合并连续修改
                val next = try {
                    plan(repo)
                } catch (e: Exception) {
                    if (repo.connectionError.value != e.message) {
                        repo.appendLog("WARN", str(R.string.settings_not_applied, e.message))
                        repo.setConnectionState(ConnectionState.CONNECTED, e.message)
                    }
                    return@collect
                }
                if (next.key == running?.key) {
                    if (repo.connectionError.value != null) repo.setConnectionState(ConnectionState.CONNECTED)
                    return@collect
                }
                currentCoroutineContext().ensureActive() // 计算期间用户可能已断开
                repo.appendLog("INFO", str(R.string.switching_to, next.label))
                repo.setConnectionState(ConnectionState.CONNECTING)
                updateNotification(str(R.string.notif_switching), next.label)
                apply(repo, next)
            }
    }

    /** 本应用不进 VPN，activeNetwork 就是底层的真实网络。 */
    private fun canProbe(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive &&
            getSystemService(ConnectivityManager::class.java).activeNetwork != null

    private fun uidOf(pkg: String): Int? = runCatching { packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()

    private fun startStatsPolling(
        controller: CoreController,
        repo: FlowzxRepository,
        label: String
    ) {
        statsJob?.cancel()
        // 切换节点时沿用本次连接的累计流量与时长
        val before = repo.traffic.value
        val connectedAt = before.connectedSinceMs.takeIf { it > 0 } ?: System.currentTimeMillis()
        statsJob = scope.launch {
            val power = getSystemService(PowerManager::class.java)
            var totalUp = before.totalUpBytes
            var totalDown = before.totalDownBytes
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
                        connectedSinceMs = connectedAt,
                        downHistory = downHist.toList(),
                        upHistory = upHist.toList()
                    )
                )
                // 熄屏时不刷新通知，省电
                if (power.isInteractive) {
                    updateNotification(str(R.string.notif_connected), "$label\n↓ ${formatSpeed(downDelta)}  ↑ ${formatSpeed(upDelta)}")
                }
            }
        }
    }

    private fun stop(state: ConnectionState, error: String? = null) {
        startJob?.cancel()
        teardown()
        val repo = (application as FlowzxApp).repository
        repo.setConnectionState(state, error)
        repo.setActiveNodeName(null)
        repo.updateTraffic(TrafficStats())
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Synchronized
    private fun stopCore() {
        statsJob?.cancel()
        statsJob = null
        coreController?.let { ctrl -> runCatching { if (ctrl.isRunning) ctrl.stopLoop() } }
        coreController = null
    }

    @Synchronized
    private fun teardown() {
        stopCore()
        running = null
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
        repo.setActiveNodeName(null)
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

    private fun updateNotification(title: String, text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(title, text))
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FlowzxVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text.replace('\n', ' '))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0, str(R.string.disconnect), stopIntent)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSmallIcon(R.drawable.ic_flowzx_tile)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }
}
