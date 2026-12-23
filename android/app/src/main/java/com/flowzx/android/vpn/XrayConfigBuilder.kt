package com.flowzx.android.vpn

import com.flowzx.android.R
import com.flowzx.android.i18n.str
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.RoutingRule
import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Generates a complete, valid Xray-core JSON configuration for libv2ray.CoreController.startLoop(config, tunFd).
 */
object XrayConfigBuilder {
    private const val DNS_REMOTE_TAG = "dns-remote"
    private const val DNS_DIRECT_TAG = "dns-direct"
    /**
     * @param geo 可用的规则集名称；null = 不校验
     * @param uidOf 包名 → UID；null = 系统不支持按应用匹配（Android 10 以下）
     * @throws UnsupportedNodeException 需要代理但没有可用节点。绝不能退化成直连，否则会暴露真实 IP。
     */
    fun build(
        node: ServerNode?,
        settings: AppSettings,
        rules: List<RoutingRule>,
        allServers: List<ServerNode> = emptyList(),
        geo: GeoCodes? = null,
        uidOf: ((String) -> Int?)? = null,
        warn: (String) -> Unit = {}
    ): String {
        val proxyOutbound = if (settings.proxyMode == ProxyMode.DIRECT) null
        else OutboundBuilder.build(node ?: throw UnsupportedNodeException(str(R.string.err_no_node)), "proxy")

        val serverById = allServers.associateBy { it.id }
        val extraOutbounds = LinkedHashMap<String, JsonObject>()
        val activeRules = if (settings.proxyMode != ProxyMode.RULE) emptyList() else rules.filter { rule ->
            // 应用包名的「直连」由系统 VPN 名单处理（PerAppPlan）
            if (!rule.enabled || (rule.type == "package_name" && rule.action == "direct")) return@filter false
            val problem = RuleValidator.error(rule.type, rule.value, geo)
                ?: if (rule.type == "package_name" && uidOf == null) str(R.string.err_android10) else null
            if (problem != null) warn(str(R.string.rule_skipped, rule.value, problem))
            problem == null
        }
        for (rule in activeRules) {
            if (rule.action != "node") continue
            val target = serverById[rule.targetServerId]
            val tag = "node-${rule.targetServerId}"
            if (tag in extraOutbounds) continue
            val problem = if (target == null) str(R.string.node_missing) else OutboundBuilder.problem(target)
            if (problem == null) extraOutbounds[tag] = OutboundBuilder.build(target!!, tag)
            else warn(str(R.string.rule_node_unavailable, rule.value, problem))
        }
        val matchApps = activeRules.any { it.type == "package_name" }
        if (matchApps && settings.fakeIpEnabled) warn(str(R.string.fakeip_disabled))
        val effective = if (matchApps) settings.copy(fakeIpEnabled = false) else settings

        val root = buildJsonObject {
            put("log", buildJsonObject {
                put("loglevel", settings.logLevel.label)
            })
            put("stats", buildJsonObject {})
            put("policy", buildJsonObject {
                put("system", buildJsonObject {
                    put("statsOutboundUplink", true)
                    put("statsOutboundDownlink", true)
                })
            })
            putDns(effective, proxyOutbound != null)
            put("inbounds", buildJsonArray {
                // TUN inbound (bound to Android VpnService tunFd passed to startLoop)
                add(buildJsonObject {
                    put("tag", "tun-in")
                    put("protocol", "tun")
                    put("settings", buildJsonObject {
                        put("name", "tun0")
                        put("MTU", settings.mtu)
                    })
                    put("sniffing", sniffing(effective, matchApps, "http", "tls", "quic"))
                })
                // Local mixed inbound (HTTP + SOCKS5)
                add(buildJsonObject {
                    put("tag", "mixed-in")
                    put("listen", if (settings.allowLan) "0.0.0.0" else "127.0.0.1")
                    put("port", settings.mixedPort)
                    put("protocol", "mixed")
                    put("settings", buildJsonObject {
                        put("udp", true)
                    })
                    put("sniffing", sniffing(effective, matchApps, "http", "tls"))
                })
            })
            put("outbounds", buildJsonArray {
                if (proxyOutbound != null) add(proxyOutbound)
                for (ob in extraOutbounds.values) add(ob)
                add(buildDirectOutbound("direct"))
                add(buildJsonObject {
                    put("tag", "block")
                    put("protocol", "blackhole")
                })
                add(buildJsonObject {
                    put("tag", "dns-out")
                    put("protocol", "dns")
                })
            })
            put("routing", buildRouting(settings, activeRules, proxyOutbound != null, extraOutbounds.keys, uidOf))
        }
        return root.toString()
    }

    private fun JsonObjectBuilder.putDns(settings: AppSettings, hasProxy: Boolean) {
        // 旧版本允许保存内核不支持的地址（如 tls://），此处回退默认，避免静默失效或内核无法启动
        val remote = DnsAddress.parse(settings.remoteDns, viaProxy = true)
            ?: DnsAddress(DnsAddress.DEFAULT_REMOTE)
        val direct = DnsAddress.parse(settings.directDns, viaProxy = false)
            ?: DnsAddress(DnsAddress.DEFAULT_DIRECT)
        val allDirect = !hasProxy || settings.proxyMode == ProxyMode.DIRECT
        val bootstrap = DnsAddress("223.5.5.5", 53)

        put("dns", buildJsonObject {
            put("queryStrategy", if (settings.ipv6Enabled) "UseIP" else "UseIPv4")
            put("servers", buildJsonArray {
                // 直连 DNS 自己的域名必须由引导服务器解析，否则会向自己查询自己
                direct.bootstrapHost?.let { add(dnsServer(bootstrap, DNS_DIRECT_TAG, "full:$it", final = true)) }
                if (settings.fakeIpEnabled) add(JsonPrimitive("fakedns"))
                if (allDirect) {
                    add(dnsServer(direct, DNS_DIRECT_TAG))
                    add(dnsServer(bootstrap, DNS_DIRECT_TAG))
                } else {
                    // 备用服务器也走代理，避免代理域名的查询直连泄漏
                    if (settings.proxyMode == ProxyMode.RULE) add(dnsServer(direct, DNS_DIRECT_TAG, "geosite:cn"))
                    add(dnsServer(remote, DNS_REMOTE_TAG))
                    add(dnsServer(DnsAddress("tcp://1.1.1.1"), DNS_REMOTE_TAG))
                }
            })
        })
        if (settings.fakeIpEnabled) {
            put("fakedns", buildJsonArray {
                add(fakePool("198.18.0.0/15"))
                if (settings.ipv6Enabled) add(fakePool("fc00::/18"))
            })
        }
    }

    /**
     * FakeIP 靠 fakedns 嗅探还原域名，因此即使关闭了域名嗅探也要保留这一项。
     * [keepIp]：按应用匹配要用连接的原始目标 IP 查询归属，嗅探到的域名只能用于路由，不能改写目标。
     */
    private fun sniffing(settings: AppSettings, keepIp: Boolean, vararg protocols: String): JsonObject = buildJsonObject {
        put("enabled", settings.dnsSniffing || settings.fakeIpEnabled)
        put("destOverride", buildJsonArray {
            if (settings.fakeIpEnabled) add(JsonPrimitive("fakedns"))
            if (settings.dnsSniffing) for (p in protocols) add(JsonPrimitive(p))
        })
        put("metadataOnly", !settings.dnsSniffing)
        put("routeOnly", keepIp)
    }

    private fun fakePool(cidr: String): JsonObject = buildJsonObject {
        put("ipPool", cidr)
        put("poolSize", 32768)
    }

    private fun dnsServer(
        dns: DnsAddress,
        tag: String,
        domain: String? = null,
        final: Boolean = false
    ): JsonObject = buildJsonObject {
        put("address", dns.address)
        dns.port?.let { put("port", it) }
        put("tag", tag)
        if (domain != null) {
            put("domains", buildJsonArray { add(JsonPrimitive(domain)) })
            put("skipFallback", true)
        }
        if (final) put("finalQuery", true)
    }

    private fun inboundRule(inboundTag: String, outTag: String): JsonObject = buildJsonObject {
        put("type", "field")
        put("inboundTag", buildJsonArray { add(JsonPrimitive(inboundTag)) })
        put("outboundTag", outTag)
    }

    private fun buildDirectOutbound(tag: String): JsonObject = buildJsonObject {
        put("tag", tag)
        put("protocol", "freedom")
        put("settings", buildJsonObject {
            put("domainStrategy", "UseIPv4")
        })
    }

    private fun buildRouting(
        settings: AppSettings,
        rules: List<RoutingRule>,
        hasProxy: Boolean,
        extraOutboundTags: Set<String>,
        uidOf: ((String) -> Int?)?
    ): JsonObject {
        val defaultTag = when {
            !hasProxy || settings.proxyMode == ProxyMode.DIRECT -> "direct"
            settings.proxyMode == ProxyMode.GLOBAL -> "proxy"
            settings.finalRoute == "direct" -> "direct"
            else -> "proxy"
        }

        return buildJsonObject {
            put("domainStrategy", "IPIfNonMatch")
            put("rules", buildJsonArray {
                // 应用发出的 DNS 查询交给内核 DNS 模块，用户设置的服务器与 FakeIP 才会生效
                add(buildJsonObject {
                    put("type", "field")
                    put("inboundTag", buildJsonArray { add(JsonPrimitive("tun-in")) })
                    put("port", "53")
                    put("outboundTag", "dns-out")
                })
                // 内核自身的 DNS 请求按用途固定出口
                add(inboundRule(DNS_DIRECT_TAG, "direct"))
                if (hasProxy) add(inboundRule(DNS_REMOTE_TAG, "proxy"))

                if (settings.proxyMode == ProxyMode.DIRECT) {
                    add(buildJsonObject {
                        put("type", "field")
                        put("port", "0-65535")
                        put("outboundTag", "direct")
                    })
                    return@buildJsonArray
                }

                if (settings.bypassLan) {
                    add(buildJsonObject {
                        put("type", "field")
                        put("ip", buildJsonArray { add(JsonPrimitive("geoip:private")) })
                        put("outboundTag", "direct")
                    })
                }

                if (settings.proxyMode == ProxyMode.RULE) {
                    for (rule in rules) {
                        val outTag = when (rule.action) {
                            "direct" -> "direct"
                            "reject" -> "block"
                            "node" -> {
                                val candidate = rule.targetServerId?.let { "node-$it" }
                                if (candidate != null && candidate in extraOutboundTags) candidate
                                else if (hasProxy) "proxy" else "direct"
                            }
                            else -> if (hasProxy) "proxy" else "direct"
                        }
                        val v = rule.value.trim()
                        when (rule.type) {
                            "domain" -> add(fieldDomainRule("full:$v", outTag))
                            "domain_suffix" -> add(fieldDomainRule("domain:$v", outTag))
                            "domain_keyword" -> add(fieldDomainRule("keyword:$v", outTag))
                            "domain_regex" -> add(fieldDomainRule("regexp:$v", outTag))
                            "geosite" -> add(fieldDomainRule("geosite:$v", outTag))
                            "ip_cidr" -> add(fieldIpRule(v, outTag))
                            "geoip" -> add(fieldIpRule("geoip:$v", outTag))
                            // AAR 的 ProcessFinder 以 UID 字符串作为进程名
                            "package_name" -> uidOf?.invoke(v)?.let { uid ->
                                add(buildJsonObject {
                                    put("type", "field")
                                    put("process", buildJsonArray { add(JsonPrimitive(uid.toString())) })
                                    put("outboundTag", outTag)
                                })
                            }
                        }
                    }
                }

                // Final fallback rule
                add(buildJsonObject {
                    put("type", "field")
                    put("port", "0-65535")
                    put("outboundTag", defaultTag)
                })
            })
        }
    }

    private fun fieldDomainRule(expr: String, outTag: String): JsonObject = buildJsonObject {
        put("type", "field")
        put("domain", buildJsonArray { add(JsonPrimitive(expr)) })
        put("outboundTag", outTag)
    }

    private fun fieldIpRule(expr: String, outTag: String): JsonObject = buildJsonObject {
        put("type", "field")
        put("ip", buildJsonArray { add(JsonPrimitive(expr)) })
        put("outboundTag", outTag)
    }
}
