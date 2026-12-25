package com.flowzx.android.vpn

import com.flowzx.android.data.ProtocolParser
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.PerAppMode
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.RoutingRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConnectPlanTest {
    private val uuid = "b831381d-6324-4d53-ad4f-8cda48b30811"
    private val pbk = "jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0"
    private val key16 = "MDEyMzQ1Njc4OWFiY2RlZg=="
    private fun node(uri: String) = ProtocolParser.parseUri(uri) ?: error("parse $uri")

    private val good = listOf(
        "vless://$uuid@a.test.com:443?security=tls&type=ws&path=%2Fw&host=h.test.com&allowInsecure=1#ws",
        "vless://$uuid@a.test.com:443?security=reality&pbk=$pbk&sid=01ab&sni=www.apple.com&flow=xtls-rprx-vision&fp=chrome#reality",
        "vless://$uuid@a.test.com:443?security=tls&type=grpc&serviceName=g&mode=multi#grpc",
        "vless://$uuid@a.test.com:443?security=tls&type=xhttp&path=%2Fx&mode=stream-up#xhttp",
        "vless://$uuid@a.test.com:443?security=tls&type=httpupgrade&path=%2Fx&alpn=h2,http%2F1.1#hu",
        "vless://$uuid@192.168.1.2:80#lan",
        "trojan://pw@a.test.com:443?fp=unknown#trojan",
        "ss://aes-256-gcm:pw@a.test.com:1#ss",
        "ss://2022-blake3-aes-128-gcm:${java.net.URLEncoder.encode(key16, "UTF-8")}@a.test.com:1#ss2022",
        "hysteria2://user:p%40w@a.test.com:443?sni=s.test.com&insecure=1&pinSHA256=${"AB:".repeat(31)}AB&obfs=salamander&obfs-password=secret&up_mbps=50&down=100#hy2full",
        "hy2://pw@a.test.com:443,20000-30000/?hop_interval=2s#hy2hop"
    ).map(::node)

    @Test
    fun unusableNodesAreRefusedNotSentDirect() {
        val bad = listOf(
            "hysteria2://a.test.com:443#1", "hy2://p@a.test.com:443?obfs=salamander&obfs-password=abc#1b",
            "hy2://p@a.test.com:443?obfs=gecko&obfs-password=abcd#1c", "tuic://$uuid:p@a.test.com:443#2",
            "vless://$uuid@a.test.com:443?security=tls&type=h2#3",
            "vless://$uuid@a.test.com:443?security=reality&sni=x.com#4",
            "vless://$uuid@a.test.com:443?security=reality&pbk=$pbk&type=ws#5",
            "vless://$uuid@a.test.com:80#6", "vless://not-a-uuid-and-longer-than-thirty-chars@a.test.com:443?security=tls#7",
            "ss://aes-256-cfb:pw@a.test.com:1#8", "ss://2022-blake3-aes-256-gcm:c2hvcnQ%3D@a.test.com:1#9"
        ).map(::node)
        for (n in bad) {
            assertNotNull(n.rawUri, OutboundBuilder.problem(n))
            for (mode in listOf(ProxyMode.RULE, ProxyMode.GLOBAL)) {
                assertThrows(UnsupportedNodeException::class.java) {
                    XrayConfigBuilder.build(n, AppSettings(proxyMode = mode), emptyList())
                }
            }
        }
        assertThrows(UnsupportedNodeException::class.java) { XrayConfigBuilder.build(null, AppSettings(), emptyList()) }
        XrayConfigBuilder.build(null, AppSettings(proxyMode = ProxyMode.DIRECT), emptyList())
        for (n in good) assertNull(n.rawUri, OutboundBuilder.problem(n))
        assertFalse("allowInsecure" in OutboundBuilder.build(good[0], "t").toString())
    }

    @Test
    fun hysteria2Options() {
        val (full, hop) = good.takeLast(2)
        val a = OutboundBuilder.build(full, "t").toString()
        for (s in listOf(
            "\"protocol\":\"hysteria\"", "\"auth\":\"user:p@w\"", "\"serverName\":\"s.test.com\"",
            "\"pinnedPeerCertSha256\":\"${"AB".repeat(32)}\"", "\"brutalUp\":\"50 mbps\"", "\"brutalDown\":\"100 mbps\""
        )) assertTrue("$s in $a", s in a)
        assertFalse(OutboundBuilder.ignoresInsecure(full)) // 有指纹，按指纹校验
        assertTrue(OutboundBuilder.ignoresInsecure(node("hy2://p@a.test.com:1?insecure=1#x")))

        assertEquals(443, hop.port)
        val b = OutboundBuilder.build(hop, "t").toString()
        assertTrue(b, "\"interval\":5,\"remotePorts\":\"443,20000-30000\"" in b)
        val both = OutboundBuilder.build(node("hy2://p@a.test.com:1?obfs=salamander&obfs-password=secret&mport=5-9#x"), "t").toString()
        assertTrue(both, both.indexOf("salamander") < both.indexOf("udphop"))
        assertFalse("udphop" in OutboundBuilder.build(node("hy2://p@a.test.com:1?mport=9-5#x"), "t").toString())
    }

    private val geo = GeoCodes(setOf("CN", "OPENAI", "GEOLOCATION-!CN"), setOf("CN", "PRIVATE"))
    private fun rule(type: String, value: String, action: String = "proxy", target: String? = null) =
        RoutingRule(type = type, value = value, action = action, targetServerId = target)

    @Test
    fun badRulesAreSkippedWithWarning() {
        val badNode = node("tuic://$uuid:p@a.test.com:443#bad")
        val warnings = ArrayList<String>()
        val rules = listOf(
            rule("ip_cidr", "10.0.0.0/99"), rule("geosite", "nope"), rule("domain_regex", "(?=x)"),
            rule("domain", "keep.test"), rule("domain", "target.test", "node", badNode.id),
            rule("package_name", "com.a"), rule("package_name", "com.gone", "reject")
        )
        val cfg = XrayConfigBuilder.build(
            good[0], AppSettings(), rules, listOf(badNode), geo,
            uidOf = { if (it == "com.a") 10123 else null }, warn = { warnings += it }
        )
        for (s in listOf("10.0.0.0/99", "geosite:nope", "(?=x)", "tuic")) assertFalse(s, s in cfg)
        assertTrue("full:keep.test" in cfg && "full:target.test" in cfg)
        assertTrue("\"process\":[\"10123\"]" in cfg)
        assertFalse("按应用匹配时必须停用 FakeIP", "\"fakedns\"" in cfg)
        assertEquals(warnings.toString(), 5, warnings.size)
    }

    @Test
    fun validator() {
        val bad = listOf(
            "ip_cidr" to "1.2.3", "ip_cidr" to "::1/129", "ip_cidr" to "1.1.1.1/", "geosite" to "zzz", "geoip" to "zz",
            "domain_regex" to "(", "domain_regex" to "a(?!b)", "domain_regex" to "(a)\\1", "domain" to " "
        )
        for ((t, v) in bad) assertNotNull("$t $v", RuleValidator.error(t, v, geo))
        val ok = listOf(
            "ip_cidr" to "1.2.3.4", "ip_cidr" to "2001:db8::/32", "geosite" to "openai@ads", "geosite" to "geolocation-!cn",
            "geoip" to "!cn", "domain_regex" to "^.*\\.openai\\.com$", "domain" to "a.com"
        )
        for ((t, v) in ok) assertNull("$t $v", RuleValidator.error(t, v, geo))
        assertTrue(RuleValidator.cidrContains("172.16.0.0/12", "172.31.9.9"))
        assertFalse(RuleValidator.cidrContains("172.16.0.0/12", "172.32.0.1"))
        assertFalse(RuleValidator.cidrContains("172.16.0.0/12", "chatgpt.com"))
    }

    @Test
    fun geoCodes() {
        fun entry(code: String, body: Int): ByteArray {
            val len = 2 + code.length + body
            return byteArrayOf(0x0a, (len and 0x7f or 0x80).toByte(), (len shr 7).toByte(), 0x0a, code.length.toByte()) +
                code.toByteArray() + ByteArray(body)
        }
        assertEquals(setOf("CN", "OPENAI"), GeoAssets.readCodes((entry("CN", 300) + entry("openai", 200)).inputStream()))
        val asset = File("src/main/assets/geosite.dat")
        if (asset.exists()) {
            val codes = asset.inputStream().use(GeoAssets::readCodes)
            assertTrue(codes.containsAll(listOf("CN", "OPENAI", "CATEGORY-ADS-ALL", "GEOLOCATION-!CN", "PRIVATE")))
        }
    }

    @Test
    fun perApp() {
        val rules = listOf(rule("package_name", "com.direct", "direct"), rule("package_name", "gone", "direct"))
        val has = { p: String -> p != "gone" }
        val off = PerAppPlan.of(AppSettings(), rules, "self", has)
        assertEquals(setOf("self", "com.direct"), off.disallowed)
        val on = AppSettings(perAppProxyEnabled = true, perAppPackages = setOf("a", "com.direct", "gone", "self"))
        assertEquals(setOf("a"), PerAppPlan.of(on, rules, "self", has).allowed)
        val bypass = PerAppPlan.of(on.copy(perAppMode = PerAppMode.BYPASS), rules, "self", has)
        assertTrue(bypass.allowed.isEmpty())
        assertEquals(setOf("a", "com.direct", "self"), bypass.disallowed)
        assertThrows(IllegalArgumentException::class.java) {
            PerAppPlan.of(on.copy(perAppPackages = setOf("gone")), rules, "self", has)
        }
    }

    /** 导出各类节点与规则的完整配置供真实内核验证；未设置 XRAY_CONFIG_DIR 时跳过。 */
    @Test
    fun dumpNodeConfigs() {
        val dir = System.getenv("XRAY_CONFIG_DIR") ?: return
        val rules = listOf(
            rule("domain", "a.com"), rule("domain_suffix", "b.com", "direct"), rule("domain_keyword", "k", "reject"),
            rule("domain_regex", "^.*\\.openai\\.com$"), rule("ip_cidr", "2001:db8::/32"), rule("geosite", "openai@ads"),
            rule("geoip", "!cn"), rule("package_name", "com.a", "reject"), rule("domain", "n.com", "node", good[1].id)
        )
        for (n in good) {
            val cfg = XrayConfigBuilder.build(n, AppSettings(ipv6Enabled = true), rules, good, null, uidOf = { 10123 })
            File(dir, "NODE-${n.name}.json").writeText(cfg)
            File(dir, "PROBE-${n.name}.json").writeText(DelayProbe.config(n))
        }
    }
}
