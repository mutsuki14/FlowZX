package com.flowzx.android.data

import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object ProtocolParser {
    private val MULTI_PORT = Regex("""^([^/?#]+://[^/?#]+):(\d+(?:[-,]\d+)+)(/[^?#]*)?(?:\?([^#]*))?""")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseSubscriptionPayload(rawBody: String, subscriptionId: String): List<ServerNode> {
        val text = rawBody.trim().removePrefix("\uFEFF")
        if (ClashParser.matches(text)) return ClashParser.parse(text, subscriptionId)
        val decoded = if ("://" in text) text else ShareUri.base64(text)?.let { String(it) } ?: text
        return parseBatchUris(decoded, subscriptionId)
    }

    fun parseBatchUris(text: String, subscriptionId: String? = null): List<ServerNode> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { parseUri(it, subscriptionId) }
            .toList()

    fun parseUri(raw: String, subscriptionId: String? = null): ServerNode? =
        when (raw.substringBefore("://", "").lowercase()) {
            "vless" -> standard(raw, "vless", 443, subscriptionId)
            "trojan" -> standard(raw, "trojan", 443, subscriptionId)
            "hysteria2", "hy2" -> standard(expandHy2Ports(raw), "hysteria2", 443, subscriptionId)
            "tuic" -> standard(raw, "tuic", 443, subscriptionId)
            "ss" -> standard(expandLegacySs(raw), "shadowsocks", 8388, subscriptionId)
            "vmess" -> vmess(raw, subscriptionId)
            else -> null
        }

    private fun standard(raw: String, protocol: String, defaultPort: Int, subscriptionId: String?): ServerNode? {
        val uri = ShareUri.parse(raw) ?: return null
        val port = uri.port ?: defaultPort
        val name = uri.name.ifBlank { "${uri.host}:$port" }
        return ServerNode(
            name = name,
            originName = name,
            protocol = protocol,
            address = uri.host,
            port = port,
            subscriptionId = subscriptionId,
            network = uri["type"].ifBlank { "tcp" },
            security = uri["security"],
            rawUri = raw
        )
    }

    /** 官方多端口写法 `host:443,20000-30000` → `host:443?mport=443,20000-30000`。 */
    private fun expandHy2Ports(raw: String): String = MULTI_PORT.replace(raw.trim()) { m ->
        val (head, ports, path, query) = m.destructured
        val first = ports.takeWhile { it.isDigit() }
        "$head:$first$path?mport=$ports" + (if (query.isEmpty()) "" else "&$query")
    }

    /** 旧式 `ss://BASE64(method:password@host:port)#name` → SIP002。 */
    private fun expandLegacySs(raw: String): String {
        val body = raw.substringAfter("://")
        val main = body.substringBefore('#')
        if ('@' in main) return raw
        val plain = ShareUri.base64(ShareUri.decode(main.substringBefore('?')))?.let { String(it) } ?: return raw
        if ('@' !in plain) return raw
        return "ss://${ShareUri.encode(plain.substringBeforeLast('@'))}@${plain.substringAfterLast('@')}" +
            (if ('#' in body) "#" + body.substringAfter('#') else "")
    }

    fun vmessJson(raw: String): JsonObject? = runCatching {
        json.parseToJsonElement(String(ShareUri.base64(raw.substringAfter("://"))!!)) as? JsonObject
    }.getOrNull()

    fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun vmess(raw: String, subscriptionId: String?): ServerNode? {
        val obj = vmessJson(raw) ?: return null
        val host = obj.text("add").removeSurrounding("[", "]").ifBlank { return null }
        val port = obj.text("port").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val name = obj.text("ps").ifBlank { "$host:$port" }
        return ServerNode(
            name = name,
            originName = name,
            protocol = "vmess",
            address = host,
            port = port,
            subscriptionId = subscriptionId,
            network = obj.text("net").ifBlank { "tcp" },
            security = obj.text("tls"),
            rawUri = raw
        )
    }
}
