package com.flowzx.android.vpn

import android.net.Uri
import android.util.Base64
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.RoutingRule
import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URLDecoder

/**
 * Generates a complete, valid Xray-core JSON configuration for libv2ray.CoreController.startLoop(config, tunFd).
 */
object XrayConfigBuilder {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = false }

    fun build(
        node: ServerNode?,
        settings: AppSettings,
        rules: List<RoutingRule>,
        allServers: List<ServerNode> = emptyList()
    ): String {
        val proxyOutbound = node?.let { buildProxyOutbound(it, "proxy") }
        val serverById = allServers.associateBy { it.id }
        val extraOutbounds = mutableListOf<JsonObject>()
        val extraOutboundTags = mutableSetOf<String>()
        if (settings.proxyMode == ProxyMode.RULE) {
            for (rule in rules) {
                if (!rule.enabled || rule.action != "node") continue
                val targetId = rule.targetServerId ?: continue
                val tag = "node-$targetId"
                if (tag in extraOutboundTags) continue
                val targetNode = serverById[targetId] ?: continue
                val ob = buildProxyOutbound(targetNode, tag) ?: continue
                extraOutbounds.add(ob)
                extraOutboundTags.add(tag)
            }
        }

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
            put("dns", buildJsonObject {
                put("servers", buildJsonArray {
                    add(JsonPrimitive(settings.remoteDns.ifBlank { "https://1.1.1.1/dns-query" }))
                    if (settings.directDns.isNotBlank()) {
                        add(buildJsonObject {
                            put("address", settings.directDns)
                            put("domains", buildJsonArray { add(JsonPrimitive("geosite:cn")) })
                        })
                    }
                    add(JsonPrimitive("1.1.1.1"))
                    add(JsonPrimitive("223.5.5.5"))
                })
            })
            put("inbounds", buildJsonArray {
                // TUN inbound (bound to Android VpnService tunFd passed to startLoop)
                add(buildJsonObject {
                    put("tag", "tun-in")
                    put("protocol", "tun")
                    put("settings", buildJsonObject {
                        put("name", "tun0")
                        put("MTU", settings.mtu)
                    })
                    put("sniffing", buildJsonObject {
                        put("enabled", settings.dnsSniffing)
                        put("destOverride", buildJsonArray {
                            add(JsonPrimitive("http"))
                            add(JsonPrimitive("tls"))
                            add(JsonPrimitive("quic"))
                        })
                        put("routeOnly", false)
                    })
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
                    put("sniffing", buildJsonObject {
                        put("enabled", settings.dnsSniffing)
                        put("destOverride", buildJsonArray {
                            add(JsonPrimitive("http"))
                            add(JsonPrimitive("tls"))
                        })
                    })
                })
            })
            put("outbounds", buildJsonArray {
                if (settings.proxyMode == ProxyMode.DIRECT || proxyOutbound == null) {
                    add(buildDirectOutbound("direct"))
                    if (proxyOutbound != null) add(proxyOutbound)
                } else {
                    add(proxyOutbound)
                    for (ob in extraOutbounds) add(ob)
                    add(buildDirectOutbound("direct"))
                }
                add(buildJsonObject {
                    put("tag", "block")
                    put("protocol", "blackhole")
                })
            })
            put("routing", buildRouting(settings, rules, proxyOutbound != null, extraOutboundTags))
        }
        return root.toString()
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
        extraOutboundTags: Set<String>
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
                        if (!rule.enabled) continue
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
                        if (v.isEmpty()) continue
                        when (rule.type) {
                            "domain" -> add(fieldDomainRule("full:$v", outTag))
                            "domain_suffix" -> add(fieldDomainRule("domain:$v", outTag))
                            "domain_keyword" -> add(fieldDomainRule(v, outTag))
                            "domain_regex" -> add(fieldDomainRule("regexp:$v", outTag))
                            "geosite" -> add(fieldDomainRule("geosite:$v", outTag))
                            "ip_cidr" -> add(fieldIpRule(v, outTag))
                            "geoip" -> add(fieldIpRule("geoip:$v", outTag))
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

    private fun buildProxyOutbound(node: ServerNode, tag: String = "proxy"): JsonObject? {
        val raw = node.rawUri.trim()
        return when (node.protocol.lowercase()) {
            "vless" -> buildVlessOutbound(node, raw, tag)
            "vmess" -> buildVmessOutbound(node, raw, tag)
            "trojan" -> buildTrojanOutbound(node, raw, tag)
            "shadowsocks" -> buildShadowsocksOutbound(node, raw, tag)
            else -> null
        }
    }

    private fun buildVlessOutbound(node: ServerNode, raw: String, tag: String): JsonObject {
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val uuid = uri?.userInfo?.substringBefore(":") ?: ""
        val encryption = uri?.getQueryParameter("encryption")?.ifBlank { "none" } ?: "none"
        val flow = uri?.getQueryParameter("flow") ?: ""
        val stream = buildStreamSettings(uri, node.network, node.security, node.address)

        return buildJsonObject {
            put("tag", tag)
            put("protocol", "vless")
            put("settings", buildJsonObject {
                put("vnext", buildJsonArray {
                    add(buildJsonObject {
                        put("address", node.address)
                        put("port", node.port)
                        put("users", buildJsonArray {
                            add(buildJsonObject {
                                put("id", uuid)
                                put("encryption", encryption)
                                if (flow.isNotBlank()) put("flow", flow)
                            })
                        })
                    })
                })
            })
            put("streamSettings", stream)
        }
    }

    private fun buildTrojanOutbound(node: ServerNode, raw: String, tag: String): JsonObject {
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val password = uri?.userInfo?.let { URLDecoder.decode(it, "UTF-8") } ?: ""
        val security = uri?.getQueryParameter("security")?.ifBlank { "tls" } ?: "tls"
        val stream = buildStreamSettings(uri, node.network, security, node.address)

        return buildJsonObject {
            put("tag", tag)
            put("protocol", "trojan")
            put("settings", buildJsonObject {
                put("servers", buildJsonArray {
                    add(buildJsonObject {
                        put("address", node.address)
                        put("port", node.port)
                        put("password", password)
                    })
                })
            })
            put("streamSettings", stream)
        }
    }

    private fun buildVmessOutbound(node: ServerNode, raw: String, tag: String): JsonObject {
        val obj = runCatching {
            val b64 = raw.removePrefix("vmess://").trim()
            val decoded = String(Base64.decode(b64, Base64.DEFAULT))
            json.parseToJsonElement(decoded).jsonObject
        }.getOrNull()

        val uuid = obj?.get("id")?.jsonPrimitive?.content ?: ""
        val scy = obj?.get("scy")?.jsonPrimitive?.content?.ifBlank { "auto" } ?: "auto"
        val net = obj?.get("net")?.jsonPrimitive?.content?.ifBlank { "tcp" } ?: "tcp"
        val tls = obj?.get("tls")?.jsonPrimitive?.content ?: ""
        val sni = obj?.get("sni")?.jsonPrimitive?.content?.ifBlank {
            obj["host"]?.jsonPrimitive?.content ?: node.address
        } ?: node.address
        val host = obj?.get("host")?.jsonPrimitive?.content ?: ""
        val path = obj?.get("path")?.jsonPrimitive?.content ?: "/"

        return buildJsonObject {
            put("tag", tag)
            put("protocol", "vmess")
            put("settings", buildJsonObject {
                put("vnext", buildJsonArray {
                    add(buildJsonObject {
                        put("address", node.address)
                        put("port", node.port)
                        put("users", buildJsonArray {
                            add(buildJsonObject {
                                put("id", uuid)
                                put("security", scy)
                            })
                        })
                    })
                })
            })
            put("streamSettings", buildJsonObject {
                put("network", if (net == "tcp") "raw" else net)
                put("security", if (tls.equals("tls", true)) "tls" else "none")
                if (tls.equals("tls", true)) {
                    put("tlsSettings", buildJsonObject {
                        put("serverName", sni)
                        put("allowInsecure", false)
                    })
                }
                if (net == "ws") {
                    put("wsSettings", buildJsonObject {
                        put("path", path.ifBlank { "/" })
                        if (host.isNotBlank()) {
                            put("headers", buildJsonObject { put("Host", host) })
                        }
                    })
                }
            })
        }
    }

    private fun buildShadowsocksOutbound(node: ServerNode, raw: String, tag: String): JsonObject {
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val userInfo = uri?.userInfo ?: ""
        val decoded = if (userInfo.contains(":")) {
            userInfo
        } else {
            runCatching { String(Base64.decode(userInfo, Base64.URL_SAFE or Base64.NO_PADDING)) }
                .getOrDefault(userInfo)
        }
        val method = decoded.substringBefore(":").ifBlank { "aes-256-gcm" }
        val password = decoded.substringAfter(":", "")

        return buildJsonObject {
            put("tag", tag)
            put("protocol", "shadowsocks")
            put("settings", buildJsonObject {
                put("servers", buildJsonArray {
                    add(buildJsonObject {
                        put("address", node.address)
                        put("port", node.port)
                        put("method", method)
                        put("password", password)
                    })
                })
            })
        }
    }

    private fun buildStreamSettings(
        uri: Uri?,
        defaultNetwork: String,
        defaultSecurity: String,
        fallbackHost: String
    ): JsonObject {
        val net = (uri?.getQueryParameter("type") ?: defaultNetwork).lowercase().ifBlank { "tcp" }
        val sec = (uri?.getQueryParameter("security") ?: defaultSecurity).lowercase().ifBlank { "none" }
        val sni = uri?.getQueryParameter("sni")?.ifBlank { fallbackHost } ?: fallbackHost
        val fp = uri?.getQueryParameter("fp")?.ifBlank { "chrome" } ?: "chrome"
        val host = uri?.getQueryParameter("host") ?: ""
        val path = uri?.getQueryParameter("path") ?: "/"
        val serviceName = uri?.getQueryParameter("serviceName") ?: ""

        return buildJsonObject {
            put("network", if (net == "tcp") "raw" else net)
            put("security", sec)
            when (sec) {
                "tls" -> put("tlsSettings", buildJsonObject {
                    put("serverName", sni)
                    put("fingerprint", fp)
                    put("allowInsecure", uri?.getQueryParameter("allowInsecure") == "1")
                })
                "reality" -> put("realitySettings", buildJsonObject {
                    put("serverName", sni)
                    put("fingerprint", fp)
                    put("publicKey", uri?.getQueryParameter("pbk") ?: "")
                    put("shortId", uri?.getQueryParameter("sid") ?: "")
                    uri?.getQueryParameter("spx")?.takeIf { it.isNotBlank() }?.let { put("spiderX", it) }
                })
            }
            when (net) {
                "ws" -> put("wsSettings", buildJsonObject {
                    put("path", path.ifBlank { "/" })
                    if (host.isNotBlank()) {
                        put("headers", buildJsonObject { put("Host", host) })
                    }
                })
                "grpc" -> put("grpcSettings", buildJsonObject {
                    put("serviceName", serviceName)
                })
                "xhttp", "splithttp" -> put("xhttpSettings", buildJsonObject {
                    put("path", path.ifBlank { "/" })
                    if (host.isNotBlank()) put("host", host)
                })
                "httpupgrade" -> put("httpupgradeSettings", buildJsonObject {
                    put("path", path.ifBlank { "/" })
                    if (host.isNotBlank()) put("host", host)
                })
            }
        }
    }
}
