package com.flowzx.android.data

import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.schema.FailsafeSchema
import java.util.Base64

/** Clash / mihomo 订阅的 `proxies:` → 节点。每个节点都转成标准分享链接，连接时统一从链接生成配置。 */
object ClashParser {
    private val PROBE = Regex("^proxies\\s*:", RegexOption.MULTILINE)

    fun matches(text: String): Boolean = PROBE.containsMatchIn(text)

    fun parse(yaml: String, subscriptionId: String): List<ServerNode> {
        // Failsafe：标量一律保留原文字符串，避免 short-id / 密码被当成数字而改写
        val settings = LoadSettings.builder()
            .setSchema(FailsafeSchema())
            .setAllowDuplicateKeys(true)
            .setMaxAliasesForCollections(5000)
            .setCodePointLimit(16 * 1024 * 1024)
            .build()
        val doc = Load(settings).loadFromString(yaml) as? Map<*, *> ?: return emptyList()
        return (doc["proxies"] as? List<*>).orEmpty().mapNotNull { item ->
            (item as? Map<*, *>)?.let { runCatching { toNode(Opts(it), subscriptionId) }.getOrNull() }
        }
    }

    /** 大小写不敏感取值，并展开 YAML 合并键 `<<`。 */
    private class Opts(raw: Map<*, *>?) {
        private val map: Map<String, Any?> = HashMap<String, Any?>().apply {
            when (val merged = raw?.get("<<")) {
                is Map<*, *> -> merge(merged)
                is List<*> -> merged.asReversed().forEach { (it as? Map<*, *>)?.let { m -> merge(m) } }
            }
            raw?.let { m -> merge(m) }
        }

        private fun MutableMap<String, Any?>.merge(m: Map<*, *>) = m.forEach { (k, v) -> put(k.toString().lowercase(), v) }

        /** 标量原样返回；列表取逗号连接。 */
        fun str(key: String): String = when (val v = map[key]) {
            null -> ""
            is List<*> -> v.joinToString(",")
            is Map<*, *> -> ""
            else -> v.toString().trim()
        }

        fun first(key: String): String = (map[key] as? List<*>)?.firstOrNull()?.toString() ?: str(key)
        fun bool(key: String): Boolean = str(key).equals("true", ignoreCase = true)
        fun sub(key: String): Opts = Opts(map[key] as? Map<*, *>)
    }

    private fun toNode(p: Opts, subscriptionId: String): ServerNode? {
        val server = p.str("server").removeSurrounding("[", "]")
        val port = p.str("port").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val protocol = when (val t = p.str("type").lowercase()) {
            "" -> return null
            "ss" -> "shadowsocks"
            "hy2" -> "hysteria2"
            else -> t
        }
        if (server.isEmpty()) return null
        val name = p.str("name").ifBlank { "$server:$port" }

        val stream = stream(p)
        val security = when {
            stream["pbk"] != null -> "reality"
            protocol == "trojan" || p.bool("tls") -> "tls"
            else -> "none"
        }
        val raw = when (protocol) {
            "vless" -> ShareUri.build(
                "vless", p.str("uuid"), server, port,
                stream + mapOf("security" to security, "flow" to p.str("flow"), "encryption" to p.str("encryption").ifBlank { "none" }),
                name
            )
            "trojan" -> ShareUri.build("trojan", p.str("password"), server, port, stream + ("security" to security), name)
            "shadowsocks" -> ShareUri.build(
                "ss",
                Base64.getUrlEncoder().withoutPadding().encodeToString("${p.str("cipher")}:${p.str("password")}".toByteArray()),
                server, port, mapOf("plugin" to p.str("plugin")), name
            )
            "vmess" -> vmess(p, stream, security, server, port, name)
            "hysteria2" -> ShareUri.build(
                "hysteria2", p.str("password"), server, port,
                mapOf(
                    "sni" to stream["sni"], "insecure" to stream["allowInsecure"], "pinSHA256" to stream["pcs"],
                    "obfs" to p.str("obfs"), "obfs-password" to p.str("obfs-password"),
                    "mport" to p.str("ports"), "hop_interval" to p.str("hop-interval"),
                    "up_mbps" to mbps(p.str("up")), "down_mbps" to mbps(p.str("down"))
                ),
                name
            )
            else -> ShareUri.build(protocol, "", server, port, emptyMap(), name)
        }
        return ServerNode(
            name = name,
            originName = name,
            protocol = protocol,
            address = server,
            port = port,
            subscriptionId = subscriptionId,
            network = stream["type"] ?: "tcp",
            security = if (security == "none") "" else security,
            rawUri = raw
        )
    }

    /** `100`、`100 Mbps`、`1 Gbps` → Mbps；其他单位忽略（按不限速处理）。 */
    private fun mbps(text: String): String? {
        val m = Regex("""^(\d+)\s*(mbps|m|gbps|g)?$""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val n = m.groupValues[1].toLongOrNull() ?: return null
        return (if (m.groupValues[2].startsWith("g", ignoreCase = true)) n * 1000 else n).toString()
    }

    private fun stream(p: Opts): Map<String, String?> {
        val out = HashMap<String, String?>()
        val ws = p.sub("ws-opts")
        val http = p.sub("http-opts")
        val xhttp = p.sub("xhttp-opts")
        when (val net = p.str("network").lowercase().ifBlank { "tcp" }) {
            "ws" -> {
                out["type"] = if (ws.bool("v2ray-http-upgrade")) "httpupgrade" else "ws"
                val path = ws.str("path").ifBlank { "/" }
                val early = ws.str("max-early-data").toIntOrNull() ?: 0
                out["path"] = if (early > 0 && "ed=" !in path) path + (if ('?' in path) "&" else "?") + "ed=$early" else path
                out["host"] = ws.sub("headers").str("host")
            }
            // Clash 的 http = TCP + HTTP 伪装头，不是 HTTP/2 传输
            "http" -> {
                out["type"] = "tcp"
                out["headerType"] = "http"
                out["path"] = http.first("path")
                out["host"] = http.sub("headers").first("host")
            }
            "grpc" -> {
                out["type"] = "grpc"
                out["serviceName"] = p.sub("grpc-opts").str("grpc-service-name")
            }
            "xhttp" -> {
                out["type"] = "xhttp"
                out["path"] = xhttp.str("path")
                out["host"] = xhttp.str("host")
                out["mode"] = xhttp.str("mode")
            }
            else -> out["type"] = net
        }
        out["sni"] = p.str("servername").ifBlank { p.str("sni") }
        out["fp"] = p.str("client-fingerprint")
        out["alpn"] = p.str("alpn")
        out["pcs"] = p.str("fingerprint")
        if (p.bool("skip-cert-verify")) out["allowInsecure"] = "1"
        val reality = p.sub("reality-opts")
        reality.str("public-key").takeIf { it.isNotBlank() }?.let {
            out["pbk"] = it
            out["sid"] = reality.str("short-id")
        }
        return out
    }

    private fun vmess(p: Opts, s: Map<String, String?>, security: String, server: String, port: Int, name: String): String {
        val json = buildJsonObject {
            put("v", "2")
            put("ps", name)
            put("add", server)
            put("port", port.toString())
            put("id", p.str("uuid"))
            put("aid", p.str("alterid").ifBlank { "0" })
            put("scy", p.str("cipher").ifBlank { "auto" })
            put("net", s["type"] ?: "tcp")
            put("type", s["headerType"] ?: "none")
            put("host", s["host"].orEmpty())
            put("path", if (s["type"] == "grpc") s["serviceName"].orEmpty() else s["path"].orEmpty())
            put("tls", if (security == "none") "" else security)
            for (k in listOf("sni", "alpn", "fp", "pbk", "sid", "pcs", "mode", "allowInsecure")) {
                s[k]?.takeIf { it.isNotBlank() }?.let { put(k, it) }
            }
        }
        return "vmess://" + Base64.getEncoder().encodeToString(json.toString().toByteArray())
    }
}
