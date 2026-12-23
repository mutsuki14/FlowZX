package com.flowzx.android.vpn

import com.flowzx.android.model.ServerNode
import org.junit.Assert.assertEquals
import org.junit.Test

class FailoverTest {
    private fun node(id: String, ms: Int?, pinned: Boolean = false, protocol: String = "trojan") = ServerNode(
        id = id, name = id, protocol = protocol, address = "$id.test.com", port = 443,
        rawUri = "$protocol://pw@$id.test.com:443", latencyMs = ms, pinned = pinned
    )

    @Test
    fun ordersCandidatesAndSkipsUnusable() {
        val list = listOf(
            node("current", 10), node("failed", ServerNode.LATENCY_FAILED), node("untested", null),
            node("slow", 300), node("fast", 50), node("pinned", 900, pinned = true), node("hy2", 5, protocol = "hysteria2")
        )
        assertEquals(
            listOf("pinned", "fast", "slow", "untested", "failed"),
            Failover.candidates(list, "current").map { it.id }
        )
    }
}
