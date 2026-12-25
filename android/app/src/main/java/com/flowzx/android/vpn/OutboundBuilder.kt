package com.flowzx.android.vpn

import com.flowzx.android.R
import com.flowzx.android.data.ProtocolParser
import com.flowzx.android.data.ProtocolParser.text
import com.flowzx.android.data.ShareUri
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 节点无法由内置 Xray 运行；message 直接展示给用户。 */
class UnsupportedNodeException(message: String) : Exception(message)

/**
 * 节点 → Xray outbound。内核只要有一个 outbound 非法就整体拒绝启动，所以内核会拒绝的参数都在这里提前拦下。
 */
object OutboundBuilder {
    private val UUID_RE = Regex("[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}")
    private val FLOWS = setOf("", "xtls-rprx-vision", "xtls-rprx-vision-udp443")
    private val FINGERPRINTS = setOf(
        "chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized", "randomizednoalpn"
    )
    private val PRIVATE_SUFFIXES = listOf(
        ".lan", ".localdomain", ".example", ".invalid", ".localhost", ".test", ".local", ".home.arpa", ".internal"
    )
    private val SS_METHODS = setOf(
        "aes-128-gcm", "aead_aes_128_gcm", "aes-256-gcm", "aead_aes_256_gcm",
        "chacha20-poly1305", "aead_chacha20_poly1305", "chacha20-ietf-poly1305",
        "xchacha20-poly1305", "aead_xchacha20_poly1305", "xchacha20-ietf-poly1305"
    )
    private val SS2022_KEY_BYTES = mapOf(
        "2022-blake3-aes-128-gcm" to 16, "2022-blake3-aes-256-gcm" to 32, "2022-blake3-chacha20-poly1305" to 32
    )

    private fun fail(message: String): Nothing = throw UnsupportedNodeException(message)

    /** 不支持的原因；可用返回 null。 */
    fun problem(node: ServerNode): String? = try {
        build(node, "test")
        null
    } catch (e: UnsupportedNodeException) {
        e.message
    }

    /** 节点要求跳过证书校验，而内核已移除该功能，只能按正常校验连接。 */
    fun ignoresInsecure(node: ServerNode): Boolean {
        val v = if (node.protocol.lowercase() == "vmess") ProtocolParser.vmessJson(node.rawUri)?.text("allowInsecure")
        else ShareUri.parse(node.rawUri)?.let { it["allowInsecure"].ifBlank { it["insecure"] } }
        if (v != "1" && !v.equals("true", ignoreCase = true)) return false
        // 带证书指纹时按指纹校验，不需要跳过
        return node.protocol.lowercase() == "vmess" || ShareUri.parse(node.rawUri)?.let { pin(it["pcs"].ifBlank { it["pinSHA256"] }) } == null
    }

    private fun pin(raw: String): String? =
        raw.replace(":", "").takeIf { p -> p.isNotEmpty() && p.split(',').all { it.trim().matches(Regex("[0-9a-fA-F]{64}")) } }

    fun build(node: ServerNode, tag: String): JsonObject {
        val protocol = node.protocol.lowercase()
        if (protocol !in setOf("vless", "vmess", "trojan", "shadowsocks", "hysteria2")) {
            fail(str(R.string.err_protocol, node.protocol))
        }
        if (protocol == "vmess") {
            return buildVmess(node, ProtocolParser.vmessJson(node.rawUri) ?: fail(str(R.string.err_link)), tag)
        }
        val uri = ShareUri.parse(node.rawUri) ?: fail(str(R.string.err_link))
        return when (protocol) {
            "vless" -> buildVless(node, uri, tag)
            "trojan" -> buildTrojan(node, uri, tag)
            "hysteria2" -> buildHysteria2(node, uri, tag)
            else -> buildShadowsocks(node, uri, tag)
        }
    }

    private fun outbound(tag: String, protocol: String, settings: JsonObject, stream: JsonObject?) = buildJsonObject {
        put("tag", tag)
        put("protocol", protocol)
        put("settings", settings)
        if (stream != null) put("streamSettings", stream)
    }

    private fun server(node: ServerNode, list: String, extra: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put(list, buildJsonArray {
            add(buildJsonObject {
                put("address", node.address)
                put("port", node.port)
                extra()
            })
        })
    }

    private fun user(content: JsonObjectBuilder.() -> Unit): JsonArray = buildJsonArray { add(buildJsonObject(content)) }

    private fun checkUuid(id: String) {
        if (id.length !in 1..30 && !UUID_RE.matches(id)) fail(str(R.string.err_uuid))
    }

    private fun buildVless(node: ServerNode, uri: ShareUri, tag: String): JsonObject {
        val id = uri.userInfo.substringBefore(':')
        checkUuid(id)
        val flow = uri["flow"]
        if (flow !in FLOWS) fail(str(R.string.err_flow, flow))
        val encryption = uri["encryption"].ifBlank { "none" }
        if (encryption != "none" && (!encryption.startsWith("mlkem768x25519plus.") || encryption.split('.').size < 4)) {
            fail(str(R.string.err_vless_enc))
        }
        val stream = Stream.of(uri, uri["security"])
        if (stream.security == "none" && encryption == "none") requireEncryption(node, "VLESS")
        return outbound(tag, "vless", server(node, "vnext") {
            put("users", user {
                put("id", id)
                put("encryption", encryption)
                if (flow.isNotEmpty()) put("flow", flow)
            })
        }, stream.toJson(node.address))
    }

    private fun buildTrojan(node: ServerNode, uri: ShareUri, tag: String): JsonObject {
        if (uri.userInfo.isEmpty()) fail(str(R.string.err_password))
        val stream = Stream.of(uri, uri["security"].ifBlank { "tls" })
        if (stream.security == "none") requireEncryption(node, "Trojan")
        return outbound(tag, "trojan", server(node, "servers") { put("password", uri.userInfo) }, stream.toJson(node.address))
    }

    private fun buildVmess(node: ServerNode, obj: JsonObject, tag: String): JsonObject {
        val id = obj.text("id")
        checkUuid(id)
        val net = obj.text("net")
        val stream = Stream(
            network = net,
            security = obj.text("tls"),
            sni = obj.text("sni"), fp = obj.text("fp"), alpn = obj.text("alpn"), pcs = obj.text("pcs"),
            host = obj.text("host"), path = obj.text("path"),
            serviceName = obj.text("path"),
            mode = obj.text("mode").ifBlank { obj.text("type") },
            headerType = obj.text("type"),
            pbk = obj.text("pbk"), sid = obj.text("sid")
        )
        return outbound(tag, "vmess", server(node, "vnext") {
            put("users", user {
                put("id", id)
                put("security", obj.text("scy").ifBlank { "auto" })
            })
        }, stream.toJson(node.address))
    }

    private fun buildShadowsocks(node: ServerNode, uri: ShareUri, tag: String): JsonObject {
        if (uri["plugin"].isNotBlank()) fail(str(R.string.err_ss_plugin, uri["plugin"].substringBefore(';')))
        val plain = if (':' in uri.userInfo) uri.userInfo
        else ShareUri.base64(uri.userInfo)?.let { String(it) } ?: fail(str(R.string.err_link))
        val method = plain.substringBefore(':').lowercase()
        val password = plain.substringAfter(':', "")
        val keyBytes = SS2022_KEY_BYTES[method]
        if (method !in SS_METHODS && keyBytes == null) fail(str(R.string.err_ss_method, method))
        if (password.isEmpty()) fail(str(R.string.err_password))
        if (keyBytes != null && password.split(':').any { ShareUri.base64(it)?.size != keyBytes }) {
            fail(str(R.string.err_ss_key))
        }
        return outbound(tag, "shadowsocks", server(node, "servers") {
            put("method", method)
            put("password", password)
        }, null)
    }

    private fun buildHysteria2(node: ServerNode, uri: ShareUri, tag: String): JsonObject {
        // 4.12 及更早从 Clash 订阅保存的 Hysteria2 节点没有记录密码，需要刷新订阅
        if (uri.userInfo.isEmpty()) fail(str(R.string.err_link))
        val obfs = uri["obfs"].lowercase().takeUnless { it == "none" }.orEmpty()
        val obfsPassword = uri["obfs-password"]
        if (obfs.isNotEmpty() && obfs != "salamander") fail(str(R.string.err_hy2_obfs, obfs))
        if (obfs.isNotEmpty() && obfsPassword.toByteArray().size < 4) fail(str(R.string.err_hy2_obfs_password))
        val ports = hopPorts(uri["mport"])
        val up = uri["up_mbps"].ifBlank { uri["up"] }.toIntOrNull()?.takeIf { it > 0 }
        val down = uri["down_mbps"].ifBlank { uri["down"] }.toIntOrNull()?.takeIf { it > 0 }

        val settings = buildJsonObject {
            put("version", 2)
            put("address", node.address)
            put("port", node.port)
        }
        val stream = buildJsonObject {
            put("network", "hysteria")
            put("security", "tls")
            put("tlsSettings", buildJsonObject {
                put("serverName", uri["sni"].ifBlank { uri["peer"] }.ifBlank { node.address })
                put("alpn", buildJsonArray { add(JsonPrimitive("h3")) })
                pin(uri["pinSHA256"].ifBlank { uri["pcs"] })?.let { put("pinnedPeerCertSha256", it) }
            })
            put("hysteriaSettings", buildJsonObject {
                put("version", 2)
                put("auth", uri.userInfo)
            })
            if (obfs.isNotEmpty() || ports != null || up != null || down != null) put("finalmask", buildJsonObject {
                // 顺序不能换：混淆必须在端口跳跃之前，否则连不上
                put("udp", buildJsonArray {
                    if (obfs.isNotEmpty()) add(buildJsonObject {
                        put("type", "salamander")
                        put("settings", buildJsonObject { put("password", obfsPassword) })
                    })
                    if (ports != null) add(buildJsonObject {
                        put("type", "udphop")
                        put("settings", buildJsonObject {
                            put("mode", "intervalRemote")
                            put("interval", (uri["hop_interval"].takeWhile { it.isDigit() }.toIntOrNull() ?: 30).coerceIn(5, 3600))
                            put("remotePorts", ports)
                        })
                    })
                })
                if (up != null || down != null) put("quicParams", buildJsonObject {
                    if (up != null) put("brutalUp", "$up mbps")
                    if (down != null) put("brutalDown", "$down mbps")
                })
            })
        }
        return outbound(tag, "hysteria", settings, stream)
    }

    /** `443,20000-30000`；写法无效时返回 null，只用主端口。 */
    private fun hopPorts(raw: String): String? {
        val parts = raw.replace(':', '-').split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val valid = parts.isNotEmpty() && parts.all { part ->
            val range = part.split('-').map { it.toIntOrNull() ?: 0 }
            range.size in 1..2 && range.all { it in 1..65535 } && range.first() <= range.last()
        }
        return if (valid) parts.joinToString(",") else null
    }

    /** 新版内核禁止向公网明文发送 VLESS / Trojan，配置里出现即拒绝启动。 */
    private fun requireEncryption(node: ServerNode, label: String) {
        val a = node.address.lowercase().trimEnd('.')
        val v4 = if (DnsAddress.isIpv4(a)) a.split('.').map { it.toInt() } else null
        val private = when {
            v4 != null -> v4[0] == 10 || v4[0] == 127 || (v4[0] == 172 && v4[1] in 16..31) ||
                (v4[0] == 192 && v4[1] == 168) || (v4[0] == 169 && v4[1] == 254)
            ':' in a -> a == "::1" || a.startsWith("fc") || a.startsWith("fd") || a.startsWith("fe80:")
            else -> '.' !in a || PRIVATE_SUFFIXES.any { a.endsWith(it) }
        }
        if (!private) fail(str(R.string.err_plain, label))
    }

    private class Stream(
        network: String, security: String,
        val sni: String = "", fp: String = "", val alpn: String = "", val pcs: String = "",
        val host: String = "", path: String = "", val serviceName: String = "", val authority: String = "",
        val mode: String = "", val headerType: String = "", val extra: String = "",
        val pbk: String = "", val sid: String = "", val spx: String = "", val pqv: String = ""
    ) {
        val network = when (val n = network.lowercase()) {
            "", "tcp", "raw" -> "raw"
            "ws", "websocket" -> "ws"
            "xhttp", "splithttp" -> "xhttp"
            "grpc", "httpupgrade" -> n
            else -> fail(str(R.string.err_transport, n))
        }
        val security = when (val s = security.lowercase()) {
            "", "none" -> "none"
            "tls", "reality" -> s
            else -> fail(str(R.string.err_security, s))
        }
        private val path = path.ifBlank { "/" }
        private val fingerprint = fp.lowercase().takeIf { it in FINGERPRINTS } ?: "chrome"

        fun toJson(address: String): JsonObject = buildJsonObject {
            put("network", network)
            put("security", security)
            val serverName = sni.ifBlank { host.substringBefore(',').trim().ifBlank { address } }
            if (security == "tls") put("tlsSettings", buildJsonObject {
                put("serverName", serverName)
                put("fingerprint", fingerprint)
                strings(alpn)?.let { put("alpn", it) }
                pin(pcs)?.let { put("pinnedPeerCertSha256", it) }
            })
            if (security == "reality") {
                if (network !in setOf("raw", "xhttp", "grpc")) fail(str(R.string.err_reality_transport, network))
                val key = pbk.trimEnd('=').replace('+', '-').replace('/', '_')
                if (ShareUri.base64(key)?.size != 32) fail(str(R.string.err_reality_key))
                if (!sid.matches(Regex("([0-9a-fA-F]{2}){0,8}"))) fail(str(R.string.err_reality_sid))
                if (pqv.isNotEmpty() && ShareUri.base64(pqv)?.size != 1952) fail(str(R.string.err_reality_pqv))
                put("realitySettings", buildJsonObject {
                    put("serverName", serverName)
                    put("fingerprint", fingerprint)
                    put("publicKey", key)
                    put("shortId", sid)
                    if (spx.startsWith("/")) put("spiderX", spx)
                    if (pqv.isNotEmpty()) put("mldsa65Verify", pqv)
                })
            }
            when (network) {
                "raw" -> if (headerType == "http") put("rawSettings", buildJsonObject {
                    put("header", buildJsonObject {
                        put("type", "http")
                        put("request", buildJsonObject {
                            put("path", strings(path)!!)
                            strings(host)?.let { put("headers", buildJsonObject { put("Host", it) }) }
                        })
                    })
                })
                "ws", "httpupgrade" -> put(if (network == "ws") "wsSettings" else "httpupgradeSettings", buildJsonObject {
                    put("path", path)
                    if (host.isNotBlank()) put("host", host)
                })
                "grpc" -> put("grpcSettings", buildJsonObject {
                    put("serviceName", serviceName)
                    if (authority.isNotBlank()) put("authority", authority)
                    put("multiMode", mode == "multi")
                })
                "xhttp" -> put("xhttpSettings", buildJsonObject {
                    put("path", path)
                    if (host.isNotBlank()) put("host", host)
                    if (mode in setOf("packet-up", "stream-up", "stream-one")) put("mode", mode)
                    if (extra.isNotBlank()) {
                        val obj = runCatching { Json.parseToJsonElement(extra) as? JsonObject }.getOrNull()
                            ?: fail(str(R.string.err_xhttp_extra))
                        put("extra", obj)
                    }
                })
            }
        }

        private fun strings(csv: String): JsonArray? =
            csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
                ?.let { list -> JsonArray(list.map(::JsonPrimitive)) }

        companion object {
            fun of(u: ShareUri, security: String) = Stream(
                network = u["type"], security = security,
                sni = u["sni"].ifBlank { u["peer"] }, fp = u["fp"], alpn = u["alpn"], pcs = u["pcs"],
                host = u["host"], path = u["path"], serviceName = u["serviceName"], authority = u["authority"],
                mode = u["mode"], headerType = u["headerType"], extra = u["extra"],
                pbk = u["pbk"], sid = u["sid"], spx = u["spx"], pqv = u["pqv"]
            )
        }
    }
}
