package com.flowzx.android.data

import java.io.ByteArrayOutputStream
import java.util.Base64

/** 分享链接 `scheme://user@host:port/path?query#name` 的宽松解析（不依赖 android.net.Uri，便于单测）。 */
class ShareUri private constructor(
    val userInfo: String,
    val host: String,
    val port: Int?,
    private val params: Map<String, String>,
    val name: String
) {
    operator fun get(key: String): String = params[key].orEmpty()

    companion object {
        private val HTTP_URL = Regex("""https?://[^\s/]+\S*""", RegexOption.IGNORE_CASE)

        /** 订阅地址、测速地址的输入校验。 */
        fun isHttpUrl(text: String): Boolean = HTTP_URL.matches(text.trim())

        fun parse(raw: String): ShareUri? {
            val body = raw.trim().substringAfter("://", "")
            if (body.isEmpty()) return null
            val main = body.substringBefore('#')
            val authority = main.substringBefore('?').substringBefore('/')
            val hostPort = authority.substringAfterLast('@')
            val host: String
            val portText: String
            if (hostPort.startsWith("[")) {
                host = hostPort.substringAfter('[').substringBefore(']')
                portText = hostPort.substringAfter(']').removePrefix(":")
            } else {
                host = hostPort.substringBeforeLast(':')
                portText = if (':' in hostPort) hostPort.substringAfterLast(':') else ""
            }
            val port = if (portText.isEmpty()) null else portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (host.isBlank()) return null
            val params = main.substringAfter('?', "").split('&').filter { '=' in it }
                .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=')).trim() }
            return ShareUri(
                userInfo = decode(if ('@' in authority) authority.substringBeforeLast('@') else ""),
                host = host,
                port = port,
                params = params,
                name = decode(body.substringAfter('#', "").replace('+', ' ')).trim()
            )
        }

        fun build(scheme: String, user: String, host: String, port: Int, params: Map<String, String?>, name: String): String {
            val query = params.filterValues { !it.isNullOrBlank() }
                .entries.joinToString("&") { "${it.key}=${encode(it.value!!)}" }
            val h = if (':' in host) "[$host]" else host
            return "$scheme://${if (user.isEmpty()) "" else encode(user) + "@"}$h:$port" +
                (if (query.isEmpty()) "" else "?$query") + "#${encode(name)}"
        }

        /** 只做百分号解码：`+` 保持原样（密码、公钥里常见），残缺的 `%` 原样保留而不是抛错。 */
        fun decode(s: String): String {
            if ('%' !in s) return s
            val out = ByteArrayOutputStream(s.length)
            var i = 0
            while (i < s.length) {
                val hex = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
                if (hex != null) {
                    out.write(hex)
                    i += 3
                } else {
                    val end = s.indexOf('%', i + 1).let { if (it < 0) s.length else it }
                    out.write(s.substring(i, end).toByteArray())
                    i = end
                }
            }
            return out.toString("UTF-8")
        }

        fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** 标准 / URL-safe、有无填充、夹杂换行的 Base64 都接受；非法返回 null。 */
        fun base64(s: String): ByteArray? = runCatching {
            Base64.getDecoder().decode(
                s.filterNot(Char::isWhitespace).trimEnd('=').replace('-', '+').replace('_', '/')
            )
        }.getOrNull()
    }
}
