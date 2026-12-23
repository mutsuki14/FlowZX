package com.flowzx.android.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ProxyMode(val label: String, val desc: String) {
    RULE("规则模式", "按规则分流，国内直连、海外代理"),
    GLOBAL("全局模式", "全部流量经由当前选中节点"),
    DIRECT("直连模式", "全部流量直连，不经过代理")
}

@Serializable
enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
    AMOLED("纯黑")
}

@Serializable
data class SubscriptionUserInfo(
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L,
    val expire: Long = 0L
)

@Serializable
data class SubscriptionItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val userAgent: String = "",
    val lastUpdated: Long = System.currentTimeMillis(),
    val nodeCount: Int = 0,
    val userInfo: SubscriptionUserInfo? = null
)

@Serializable
data class ServerNode(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: String,
    val address: String,
    val port: Int,
    val subscriptionId: String? = null,
    val network: String = "tcp",
    val security: String = "",
    val pinned: Boolean = false,
    val latencyMs: Int? = null, // null = 未测速，LATENCY_FAILED = 测速失败
    val rawUri: String = "",
    val originName: String = "", // 订阅给出的名称；刷新订阅时用于对应旧节点
    val customName: Boolean = false // 用户重命名过，刷新时保留 name
) {
    companion object {
        const val LATENCY_FAILED = -1
    }
}

@Serializable
enum class RuleType(val key: String, val label: String, val hint: String) {
    DOMAIN("domain", "精确域名", "例如 api.openai.com"),
    DOMAIN_SUFFIX("domain_suffix", "域名后缀", "例如 openai.com"),
    DOMAIN_KEYWORD("domain_keyword", "域名关键词", "例如 google"),
    DOMAIN_REGEX("domain_regex", "域名正则", "例如 ^.*\\.openai\\.com$"),
    IP_CIDR("ip_cidr", "IP / CIDR", "例如 192.168.0.0/16"),
    GEOSITE("geosite", "GeoSite 规则集", "例如 openai / cn / youtube"),
    GEOIP("geoip", "GeoIP 规则集", "例如 cn / private / us"),
    PACKAGE_NAME("package_name", "应用包名", "例如 com.tencent.mm");

    companion object {
        fun fromKey(key: String): RuleType = entries.find { it.key == key } ?: DOMAIN_SUFFIX
    }
}

@Serializable
data class RoutingRule(
    val id: String = UUID.randomUUID().toString(),
    val type: String, // RuleType.key
    val value: String,
    val action: String, // proxy, direct, reject, node
    val targetServerId: String? = null, // used when action == "node"
    val note: String = "",
    val enabled: Boolean = true
)

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val level: String, // INFO, WARN, ERROR
    val message: String
)

/** 操作反馈；[actionLabel] 非空时附带一个按钮（如「撤销」）。 */
class UiNotice(val message: String, val actionLabel: String? = null, val action: () -> Unit = {})

data class TrafficStats(
    val upSpeedBps: Long = 0L,
    val downSpeedBps: Long = 0L,
    val totalUpBytes: Long = 0L,
    val totalDownBytes: Long = 0L,
    val connectedSinceMs: Long = 0L,
    val downHistory: List<Long> = emptyList(),
    val upHistory: List<Long> = emptyList()
)

@Serializable
enum class PerAppMode(val label: String) {
    ONLY("仅选中应用走 VPN"),
    BYPASS("选中应用不走 VPN")
}

@Serializable
enum class SubProxyPolicy(val label: String) {
    FOLLOW("自动"),
    PROXY("经代理"),
    DIRECT("直连")
}

@Serializable
enum class LogLevel(val label: String) {
    DEBUG("debug"),
    INFO("info"),
    WARN("warn"),
    ERROR("error")
}

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val proxyMode: ProxyMode = ProxyMode.RULE,
    // DNS
    val remoteDns: String = "https://1.1.1.1/dns-query",
    val directDns: String = "https://223.5.5.5/dns-query",
    val fakeIpEnabled: Boolean = true,
    val dnsSniffing: Boolean = true,
    // TUN & Network
    val mtu: Int = 9000,
    val mixedPort: Int = 7890,
    val allowLan: Boolean = false,
    val perAppProxyEnabled: Boolean = false,
    val perAppMode: PerAppMode = PerAppMode.ONLY,
    val perAppPackages: Set<String> = emptySet(),
    val autoStartOnBoot: Boolean = false,
    val bypassLan: Boolean = true,
    val ipv6Enabled: Boolean = false,
    // Routing Fallback
    val finalRoute: String = "proxy", // proxy | direct
    // Subscription & SpeedTest
    val subProxyPolicy: SubProxyPolicy = SubProxyPolicy.FOLLOW,
    val defaultUserAgent: String = "FlowZX-Android/4.8.0",
    val speedTestUrl: String = "https://www.gstatic.com/generate_204",
    val autoUpdateHours: Int = 0, // 0 = off, 6, 12, 24
    // Core & Logging
    val logLevel: LogLevel = LogLevel.INFO
)
