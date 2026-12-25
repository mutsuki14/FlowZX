package com.flowzx.android.model

import androidx.annotation.StringRes
import com.flowzx.android.R
import com.flowzx.android.i18n.str
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ProxyMode(@StringRes private val labelRes: Int, @StringRes private val descRes: Int) {
    RULE(R.string.mode_rule, R.string.mode_rule_desc),
    GLOBAL(R.string.mode_global, R.string.mode_global_desc),
    DIRECT(R.string.mode_direct, R.string.mode_direct_desc);

    val label: String get() = str(labelRes)
    val desc: String get() = str(descRes)
}

@Serializable
enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

@Serializable
enum class ThemeMode(@StringRes private val labelRes: Int) {
    SYSTEM(R.string.follow_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark),
    AMOLED(R.string.theme_black);

    val label: String get() = str(labelRes)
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
    val include: String = "", // 名称关键词过滤，见 NodeFilter
    val exclude: String = "",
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
enum class RuleType(val key: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
    DOMAIN("domain", R.string.rule_domain, R.string.rule_domain_hint),
    DOMAIN_SUFFIX("domain_suffix", R.string.rule_suffix, R.string.rule_suffix_hint),
    DOMAIN_KEYWORD("domain_keyword", R.string.rule_keyword, R.string.rule_keyword_hint),
    DOMAIN_REGEX("domain_regex", R.string.rule_regex, R.string.rule_regex_hint),
    IP_CIDR("ip_cidr", R.string.rule_ip, R.string.rule_ip_hint),
    GEOSITE("geosite", R.string.rule_geosite, R.string.rule_geosite_hint),
    GEOIP("geoip", R.string.rule_geoip, R.string.rule_geoip_hint),
    PACKAGE_NAME("package_name", R.string.rule_package, R.string.rule_package_hint);

    val label: String get() = str(labelRes)
    val hint: String get() = str(hintRes)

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
enum class PerAppMode(@StringRes private val labelRes: Int) {
    ONLY(R.string.per_app_only),
    BYPASS(R.string.per_app_bypass);

    val label: String get() = str(labelRes)
}

@Serializable
enum class SubProxyPolicy(@StringRes private val labelRes: Int) {
    FOLLOW(R.string.auto),
    PROXY(R.string.via_proxy),
    DIRECT(R.string.direct);

    val label: String get() = str(labelRes)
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
    val autoFailover: Boolean = false, // 当前节点失效时自动换到可用节点
    // Core & Logging
    val logLevel: LogLevel = LogLevel.INFO
)
