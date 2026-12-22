package com.flowzx.android.vpn

import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.ServerNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DnsConfigTest {
    private fun direct(s: String) = DnsAddress.parse(s, viaProxy = false)

    @Test
    fun customPorts() {
        assertEquals(DnsAddress("1.2.3.4", 5353), direct("1.2.3.4:5353"))
        assertEquals(DnsAddress("1.2.3.4", 5353), direct("UDP://1.2.3.4:5353"))
        assertEquals(DnsAddress("2001:db8::1", 5353), direct("udp://[2001:db8::1]:5353"))
        assertEquals(DnsAddress("2001:db8::1", 53), direct("2001:db8::1"))
        assertEquals("tcp://1.2.3.4:5353", direct("tcp://1.2.3.4:5353")?.address)
        assertEquals("https://1.1.1.1/dns-query", direct("https://1.1.1.1")?.address)
        assertEquals(DnsAddress("https://a.test:8443/q?t=1", bootstrapHost = "a.test"), direct("https://a.test:8443/q?t=1"))
        assertEquals("quic+local://a.test:8853", direct("quic://a.test:8853")?.address)
    }

    @Test
    fun rejectsWhatTheCoreCannotUse() {
        val bad = listOf(
            "", "tls://dns.quad9.net", "h3://1.1.1.1/q", "dns.google", "udp://dns.google",
            "999.1.1.1", "1.2.3.4:0", "1.2.3.4:99999", "a b"
        )
        for (s in bad) assertNull(s, direct(s))
        assertNull(DnsAddress.parse("quic://a.test", viaProxy = true))
    }

    @Test
    fun fakeIpToggleControlsConfig() {
        val on = XrayConfigBuilder.build(null, AppSettings(fakeIpEnabled = true, dnsSniffing = false), emptyList())
        val off = XrayConfigBuilder.build(null, AppSettings(fakeIpEnabled = false), emptyList())
        assertTrue(on.contains("\"destOverride\":[\"fakedns\"]") && on.contains("198.18.0.0/15"))
        assertFalse(off.contains("fakedns"))
    }

    /** 导出生成的配置供真实内核验证；未设置 XRAY_CONFIG_DIR 时跳过。 */
    @Test
    fun dumpConfigs() {
        val dir = System.getenv("XRAY_CONFIG_DIR") ?: return
        val node = ServerNode(id = "n", name = "n", protocol = "shadowsocks", address = "127.0.0.1", port = 1)
        val addresses = mapOf(
            "udp" to "127.0.0.1:15399", "tcp" to "tcp://127.0.0.1:15399", "doq" to "quic://127.0.0.1:15398",
            "old" to "tls://x.test", "doh" to "https://doh.pub/dns-query"
        )
        for (mode in ProxyMode.entries) for (fake in listOf(true, false)) for ((name, dns) in addresses) {
            val settings = AppSettings(proxyMode = mode, fakeIpEnabled = fake, directDns = dns)
            File(dir, "$mode-$fake-$name.json").writeText(XrayConfigBuilder.build(node, settings, emptyList()))
        }
    }
}
