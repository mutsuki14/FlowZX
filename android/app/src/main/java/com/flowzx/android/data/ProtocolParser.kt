package com.flowzx.android.data

import android.net.Uri
import android.util.Base64
import com.flowzx.android.model.PreferredCore
import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLDecoder
import java.net.URLEncoder

object ProtocolParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseSubscriptionPayload(
        rawBody: String,
        subscriptionId: String,
        preferredCore: PreferredCore
    ): List<ServerNode> {
        val trimmed = rawBody.trim()
        val parsed = if (trimmed.contains("proxies:") && !trimmed.startsWith("vmess://")) {
            parseClashYaml(trimmed, subscriptionId)
        } else {
            val decoded = if (trimmed.contains("://")) {
                trimmed
            } else {
                runCatching {
                    String(Base64.decode(trimmed.replace("\n", "").replace("\r", ""), Base64.DEFAULT))
                }.getOrDefault(trimmed)
            }
            parseBatchUris(decoded, subscriptionId)
        }
        return applyPreferredCore(parsed, preferredCore)
    }

    fun parseBatchUris(text: String, subscriptionId: String? = null): List<ServerNode> {
        return text
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { parseUri(it, subscriptionId) }
            .toList()
    }

    fun applyPreferredCore(
        nodes: List<ServerNode>,
        preferredCore: PreferredCore
    ): List<ServerNode> {
        if (preferredCore != PreferredCore.XRAY) return nodes
        return nodes.map { node ->
            if (node.canUseXrayCore()) node.copy(useXrayCore = true) else node
        }
    }

    /**
     * Lightweight Clash YAML `proxies:` block parser (handles standard list items and inline `{...}` maps).
     */
    private fun parseClashYaml(yaml: String, subscriptionId: String): List<ServerNode> {
        val result = mutableListOf<ServerNode>()
        val lines = yaml.lines()
        var inProxies = false
        var current = mutableMapOf<String, String>()

        fun flushCurrent() {
            if (current.isEmpty()) return
            val type = (current["type"] ?: "").lowercase()
            val name = current["name"]?.trim('"', '\'') ?: ""
            val server = current["server"]?.trim('"', '\'') ?: ""
            val port = current["port"]?.toIntOrNull() ?: 443
            if (server.isNotBlank() && type.isNotBlank()) {
                val protocol = when (type) {
                    "ss" -> "shadowsocks"
                    "hy2" -> "hysteria2"
                    else -> type
                }
                val network = (current["network"] ?: "tcp").lowercase()
                val tls = current["tls"]?.equals("true", true) == true
                val sni = current["servername"] ?: current["sni"] ?: server
                val uuid = current["uuid"] ?: ""
                val password = current["password"] ?: ""
                val cipher = current["cipher"] ?: "aes-256-gcm"
                val rawUri = when (protocol) {
                    "vless" -> "vless://$uuid@$server:$port?type=$network&security=${if (tls) "tls" else "none"}&sni=$sni#${URLEncoder.encode(name.ifBlank { server }, "UTF-8")}"
                    "trojan" -> "trojan://${URLEncoder.encode(password, "UTF-8")}@$server:$port?type=$network&security=tls&sni=$sni#${URLEncoder.encode(name.ifBlank { server }, "UTF-8")}"
                    "shadowsocks" -> {
                        val b64 = Base64.encodeToString("$cipher:$password".toByteArray(), Base64.NO_WRAP)
                        "ss://$b64@$server:$port#${URLEncoder.encode(name.ifBlank { server }, "UTF-8")}"
                    }
                    else -> "$protocol://$server:$port#${URLEncoder.encode(name.ifBlank { server }, "UTF-8")}"
                }
                result.add(
                    ServerNode(
                        name = name.ifBlank { "$server:$port" },
                        protocol = protocol,
                        address = server,
                        port = port,
                        subscriptionId = subscriptionId,
                        network = network,
                        security = if (tls) "tls" else "",
                        rawUri = rawUri
                    )
                )
            }
            current = mutableMapOf()
        }

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            if (!rawLine.startsWith(" ") && !rawLine.startsWith("\t") && !rawLine.startsWith("-")) {
                if (trimmed.startsWith("proxies:")) {
                    inProxies = true
                    continue
                } else if (inProxies) {
                    flushCurrent()
                    break
                }
            }
            if (!inProxies) continue

            if (trimmed.startsWith("- {") && trimmed.endsWith("}")) {
                flushCurrent()
                val inner = trimmed.removePrefix("- {").removeSuffix("}")
                inner.split(",").forEach { pair ->
                    val idx = pair.indexOf(':')
                    if (idx > 0) {
                        val k = pair.substring(0, idx).trim().lowercase()
                        val v = pair.substring(idx + 1).trim().trim('"', '\'')
                        current[k] = v
                    }
                }
                flushCurrent()
            } else if (trimmed.startsWith("- ")) {
                flushCurrent()
                val kv = trimmed.removePrefix("- ").trim()
                val idx = kv.indexOf(':')
                if (idx > 0) {
                    current[kv.substring(0, idx).trim().lowercase()] =
                        kv.substring(idx + 1).trim().trim('"', '\'')
                }
            } else {
                val idx = trimmed.indexOf(':')
                if (idx > 0) {
                    val k = trimmed.substring(0, idx).trim().lowercase()
                    val v = trimmed.substring(idx + 1).trim().trim('"', '\'')
                    if (v.isNotEmpty()) current[k] = v
                }
            }
        }
        flushCurrent()
        return result
    }

    fun parseUri(uriStr: String, subscriptionId: String? = null): ServerNode? {
        val lower = uriStr.lowercase()
        return when {
            lower.startsWith("vless://") -> parseStandardUri(uriStr, "vless", subscriptionId)
            lower.startsWith("trojan://") -> parseStandardUri(uriStr, "trojan", subscriptionId)
            lower.startsWith("hysteria2://") || lower.startsWith("hy2://") ->
                parseStandardUri(uriStr, "hysteria2", subscriptionId)
            lower.startsWith("tuic://") -> parseStandardUri(uriStr, "tuic", subscriptionId)
            lower.startsWith("ss://") -> parseShadowsocks(uriStr, subscriptionId)
            lower.startsWith("vmess://") -> parseVmess(uriStr, subscriptionId)
            else -> null
        }
    }

    private fun parseStandardUri(
        uriStr: String,
        protocol: String,
        subscriptionId: String?
    ): ServerNode? {
        return runCatching {
            val uri = Uri.parse(uriStr)
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else 443
            val name = uri.fragment?.let { URLDecoder.decode(it, "UTF-8") }
                ?.takeIf { it.isNotBlank() } ?: "$host:$port"
            val network = uri.getQueryParameter("type") ?: "tcp"
            val security = uri.getQueryParameter("security") ?: ""
            ServerNode(
                name = name,
                protocol = protocol,
                address = host,
                port = port,
                subscriptionId = subscriptionId,
                network = network,
                security = security,
                rawUri = uriStr
            )
        }.getOrNull()
    }

    private fun parseShadowsocks(uriStr: String, subscriptionId: String?): ServerNode? {
        return runCatching {
            val uri = Uri.parse(uriStr)
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else 8388
            val name = uri.fragment?.let { URLDecoder.decode(it, "UTF-8") }
                ?.takeIf { it.isNotBlank() } ?: "$host:$port"
            ServerNode(
                name = name,
                protocol = "shadowsocks",
                address = host,
                port = port,
                subscriptionId = subscriptionId,
                network = "tcp",
                rawUri = uriStr
            )
        }.getOrNull()
    }

    private fun parseVmess(uriStr: String, subscriptionId: String?): ServerNode? {
        return runCatching {
            val b64 = uriStr.removePrefix("vmess://").trim()
            val decoded = String(Base64.decode(b64, Base64.DEFAULT))
            val obj = json.parseToJsonElement(decoded).jsonObject
            val host = obj["add"]?.jsonPrimitive?.content ?: return null
            val port = obj["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: 443
            val name = obj["ps"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "$host:$port"
            val network = obj["net"]?.jsonPrimitive?.content ?: "tcp"
            val tls = obj["tls"]?.jsonPrimitive?.content ?: ""
            ServerNode(
                name = name,
                protocol = "vmess",
                address = host,
                port = port,
                subscriptionId = subscriptionId,
                network = network,
                security = tls,
                rawUri = uriStr
            )
        }.getOrNull()
    }
}
