package com.flowzx.android.vpn

import com.flowzx.android.R
import com.flowzx.android.i18n.str
import java.net.URI

/**
 * Xray 能直接使用的 DNS 服务器地址。
 * [port] 仅用于 UDP（其余协议的端口写在 [address] 里）；[bootstrapHost] 非空 = 服务器是域名，直连时需先解析它。
 */
data class DnsAddress(val address: String, val port: Int? = null, val bootstrapHost: String? = null) {
    companion object {
        const val DEFAULT_REMOTE = "https://1.1.1.1/dns-query"
        const val DEFAULT_DIRECT = "https://223.5.5.5/dns-query"

        /**
         * 解析用户输入；内核不支持的写法返回 null。Xray 会把不认识的 scheme 整串当成 UDP 主机名（静默失效），
         * 把 "IP:端口" 当成非法 URL（内核起不来），所以必须在这里挡住。
         *
         * [viaProxy]：DoQ 在 Xray 里只有绕过路由的 local 模式，用于代理 DNS 会直连泄漏，故只允许直连 DNS 使用。
         */
        fun parse(input: String, viaProxy: Boolean): DnsAddress? {
            val s = input.trim()
            if (isIpv4(s) || isIpv6(s)) return DnsAddress(s, 53)
            val uri = runCatching { URI(if ("://" in s) s else "udp://$s") }.getOrNull() ?: return null
            val rawHost = uri.host ?: return null
            val host = rawHost.removeSurrounding("[", "]")
            if (uri.userInfo != null || uri.fragment != null) return null
            if (host.all { it.isDigit() || it == '.' } && !isIpv4(host)) return null
            if (uri.port != -1 && uri.port !in 1..65535) return null
            val scheme = uri.scheme.lowercase()
            val path = uri.rawPath.orEmpty().trimEnd('/')
            if (scheme != "https" && (path.isNotEmpty() || uri.rawQuery != null)) return null
            val hostPort = if (uri.port == -1) rawHost else "$rawHost:${uri.port}"
            val isIp = isIpv4(host) || isIpv6(host)
            val bootstrap = host.takeUnless { isIp }
            return when (scheme) {
                // Xray 的 UDP 服务器只接受 IP；裸域名语义不明，同样拒绝
                "udp" -> if (isIp) DnsAddress(host, if (uri.port == -1) 53 else uri.port) else null
                "tcp" -> DnsAddress("tcp://$hostPort", bootstrapHost = bootstrap)
                "https" -> DnsAddress(
                    "https://$hostPort" + path.ifEmpty { "/dns-query" } + (uri.rawQuery?.let { "?$it" } ?: ""),
                    bootstrapHost = bootstrap
                )
                "quic" -> if (viaProxy) null else DnsAddress("quic+local://$hostPort", bootstrapHost = bootstrap)
                else -> null
            }
        }

        /** 供设置页显示的错误文案；合法返回 null。 */
        fun error(input: String, viaProxy: Boolean): String? = when {
            parse(input, viaProxy) != null -> null
            input.trim().startsWith("tls://", ignoreCase = true) ->
                str(R.string.dns_no_dot)
            viaProxy && input.trim().startsWith("quic://", ignoreCase = true) ->
                str(R.string.dns_no_doq_proxy)
            viaProxy -> str(R.string.dns_invalid_remote)
            else -> str(R.string.dns_invalid_direct)
        }

        fun isIpv4(s: String): Boolean = s.split('.').let { p ->
            p.size == 4 && p.all { it.length in 1..3 && it.all { c -> c in '0'..'9' } && it.toInt() <= 255 }
        }

        fun isIpv6(s: String): Boolean =
            s.count { it == ':' } >= 2 && runCatching { URI("udp://[$s]").host != null }.getOrDefault(false)
    }
}
