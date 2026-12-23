package com.flowzx.android.vpn

import java.net.InetAddress

/** 内核加载时会因一条非法规则整体启动失败：保存时提示，生成配置时跳过。 */
object RuleValidator {
    /** Go 正则（RE2）不支持的写法：环视、原子组、反向引用、占有量词。 */
    private val NON_RE2 = Regex("""\(\?(=|!|<=|<!|>)|\\[1-9]|\\k<|[*+?}]\+""")

    fun error(type: String, rawValue: String, geo: GeoCodes?): String? {
        val v = rawValue.trim()
        if (v.isEmpty()) return "内容不能为空"
        return when (type) {
            "ip_cidr" -> if (isCidr(v)) null else "IP 或网段格式不正确，例如 1.2.3.4 或 10.0.0.0/8"
            "geosite" -> if (geo == null || v.substringBefore('@').uppercase() in geo.site) null else "没有名为 $v 的 GeoSite 规则集"
            "geoip" -> if (geo == null || v.removePrefix("!").uppercase() in geo.ip) null else "没有名为 $v 的 GeoIP 规则集"
            "domain_regex" -> when {
                runCatching { Regex(v) }.isFailure -> "正则表达式有语法错误"
                NON_RE2.containsMatchIn(v) -> "内核不支持环视、反向引用等正则写法"
                else -> null
            }
            else -> null
        }
    }

    /** 规则测试器用：[ip] 是否落在 [cidr] 内。只接受字面 IP，不触发 DNS 解析。 */
    fun cidrContains(cidr: String, ip: String): Boolean {
        if (!isCidr(cidr) || '/' in ip || !isCidr(ip)) return false
        val net = InetAddress.getByName(cidr.substringBefore('/')).address
        val addr = InetAddress.getByName(ip).address
        if (net.size != addr.size) return false
        val bits = cidr.substringAfter('/', "").toIntOrNull() ?: (net.size * 8)
        return (0 until bits).all { i -> ((net[i / 8].toInt() xor addr[i / 8].toInt()) shr (7 - i % 8)) and 1 == 0 }
    }

    private fun isCidr(v: String): Boolean {
        val ip = v.substringBefore('/')
        val max = if (DnsAddress.isIpv4(ip)) 32 else if (DnsAddress.isIpv6(ip)) 128 else return false
        return '/' !in v || v.substringAfter('/').let { p -> p.isNotEmpty() && p.all { it in '0'..'9' } && (p.toIntOrNull() ?: 999) <= max }
    }
}
