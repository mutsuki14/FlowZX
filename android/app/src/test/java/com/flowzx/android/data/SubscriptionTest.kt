package com.flowzx.android.data

import com.flowzx.android.data.ProtocolParser.text
import com.flowzx.android.model.ServerNode
import com.flowzx.android.vpn.OutboundBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SubscriptionTest {
    private val uuid = "b831381d-6324-4d53-ad4f-8cda48b30811"
    private val pbk = "jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0"

    private val clash = """
        port: 7890
        proxies:
          - {name: "vm: 香港", type: vmess, server: a.test.com, port: 443, uuid: $uuid, alterId: 0, cipher: auto, tls: true, servername: sni.test.com, network: ws, ws-opts: {path: /ws, headers: {Host: h.test.com}}}
          - name: reality
            type: vless
            server: 1.2.3.4
            port: 8443
            uuid: $uuid
            flow: xtls-rprx-vision
            tls: true
            servername: www.apple.com
            client-fingerprint: safari
            reality-opts:
              public-key: $pbk
              short-id: 0123
          - {name: trojan, type: trojan, server: t.test.com, port: 443, password: "p@ss/#1", sni: s.test.com, skip-cert-verify: true}
          - {name: ss, type: ss, server: s.test.com, port: 8388, cipher: aes-256-gcm, password: "012345"}
          - {name: hy2, type: hysteria2, server: h.test.com, port: 443, password: x, obfs: salamander, obfs-password: secret, ports: 20000-30000, up: "30 Mbps", down: 1 gbps, sni: s.test.com}
          - {name: broken, type: vless}
        rules:
          - MATCH,DIRECT
    """.trimIndent()

    private fun json(n: ServerNode) = OutboundBuilder.build(n, "t").toString()

    @Test
    fun clashKeepsConnectionOptions() {
        val nodes = ProtocolParser.parseSubscriptionPayload(clash, "sub").associateBy { it.name }
        assertEquals(setOf("vm: 香港", "reality", "trojan", "ss", "hy2"), nodes.keys)

        val vmess = json(nodes.getValue("vm: 香港"))
        for (s in listOf(uuid, "\"path\":\"/ws\"", "\"host\":\"h.test.com\"", "\"serverName\":\"sni.test.com\"")) {
            assertTrue("$s in $vmess", s in vmess)
        }
        val reality = json(nodes.getValue("reality"))
        // short-id 0123 不能被 YAML 当成数字丢掉前导 0
        for (s in listOf(pbk, "\"shortId\":\"0123\"", "xtls-rprx-vision", "www.apple.com", "safari")) {
            assertTrue("$s in $reality", s in reality)
        }
        assertTrue("\"password\":\"p@ss/#1\"" in json(nodes.getValue("trojan")))
        assertTrue(OutboundBuilder.ignoresInsecure(nodes.getValue("trojan")))
        assertTrue("\"password\":\"012345\"" in json(nodes.getValue("ss")))
        val hy2 = json(nodes.getValue("hy2"))
        for (s in listOf("\"auth\":\"x\"", "\"password\":\"secret\"", "20000-30000", "30 mbps", "1000 mbps", "s.test.com")) {
            assertTrue("$s in $hy2", s in hy2)
        }
    }

    @Test
    fun filtersByName() {
        val names = listOf("香港 01", "HK 02", "剩余流量：10G", "官网 a.com", "日本 01")
        fun run(include: String, exclude: String) = NodeFilter.apply(names, include, exclude) { it }
        assertEquals(names, run("", " , "))
        assertEquals(listOf("香港 01", "HK 02", "日本 01"), run("", "剩余，官网"))
        assertEquals(listOf("香港 01", "HK 02"), run("香港|hk", "流量"))
        assertTrue(run("不存在", "").isEmpty())
    }

    @Test
    fun shareLinks() {
        val legacy = "ss://" + Base64.getEncoder().encodeToString("aes-128-gcm:p:w@1.2.3.4:88".toByteArray()) + "#old"
        assertTrue("\"password\":\"p:w\"" in json(ProtocolParser.parseUri(legacy)!!))
        val sip = "ss://" + Base64.getUrlEncoder().withoutPadding().encodeToString("aes-128-gcm:pw".toByteArray()) + "@[2001:db8::1]:88#v6"
        val v6 = ProtocolParser.parseUri(sip)!!
        assertEquals("2001:db8::1", v6.address)
        assertNull(OutboundBuilder.problem(v6))
        val list = "vless://$uuid@a.test.com:443?security=tls#A%20B\ntrojan://p@b.test.com:443#C\n"
        val body = Base64.getEncoder().encodeToString(list.toByteArray())
        assertEquals(listOf("A B", "C"), ProtocolParser.parseSubscriptionPayload(body, "s").map { it.name })
        assertTrue(ProtocolParser.parseSubscriptionPayload("<html>error</html>", "s").isEmpty())
        val vm = ProtocolParser.parseSubscriptionPayload(clash, "s").first()
        assertEquals("sni.test.com", ProtocolParser.vmessJson(vm.rawUri)!!.text("sni"))
    }

    private fun trojan(name: String, host: String, pw: String = "p") =
        ProtocolParser.parseUri("trojan://$pw@$host:443#$name", "s")!!

    @Test
    fun refreshKeepsIdentity() {
        val old = listOf(
            trojan("HK", "hk.test.com").copy(pinned = true, latencyMs = 50),
            trojan("JP", "jp.test.com").copy(name = "我的日本", customName = true),
            trojan("US", "us.test.com")
        )
        val fresh = listOf(
            trojan("JP", "jp2.test.com", "new"), // 换地址换密码，名称不变
            trojan("HK 01", "hk.test.com"), // 改名，链接不变
            trojan("SG", "sg.test.com")
        )
        val r = NodeReconciler.reconcile(old, fresh)
        assertEquals(old[1].id, r[0].id)
        assertEquals("我的日本", r[0].name)
        assertEquals("jp2.test.com", r[0].address)
        assertEquals(old[0].id, r[1].id)
        assertEquals("HK 01", r[1].name)
        assertTrue(r[1].pinned)
        assertEquals(50, r[1].latencyMs)
        assertNotEquals(old[2].id, r[2].id)
        assertEquals(3, r.map { it.id }.toSet().size)
    }

    @Test
    fun duplicateNamesStayDistinct() {
        val old = listOf(trojan("X", "a.test.com"), trojan("X", "b.test.com"))
        val r = NodeReconciler.reconcile(old, listOf(trojan("X", "b.test.com"), trojan("X", "a.test.com"), trojan("X", "c.test.com")))
        assertEquals(listOf(old[1].id, old[0].id), r.take(2).map { it.id })
        assertEquals(3, r.map { it.id }.toSet().size)
    }

    @Test
    fun httpUrlInput() {
        val ok = listOf("https://a.test.com/sub?token=1", " HTTP://1.2.3.4:8080 ", "https://www.gstatic.com/generate_204")
        for (s in ok) assertTrue(s, ShareUri.isHttpUrl(s))
        for (s in listOf("", "https://", "ftp://a.com", "file:///x", "https://a b")) assertTrue(s, !ShareUri.isHttpUrl(s))
    }
}
