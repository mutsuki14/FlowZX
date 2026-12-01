package com.flowzx.android.data

import android.net.Uri
import android.util.Base64
import com.flowzx.android.model.PreferredCore
import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLDecoder

object ProtocolParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseSubscriptionPayload(
        rawBody: String,
        subscriptionId: String,
        preferredCore: PreferredCore
    ): List<ServerNode> {
        val trimmed = rawBody.trim()
        val decoded = if (trimmed.contains("://")) {
            trimmed
        } else {
            runCatching {
                String(Base64.decode(trimmed.replace("\n", "").replace("\r", ""), Base64.DEFAULT))
            }.getOrDefault(trimmed)
        }

        val parsed = decoded
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { parseUri(it, subscriptionId) }
            .toList()

        return applyPreferredCore(parsed, preferredCore)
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
